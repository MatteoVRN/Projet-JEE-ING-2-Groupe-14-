package projet.philosopher.supervisor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import projet.philosopher.PhilosopherProperties;
import projet.philosopher.strategy.ForkStrategy;

/**
 * Partie 2 : la strategie du sujet, a la lettre.
 * Interroger le superviseur (GET), demander la fourchette de gauche (POST),
 * puis recommencer pour celle de droite. En cas de refus, attendre un peu et
 * reessayer, EN GARDANT la fourchette deja obtenue.
 *
 * Failles (chacune reproduite par un test) :
 * - interblocage : si chacun tient sa gauche, personne n'obtient jamais sa droite ;
 * - course GET / POST : la reponse du GET peut etre perimee au moment du POST ;
 * - superviseur = point unique de defaillance : s'il tombe, plus personne ne mange.
 */
@Component
@Profile("naive")
public class NaiveSupervisorStrategy implements ForkStrategy {

	private static final Logger log = LoggerFactory.getLogger(NaiveSupervisorStrategy.class);

	private final SupervisorClient supervisor;
	private final SupervisorProperties config;
	private final int id;
	private final int left;
	private final int right;

	public NaiveSupervisorStrategy(SupervisorClient supervisor, SupervisorProperties config, PhilosopherProperties props) {
		this.supervisor = supervisor;
		this.config = config;
		this.id = props.id();
		this.left = props.leftFork();
		this.right = props.rightFork();
	}

	@Override
	public void acquire() throws InterruptedException {
		take(left);
		if (!config.pauseBetweenForks().isZero()) {
			Thread.sleep(config.pauseBetweenForks());
		}
		take(right);
	}

	private void take(int fork) throws InterruptedException {
		while (true) {
			try {
				if (supervisor.isFree(fork) && supervisor.acquire(fork, id)) {
					return;
				}
			} catch (RestClientException e) {
				log.warn("[P{}] superviseur injoignable ({}), nouvel essai", id, e.getMessage());
			}
			Thread.sleep(config.retryDelay());
		}
	}

	@Override
	public void release() {
		for (int fork : new int[] { right, left }) {
			try {
				supervisor.release(fork, id);
			} catch (RestClientException e) {
				// La fourchette reste marquee comme prise chez le superviseur
				log.error("[P{}] impossible de rendre la fourchette {} : {}", id, fork, e.getMessage());
			}
		}
	}
}
