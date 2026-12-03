package projet.monitor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import projet.common.PhilosopherEvent;

@Component
public class EventConsumer {

	private static final Logger log = LoggerFactory.getLogger(EventConsumer.class);

	private final EventStore store;

	public EventConsumer(EventStore store) {
		this.store = store;
	}

	@KafkaListener(topics = PhilosopherEvent.TOPIC)
	void onEvent(PhilosopherEvent event) {
		log.info("recu : P{} {} t={}", event.philosopherId(), event.type(), event.clock());
		store.add(event);
	}
}
