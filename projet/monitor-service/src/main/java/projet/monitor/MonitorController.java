package projet.monitor;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import projet.common.PhilosopherEvent;

@RestController
public class MonitorController {

	private final EventStore store;
	private final TokenTracker tokens;

	public MonitorController(EventStore store, TokenTracker tokens) {
		this.store = store;
		this.tokens = tokens;
	}

	@GetMapping("/events")
	public List<PhilosopherEvent> events() {
		return store.events();
	}

	@GetMapping("/state")
	public Map<Integer, String> state() {
		return store.states();
	}

	@GetMapping("/violations")
	public List<Violation> violations() {
		return store.violations();
	}

	/** Partie 4.5 : repas et temps d'attente par philosophe. */
	@GetMapping("/stats")
	public List<EventStore.Stats> stats() {
		return store.stats();
	}

	/** Partie 4.3 : ou est chaque jeton, et les jetons dupliques detectes. */
	@GetMapping("/tokens")
	public Map<String, Object> tokens() {
		return Map.of(
				"tokens", tokens.tokens(),
				"duplicates", tokens.duplicates(),
				"events", tokens.eventCount());
	}

	/** Remise a zero (a appeler quand on relance les philosophes : leurs numeros repartent de 0). */
	@PostMapping("/reset")
	public void reset() {
		store.reset();
		tokens.reset();
	}
}
