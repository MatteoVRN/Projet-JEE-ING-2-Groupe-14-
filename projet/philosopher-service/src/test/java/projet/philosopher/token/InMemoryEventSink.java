package projet.philosopher.token;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import projet.common.PhilosopherEvent;
import projet.common.TokenEvent;
import projet.philosopher.events.EventPublisher;
import projet.philosopher.events.TokenEventPublisher;

/**
 * philosopher.events=memory (tests seulement) : les evenements de tous les
 * contextes Spring du test sont ranges dans des listes partagees, que l'oracle lit.
 */
@Component
@ConditionalOnProperty(name = "philosopher.events", havingValue = "memory")
public class InMemoryEventSink implements EventPublisher, TokenEventPublisher {

	static final List<PhilosopherEvent> EVENTS = new CopyOnWriteArrayList<>();
	static final List<TokenEvent> TOKEN_EVENTS = new CopyOnWriteArrayList<>();

	@Override
	public void publish(PhilosopherEvent event) {
		EVENTS.add(event);
	}

	@Override
	public void publish(TokenEvent event) {
		TOKEN_EVENTS.add(event);
	}
}
