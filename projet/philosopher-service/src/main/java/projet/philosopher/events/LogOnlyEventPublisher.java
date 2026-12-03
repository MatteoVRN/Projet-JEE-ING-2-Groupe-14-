package projet.philosopher.events;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import projet.common.PhilosopherEvent;

/**
 * philosopher.events=log : aucun envoi, les evenements restent dans les logs
 * de la boucle. Pour lancer des philosophes sans Kafka (demonstration rapide,
 * tests d'integration du protocole).
 */
@Component
@ConditionalOnProperty(name = "philosopher.events", havingValue = "log")
public class LogOnlyEventPublisher implements EventPublisher {

	@Override
	public void publish(PhilosopherEvent event) {
		// rien : PhilosopherLoop a deja journalise l'evenement
	}
}
