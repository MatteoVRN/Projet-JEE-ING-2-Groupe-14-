package projet.philosopher;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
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

	// Metriques (partie 6.4) : optionnelles, absentes dans les tests unitaires
	private Counter mealCounter;
	private Timer waitTimer;

	public PhilosopherLoop(PhilosopherProperties props, ForkStrategy strategy,
			LamportClock clock, EventPublisher publisher) {
		this.props = props;
		this.strategy = strategy;
		this.clock = clock;
		this.publisher = publisher;
	}

	/**
	 * Metriques Prometheus, injectees par Spring si Micrometer est present.
	 * Injection par setter (et non par constructeur) : la boucle reste
	 * utilisable sans Spring dans les tests.
	 */
	@Autowired(required = false)
	public void setMeterRegistry(MeterRegistry registry) {
		String id = String.valueOf(props.id());
		mealCounter = Counter.builder("philosopher.meals").description("Repas termines")
				.tag("philosopher", id).register(registry);
		waitTimer = Timer.builder("philosopher.wait").description("Attente entre HUNGRY et EATING")
				.tag("philosopher", id).publishPercentileHistogram().register(registry);
		Gauge.builder("philosopher.eating", this, l -> l.state == PhilosopherState.EATING ? 1 : 0)
				.description("1 si le philosophe mange").tag("philosopher", id).register(registry);
	}

	@Override
	public void run(ApplicationArguments args) {
		worker = Thread.ofPlatform()
				.name("philosopher-" + props.id())
				.start(this::loop);
	}

	private void loop() {
		// Chaque ligne de log de ce thread porte l'id du philosophe (logs structures, profil json)
		MDC.put("philosopher", String.valueOf(props.id()));
		log.info("[P{}] demarre (fourchettes {} et {})", props.id(), props.leftFork(), props.rightFork());
		try {
			while (!Thread.currentThread().isInterrupted()) {
				changeState(PhilosopherState.THINKING);
				Thread.sleep(randomThinkTime());

				changeState(PhilosopherState.HUNGRY);
				long hungryAt = System.nanoTime();
				strategy.acquire();
				if (waitTimer != null) {
					waitTimer.record(Duration.ofNanos(System.nanoTime() - hungryAt));
				}
				try {
					changeState(PhilosopherState.EATING);
					Thread.sleep(props.eatDuration());
					meals++;
					if (mealCounter != null) {
						mealCounter.increment();
					}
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
			case THINKING -> {
				long ts = clock.tick();
				MDC.put("clock", String.valueOf(ts));
				log.info("[P{}] t={} THINKING", props.id(), ts);
			}
		}
	}

	/** Tick de l'horloge de Lamport, log, puis envoi de l'événement. */
	private void emit(EventType type) {
		long ts = clock.tick();
		MDC.put("clock", String.valueOf(ts));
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
