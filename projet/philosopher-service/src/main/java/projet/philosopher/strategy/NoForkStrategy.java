package projet.philosopher.strategy;

import org.springframework.stereotype.Component;

/**
 * Partie 1 (philosophes gates) : aucune fourchette n'est partagee,
 * le philosophe mange des qu'il a faim.
 *
 * TODO : ajouter @Profile quand d'autres strategies existeront.
 */
@Component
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
