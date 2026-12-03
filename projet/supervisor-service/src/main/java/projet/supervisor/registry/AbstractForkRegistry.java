package projet.supervisor.registry;

import java.time.Duration;
import java.util.Arrays;

/** Tableau des proprietaires et outils communs aux trois implementations. */
abstract class AbstractForkRegistry implements ForkRegistry {

	/**
	 * owner[f] = id du philosophe qui tient f, ou FREE.
	 * Volontairement un simple tableau : c'est aux sous-classes de dire
	 * comment (et si) les acces concurrents sont proteges.
	 */
	protected final int[] owner;
	private final Duration raceWindow;

	AbstractForkRegistry(int forkCount, Duration raceWindow) {
		if (forkCount < 2) {
			throw new IllegalArgumentException("il faut au moins 2 fourchettes");
		}
		this.owner = new int[forkCount];
		this.raceWindow = raceWindow;
		Arrays.fill(owner, FREE);
	}

	@Override
	public int size() {
		return owner.length;
	}

	@Override
	public int owner(int fork) {
		return owner[fork];
	}

	@Override
	public void reset() {
		Arrays.fill(owner, FREE);
	}

	/**
	 * Pause entre la verification et la reservation. Elle n'existe que pour
	 * elargir artificiellement la fenetre de course et rendre la faille
	 * reproductible en test (0 en usage normal).
	 */
	protected void raceWindow() {
		if (raceWindow.isZero()) {
			return;
		}
		try {
			Thread.sleep(raceWindow);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
