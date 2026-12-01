package projet.philosopher;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import projet.philosopher.strategy.ForkStrategy;

/**
 * Cycle de vie d'un philosophe : penser, avoir faim, manger, recommencer.
 *
 * La boucle tourne dans un thread dedie : ApplicationRunner.run() s'execute
 * sur le thread main a la fin du demarrage, y boucler empecherait l'application
 * de finir de demarrer. On se contente donc d'y lancer le thread.
 */
@Component
public class PhilosopherLoop implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(PhilosopherLoop.class);

	private final PhilosopherProperties props;
	private final ForkStrategy strategy;

	private volatile PhilosopherState state = PhilosopherState.THINKING;
	private volatile long meals = 0;
	private Thread worker;

	public PhilosopherLoop(PhilosopherProperties props, ForkStrategy strategy) {
		this.props = props;
		this.strategy = strategy;
	}

	@Override
	public void run(ApplicationArguments args) {
		worker = Thread.ofPlatform()
				.name("philosopher-" + props.id())
				.start(this::loop);
	}

	private void loop() {
		log.info("[P{}] demarre (fourchettes {} et {})", props.id(), props.leftFork(), props.rightFork());
		try {
			while (!Thread.currentThread().isInterrupted()) {
				changeState(PhilosopherState.THINKING);
				Thread.sleep(randomThinkTime());

				changeState(PhilosopherState.HUNGRY);
				strategy.acquire();
				try {
					changeState(PhilosopherState.EATING);
					Thread.sleep(props.eatDuration());
					meals++;
				} finally {
					// toujours rendre les fourchettes, meme si on est interrompu en mangeant
					strategy.release();
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		log.info("[P{}] arrete apres {} repas", props.id(), meals);
	}

	private void changeState(PhilosopherState newState) {
		state = newState;
		// TODO (1.3) : ajouter clock.tick() dans le log ; (2.1) : publier l'evenement sur Kafka
		log.info("[P{}] {}", props.id(), newState);
	}

	private Duration randomThinkTime() {
		long min = props.thinkMin().toMillis();
		long max = props.thinkMax().toMillis();
		return Duration.ofMillis(min == max ? min : ThreadLocalRandom.current().nextLong(min, max + 1));
	}

	@PreDestroy
	void stop() throws InterruptedException {
		if (worker != null) {
			worker.interrupt();
			worker.join(Duration.ofSeconds(5));
		}
	}

	public PhilosopherState getState() {
		return state;
	}

	public long getMeals() {
		return meals;
	}
}
