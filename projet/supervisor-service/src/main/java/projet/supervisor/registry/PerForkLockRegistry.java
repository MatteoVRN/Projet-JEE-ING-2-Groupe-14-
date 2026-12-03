package projet.supervisor.registry;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Variante de la partie 3.2 : UN verrou par fourchette.
 *
 * Granularite fine : P0 (fourchettes 0, 1) et P2 (fourchettes 2, 3) ne
 * s'attendent plus mutuellement. Pour prendre deux verrous sans risquer
 * d'interblocage entre threads du superviseur, on les prend TOUJOURS dans
 * l'ordre croissant des indices : un cycle d'attente supposerait qu'un thread
 * tienne un grand indice en attendant un petit, ce qui n'arrive jamais.
 * (Cas utile : P4 utilise 4 et 0, il prend donc 0 puis 4.)
 */
public class PerForkLockRegistry extends AbstractForkRegistry {

	private final ReentrantLock[] locks;

	public PerForkLockRegistry(int forkCount, Duration raceWindow) {
		super(forkCount, raceWindow);
		locks = new ReentrantLock[forkCount];
		for (int i = 0; i < forkCount; i++) {
			locks[i] = new ReentrantLock(true);
		}
	}

	@Override
	public int owner(int fork) {
		locks[fork].lock();
		try {
			return owner[fork];
		} finally {
			locks[fork].unlock();
		}
	}

	@Override
	public boolean acquire(int fork, int philosopher) {
		locks[fork].lock();
		try {
			if (owner[fork] != FREE) {
				return false;
			}
			raceWindow();
			owner[fork] = philosopher;
			return true;
		} finally {
			locks[fork].unlock();
		}
	}

	@Override
	public boolean release(int fork, int philosopher) {
		locks[fork].lock();
		try {
			if (owner[fork] != philosopher) {
				return false;
			}
			owner[fork] = FREE;
			return true;
		} finally {
			locks[fork].unlock();
		}
	}

	@Override
	public boolean acquirePair(int philosopher) {
		int l = left(philosopher);
		int r = right(philosopher);
		int first = Math.min(l, r);
		int second = Math.max(l, r);
		locks[first].lock();
		try {
			locks[second].lock();
			try {
				if (owner[l] != FREE || owner[r] != FREE) {
					return false;
				}
				raceWindow();
				owner[l] = philosopher;
				owner[r] = philosopher;
				return true;
			} finally {
				locks[second].unlock();
			}
		} finally {
			locks[first].unlock();
		}
	}

	@Override
	public void releasePair(int philosopher) {
		release(left(philosopher), philosopher);
		release(right(philosopher), philosopher);
	}

	@Override
	public void reset() {
		for (ReentrantLock l : locks) {
			l.lock();
		}
		try {
			super.reset();
		} finally {
			for (ReentrantLock l : locks) {
				l.unlock();
			}
		}
	}
}
