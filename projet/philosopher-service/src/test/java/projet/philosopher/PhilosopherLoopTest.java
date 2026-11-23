package projet.philosopher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import projet.philosopher.strategy.ForkStrategy;

class PhilosopherLoopTest {

	private final ForkStrategy strategy = mock(ForkStrategy.class);
	private final PhilosopherProperties props = new PhilosopherProperties(
			2, 5, Duration.ofMillis(1), Duration.ofMillis(3), Duration.ofMillis(1));
	private final PhilosopherLoop loop = new PhilosopherLoop(props, strategy);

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
}
