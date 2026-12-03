package projet.monitor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import projet.common.PhilosopherEvent;
import projet.common.TokenEvent;

@Component
public class EventConsumer {

	private static final Logger log = LoggerFactory.getLogger(EventConsumer.class);

	private final EventStore store;
	private final TokenTracker tokens;

	public EventConsumer(EventStore store, TokenTracker tokens) {
		this.store = store;
		this.tokens = tokens;
	}

	@KafkaListener(topics = PhilosopherEvent.TOPIC)
	void onEvent(PhilosopherEvent event) {
		log.debug("recu : P{} {} t={}", event.philosopherId(), event.type(), event.clock());
		store.add(event);
	}

	/**
	 * Les messages n'ont pas d'en-tete de type : on indique au desérialiseur JSON,
	 * pour ce seul listener, que ce topic contient des TokenEvent.
	 */
	@KafkaListener(topics = TokenEvent.TOPIC,
			properties = "spring.json.value.default.type=projet.common.TokenEvent")
	void onTokenEvent(TokenEvent event) {
		log.debug("jeton : F{} {} P{} -> P{} seq={}", event.forkId(), event.type(), event.from(), event.to(), event.seq());
		tokens.add(event);
	}
}
