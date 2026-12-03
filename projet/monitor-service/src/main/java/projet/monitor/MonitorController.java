package projet.monitor;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import projet.common.PhilosopherEvent;

@RestController
public class MonitorController {

	private final EventStore store;

	public MonitorController(EventStore store) {
		this.store = store;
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
}
