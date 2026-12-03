package projet.supervisor.registry;

import java.time.Duration;

/**
 * Parties 2 et 3.1 : superviseur naif, SANS aucune synchronisation.
 *
 * Failles volontaires (chacune est reproduite par un test) :
 * - acquire et acquirePair font "verifier, puis reserver" en deux etapes non
 *   atomiques : deux threads Tomcat peuvent verifier en meme temps que la
 *   fourchette est libre, puis la reserver tous les deux ;
 * - release ne verifie pas que l'appelant tient la fourchette : n'importe qui
 *   peut liberer la fourchette d'un autre ;
 * - le tableau owner[] n'est meme pas lu/ecrit de facon visible entre threads
 *   (pas de volatile) : le modele memoire Java n'offre aucune garantie.
 */
public class NaiveForkRegistry extends AbstractForkRegistry {

	public NaiveForkRegistry(int forkCount, Duration raceWindow) {
		super(forkCount, raceWindow);
	}

	@Override
	public boolean acquire(int fork, int philosopher) {
		if (owner[fork] != FREE) {   // 1. verifier
			return false;
		}
		raceWindow();                // ... un autre thread peut passer ici ...
		owner[fork] = philosopher;   // 2. reserver
		return true;
	}

	@Override
	public boolean release(int fork, int philosopher) {
		owner[fork] = FREE;          // faille : aucune verification du proprietaire
		return true;
	}

	@Override
	public boolean acquirePair(int philosopher) {
		int l = left(philosopher);
		int r = right(philosopher);
		if (owner[l] != FREE || owner[r] != FREE) {   // 1. verifier Fi et Fi+1
			return false;
		}
		raceWindow();
		owner[l] = philosopher;                       // 2. reserver les deux
		owner[r] = philosopher;
		return true;
	}

	@Override
	public void releasePair(int philosopher) {
		owner[left(philosopher)] = FREE;
		owner[right(philosopher)] = FREE;
	}
}
