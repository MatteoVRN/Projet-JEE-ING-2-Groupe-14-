package projet.philosopher.strategy;

/**
 * Facon d'obtenir et de rendre les deux fourchettes d'un philosophe.
 * Chaque partie du sujet fournit sa propre implementation (patron Strategie) :
 * la boucle du philosophe ne change jamais.
 */
public interface ForkStrategy {

	/**
	 * Bloque jusqu'a ce que le philosophe detienne ses deux fourchettes.
	 *
	 * @throws InterruptedException si le service s'arrete pendant l'attente
	 */
	void acquire() throws InterruptedException;

	/** Rend les deux fourchettes. */
	void release();
}
