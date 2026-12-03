package projet.philosopher.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import projet.common.TokenEvent;

@Component
@Profile("token")
@ConditionalOnProperty(name = "philosopher.events", havingValue = "kafka", matchIfMissing = true)
public class KafkaTokenEventPublisher implements TokenEventPublisher {

	private static final Logger log = LoggerFactory.getLogger(KafkaTokenEventPublisher.class);

	private final KafkaTemplate<String, TokenEvent> kafka;

	public KafkaTokenEventPublisher(KafkaTemplate<String, TokenEvent> kafka) {
		this.kafka = kafka;
	}

	@Override
	public void publish(TokenEvent event) {
		try {
			// Cle = fourchette : tous les evenements d'un meme jeton dans la meme partition
			kafka.send(TokenEvent.TOPIC, String.valueOf(event.forkId()), event)
					.whenComplete((r, error) -> {
						if (error != null) {
							log.warn("echec d'envoi de {} : {}", event, error.toString());
						}
					});
		} catch (RuntimeException e) {
			log.warn("envoi impossible de {} : {}", event, e.toString());
		}
	}
}
