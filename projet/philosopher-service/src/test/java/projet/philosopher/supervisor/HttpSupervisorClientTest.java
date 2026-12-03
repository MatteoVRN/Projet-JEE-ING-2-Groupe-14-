package projet.philosopher.supervisor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Le vrai client HTTP contre un petit serveur HTTP du JDK qui joue le
 * superviseur : verifie les URL, le JSON echange et le timeout de lecture.
 */
class HttpSupervisorClientTest {

	private HttpServer server;
	private final List<String> requests = new CopyOnWriteArrayList<>();
	private volatile Duration delay = Duration.ZERO;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		server.createContext("/", this::handle);
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private void handle(HttpExchange ex) throws IOException {
		String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		requests.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + " " + body);
		try {
			Thread.sleep(delay);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		String json = ex.getRequestURI().getPath().matches("/forks/\\d+")
				? "{\"fork\":2,\"owner\":-1,\"free\":true}"
				: "{\"granted\":true}";
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().add("Content-Type", "application/json");
		ex.sendResponseHeaders(200, bytes.length);
		ex.getResponseBody().write(bytes);
		ex.close();
	}

	private HttpSupervisorClient client() {
		URI url = URI.create("http://localhost:" + server.getAddress().getPort());
		return new HttpSupervisorClient(new SupervisorProperties(url, Duration.ofMillis(10), Duration.ZERO,
				Duration.ofMillis(500), Duration.ofMillis(300)), RestClient.builder());
	}

	@Test
	void appelleLesBonnesRoutesAvecLeBonJson() {
		HttpSupervisorClient client = client();

		assertThat(client.isFree(2)).isTrue();
		assertThat(client.acquire(2, 1)).isTrue();
		assertThat(client.acquirePair(1)).isTrue();
		client.releasePair(1);

		assertThat(requests).containsExactly(
				"GET /forks/2 ",
				"POST /forks/2/acquire {\"philosopherId\":1}",
				"POST /forks/acquire-pair {\"philosopherId\":1}",
				"POST /forks/release-pair {\"philosopherId\":1}");
	}

	@Test
	void unSuperviseurTropLentDeclencheLeTimeoutDeLecture() {
		delay = Duration.ofSeconds(2);

		assertThatThrownBy(() -> client().acquirePair(1)).isInstanceOf(ResourceAccessException.class);
	}
}
