package projet.philosopher.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import projet.philosopher.EatingOracle;

/**
 * Priorite 5.4 et partie 4.4 : le protocole sous pannes reseau.
 */
class TokenProtocolResilienceTest {

	/**
	 * 20 % des envois echouent (moitie perdus, moitie remis avec reponse perdue),
	 * 20 % des messages sont remis deux fois, delais de 0 a 3 ms.
	 * Les retransmissions se declenchent, les doublons sont ignores grace au
	 * reqId et au numero de sequence : le systeme reste correct.
	 */
	@RepeatedTest(10)
	void pertesDoublonsEtDelais() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ofMillis(2), Duration.ofMillis(2))) {
			sim.network.maxDelay = Duration.ofMillis(3);
			sim.network.failureRate = 0.2;
			sim.network.duplicateRate = 0.2;
			sim.start();
			sim.awaitMeals(5, Duration.ofSeconds(30));
			sim.stopAndSettle();

			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
			assertThat(sim.duplicatedTokens()).isEmpty();
			assertThat(sim.holders()).hasSize(5);
			assertThat(sim.totalRetries()).as("les retransmissions ont servi").isPositive();
			assertThat(sim.network.ackLost.get() + sim.network.duplicated.get()).isPositive();
		}
	}

	/** Chaque jeton recu en double (reponse perdue puis retransmission) est ignore. */
	@Test
	void lesJetonsRetransmisSontIgnoresParLeDestinataire() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ofMillis(1), Duration.ofMillis(1))) {
			sim.network.failureRate = 0.3;
			sim.network.duplicateRate = 0.3;
			sim.start();
			sim.awaitMeals(10, Duration.ofSeconds(30));
			sim.stopAndSettle();

			assertThat(sim.totalDuplicatesIgnored()).isPositive();
			assertThat(sim.duplicatedTokens()).isEmpty();
			assertThat(sim.holders()).hasSize(5);
		}
	}

	/**
	 * Indisponibilite temporaire : P2 est isole pendant 1 s (plus aucun message
	 * vers ou depuis lui), puis revient. Pendant la coupure, les messages vers P2
	 * sont retransmis ; apres, tout le monde recommence a manger.
	 */
	@Test
	void unPhilosopheIsoleTemporairementRepartEnsuite() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ofMillis(2), Duration.ofMillis(2))) {
			sim.start();
			sim.awaitMeals(5, Duration.ofSeconds(20));

			sim.network.dead.add(2);
			Thread.sleep(1000);
			sim.network.dead.remove(2);

			long[] before = new long[5];
			for (int p = 0; p < 5; p++) {
				before[p] = sim.meals(p);
			}
			await().atMost(Duration.ofSeconds(20)).until(() -> {
				for (int p = 0; p < 5; p++) {
					if (sim.meals(p) < before[p] + 5) {
						return false;
					}
				}
				return true;
			});
			sim.stopAndSettle();

			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
			assertThat(sim.duplicatedTokens()).isEmpty();
			assertThat(sim.holders()).hasSize(5);
			assertThat(sim.totalRetries()).isPositive();
		}
	}

	/**
	 * LIMITE documentee : un philosophe qui meurt pendant qu'il a faim.
	 * Sa demande reste dans la file des autres et devient la plus ancienne, donc la
	 * plus prioritaire : ses voisins lui cedent leurs jetons, qui restent "en transit"
	 * pour toujours (on ne les regenere pas, pour ne jamais risquer un doublon).
	 * Ses voisins P1 et P3 ne mangent plus. Aucun jeton n'est duplique et
	 * l'exclusion mutuelle est preservee : le protocole choisit la surete contre
	 * la vivacite. ZooKeeper (partie 3.4) regle ce cas avec ses noeuds ephemeres.
	 */
	@Test
	void unPhilosopheMortAvecUneDemandeAffameSesVoisins() throws Exception {
		try (Simulation sim = new Simulation(5, Duration.ofMillis(2), Duration.ofMillis(2))) {
			sim.start();
			sim.awaitMeals(5, Duration.ofSeconds(20));

			await().atMost(Duration.ofSeconds(5)).until(() -> sim.managers.get(2).state().hungry());
			sim.network.dead.add(2);       // panne brutale : plus aucun message
			sim.loops.get(2).stop();

			Thread.sleep(2000);            // le temps que la demande de P2 devienne prioritaire
			long p1 = sim.meals(1);
			long p3 = sim.meals(3);
			Thread.sleep(2000);

			assertThat(sim.meals(1)).as("P1 affame").isEqualTo(p1);
			assertThat(sim.meals(3)).as("P3 affame").isEqualTo(p3);
			assertThat(EatingOracle.violations(sim.events, 5)).isEmpty();
			assertThat(sim.duplicatedTokens()).isEmpty();
			System.out.printf("[mort de P2] repas par philosophe apres la panne : P0=%d P1=%d P3=%d P4=%d%n",
					sim.meals(0), sim.meals(1), sim.meals(3), sim.meals(4));
		}
	}
}
