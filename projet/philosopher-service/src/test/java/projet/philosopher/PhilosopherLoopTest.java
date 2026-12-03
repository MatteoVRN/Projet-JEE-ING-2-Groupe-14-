package projet.philosopher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import projet.common.EventType;
import projet.common.LamportClock;
import projet.common.PhilosopherEvent;
import projet.philosopher.strategy.ForkStrategy;

class PhilosopherLoopTest {

	private final ForkStrategy strategy = mock(ForkStrategy.class);
	private final List<PhilosopherEvent> published = new CopyOnWriteArrayList<>();
	private final PhilosopherProperties props = new PhilosopherProperties(
			2, 5, Duration.ofMillis(1), Duration.ofMillis(3), Duration.ofMillis(1));
	private final PhilosopherLoop loop = new PhilosopherLoop(props, strategy, new LamportClock(), published::add);

	@AfterEach
	void tearDown() throws InterruptedException {
		loop.stop();
	}

	@Test
	void enchaineAcquireEtReleaseAPlusieursRepas() throws InterruptedException {
		loop.run(null);

		await().atMost(Duration.ofSeconds(2)).until(() -> loop.getMeals() >= 3);

		InOrder order = inOrder(strategy);
		for (int i = 0; i < 3; i++) {
			order.verify(strategy).acquire();
			order.verify(strategy).release();
		}
	}

	@Test
	void sArretePuisRendLesFourchettes() throws InterruptedException {
		loop.run(null);
		await().atMost(Duration.ofSeconds(2)).until(() -> loop.getMeals() >= 1);

		loop.stop();
		long mealsAtStop = loop.getMeals();

		Thread.sleep(50);
		assertThat(loop.getMeals()).isEqualTo(mealsAtStop);
	}

	@Test
	void fourchettesGaucheEtDroite() {
		assertThat(props.leftFork()).isEqualTo(2);
		assertThat(props.rightFork()).isEqualTo(3);
		PhilosopherProperties last = new PhilosopherProperties(
				4, 5, Duration.ZERO, Duration.ZERO, Duration.ZERO);
		assertThat(last.rightFork()).isZero();
	}

	@Test
	void publieHungryEatingDoneAvecUneHorlogeCroissante() {
		loop.run(null);
		await().atMost(Duration.ofSeconds(2)).until(() -> published.size() >= 6);

		List<PhilosopherEvent> events = List.copyOf(published).subList(0, 6);
		assertThat(events).extracting(PhilosopherEvent::type).containsExactly(
				EventType.HUNGRY, EventType.EATING, EventType.DONE,
				EventType.HUNGRY, EventType.EATING, EventType.DONE);
		assertThat(events).extracting(PhilosopherEvent::philosopherId).containsOnly(2);
		List<Long> clocks = events.stream().map(PhilosopherEvent::clock).toList();
		assertThat(clocks).isSorted().doesNotHaveDuplicates();
	}

	@Test
	void doneEstPublieAvantDeRendreLesFourchettes() throws InterruptedException {
		// on note, au moment de chaque release(), le dernier evenement publie
		List<EventType> dernierAvantRelease = new CopyOnWriteArrayList<>();
		ForkStrategy espion = new ForkStrategy() {
			@Override
			public void acquire() {
			}

			@Override
			public void release() {
				dernierAvantRelease.add(published.get(published.size() - 1).type());
			}
		};
		PhilosopherLoop boucle = new PhilosopherLoop(props, espion, new LamportClock(), published::add);
		try {
			boucle.run(null);
			await().atMost(Duration.ofSeconds(2)).until(() -> dernierAvantRelease.size() >= 3);
		} finally {
			boucle.stop();
		}

		assertThat(dernierAvantRelease).containsOnly(EventType.DONE);
	}

	@Test
	void publieDoneMemeSiInterrompuPendantLeRepas() throws InterruptedException {
		PhilosopherProperties repasLong = new PhilosopherProperties(
				2, 5, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(30));
		PhilosopherLoop boucle = new PhilosopherLoop(repasLong, strategy, new LamportClock(), published::add);
		boucle.run(null);
		await().atMost(Duration.ofSeconds(2))
				.until(() -> !published.isEmpty() && published.get(published.size() - 1).type() == EventType.EATING);

		boucle.stop();

		assertThat(published.get(published.size() - 1).type()).isEqualTo(EventType.DONE);
	}
}
