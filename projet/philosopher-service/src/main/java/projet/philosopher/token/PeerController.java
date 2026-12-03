package projet.philosopher.token;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;

/**
 * Reception des messages des pairs. Chaque requete est traitee par un thread
 * Tomcat ; TokenManager synchronise tout sous son verrou.
 * Repondre 200 = "message pris en compte" : c'est ce qui autorise l'emetteur
 * d'un jeton a l'oublier.
 */
@RestController
@Profile("token")
public class PeerController {

	private final TokenManager tokens;

	public PeerController(TokenManager tokens) {
		this.tokens = tokens;
	}

	@PostMapping("/peer/request")
	public void request(@RequestBody RequestMessage message) {
		tokens.onRequest(message);
	}

	@PostMapping("/peer/release")
	public void release(@RequestBody ReleaseMessage message) {
		tokens.onRelease(message);
	}

	@PostMapping("/peer/token")
	public void token(@RequestBody TokenMessage message) {
		tokens.onToken(message);
	}

	@GetMapping("/peer/state")
	public TokenManager.State state() {
		return tokens.state();
	}

	@ExceptionHandler(IllegalArgumentException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public String invalid(IllegalArgumentException e) {
		return e.getMessage();
	}
}
