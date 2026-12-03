package projet.philosopher.events;

import projet.common.TokenEvent;

/** Ou partent les evenements de jetons (Kafka en production, une liste en test). */
@FunctionalInterface
public interface TokenEventPublisher {

	TokenEventPublisher NONE = event -> {
	};

	void publish(TokenEvent event);
}
