package projet.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

class LamportClockTest {

	private final LamportClock clock = new LamportClock();

	// ---------- increment ----------

	@Test
	void commenceAZero() {
		assertThat(clock.current()).isZero();
	}

	@Test
	void tickIncrementeDeUn() {
		assertThat(clock.tick()).isEqualTo(1);
		assertThat(clock.tick()).isEqualTo(2);
		assertThat(clock.current()).isEqualTo(2);
	}

	@Test
	void currentNeModifiePasLHorloge() {
		clock.tick();
		clock.current();
		clock.current();
		assertThat(clock.current()).isEqualTo(1);
	}

	// ---------- maximum a la reception ----------

	@Test
	void updateAvecUnHorodatagePlusGrandPrendLeMaximumPlusUn() {
		clock.tick(); // locale = 1
		assertThat(clock.update(10)).isEqualTo(11);
	}

	@Test
	void updateAvecUnHorodatagePlusPetitAvanceQuandMeme() {
		for (int i = 0; i < 5; i++) {
			clock.tick(); // locale = 5
		}
		assertThat(clock.update(2)).isEqualTo(6);
	}

	@Test
	void updateAvecUnHorodatageEgal() {
		clock.tick();
		clock.tick(); // locale = 2
		assertThat(clock.update(2)).isEqualTo(3);
	}

	@Test
	void refuseUnHorodatageNegatif() {
		assertThatThrownBy(() -> clock.update(-1)).isInstanceOf(IllegalArgumentException.class);
		assertThat(clock.current()).isZero();
	}

	@Test
	void relationCausaleEntreDeuxProcessus() {
		// A envoie un message a B : l'horloge de la reception doit etre > celle de l'envoi
		LamportClock a = new LamportClock();
		LamportClock b = new LamportClock();

		long envoi = a.tick();
		long reception = b.update(envoi);

		assertThat(reception).isGreaterThan(envoi);
	}

	// ---------- appels concurrents ----------

	private static final int THREADS = 8;
	private static final int OPERATIONS = 10_000;

	@Test
	void ticksConcurrentsNePerdentAucunIncrement() throws Exception {
		Set<Long> valeurs = ConcurrentHashMap.newKeySet();

		runConcurrently(() -> {
			for (int i = 0; i < OPERATIONS; i++) {
				valeurs.add(clock.tick());
			}
		});

		// Sans atomicite, deux threads pourraient lire la meme valeur
		// et ecrire le meme resultat : on perdrait des increments.
		assertThat(clock.current()).isEqualTo((long) THREADS * OPERATIONS);
		// Chaque tick a rendu une valeur differente
		assertThat(valeurs).hasSize(THREADS * OPERATIONS);
	}

	@Test
	void updatesEtTicksConcurrentsRestentCoherents() throws Exception {
		long horodatageMax = 1_000_000;

		runConcurrently(() -> {
			for (int i = 0; i < OPERATIONS; i++) {
				if (i % 2 == 0) {
					clock.tick();
				} else {
					clock.update(i % 1000 == 1 ? horodatageMax : i);
				}
			}
		});

		// L'horloge a depasse le plus grand horodatage recu...
		assertThat(clock.current()).isGreaterThan(horodatageMax);
		// ...et ne peut pas avoir avance de plus d'un pas par operation au-dela.
		assertThat(clock.current()).isLessThanOrEqualTo(horodatageMax + (long) THREADS * OPERATIONS);
	}

	@Test
	void lesValeursRenduesParUnMemeThreadSontStrictementCroissantes() throws Exception {
		List<Boolean> resultats = java.util.Collections.synchronizedList(new ArrayList<>());

		runConcurrently(() -> {
			long precedente = 0;
			boolean croissant = true;
			for (int i = 0; i < OPERATIONS; i++) {
				long v = (i % 3 == 0) ? clock.update(i) : clock.tick();
				if (v <= precedente) {
					croissant = false;
				}
				precedente = v;
			}
			resultats.add(croissant);
		});

		assertThat(resultats).hasSize(THREADS).containsOnly(true);
	}

	/**
	 * Lance la meme tache sur THREADS threads, tous liberes en meme temps
	 * par un CountDownLatch pour maximiser les entrelacements.
	 */
	private static void runConcurrently(Runnable task) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		CountDownLatch depart = new CountDownLatch(1);
		try {
			List<Future<?>> futures = new ArrayList<>();
			for (int t = 0; t < THREADS; t++) {
				futures.add(pool.submit(() -> {
					depart.await();
					task.run();
					return null;
				}));
			}
			depart.countDown();
			for (Future<?> f : futures) {
				f.get(); // propage une eventuelle exception d'un thread
			}
		} finally {
			pool.shutdownNow();
		}
	}
}
