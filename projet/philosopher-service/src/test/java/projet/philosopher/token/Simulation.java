package projet.philosopher.token;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import projet.common.LamportClock;
import projet.common.PhilosopherEvent;
import projet.common.TokenEvent;
import projet.philosopher.PhilosopherLoop;
import projet.philosopher.PhilosopherProperties;
import projet.philosopher.strategy.ForkStrategy;
import projet.philosopher.token.PeerMessenger.RetryPolicy;

/**
 * N philosophes complets (boucle + TokenManager + messagerie avec retransmissions)
 * dans la JVM du test, relies par un InMemoryNetwork.
 */
class Simulation implements AutoCloseable {

	final int count;
	final InMemoryNetwork network = new InMemoryNetwork();
	final List<PhilosopherEvent> events = new CopyOnWriteArrayList<>();
	final List<TokenEvent> tokenEvents = new CopyOnWriteArrayList<>();
	final List<TokenManager> managers = new ArrayList<>();
	final List<PhilosopherLoop> loops = new ArrayList<>();
	private final List<PeerMessenger> messengers = new ArrayList<>();

	Simulation(int count, Duration thinkMax, Duration eat) {
		this.count = count;
		for (int id = 0; id < count; id++) {
			LamportClock clock = new LamportClock();
			ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
			RetryPolicy limited = new RetryPolicy(10, Duration.ofMillis(2), Duration.ofMillis(50));
			PeerMessenger messenger = new PeerMessenger(network.clientFor(id), executor, limited, limited,
					new RetryPolicy(0, Duration.ofMillis(2), Duration.ofMillis(50)));
			TokenManager manager = new TokenManager(id, count, clock, messenger, tokenEvents::add,
					Duration.ofMillis(200));
			network.nodes.put(id, manager);
			ForkStrategy strategy = new ForkStrategy() {
				@Override
				public void acquire() throws InterruptedException {
					manager.acquire();
				}

				@Override
				public void release() {
					manager.release();
				}
			};
			PhilosopherProperties props = new PhilosopherProperties(id, count, Duration.ZERO, thinkMax, eat);
			messengers.add(messenger);
			managers.add(manager);
			loops.add(new PhilosopherLoop(props, strategy, clock, events::add));
		}
	}

	void start() {
		loops.forEach(l -> l.run(null));
	}

	long meals(int id) {
		return loops.get(id).getMeals();
	}

	void awaitMeals(long each, Duration timeout) {
		await().atMost(timeout).until(() -> loops.stream().allMatch(l -> l.getMeals() >= each));
	}

	/** Arrete les boucles puis attend que plus aucun jeton ne soit en transit (sauf vers un mort). */
	void stopAndSettle() throws InterruptedException {
		for (PhilosopherLoop l : loops) {
			l.stop();
		}
		await().atMost(Duration.ofSeconds(10)).until(() -> managers.stream()
				.filter(m -> !network.dead.contains(m.id()))
				.allMatch(m -> m.state().inTransit().isEmpty()));
	}

	/** Detenteur de chaque fourchette ; leve une erreur si un jeton est chez deux philosophes. */
	Map<Integer, Integer> holders() {
		Map<Integer, Integer> holders = new HashMap<>();
		for (TokenManager m : managers) {
			for (int fork : m.state().held()) {
				Integer previous = holders.put(fork, m.id());
				if (previous != null) {
					throw new AssertionError("jeton F" + fork + " detenu par P" + previous + " ET P" + m.id());
				}
			}
		}
		return holders;
	}

	/** Oracle sur les evenements : un (fourchette, seq) ne doit etre RECU qu'une fois. */
	List<String> duplicatedTokens() {
		Set<String> seen = new HashSet<>();
		List<String> duplicates = new ArrayList<>();
		for (TokenEvent e : tokenEvents) {
			if (e.type() == TokenEvent.Type.RECEIVED && !seen.add(e.forkId() + "#" + e.seq())) {
				duplicates.add("F" + e.forkId() + " seq=" + e.seq() + " recu deux fois");
			}
		}
		return duplicates;
	}

	long totalRetries() {
		return managers.stream().mapToLong(m -> m.state().retries()).sum();
	}

	long totalDuplicatesIgnored() {
		return managers.stream().mapToLong(m -> m.state().duplicatesIgnored()).sum();
	}

	@Override
	public void close() throws InterruptedException {
		for (PhilosopherLoop l : loops) {
			l.stop();
		}
		messengers.forEach(PeerMessenger::close);
	}
}
