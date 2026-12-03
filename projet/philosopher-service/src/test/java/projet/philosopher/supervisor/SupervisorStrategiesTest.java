package projet.philosopher.supervisor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import projet.common.LamportClock;
import projet.common.PhilosopherEvent;
import projet.philosopher.EatingOracle;
import projet.philosopher.PhilosopherLoop;
import projet.philosopher.PhilosopherProperties;
import projet.philosopher.strategy.ForkStrategy;

/**
 * Partie 2 (failles cote philosophes) et partie 3.2 (demande atomique).
 */
class SupervisorStrategiesTest {

	private static final int N = 5;

	private static PhilosopherProperties props(int id, Duration think, Duration eat) {
		return new PhilosopherProperties(id, N, think, think, eat);
	}

	private static SupervisorProperties config(Duration pauseBetweenForks) {
		return new SupervisorProperties(URI.create("http://unused"), Duration.ofMillis(5),
				pauseBetweenForks, Duration.ofMillis(100), Duration.ofMillis(100));
	}

	/**
	 * Faille : interblocage. Les 5 philosophes ont faim en meme temps ; chacun
	 * obtient sa fourchette de gauche, puis attend celle de droite... que son
	 * voisin de droite tient comme fourchette de gauche. Cycle d'attente :
	 * plus personne ne mange, pour toujours.
	 * La pause entre les deux fourchettes rend l'entrelacement fatal reproductible.
	 */
	@Test
	void strategieNaiveInterblocageQuandTousPrennentLeurGauche() throws Exception {
		InMemorySupervisor supervisor = new InMemorySupervisor(N);
		AtomicInteger aMange = new AtomicInteger();
		CountDownLatch depart = new CountDownLatch(1);
		List<Thread> threads = new ArrayList<>();
		for (int p = 0; p < N; p++) {
			ForkStrategy s = new NaiveSupervisorStrategy(supervisor, config(Duration.ofMillis(200)),
					props(p, Duration.ZERO, Duration.ZERO));
			threads.add(Thread.ofPlatform().start(() -> {
				try {
					depart.await();
					s.acquire();
					aMange.incrementAndGet();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}));
		}
		depart.countDown();
		Thread.sleep(1500);

		assertThat(aMange.get()).as("personne n'a pu manger").isZero();
		for (int f = 0; f < N; f++) {
			assertThat(supervisor.owner(f)).as("F%d tenue par son philosophe de droite", f).isEqualTo(f);
		}
		threads.forEach(Thread::interrupt);
	}

	/**
	 * Faille : point unique de defaillance. Superviseur injoignable (connexion
	 * refusee) : le philosophe reessaie indefiniment et ne mange plus jamais.
	 */
	@Test
	void superviseurEnPannePlusPersonneNeMange() throws Exception {
		SupervisorClient enPanne = new SupervisorClient() {
			public boolean isFree(int fork) { throw new ResourceAccessException("Connection refused"); }
			public boolean acquire(int fork, int p) { throw new ResourceAccessException("Connection refused"); }
			public boolean release(int fork, int p) { throw new ResourceAccessException("Connection refused"); }
			public boolean acquirePair(int p) { throw new ResourceAccessException("Connection refused"); }
			public void releasePair(int p) { throw new ResourceAccessException("Connection refused"); }
		};

		for (ForkStrategy s : List.of(
				new NaiveSupervisorStrategy(enPanne, config(Duration.ZERO), props(0, Duration.ZERO, Duration.ZERO)),
				new PairSupervisorStrategy(enPanne, config(Duration.ZERO), props(0, Duration.ZERO, Duration.ZERO)))) {
			Thread t = Thread.ofPlatform().start(() -> {
				try {
					s.acquire();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			t.join(Duration.ofMillis(800));
			assertThat(t.isAlive()).as("%s toujours bloque", s.getClass().getSimpleName()).isTrue();
			t.interrupt();
			t.join(Duration.ofSeconds(1));
			assertThat(t.isAlive()).as("mais l'arret reste possible").isFalse();
		}
	}

	/**
	 * Partie 3.2 : avec la demande atomique (et un superviseur correct), les 5
	 * philosophes affames tournent sans interblocage ni violation.
	 */
	@Test
	void strategiePaireSansInterblocageNiViolation() throws Exception {
		InMemorySupervisor supervisor = new InMemorySupervisor(N);
		List<PhilosopherEvent> events = new CopyOnWriteArrayList<>();
		List<PhilosopherLoop> loops = new ArrayList<>();
		for (int p = 0; p < N; p++) {
			PhilosopherProperties props = props(p, Duration.ZERO, Duration.ofMillis(5));
			loops.add(new PhilosopherLoop(props,
					new PairSupervisorStrategy(supervisor, config(Duration.ZERO), props),
					new LamportClock(), events::add));
		}
		loops.forEach(l -> l.run(null));
		try {
			await().atMost(Duration.ofSeconds(10)).until(() -> loops.stream().allMatch(l -> l.getMeals() >= 5));
		} finally {
			for (PhilosopherLoop l : loops) {
				l.stop();
			}
		}

		assertThat(EatingOracle.violations(events, N)).isEmpty();
	}
}
