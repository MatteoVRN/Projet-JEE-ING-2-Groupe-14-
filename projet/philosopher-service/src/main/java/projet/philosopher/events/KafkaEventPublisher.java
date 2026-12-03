package projet.philosopher.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import projet.common.PhilosopherEvent;

@Component
@ConditionalOnProperty(name = "philosopher.events", havingValue = "kafka", matchIfMissing = true)
public class KafkaEventPublisher implements EventPublisher {

	private static final Logger log = LoggerFactory.getLogger(KafkaEventPublisher.class);

	private final KafkaTemplate<String, PhilosopherEvent> kafka;

	public KafkaEventPublisher(KafkaTemplate<String, PhilosopherEvent> kafka) {
		this.kafka = kafka;
	}

	@Override
	public void publish(PhilosopherEvent event) {
		try {
			// Clé = id du philosophe : même partition, donc ordre conservé par philosophe
			kafka.send(PhilosopherEvent.TOPIC, String.valueOf(event.philosopherId()), event)
					.whenComplete((result, error) -> {
						if (error != null) {
							log.warn("[P{}] echec d'envoi de {}: {}",
									event.philosopherId(), event.type(), error.toString());
						}
					});
		} catch (RuntimeException e) {
			// Un Kafka indisponible ne doit pas arrêter le philosophe
			log.warn("[P{}] envoi impossible de {}: {}", event.philosopherId(), event.type(), e.toString());
		}
	}
}
