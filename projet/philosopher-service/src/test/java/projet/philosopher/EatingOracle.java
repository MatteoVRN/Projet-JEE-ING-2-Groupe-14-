package projet.philosopher;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import projet.common.EventType;
import projet.common.PhilosopherEvent;

/**
 * Oracle des tests de concurrence : "jamais deux voisins en train de manger en
 * meme temps". Meme regle que le moniteur : on reconstruit les periodes
 * [EATING, DONE] de chaque philosophe et on cherche des chevauchements entre
 * voisins. EATING est publie apres acquire() et DONE avant release() : une
 * periode est donc toujours incluse dans la periode ou les fourchettes sont
 * vraiment detenues, l'oracle ne peut pas signaler de fausse violation.
 */
public final class EatingOracle {

	public record Meal(int philosopher, Instant start, Instant end) {
	}

	private EatingOracle() {
	}

	public static List<Meal> meals(List<PhilosopherEvent> events) {
		Map<Integer, Instant> eating = new HashMap<>();
		List<Meal> meals = new ArrayList<>();
		for (PhilosopherEvent e : events) {
			if (e.type() == EventType.EATING) {
				eating.put(e.philosopherId(), e.wallTime());
			} else if (e.type() == EventType.DONE) {
				Instant start = eating.remove(e.philosopherId());
				if (start != null) {
					meals.add(new Meal(e.philosopherId(), start, e.wallTime()));
				}
			}
		}
		// repas encore en cours a la fin du test : periode ouverte
		eating.forEach((id, start) -> meals.add(new Meal(id, start, Instant.MAX)));
		return meals;
	}

	/** Descriptions des violations trouvees (liste vide si tout est correct). */
	public static List<String> violations(List<PhilosopherEvent> events, int count) {
		List<Meal> meals = meals(events);
		List<String> violations = new ArrayList<>();
		for (int i = 0; i < meals.size(); i++) {
			for (int j = i + 1; j < meals.size(); j++) {
				Meal a = meals.get(i);
				Meal b = meals.get(j);
				boolean neighbours = (a.philosopher() + 1) % count == b.philosopher()
						|| (b.philosopher() + 1) % count == a.philosopher();
				if (neighbours && a.start().isBefore(b.end()) && b.start().isBefore(a.end())) {
					violations.add("P" + a.philosopher() + " " + a + " et P" + b.philosopher() + " " + b);
				}
			}
		}
		return violations;
	}

	/** Nombre de repas termines par philosophe. */
	public static Map<Integer, Long> mealsPerPhilosopher(List<PhilosopherEvent> events) {
		Map<Integer, Long> counts = new HashMap<>();
		for (PhilosopherEvent e : events) {
			if (e.type() == EventType.DONE) {
				counts.merge(e.philosopherId(), 1L, Long::sum);
			}
		}
		return counts;
	}
}
