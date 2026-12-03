package projet.supervisor.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

/**
 * Partie 2 : failles du superviseur naif, cote superviseur.
 * (L'interblocage et le point unique de defaillance concernent le comportement
 * des philosophes : voir NaiveSupervisorStrategyFlawsTest dans philosopher-service.)
 */
class NaiveFlawsTest {

	/**
	 * Faille : course entre le GET qui dit "libre" et le POST qui reserve.
	 * Deux philosophes interrogent le superviseur au meme moment, voient tous
	 * les deux la fourchette libre, la demandent : le superviseur la donne aux deux,
	 * car sa verification et sa reservation ne sont pas atomiques.
	 */
	@Test
	void courseEntreLeGetEtLePostDonneLaMemeFourchetteADeux() throws Exception {
		ForkRegistry registry = new NaiveForkRegistry(5, Duration.ofMillis(20));
		CyclicBarrier lesDeuxOntVuLibre = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Boolean> p1 = pool.submit(() -> {
				boolean libre = registry.isFree(2);   // GET /forks/2
				lesDeuxOntVuLibre.await();
				return libre && registry.acquire(2, 1); // POST /forks/2/acquire
			});
			Future<Boolean> p2 = pool.submit(() -> {
				boolean libre = registry.isFree(2);
				lesDeuxOntVuLibre.await();
				return libre && registry.acquire(2, 2);
			});

			// Les deux croient tenir la fourchette 2 : exclusion mutuelle violee
			assertThat(p1.get()).isTrue();
			assertThat(p2.get()).isTrue();
		} finally {
			pool.shutdownNow();
		}
	}

	/** La meme course, rejouee sur le registre verrouille : un seul gagnant. */
	@Test
	void avecUnVerrouLaMemeCourseNaQuUnGagnant() throws Exception {
		ForkRegistry registry = new LockedForkRegistry(5, Duration.ofMillis(20));
		CyclicBarrier lesDeuxOntVuLibre = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Boolean> p1 = pool.submit(() -> {
				boolean libre = registry.isFree(2);
				lesDeuxOntVuLibre.await();
				return libre && registry.acquire(2, 1);
			});
			Future<Boolean> p2 = pool.submit(() -> {
				boolean libre = registry.isFree(2);
				lesDeuxOntVuLibre.await();
				return libre && registry.acquire(2, 2);
			});

			assertThat(p1.get() ^ p2.get()).as("exactement un gagnant").isTrue();
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * Faille : un philosophe peut liberer une fourchette qu'il ne tient pas.
	 * P3 libere F3 alors que c'est P2 qui mange avec ; P3 la reprend aussitot :
	 * P2 et P3 mangent avec la meme fourchette.
	 */
	@Test
	void unPhilosophePeutLibererLaFourchetteDUnAutre() {
		ForkRegistry registry = new NaiveForkRegistry(5, Duration.ZERO);
		registry.acquirePair(2);                         // P2 mange avec F2 et F3

		assertThat(registry.release(3, 3)).isTrue();     // P3 libere F3... qu'il n'a pas
		assertThat(registry.acquirePair(3)).isTrue();    // et prend F3 et F4

		assertThat(registry.owner(3)).isEqualTo(3);      // P2 croit toujours tenir F3
	}

	@Test
	void leRegistreVerrouilleRefuseDeLibererLaFourchetteDUnAutre() {
		for (ForkRegistry registry : new ForkRegistry[] {
				new LockedForkRegistry(5, Duration.ZERO), new PerForkLockRegistry(5, Duration.ZERO) }) {
			registry.acquirePair(2);

			assertThat(registry.release(3, 3)).isFalse();
			assertThat(registry.owner(3)).isEqualTo(2);
			assertThat(registry.acquirePair(3)).isFalse();
		}
	}
}
