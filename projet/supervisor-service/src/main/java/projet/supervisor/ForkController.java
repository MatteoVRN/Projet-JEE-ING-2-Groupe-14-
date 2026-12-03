package projet.supervisor;

import java.util.List;
import java.util.stream.IntStream;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import projet.supervisor.registry.ForkRegistry;

/**
 * API du superviseur.
 *
 *   GET  /forks                  etat de toutes les fourchettes
 *   GET  /forks/{id}             la fourchette est-elle libre ?
 *   POST /forks/{id}/acquire     {"philosopherId": p}  -> {"granted": true|false}
 *   POST /forks/{id}/release     {"philosopherId": p}  -> {"granted": true|false}
 *   POST /forks/acquire-pair     {"philosopherId": p}  -> les deux fourchettes ou aucune
 *   POST /forks/release-pair     {"philosopherId": p}
 */
@RestController
public class ForkController {

	public record PhilosopherRequest(int philosopherId) {
	}

	public record ForkStatus(int fork, int owner, boolean free) {
	}

	public record Decision(boolean granted) {
	}

	private final ForkRegistry registry;

	public ForkController(ForkRegistry registry) {
		this.registry = registry;
	}

	@GetMapping("/forks")
	public List<ForkStatus> all() {
		return IntStream.range(0, registry.size()).mapToObj(this::status).toList();
	}

	@GetMapping("/forks/{id}")
	public ForkStatus one(@PathVariable int id) {
		checkFork(id);
		return status(id);
	}

	@PostMapping("/forks/{id}/acquire")
	public Decision acquire(@PathVariable int id, @RequestBody PhilosopherRequest req) {
		checkFork(id);
		checkPhilosopher(req.philosopherId());
		return new Decision(registry.acquire(id, req.philosopherId()));
	}

	@PostMapping("/forks/{id}/release")
	public Decision release(@PathVariable int id, @RequestBody PhilosopherRequest req) {
		checkFork(id);
		checkPhilosopher(req.philosopherId());
		return new Decision(registry.release(id, req.philosopherId()));
	}

	@PostMapping("/forks/acquire-pair")
	public Decision acquirePair(@RequestBody PhilosopherRequest req) {
		checkPhilosopher(req.philosopherId());
		return new Decision(registry.acquirePair(req.philosopherId()));
	}

	@PostMapping("/forks/release-pair")
	public Decision releasePair(@RequestBody PhilosopherRequest req) {
		checkPhilosopher(req.philosopherId());
		registry.releasePair(req.philosopherId());
		return new Decision(true);
	}

	private ForkStatus status(int fork) {
		int owner = registry.owner(fork);
		return new ForkStatus(fork, owner, owner == ForkRegistry.FREE);
	}

	private void checkFork(int id) {
		if (id < 0 || id >= registry.size()) {
			throw new UnknownIdException("fourchette inconnue : " + id);
		}
	}

	private void checkPhilosopher(int id) {
		if (id < 0 || id >= registry.size()) {
			throw new UnknownIdException("philosophe inconnu : " + id);
		}
	}

	static class UnknownIdException extends RuntimeException {
		UnknownIdException(String message) {
			super(message);
		}
	}

	@ExceptionHandler(UnknownIdException.class)
	@ResponseStatus(HttpStatus.NOT_FOUND)
	public String unknown(UnknownIdException e) {
		return e.getMessage();
	}
}
