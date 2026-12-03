package projet.monitor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import projet.common.EventType;
import projet.common.PhilosopherEvent;

/**
 * Mémoire du moniteur : historique des événements, état courant de chaque
 * philosophe et violations détectées. Toutes les méthodes sont synchronisées :
 * le listener Kafka écrit pendant que les contrôleurs lisent.
 *
 * Le philosophe i utilise les fourchettes i et (i+1) mod N : ses voisins
 * (i-1 et i+1) partagent donc une fourchette avec lui.
 *
 * Détection des violations : on ne se fie PAS à l'ordre d'arrivée des messages.
 * Le topic a plusieurs partitions et Kafka ne garantit l'ordre qu'à l'intérieur
 * d'une partition : le DONE de P1 peut arriver après l'EATING de P2 alors qu'il
 * a eu lieu avant. On reconstruit donc, pour chaque philosophe, ses périodes
 * de repas [EATING, DONE] à partir de l'heure contenue dans les événements,
 * et on signale deux voisins dont les périodes se chevauchent.
 *
 * Un chevauchement n'est vérifié que lorsque les deux périodes sont terminées
 * (au DONE du second) : une période encore ouverte ne permet pas de conclure,
 * car son DONE est peut-être déjà parti mais pas encore arrivé.
 *
 * Limite : les heures viennent des horloges des machines des philosophes. Sur
 * une seule machine elles sont comparables ; sur plusieurs, un décalage
 * d'horloge fausserait la comparaison.
 */
@Component
public class EventStore {

	private static final int MAX_EVENTS = 5000;
	/** Nombre de repas terminés conservés par philosophe pour la détection. */
	private static final int MAX_MEALS_PER_PHILOSOPHER = 50;

	/** Période de repas terminée. */
	record Meal(Instant start, Instant end) {
		boolean overlaps(Meal other) {
			return start.isBefore(other.end) && other.start.isBefore(end);
		}
	}

	private final int count;
	private final Deque<PhilosopherEvent> events = new ArrayDeque<>();
	private final Map<Integer, EventType> states = new TreeMap<>();
	private final List<Violation> violations = new ArrayList<>();

	/** Début du repas en cours de chaque philosophe (EATING reçu, DONE pas encore). */
	private final Map<Integer, Instant> eatingSince = new HashMap<>();
	/** Début de la faim en cours (HUNGRY reçu, EATING pas encore). */
	private final Map<Integer, Instant> hungrySince = new HashMap<>();
	/** Équité (partie 4.5) : repas et temps d'attente HUNGRY -> EATING par philosophe. */
	private final Map<Integer, long[]> waits = new TreeMap<>(); // {repas, attente totale ms, attente max ms}

	/**
	 * Statistiques d'équité d'un philosophe.
	 * Les événements d'un même philosophe sont dans la même partition, donc
	 * ordonnés : HUNGRY arrive toujours avant l'EATING correspondant.
	 */
	public record Stats(int philosopher, long meals, double avgWaitMs, long maxWaitMs) {
	}
	/** Derniers repas terminés de chaque philosophe. */
	private final Map<Integer, Deque<Meal>> meals = new HashMap<>();

	public EventStore(@Value("${monitor.philosopher-count:5}") int count) {
		this.count = count;
	}

	public synchronized void add(PhilosopherEvent event) {
		events.addLast(event);
		if (events.size() > MAX_EVENTS) {
			events.removeFirst();
		}
		states.put(event.philosopherId(), event.type());

		switch (event.type()) {
			case HUNGRY -> hungrySince.put(event.philosopherId(), event.wallTime());
			case EATING -> {
				eatingSince.put(event.philosopherId(), event.wallTime());
				Instant hungry = hungrySince.remove(event.philosopherId());
				if (hungry != null) {
					long wait = Math.max(0, Duration.between(hungry, event.wallTime()).toMillis());
					long[] s = waits.computeIfAbsent(event.philosopherId(), k -> new long[3]);
					s[0]++;
					s[1] += wait;
					s[2] = Math.max(s[2], wait);
				}
			}
			case DONE -> endMeal(event);
		}
	}

	/** Repas, attente moyenne et maximale entre HUNGRY et EATING, par philosophe. */
	public synchronized List<Stats> stats() {
		List<Stats> out = new ArrayList<>();
		waits.forEach((id, s) -> out.add(new Stats(id, s[0], s[0] == 0 ? 0 : (double) s[1] / s[0], s[2])));
		return out;
	}

	/** Oublie tout (à appeler quand on relance les philosophes). */
	public synchronized void reset() {
		events.clear();
		states.clear();
		violations.clear();
		eatingSince.clear();
		hungrySince.clear();
		meals.clear();
		waits.clear();
	}

	private void endMeal(PhilosopherEvent done) {
		int id = done.philosopherId();
		Instant start = eatingSince.remove(id);
		if (start == null) {
			// DONE sans EATING : le moniteur a démarré pendant ce repas, on l'ignore
			return;
		}
		Meal meal = new Meal(start, done.wallTime());

		// Comparer aux repas TERMINÉS des voisins : chaque chevauchement est
		// détecté une seule fois, au DONE du second des deux repas.
		for (int neighbour : neighboursOf(id)) {
			for (Meal other : meals.getOrDefault(neighbour, new ArrayDeque<>())) {
				if (meal.overlaps(other)) {
					Instant from = max(meal.start(), other.start());
					Instant to = min(meal.end(), other.end());
					violations.add(new Violation(id, neighbour, done.clock(), from, to));
				}
			}
		}

		Deque<Meal> history = meals.computeIfAbsent(id, k -> new ArrayDeque<>());
		history.addLast(meal);
		if (history.size() > MAX_MEALS_PER_PHILOSOPHER) {
			history.removeFirst();
		}
	}

	private int[] neighboursOf(int id) {
		return IntStream.of((id + 1) % count, (id - 1 + count) % count)
				.distinct()
				.filter(n -> n != id)
				.toArray();
	}

	private static Instant max(Instant a, Instant b) {
		return a.isAfter(b) ? a : b;
	}

	private static Instant min(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}

	/** Historique reconstruit en triant par (horloge, id du philosophe). */
	public synchronized List<PhilosopherEvent> events() {
		return events.stream()
				.sorted(Comparator.comparingLong(PhilosopherEvent::clock)
						.thenComparingInt(PhilosopherEvent::philosopherId))
				.toList();
	}

	/** État courant : HUNGRY, EATING, ou THINKING après un DONE. */
	public synchronized Map<Integer, String> states() {
		Map<Integer, String> view = new TreeMap<>();
		states.forEach((id, type) -> view.put(id, type == EventType.DONE ? "THINKING" : type.name()));
		return view;
	}

	public synchronized List<Violation> violations() {
		return List.copyOf(violations);
	}
}
