package projet.philosopher;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import projet.common.EventType;
import projet.common.LamportClock;
import projet.common.PhilosopherEvent;
import projet.philosopher.events.EventPublisher;
import projet.philosopher.strategy.ForkStrategy;

/**
 * Cycle de vie d'un philosophe : penser, avoir faim, manger, recommencer.
 *
 * La boucle tourne dans un thread dédié : ApplicationRunner.run() s'exécute
 * sur le thread main à la fin du démarrage, y boucler empêcherait l'application
 * de finir de démarrer. On se contente donc d'y lancer le thread.
 */
@Component
public class PhilosopherLoop implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(PhilosopherLoop.class);

	private final PhilosopherProperties props;
	private final ForkStrategy strategy;
	private final LamportClock clock;
	private final EventPublisher publisher;

	private volatile PhilosopherState state = PhilosopherState.THINKING;
	private volatile long meals = 0;
	private Thread worker;

	public PhilosopherLoop(PhilosopherProperties props, ForkStrategy strategy,
			LamportClock clock, EventPublisher publisher) {
		this.props = props;
		this.strategy = strategy;
		this.clock = clock;
		this.publisher = publisher;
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
					// DONE est publié AVANT de rendre les fourchettes : la période
					// [EATING, DONE] vue par le moniteur est ainsi toujours incluse dans
					// la période où les fourchettes sont réellement détenues. Publié après
					// release(), un voisin pourrait prendre la fourchette et publier EATING
					// avant notre DONE : le moniteur verrait une fausse violation.
					// Dans le finally : DONE part aussi si on est interrompu en mangeant.
					emit(EventType.DONE);
					// toujours rendre les fourchettes, même si on est interrompu en mangeant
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
		// THINKING n'est pas publié : le sujet ne prévoit que HUNGRY, EATING et DONE
		switch (newState) {
			case HUNGRY -> emit(EventType.HUNGRY);
			case EATING -> emit(EventType.EATING);
			case THINKING -> log.info("[P{}] t={} THINKING", props.id(), clock.tick());
		}
	}

	/** Tick de l'horloge de Lamport, log, puis envoi de l'événement. */
	private void emit(EventType type) {
		long ts = clock.tick();
		log.info("[P{}] t={} {}", props.id(), ts, type);
		publisher.publish(new PhilosopherEvent(props.id(), type, ts, Instant.now()));
	}

	private Duration randomThinkTime() {
		long min = props.thinkMin().toMillis();
		long max = props.thinkMax().toMillis();
		return Duration.ofMillis(min == max ? min : ThreadLocalRandom.current().nextLong(min, max + 1));
	}

	@PreDestroy
	public void stop() throws InterruptedException {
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
