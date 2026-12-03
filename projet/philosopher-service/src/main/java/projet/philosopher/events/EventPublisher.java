package projet.philosopher.events;

import projet.common.PhilosopherEvent;

/** Où partent les événements d'un philosophe (Kafka en production, un mock en test). */
@FunctionalInterface
public interface EventPublisher {

	void publish(PhilosopherEvent event);
}
