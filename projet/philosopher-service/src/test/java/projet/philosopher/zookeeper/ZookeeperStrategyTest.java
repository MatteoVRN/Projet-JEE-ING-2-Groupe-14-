package projet.philosopher.zookeeper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.framework.recipes.locks.InterProcessMutex;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import projet.common.EventType;
import projet.common.LamportClock;
import projet.common.PhilosopherEvent;
import projet.philosopher.EatingOracle;
import projet.philosopher.PhilosopherLoop;
import projet.philosopher.PhilosopherProperties;

/**
 * Partie 3.4 : verrous ZooKeeper, avec un vrai serveur ZooKeeper demarre dans
 * le test (TestingServer de curator-test) et un client Curator par philosophe,
 * comme s'ils etaient des processus differents.
 */
class ZookeeperStrategyTest {

	private TestingServer server;
	private final List<CuratorFramework> clients = new ArrayList<>();

	@BeforeEach
	void start() throws Exception {
		server = new TestingServer(true);
	}

	@AfterEach
	void stop() throws Exception {
		clients.forEach(CuratorFramework::close);
		server.close();
	}

	private CuratorFramework client() throws InterruptedException {
		CuratorFramework c = CuratorFrameworkFactory.builder()
				.connectString(server.getConnectString())
				.sessionTimeoutMs(5000)
				.connectionTimeoutMs(5000)
				.retryPolicy(new ExponentialBackoffRetry(50, 3))
				.build();
		c.start();
		c.blockUntilConnected(10, TimeUnit.SECONDS);
		clients.add(c);
		return c;
	}

	private List<PhilosopherLoop> table(int n, Duration thinkMax, Duration eat, List<PhilosopherEvent> events)
			throws InterruptedException {
		List<PhilosopherLoop> loops = new ArrayList<>();
		for (int id = 0; id < n; id++) {
			PhilosopherProperties props = new PhilosopherProperties(id, n, Duration.ZERO, thinkMax, eat);
			loops.add(new PhilosopherLoop(props,
					new ZookeeperStrategy(client(), id, props.leftFork(), props.rightFork()),
					new LamportClock(), events::add));
		}
		return loops;
	}

	private static void stopAll(List<PhilosopherLoop> loops) throws InterruptedException {
		for (PhilosopherLoop l : loops) {
			l.stop();
		}
	}

	@Test
	void cinqPhilosophesSansViolationNiInterblocage() throws Exception {
		List<PhilosopherEvent> events = new CopyOnWriteArrayList<>();
		List<PhilosopherLoop> loops = table(5, Duration.ofMillis(2), Duration.ofMillis(2), events);
		loops.forEach(l -> l.run(null));
		try {
			await().atMost(Duration.ofSeconds(30)).until(() -> loops.stream().allMatch(l -> l.getMeals() >= 10));
		} finally {
			stopAll(loops);
		}

		assertThat(EatingOracle.violations(events, 5)).isEmpty();
	}

	/**
	 * L'ordre des verrous compte : chacun prend /forks/gauche puis attend
	 * /forks/droite. Les 5 tiennent leur gauche, aucun n'obtient sa droite :
	 * ZooKeeper ne protege pas, a lui seul, de l'interblocage. D'ou le tri
	 * croissant des chemins dans ZookeeperStrategy.
	 */
	@Test
	void sansOrdreGlobalLesVerrousZookeeperInterbloquentAussi() throws Exception {
		int n = 5;
		CyclicBarrier tousOntLeurGauche = new CyclicBarrier(n);
		AtomicInteger obtenuDroite = new AtomicInteger();
		List<Thread> threads = new ArrayList<>();
		for (int id = 0; id < n; id++) {
			CuratorFramework c = client();
			InterProcessMutex left = new InterProcessMutex(c, "/forks/" + id);
			InterProcessMutex right = new InterProcessMutex(c, "/forks/" + ((id + 1) % n));
			threads.add(Thread.ofPlatform().start(() -> {
				try {
					left.acquire();
					tousOntLeurGauche.await();
					if (right.acquire(1500, TimeUnit.MILLISECONDS)) {
						obtenuDroite.incrementAndGet();
					}
				} catch (Exception e) {
					Thread.currentThread().interrupt();
				}
			}));
		}
		for (Thread t : threads) {
			t.join(5000);
		}

		assertThat(obtenuDroite.get()).as("cycle d'attente : personne n'obtient sa droite").isZero();
	}

	/**
	 * Tolerance aux pannes : P2 detient ses verrous et "meurt" (sa session
	 * ZooKeeper expire). Ses noeuds ephemeres disparaissent, les verrous sont
	 * liberes automatiquement et son voisin P1 peut manger.
	 */
	@Test
	void lesVerrousDUnPhilosopheMortSontLiberesAutomatiquement() throws Exception {
		CuratorFramework c2 = client();
		ZookeeperStrategy p2 = new ZookeeperStrategy(c2, 2, 2, 3);
		p2.acquire(); // P2 tient F2 et F3... et meurt sans les rendre

		ZookeeperStrategy p1 = new ZookeeperStrategy(client(), 1, 1, 2);
		Thread voisin = Thread.ofPlatform().start(() -> {
			try {
				p1.acquire();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		voisin.join(1000);
		assertThat(voisin.isAlive()).as("P1 attend F2, tenue par P2").isTrue();

		// Panne de P2 : expiration de sa session ZooKeeper
		c2.getZookeeperClient().getZooKeeper().getTestable().injectSessionExpiration();

		voisin.join(10_000);
		assertThat(voisin.isAlive()).as("P1 a obtenu F1 et F2").isFalse();
	}

	/** Mesures pour la comparaison avec le protocole a jetons (docs/rapport.md). */
	@Test
	void mesuresQuandLesCinqOntFaimEnPermanence() throws Exception {
		List<PhilosopherEvent> events = new CopyOnWriteArrayList<>();
		List<PhilosopherLoop> loops = table(5, Duration.ZERO, Duration.ofMillis(5), events);
		loops.forEach(l -> l.run(null));
		Thread.sleep(5000);
		stopAll(loops);

		Map<Integer, Long> meals = EatingOracle.mealsPerPhilosopher(events);
		Map<Integer, long[]> waits = new HashMap<>();
		Map<Integer, Instant> hungry = new HashMap<>();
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
		long total = meals.values().stream().mapToLong(Long::longValue).sum();
		double sum = 0;
		double sumSq = 0;
		for (long m : meals.values()) {
			sum += m;
			sumSq += (double) m * m;
		}
		System.out.println("[zookeeper] 5 philosophes affames en permanence, repas de 5 ms, 5 s");
		for (int p = 0; p < 5; p++) {
			long[] w = waits.get(p);
			System.out.printf("[zookeeper]   P%d | %5d repas | attente moyenne %6.1f ms | max %6.1f ms%n",
					p, meals.getOrDefault(p, 0L), w[1] / 1000.0 / w[0], w[2] / 1000.0);
		}
		System.out.printf("[zookeeper] total %d repas, indice de Jain %.4f%n", total, sum * sum / (meals.size() * sumSq));

		assertThat(EatingOracle.violations(events, 5)).isEmpty();
	}
}
