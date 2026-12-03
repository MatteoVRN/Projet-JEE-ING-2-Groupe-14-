package projet.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import projet.common.EventType;
import projet.common.PhilosopherEvent;

class EventStoreTest {

	private static final Instant T0 = Instant.parse("2026-01-01T12:00:00Z");

	private final EventStore store = new EventStore(5);

	/** Evenement du philosophe {@code id} survenu {@code ms} millisecondes apres T0. */
	private static PhilosopherEvent ev(int id, EventType type, long clock, long ms) {
		return new PhilosopherEvent(id, type, clock, T0.plusMillis(ms));
	}

	/** Repas complet de {@code id} entre {@code startMs} et {@code endMs}. */
	private void meal(int id, long startMs, long endMs) {
		store.add(ev(id, EventType.EATING, startMs, startMs));
		store.add(ev(id, EventType.DONE, endMs, endMs));
	}

	// ---------- etat et historique ----------

	@Test
	void etatCourantEtRetourALaPenseeApresDone() {
		store.add(ev(1, EventType.HUNGRY, 1, 0));
		assertThat(store.states()).containsEntry(1, "HUNGRY");
		store.add(ev(1, EventType.EATING, 2, 10));
		assertThat(store.states()).containsEntry(1, "EATING");
		store.add(ev(1, EventType.DONE, 3, 20));
		assertThat(store.states()).containsEntry(1, "THINKING");
	}

	@Test
	void historiqueTrieParHorlogePuisParId() {
		store.add(ev(1, EventType.HUNGRY, 5, 0));
		store.add(ev(3, EventType.HUNGRY, 2, 0));
		store.add(ev(0, EventType.HUNGRY, 5, 0));

		assertThat(store.events())
				.extracting(PhilosopherEvent::clock, PhilosopherEvent::philosopherId)
				.containsExactly(tuple(2L, 3), tuple(5L, 0), tuple(5L, 1));
	}

	// ---------- detection des violations ----------

	@Test
	void detecteDeuxVoisinsDontLesRepasSeChevauchent() {
		meal(1, 0, 100);
		meal(2, 50, 150);

		assertThat(store.violations()).singleElement().satisfies(v -> {
			assertThat(v.philosopher()).isEqualTo(2);
			assertThat(v.neighbour()).isEqualTo(1);
			assertThat(v.from()).isEqualTo(T0.plusMillis(50));
			assertThat(v.to()).isEqualTo(T0.plusMillis(100));
		});
	}

	@Test
	void detecteLesVoisinsAuBoutDeLaTable() {
		meal(4, 0, 100);
		meal(0, 50, 150);

		assertThat(store.violations()).hasSize(1);
	}

	@Test
	void ignoreLesPhilosophesNonVoisins() {
		meal(0, 0, 100);
		meal(2, 50, 150);

		assertThat(store.violations()).isEmpty();
	}

	@Test
	void pasDeViolationQuandLesRepasSeSuivent() {
		meal(1, 0, 100);
		meal(2, 100, 200); // commence exactement quand l'autre finit

		assertThat(store.violations()).isEmpty();
	}

	@Test
	void pasDeFausseViolationQuandLesMessagesArriventDansLeDesordre() {
		// Realite : P1 mange de 0 a 100, puis P2 de 120 a 200. Aucune violation.
		// Mais les deux philosophes sont sur des partitions differentes :
		// l'EATING de P2 arrive AVANT le DONE de P1.
		store.add(ev(1, EventType.EATING, 1, 0));
		store.add(ev(2, EventType.EATING, 1, 120));
		store.add(ev(1, EventType.DONE, 2, 100));
		store.add(ev(2, EventType.DONE, 2, 200));

		assertThat(store.violations()).isEmpty();
	}

	@Test
	void detecteUneVraieViolationMemeDansLeDesordre() {
		// Realite : P1 mange de 0 a 100, P2 de 50 a 150 : chevauchement.
		// Les DONE arrivent dans l'ordre inverse.
		store.add(ev(2, EventType.EATING, 1, 50));
		store.add(ev(1, EventType.EATING, 1, 0));
		store.add(ev(2, EventType.DONE, 2, 150));
		store.add(ev(1, EventType.DONE, 2, 100));

		assertThat(store.violations()).hasSize(1);
	}

	@Test
	void chaqueChevauchementNEstCompteQuUneFois() {
		meal(1, 0, 100);
		meal(2, 50, 150);
		meal(3, 500, 600); // voisin de 2, mais plus tard : pas de violation

		assertThat(store.violations()).hasSize(1);
	}

	// ---------- equite (partie 4.5) ----------

	@Test
	void mesureLesRepasEtLesTempsDAttente() {
		store.add(ev(1, EventType.HUNGRY, 1, 0));
		store.add(ev(1, EventType.EATING, 2, 100));   // attente 100 ms
		store.add(ev(1, EventType.DONE, 3, 150));
		store.add(ev(1, EventType.HUNGRY, 4, 200));
		store.add(ev(1, EventType.EATING, 5, 500));   // attente 300 ms
		store.add(ev(1, EventType.DONE, 6, 550));

		assertThat(store.stats()).singleElement().satisfies(s -> {
			assertThat(s.philosopher()).isEqualTo(1);
			assertThat(s.meals()).isEqualTo(2);
			assertThat(s.avgWaitMs()).isEqualTo(200.0);
			assertThat(s.maxWaitMs()).isEqualTo(300);
		});
	}

	@Test
	void resetOublieTout() {
		meal(1, 0, 100);
		meal(2, 50, 150);
		store.reset();

		assertThat(store.events()).isEmpty();
		assertThat(store.violations()).isEmpty();
		assertThat(store.stats()).isEmpty();
	}

	@Test
	void ignoreUnDoneSansEating() {
		// le moniteur a demarre pendant un repas : il n'a recu que le DONE
		store.add(ev(1, EventType.DONE, 5, 100));
		meal(2, 50, 150);

		assertThat(store.violations()).isEmpty();
	}
}
