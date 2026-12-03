package projet.philosopher.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import projet.common.EventType;
import projet.common.TokenEvent;
import projet.philosopher.EatingOracle;
import projet.philosopher.PhilosopherApplication;
import projet.philosopher.PhilosopherLoop;

/**
 * Priorite 5.2 : plusieurs philosophes dans un meme test. Trois contextes Spring
 * complets (Tomcat, controleurs, RestClient, threads virtuels), sur trois ports,
 * qui communiquent en HTTP. Eureka est desactive et remplace par une liste de
 * pairs statique : bien plus simple que d'embarquer Eureka dans le test.
 *
 * Avec N = 3, tous les philosophes sont voisins : un seul peut manger a la fois.
 */
class TokenHttpIntegrationTest {

	private static final int N = 3;
	private final List<ConfigurableApplicationContext> contexts = new ArrayList<>();

	@AfterEach
	void close() {
		contexts.forEach(ConfigurableApplicationContext::close);
	}

	@Test
	void demandesDiffuseesJetonsTransferesEtRepasComplets() throws Exception {
		InMemoryEventSink.EVENTS.clear();
		InMemoryEventSink.TOKEN_EVENTS.clear();
		int[] ports = freePorts(N);
		String peers = java.util.Arrays.stream(ports).mapToObj(p -> "http://localhost:" + p)
				.collect(Collectors.joining(","));

		for (int id = 0; id < N; id++) {
			contexts.add(new SpringApplicationBuilder(PhilosopherApplication.class)
					.profiles("token")
					.run("--philosopher.id=" + id,
							"--philosopher.count=" + N,
							"--server.port=" + ports[id],
							"--philosopher.token.peers=" + peers,
							"--philosopher.events=memory",
							"--philosopher.think-min=5ms",
							"--philosopher.think-max=30ms",
							"--philosopher.eat-duration=10ms",
							"--eureka.client.enabled=false",
							"--spring.main.banner-mode=off"));
		}

		// Chaque philosophe fait au moins 5 repas complets
		await().atMost(Duration.ofSeconds(60)).until(() -> contexts.stream()
				.allMatch(c -> c.getBean(PhilosopherLoop.class).getMeals() >= 5));

		// Une demande diffusee : chaque pair a vu les REQUEST des autres (horloges mises a jour)
		// Un jeton transfere : des TOKEN SENT/RECEIVED dans les evenements
		assertThat(InMemoryEventSink.TOKEN_EVENTS).anyMatch(e -> e.type() == TokenEvent.Type.RECEIVED);
		// Des repas complets
		assertThat(InMemoryEventSink.EVENTS).filteredOn(e -> e.type() == EventType.DONE).hasSizeGreaterThanOrEqualTo(15);

		// L'etat est observable en HTTP
		TokenManager.State state = RestClient.create("http://localhost:" + ports[0])
				.get().uri("/peer/state").retrieve().body(TokenManager.State.class);
		assertThat(state.id()).isZero();
		assertThat(state.tokensReceived()).isPositive();

		// Arret des boucles, puis plus aucun jeton en transit
		for (ConfigurableApplicationContext c : contexts) {
			c.getBean(PhilosopherLoop.class).stop();
		}
		await().atMost(Duration.ofSeconds(10)).until(() -> contexts.stream()
				.allMatch(c -> c.getBean(TokenManager.class).state().inTransit().isEmpty()));

		// Oracles
		assertThat(EatingOracle.violations(InMemoryEventSink.EVENTS, N)).isEmpty();
		Map<Integer, Integer> holders = new HashMap<>();
		for (ConfigurableApplicationContext c : contexts) {
			TokenManager m = c.getBean(TokenManager.class);
			for (int fork : m.state().held()) {
				assertThat(holders.put(fork, m.id())).as("F%d chez un seul philosophe", fork).isNull();
			}
		}
		assertThat(holders).as("exactement N jetons").hasSize(N);
		Set<String> received = new HashSet<>();
		for (TokenEvent e : InMemoryEventSink.TOKEN_EVENTS) {
			if (e.type() == TokenEvent.Type.RECEIVED) {
				assertThat(received.add(e.forkId() + "#" + e.seq())).as("jeton recu une seule fois").isTrue();
			}
		}
	}

	private static int[] freePorts(int n) throws IOException {
		int[] ports = new int[n];
		List<ServerSocket> sockets = new ArrayList<>();
		try {
			for (int i = 0; i < n; i++) {
				ServerSocket s = new ServerSocket(0);
				sockets.add(s);
				ports[i] = s.getLocalPort();
			}
		} finally {
			for (ServerSocket s : sockets) {
				s.close();
			}
		}
		return ports;
	}
}
