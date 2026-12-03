package projet.philosopher.token;

import java.net.URI;
import java.net.http.HttpClient;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;

/**
 * Envoi des messages du protocole en HTTP : POST /peer/request, /peer/release, /peer/token.
 * Timeouts de connexion et de lecture : un pair bloque ne bloque pas l'envoi indefiniment.
 */
public class HttpPeerClient implements PeerClient {

	private final RestClient http;
	private final PeerDirectory directory;

	public HttpPeerClient(RestClient.Builder builder, PeerDirectory directory, TokenProperties props) {
		HttpClient jdk = HttpClient.newBuilder().connectTimeout(props.connectTimeout()).build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdk);
		factory.setReadTimeout(props.readTimeout());
		this.http = builder.requestFactory(factory).build();
		this.directory = directory;
	}

	@Override
	public void sendRequest(int to, RequestMessage message) {
		post(to, "/peer/request", message);
	}

	@Override
	public void sendRelease(int to, ReleaseMessage message) {
		post(to, "/peer/release", message);
	}

	@Override
	public void sendToken(int to, TokenMessage message) {
		post(to, "/peer/token", message);
	}

	private void post(int to, String path, Object body) {
		URI base = directory.addressOf(to)
				.orElseThrow(() -> new PeerUnavailableException("adresse de P" + to + " inconnue"));
		try {
			http.post().uri(base.resolve(path)).body(body).retrieve().toBodilessEntity();
		} catch (HttpClientErrorException e) {
			// 4xx : le pair a refuse le message, le renvoyer ne changerait rien
			throw new IllegalStateException("P" + to + " refuse " + path + " : " + e.getStatusCode(), e);
		} catch (RestClientException e) {
			// connexion refusee, timeout, 5xx : transitoire, a retransmettre
			throw new PeerUnavailableException("P" + to + " injoignable : " + e.getMessage(), e);
		}
	}
}
