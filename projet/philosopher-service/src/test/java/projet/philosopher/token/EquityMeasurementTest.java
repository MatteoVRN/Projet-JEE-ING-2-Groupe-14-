package projet.philosopher.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import projet.common.EventType;
import projet.common.PhilosopherEvent;
import projet.philosopher.EatingOracle;

/**
 * Partie 4.5 : mesures d'equite et analyse du scenario "les 5 ont faim en meme temps".
 * Les chiffres affiches alimentent le rapport (docs/rapport.md).
 */
class EquityMeasurementTest {

	/** Temps d'attente HUNGRY -> EATING, par philosophe : {nombre, total ms, max ms}. */
	static Map<Integer, long[]> waits(List<PhilosopherEvent> events) {
		Map<Integer, Instant> hungry = new HashMap<>();
		Map<Integer, long[]> waits = new HashMap<>();
		for (PhilosopherEvent e : events) {
			if (e.type() == EventType.HUNGRY) {
				hungry.put(e.philosopherId(), e.wallTime());
			} else if (e.type() == EventType.EATING && hungry.containsKey(e.philosopherId())) {
				long w = Duration.between(hungry.remove(e.philosopherId()), e.wallTime()).toNanos() / 1000;
				long[] s = waits.computeIfAbsent(e.philosopherId(), k -> new long[3]);
				s[0]++;
				s[1] += w;
				s[2] = Math.max(s[2], w);
			}
		}
		return waits;
	}

	@Test
	void equiteQuandLesCinqOntFaimEnPermanence() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ZERO, Duration.ofMillis(5))) {
			sim.start();
			Thread.sleep(5000);
			sim.stopAndSettle();

			Map<Integer, Long> meals = EatingOracle.mealsPerPhilosopher(sim.events);
			Map<Integer, long[]> waits = waits(sim.events);
			long total = meals.values().stream().mapToLong(Long::longValue).sum();
			long min = meals.values().stream().mapToLong(Long::longValue).min().orElse(0);
			long max = meals.values().stream().mapToLong(Long::longValue).max().orElse(0);
			double sum = 0;
			double sumSq = 0;
			for (long m : meals.values()) {
				sum += m;
				sumSq += (double) m * m;
			}
			double jain = sum * sum / (meals.size() * sumSq);

			System.out.println("[equite] 5 philosophes affames en permanence, repas de 5 ms, 5 s");
			System.out.println("[equite] philosophe | repas | attente moyenne | attente max");
			for (int p = 0; p < 5; p++) {
				long[] w = waits.get(p);
				System.out.printf("[equite]   P%d       | %5d | %8.1f ms     | %6.1f ms%n",
						p, meals.getOrDefault(p, 0L), w[1] / 1000.0 / w[0], w[2] / 1000.0);
			}
			System.out.printf("[equite] total %d repas (max theorique ~ %d : 2 mangeurs a la fois sur 5 s)%n",
					total, 2 * 5000 / 5);
			System.out.printf("[equite] indice de Jain : %.4f (1 = parfaitement equitable)%n", jain);
			long messages = sim.network.requestMessages.get() + sim.network.releaseMessages.get()
					+ sim.network.tokenMessages.get();
			System.out.printf("[equite] messages par repas : %.2f (REQUEST %.2f, RELEASE %.2f, TOKEN %.2f)%n",
					(double) messages / total,
					(double) sim.network.requestMessages.get() / total,
					(double) sim.network.releaseMessages.get() / total,
					(double) sim.network.tokenMessages.get() / total);

			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
			assertThat(min).as("aucun philosophe nettement defavorise").isGreaterThanOrEqualTo((long) (0.8 * max));
		}
	}

	/** Trace du debut d'un scenario ou les 5 ont faim au meme instant. */
	@Test
	void traceQuandLesCinqOntFaimAuMemeInstant() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ZERO, Duration.ofMillis(30))) {
			sim.start();
			sim.awaitMeals(2, Duration.ofSeconds(10));
			sim.stopAndSettle();

			List<PhilosopherEvent> firstEvents = sim.events.stream()
					.sorted(Comparator.comparing(PhilosopherEvent::wallTime))
					.limit(20).toList();
			Instant t0 = firstEvents.get(0).wallTime();
			System.out.println("[trace] 20 premiers evenements (temps reel, ms depuis le debut) :");
			for (PhilosopherEvent e : firstEvents) {
				System.out.printf("[trace] %6.1f ms  P%d  %-6s  horloge=%d%n",
						Duration.between(t0, e.wallTime()).toNanos() / 1e6, e.philosopherId(), e.type(), e.clock());
			}
			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
		}
	}
}
