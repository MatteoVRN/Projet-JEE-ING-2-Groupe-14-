package projet.philosopher.supervisor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import projet.philosopher.PhilosopherProperties;
import projet.philosopher.strategy.ForkStrategy;

/**
 * Parties 3.1 et 3.2 : demande atomique des deux fourchettes (POST /forks/acquire-pair).
 *
 * Plus d'interblocage : on ne garde jamais une fourchette en attendant l'autre
 * (on a les deux ou aucune). La correction depend ensuite du superviseur :
 * - supervisor.registry=naive  -> la verification n'est pas atomique, course possible (3.1) ;
 * - supervisor.registry=locked -> section critique verrouillee, correct (3.2).
 * Le superviseur reste un point unique de defaillance.
 */
@Component
@Profile("pair")
public class PairSupervisorStrategy implements ForkStrategy {

	private static final Logger log = LoggerFactory.getLogger(PairSupervisorStrategy.class);

	private final SupervisorClient supervisor;
	private final SupervisorProperties config;
	private final int id;

	public PairSupervisorStrategy(SupervisorClient supervisor, SupervisorProperties config, PhilosopherProperties props) {
		this.supervisor = supervisor;
		this.config = config;
		this.id = props.id();
	}

	@Override
	public void acquire() throws InterruptedException {
		while (true) {
			try {
				if (supervisor.acquirePair(id)) {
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
		try {
			supervisor.releasePair(id);
		} catch (RestClientException e) {
			log.error("[P{}] impossible de rendre les fourchettes : {}", id, e.getMessage());
		}
	}
}
