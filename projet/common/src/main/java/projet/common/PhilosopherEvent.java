package projet.common;

import java.time.Instant;

/**
 * Événement publié par un philosophe sur Kafka.
 * La clé du message est philosopherId : tous les événements d'un même
 * philosophe vont dans la même partition, donc restent ordonnés.
 */
public record PhilosopherEvent(
		int philosopherId,
		EventType type,
		long clock,
		Instant wallTime) {

	public static final String TOPIC = "philosopher-events";
}
