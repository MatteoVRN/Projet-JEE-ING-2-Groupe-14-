package projet.philosopher.supervisor;

import java.util.Arrays;

/**
 * Faux superviseur en memoire, CORRECT (toutes les methodes synchronisees) :
 * les failles mises en evidence avec lui viennent donc de la strategie du
 * philosophe, pas du superviseur.
 */
class InMemorySupervisor implements SupervisorClient {

	private final int[] owner;

	InMemorySupervisor(int forks) {
		owner = new int[forks];
		Arrays.fill(owner, -1);
	}

	@Override
	public synchronized boolean isFree(int fork) {
		return owner[fork] == -1;
	}

	@Override
	public synchronized boolean acquire(int fork, int philosopher) {
		if (owner[fork] != -1) {
			return false;
		}
		owner[fork] = philosopher;
		return true;
	}

	@Override
	public synchronized boolean release(int fork, int philosopher) {
		if (owner[fork] != philosopher) {
			return false;
		}
		owner[fork] = -1;
		return true;
	}

	@Override
	public synchronized boolean acquirePair(int philosopher) {
		int l = philosopher;
		int r = (philosopher + 1) % owner.length;
		if (owner[l] != -1 || owner[r] != -1) {
			return false;
		}
		owner[l] = philosopher;
		owner[r] = philosopher;
		return true;
	}

	@Override
	public synchronized void releasePair(int philosopher) {
		release(philosopher, philosopher);
		release((philosopher + 1) % owner.length, philosopher);
	}

	synchronized int owner(int fork) {
		return owner[fork];
	}
}
