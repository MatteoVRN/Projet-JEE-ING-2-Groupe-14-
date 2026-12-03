package projet.philosopher.supervisor;

import java.net.http.HttpClient;

import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Client HTTP du supervisor-service, actif seulement avec les profils naive et pair. */
@Component
@Profile({ "naive", "pair" })
public class HttpSupervisorClient implements SupervisorClient {

	record PhilosopherRequest(int philosopherId) {
	}

	record Decision(boolean granted) {
	}

	record ForkStatus(int fork, int owner, boolean free) {
	}

	private final RestClient http;

	public HttpSupervisorClient(SupervisorProperties props, RestClient.Builder builder) {
		// Timeouts : sans eux, un superviseur bloque bloquerait le philosophe pour toujours
		HttpClient jdk = HttpClient.newBuilder().connectTimeout(props.connectTimeout()).build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdk);
		factory.setReadTimeout(props.readTimeout());
		this.http = builder.baseUrl(props.url().toString()).requestFactory(factory).build();
	}

	@Override
	public boolean isFree(int fork) {
		return http.get().uri("/forks/{id}", fork).retrieve().body(ForkStatus.class).free();
	}

	@Override
	public boolean acquire(int fork, int philosopher) {
		return post("/forks/" + fork + "/acquire", philosopher);
	}

	@Override
	public boolean release(int fork, int philosopher) {
		return post("/forks/" + fork + "/release", philosopher);
	}

	@Override
	public boolean acquirePair(int philosopher) {
		return post("/forks/acquire-pair", philosopher);
	}

	@Override
	public void releasePair(int philosopher) {
		post("/forks/release-pair", philosopher);
	}

	private boolean post(String path, int philosopher) {
		return http.post().uri(path).body(new PhilosopherRequest(philosopher))
				.retrieve().body(Decision.class).granted();
	}
}
