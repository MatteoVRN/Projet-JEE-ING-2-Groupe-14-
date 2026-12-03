package projet.philosopher.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import projet.philosopher.EatingOracle;

/**
 * Priorite 5.3 : tests de concurrence du protocole a jetons.
 *
 * Les 5 philosophes ont faim en permanence (pensee de 0 a 1 ms) : c'est le
 * scenario le plus defavorable, tous les jetons sont disputes tout le temps.
 * Chaque repetition produit un entrelacement different (ordonnanceur, threads
 * virtuels des envois, ordre d'arrivee des messages).
 *
 * Oracles :
 * - "jamais deux voisins en EATING en meme temps" (periodes [EATING, DONE]) ;
 * - "exactement N jetons uniques" : a la fin, chaque fourchette est detenue par
 *   un seul philosophe, et pendant le test aucun (fourchette, seq) n'a ete recu deux fois ;
 * - progression : chaque philosophe a mange (pas d'interblocage ni de famine observes).
 */
class TokenProtocolConcurrencyTest {

	private static final AtomicLong TOTAL_MEALS = new AtomicLong();
	private static final AtomicLong RUNS = new AtomicLong();

	@RepeatedTest(100)
	void cinqPhilosophesAffamesEnPermanence() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ofMillis(1), Duration.ofMillis(1))) {
			sim.start();
			sim.awaitMeals(10, Duration.ofSeconds(20));
			sim.stopAndSettle();

			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
			assertThat(sim.duplicatedTokens()).isEmpty();
			assertThat(sim.holders()).hasSize(5);
			for (int p = 0; p < 5; p++) {
				TOTAL_MEALS.addAndGet(sim.meals(p));
			}
			RUNS.incrementAndGet();
		}
	}

	/** Avec des delais reseau : les messages se croisent et arrivent dans le desordre. */
	@RepeatedTest(20)
	void cinqPhilosophesAvecDesDelaisReseau() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ofMillis(2), Duration.ofMillis(2))) {
			sim.network.maxDelay = Duration.ofMillis(3);
			sim.start();
			sim.awaitMeals(5, Duration.ofSeconds(20));
			sim.stopAndSettle();

			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
			assertThat(sim.duplicatedTokens()).isEmpty();
			assertThat(sim.holders()).hasSize(5);
		}
	}

	/** N = 2 : les deux philosophes partagent leurs deux fourchettes. */
	@Test
	void deuxPhilosophes() throws Exception {
		try (Simulation sim = new Simulation(2, Duration.ofMillis(1), Duration.ofMillis(1))) {
			sim.start();
			sim.awaitMeals(20, Duration.ofSeconds(20));
			sim.stopAndSettle();

			assertThat(EatingOracle.violations(sim.events, 2)).isEmpty();
			assertThat(sim.holders()).hasSize(2);
		}
	}

	@AfterAll
	static void bilan() {
		System.out.printf("[jetons] %d executions, %d repas au total, 0 violation%n", RUNS.get(), TOTAL_MEALS.get());
	}
}
