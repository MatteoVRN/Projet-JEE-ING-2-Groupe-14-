package projet.philosopher.strategy;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Partie 1 (philosophes gates) : aucune fourchette n'est partagee,
 * le philosophe mange des qu'il a faim.
 *
 * Active quand aucun profil de strategie n'est choisi. Chaque autre strategie
 * porte son profil : naive, pair, token, zookeeper.
 */
@Component
@Profile("!naive & !pair & !token & !zookeeper")
public class NoForkStrategy implements ForkStrategy {

	@Override
	public void acquire() {
		// rien a faire : les fourchettes sont toujours disponibles
	}

	@Override
	public void release() {
		// rien a faire
	}
}
