package projet.philosopher.token;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;

/**
 * Reseau simule entre TokenManager d'une meme JVM, avec injection de pannes :
 * - maxDelay      : chaque message met entre 0 et maxDelay a arriver ;
 * - failureRate   : probabilite qu'un envoi echoue. Dans la moitie des cas le
 *                   message est PERDU, dans l'autre il est REMIS mais la reponse
 *                   est perdue : l'emetteur ne sait pas s'il est arrive (le cas
 *                   difficile de la partie 4.4) ;
 * - duplicateRate : probabilite qu'un message soit remis deux fois ;
 * - dead          : philosophes injoignables (morts ou isoles).
 */
class InMemoryNetwork {

	final Map<Integer, TokenManager> nodes = new ConcurrentHashMap<>();
	final Set<Integer> dead = ConcurrentHashMap.newKeySet();
	volatile Duration maxDelay = Duration.ZERO;
	volatile double failureRate;
	volatile double duplicateRate;

	final AtomicLong delivered = new AtomicLong();
	final AtomicLong lost = new AtomicLong();
	final AtomicLong ackLost = new AtomicLong();
	final AtomicLong duplicated = new AtomicLong();
	final AtomicLong requestMessages = new AtomicLong();
	final AtomicLong releaseMessages = new AtomicLong();
	final AtomicLong tokenMessages = new AtomicLong();

	PeerClient clientFor(int from) {
		return new PeerClient() {
			@Override
			public void sendRequest(int to, RequestMessage m) {
				requestMessages.incrementAndGet();
				deliver(from, to, () -> node(to).onRequest(m));
			}

			@Override
			public void sendRelease(int to, ReleaseMessage m) {
				releaseMessages.incrementAndGet();
				deliver(from, to, () -> node(to).onRelease(m));
			}

			@Override
			public void sendToken(int to, TokenMessage m) {
				tokenMessages.incrementAndGet();
				deliver(from, to, () -> node(to).onToken(m));
			}
		};
	}

	private TokenManager node(int id) {
		TokenManager n = nodes.get(id);
		if (n == null) {
			throw new PeerUnavailableException("P" + id + " inconnu");
		}
		return n;
	}

	private void deliver(int from, int to, Runnable handler) {
		if (dead.contains(from) || dead.contains(to)) {
			throw new PeerUnavailableException("P" + to + " injoignable");
		}
		ThreadLocalRandom rnd = ThreadLocalRandom.current();
		long delay = maxDelay.toMillis();
		if (delay > 0) {
			try {
				Thread.sleep(rnd.nextLong(delay + 1));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new PeerUnavailableException("interrompu");
			}
		}
		if (rnd.nextDouble() < failureRate) {
			if (rnd.nextBoolean()) {
				lost.incrementAndGet();          // message perdu
			} else {
				handler.run();                   // remis...
				ackLost.incrementAndGet();       // ...mais la reponse 200 est perdue
			}
			throw new PeerUnavailableException("timeout simule");
		}
		handler.run();
		delivered.incrementAndGet();
		if (rnd.nextDouble() < duplicateRate) {
			handler.run();                       // remis une deuxieme fois
			duplicated.incrementAndGet();
		}
	}
}
