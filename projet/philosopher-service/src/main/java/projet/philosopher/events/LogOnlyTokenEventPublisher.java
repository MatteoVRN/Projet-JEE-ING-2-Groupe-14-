package projet.philosopher.events;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import projet.common.TokenEvent;

/** philosopher.events=log : les transferts de jetons restent dans les logs du TokenManager. */
@Component
@Profile("token")
@ConditionalOnProperty(name = "philosopher.events", havingValue = "log")
public class LogOnlyTokenEventPublisher implements TokenEventPublisher {

	@Override
	public void publish(TokenEvent event) {
		// rien : TokenManager a deja journalise le transfert
	}
}
