package projet.supervisor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestClient;

import projet.supervisor.ForkController.Decision;
import projet.supervisor.ForkController.PhilosopherRequest;
import projet.supervisor.registry.ForkRegistry;

/**
 * Le test de concurrence de la partie 3.1/3.2, mais a travers HTTP : le vrai
 * Tomcat, ses vrais threads, de vraies requetes POST /forks/acquire-pair.
 */
class HttpConcurrencyTest {

	static int run(int port, ForkRegistry registry, int iterations) throws Exception {
		RestClient client = RestClient.create("http://localhost:" + port);
		ExecutorService pool = Executors.newFixedThreadPool(5);
		int violations = 0;
		try {
			for (int it = 0; it < iterations; it++) {
				registry.reset();
				CountDownLatch depart = new CountDownLatch(1);
				List<Future<Boolean>> results = new ArrayList<>();
				for (int p = 0; p < 5; p++) {
					int philosopher = p;
					results.add(pool.submit(() -> {
						depart.await();
						return client.post().uri("/forks/acquire-pair")
								.body(new PhilosopherRequest(philosopher))
								.retrieve().body(Decision.class).granted();
					}));
				}
				depart.countDown();
				boolean[] granted = new boolean[5];
				for (int p = 0; p < 5; p++) {
					granted[p] = results.get(p).get();
				}
				for (int p = 0; p < 5; p++) {
					if (granted[p] && granted[(p + 1) % 5]) {
						violations++;
					}
				}
			}
		} finally {
			pool.shutdownNow();
		}
		return violations;
	}

	@Nested
	@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
			"supervisor.registry=naive", "supervisor.race-window=2ms", "eureka.client.enabled=false" })
	class Naif {
		@LocalServerPort
		int port;
		@Autowired
		ForkRegistry registry;

		@Test
		void desFourchettesSontAttribueesDeuxFois() throws Exception {
			int violations = run(port, registry, 50);
			System.out.printf("[HTTP naive]  violations : %d / 50 iterations%n", violations);
			assertThat(violations).isPositive();
		}
	}

	@Nested
	@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
			"supervisor.registry=locked", "supervisor.race-window=2ms", "eureka.client.enabled=false" })
	class Verrouille {
		@LocalServerPort
		int port;
		@Autowired
		ForkRegistry registry;

		@Test
		void aucuneFourchetteNEstAttribueeDeuxFois() throws Exception {
			int violations = run(port, registry, 100);
			System.out.printf("[HTTP locked] violations : %d / 100 iterations%n", violations);
			assertThat(violations).isZero();
		}
	}
}
