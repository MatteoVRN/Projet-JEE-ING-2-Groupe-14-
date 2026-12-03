package projet.common;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Horloge logique de Lamport.
 *
 * Regles :
 * - avant un evenement local ou un envoi de message : tick()  -> h = h + 1
 * - a la reception d'un message horodate t           : update(t) -> h = max(h, t) + 1
 *
 * Thread-safe : plusieurs threads (la boucle du philosophe, les threads Tomcat
 * qui recoivent des messages) peuvent l'utiliser en meme temps.
 * Chaque operation est un seul appel atomique sur l'AtomicLong : il n'y a
 * jamais de "lire, puis calculer, puis ecrire" en plusieurs etapes.
 */
public class LamportClock {

	private final AtomicLong time = new AtomicLong(0);

	/**
	 * Evenement local ou envoi de message.
	 *
	 * @return la nouvelle valeur de l'horloge, a mettre dans le message envoye
	 */
	public long tick() {
		return time.incrementAndGet();
	}

	/**
	 * Reception d'un message portant l'horodatage {@code received}.
	 *
	 * @return la nouvelle valeur de l'horloge : max(locale, recue) + 1
	 */
	public long update(long received) {
		if (received < 0) {
			throw new IllegalArgumentException("horodatage negatif : " + received);
		}
		// updateAndGet reessaie tout seul si un autre thread a modifie la valeur
		// entre la lecture et l'ecriture (boucle compare-and-set)
		return time.updateAndGet(local -> Math.max(local, received) + 1);
	}

	/** Valeur courante, sans la modifier. */
	public long current() {
		return time.get();
	}

	@Override
	public String toString() {
		return "LamportClock[" + time.get() + "]";
	}
}
