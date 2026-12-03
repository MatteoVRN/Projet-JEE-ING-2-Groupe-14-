package projet.supervisor.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

/**
 * Parties 3.1 et 3.2 : test de concurrence sur acquire-pair.
 *
 * A chaque iteration, les 5 philosophes sont bloques sur un CountDownLatch(1)
 * puis liberes ensemble et demandent leurs deux fourchettes au meme instant.
 * Violation : deux voisins (une fourchette commune) obtiennent tous les deux
 * leur paire. On compte les violations sur des centaines d'iterations.
 *
 * La fenetre de course de 1 ms (Thread.sleep entre la verification et la
 * reservation) elargit ARTIFICIELLEMENT la fenetre pour rendre la course
 * reproductible ; sans elle, la course existe toujours mais se produit
 * rarement. La meme fenetre est gardee pour les versions verrouillees :
 * le verrou doit tenir meme dans ces conditions defavorables.
 */
class AcquirePairConcurrencyTest {

	private static final int N = 5;
	private static final Duration WINDOW = Duration.ofMillis(1);

	/** Partie 3.1 : sans verrou, la course se produit de facon reproductible. */
	@Test
	void sansVerrouDesFourchettesSontAttribueesDeuxFois() throws Exception {
		int violations = countViolations(() -> new NaiveForkRegistry(N, WINDOW), 200);

		System.out.printf("[naive]    violations : %d / 200 iterations%n", violations);
		assertThat(violations).as("la course doit etre observee").isPositive();
	}

	/** Partie 3.2 : exactement le meme test, avec un verrou global equitable. */
	@Test
	void avecUnVerrouGlobalAucuneFourchetteNEstAttribueeDeuxFois() throws Exception {
		int violations = countViolations(() -> new LockedForkRegistry(N, WINDOW), 500);

		System.out.printf("[locked]   violations : %d / 500 iterations%n", violations);
		assertThat(violations).isZero();
	}

	/** Variante 3.2 : un verrou par fourchette, pris dans l'ordre croissant. */
	@Test
	void avecUnVerrouParFourchetteAucuneFourchetteNEstAttribueeDeuxFois() throws Exception {
		int violations = countViolations(() -> new PerForkLockRegistry(N, WINDOW), 500);

		System.out.printf("[per-fork] violations : %d / 500 iterations%n", violations);
		assertThat(violations).isZero();
	}

	static int countViolations(Supplier<ForkRegistry> factory, int iterations) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(N);
		int violations = 0;
		try {
			for (int it = 0; it < iterations; it++) {
				ForkRegistry registry = factory.get();
				CountDownLatch depart = new CountDownLatch(1);
				List<Future<Boolean>> results = new ArrayList<>();
				for (int p = 0; p < N; p++) {
					int philosopher = p;
					results.add(pool.submit(() -> {
						depart.await();
						return registry.acquirePair(philosopher);
					}));
				}
				depart.countDown(); // tous liberes en meme temps

				boolean[] granted = new boolean[N];
				for (int p = 0; p < N; p++) {
					granted[p] = results.get(p).get();
				}
				violations += neighboursBothGranted(granted);
			}
		} finally {
			pool.shutdownNow();
		}
		return violations;
	}

	/** Nombre de fourchettes attribuees deux fois : P(i) et P(i+1) partagent F(i+1). */
	static int neighboursBothGranted(boolean[] granted) {
		int count = 0;
		for (int p = 0; p < granted.length; p++) {
			if (granted[p] && granted[(p + 1) % granted.length]) {
				count++;
			}
		}
		return count;
	}
}
