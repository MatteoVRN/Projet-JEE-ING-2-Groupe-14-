package projet.supervisor.registry;

/**
 * Table des fourchettes tenue par le superviseur. owner(f) == FREE si la
 * fourchette f est libre, sinon l'id du philosophe qui la tient.
 *
 * Le philosophe p utilise les fourchettes p (gauche) et (p + 1) mod N (droite).
 */
public interface ForkRegistry {

	int FREE = -1;

	int size();

	int owner(int fork);

	default boolean isFree(int fork) {
		return owner(fork) == FREE;
	}

	/** Reserve la fourchette pour le philosophe ; false si elle est deja prise. */
	boolean acquire(int fork, int philosopher);

	/** Libere la fourchette ; false si la demande est refusee. */
	boolean release(int fork, int philosopher);

	/** Reserve les deux fourchettes du philosophe d'un coup, ou aucune. */
	boolean acquirePair(int philosopher);

	/** Libere les deux fourchettes du philosophe. */
	void releasePair(int philosopher);

	/** Remet toutes les fourchettes a l'etat libre (tests). */
	void reset();

	default int left(int philosopher) {
		return philosopher;
	}

	default int right(int philosopher) {
		return (philosopher + 1) % size();
	}
}
