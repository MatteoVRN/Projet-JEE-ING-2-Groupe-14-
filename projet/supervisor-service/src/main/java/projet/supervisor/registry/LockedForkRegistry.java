package projet.supervisor.registry;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Partie 3.2 : section critique protegee par UN verrou global.
 *
 * - acquire, release, acquirePair, releasePair et owner prennent le meme verrou :
 *   "verifier puis reserver" devient indivisible vu des autres threads ;
 * - le verrou est equitable (fair = true) : les threads l'obtiennent dans leur
 *   ordre d'arrivee, aucun ne peut etre double indefiniment ;
 * - release refuse de liberer une fourchette que l'appelant ne tient pas.
 *
 * Granularite grossiere : deux philosophes sans fourchette commune s'attendent
 * quand meme mutuellement sur le verrou (voir PerForkLockRegistry).
 * Limite : le verrou n'existe que dans CETTE JVM ; deux superviseurs ne se
 * coordonneraient pas (d'ou les parties 3.3 et 3.4).
 */
public class LockedForkRegistry extends AbstractForkRegistry {

	private final ReentrantLock lock = new ReentrantLock(true);

	public LockedForkRegistry(int forkCount, Duration raceWindow) {
		super(forkCount, raceWindow);
	}

	@Override
	public int owner(int fork) {
		lock.lock();
		try {
			return owner[fork];
		} finally {
			lock.unlock();
		}
	}

	@Override
	public boolean acquire(int fork, int philosopher) {
		lock.lock();
		try {
			if (owner[fork] != FREE) {
				return false;
			}
			raceWindow(); // meme fenetre que la version naive : le verrou doit tenir
			owner[fork] = philosopher;
			return true;
		} finally {
			lock.unlock();
		}
	}

	@Override
	public boolean release(int fork, int philosopher) {
		lock.lock();
		try {
			if (owner[fork] != philosopher) {
				return false;
			}
			owner[fork] = FREE;
			return true;
		} finally {
			lock.unlock();
		}
	}

	@Override
	public boolean acquirePair(int philosopher) {
		int l = left(philosopher);
		int r = right(philosopher);
		lock.lock();
		try {
			if (owner[l] != FREE || owner[r] != FREE) {
				return false;
			}
			raceWindow();
			owner[l] = philosopher;
			owner[r] = philosopher;
			return true;
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void releasePair(int philosopher) {
		lock.lock();
		try {
			for (int f : new int[] { left(philosopher), right(philosopher) }) {
				if (owner[f] == philosopher) {
					owner[f] = FREE;
				}
			}
		} finally {
			lock.unlock();
		}
	}

	@Override
	public void reset() {
		lock.lock();
		try {
			super.reset();
		} finally {
			lock.unlock();
		}
	}
}
