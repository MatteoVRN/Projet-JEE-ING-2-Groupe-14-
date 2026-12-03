package projet.philosopher.token;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;

/**
 * Envoi asynchrone des messages, avec retransmission et delai exponentiel.
 *
 * Chaque envoi part dans sa propre tache (threads virtuels en production) :
 * la boucle du philosophe et les threads Tomcat ne sont jamais bloques par le
 * reseau, et les diffusions partent en parallele vers tous les pairs.
 *
 * On ne retransmet que des messages IDEMPOTENTS, ce qui rend les doublons sans danger :
 * - REQUEST / RELEASE portent un reqId unique : un doublon est ignore ;
 * - TOKEN porte un numero de sequence : un jeton deja recu est ignore.
 *
 * Politique :
 * - TOKEN : retransmis SANS LIMITE jusqu'a la reponse 200. Le jeton reste
 *   "en transit" chez l'emetteur tant qu'il n'a pas de confirmation : il n'est
 *   jamais perdu (on ne l'oublie pas) ni duplique (on ne le reprend pas).
 * - REQUEST : quelques essais ; le demandeur rediffuse de toute facon
 *   periodiquement tant qu'il a faim.
 * - RELEASE : plus d'essais, puisqu'une demande terminee restee dans la file
 *   d'un pair lui ferait envoyer ses jetons pour rien.
 */
public class PeerMessenger implements AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(PeerMessenger.class);

	/** maxAttempts <= 0 : sans limite. */
	public record RetryPolicy(int maxAttempts, Duration initialBackoff, Duration maxBackoff) {
	}

	private final PeerClient client;
	private final Executor executor;
	private final RetryPolicy requestPolicy;
	private final RetryPolicy releasePolicy;
	private final RetryPolicy tokenPolicy;

	private final AtomicLong retries = new AtomicLong();
	private final AtomicLong abandoned = new AtomicLong();
	private final Map<Integer, Instant> lastFailure = new ConcurrentHashMap<>();
	private volatile boolean closed;

	public PeerMessenger(PeerClient client, Executor executor,
			RetryPolicy requestPolicy, RetryPolicy releasePolicy, RetryPolicy tokenPolicy) {
		this.client = client;
		this.executor = executor;
		this.requestPolicy = requestPolicy;
		this.releasePolicy = releasePolicy;
		this.tokenPolicy = tokenPolicy;
	}

	public void sendRequest(int to, RequestMessage message) {
		submit("REQUEST", to, () -> client.sendRequest(to, message), requestPolicy, null);
	}

	public void sendRelease(int to, ReleaseMessage message) {
		submit("RELEASE", to, () -> client.sendRelease(to, message), releasePolicy, null);
	}

	/** @param onDelivered appele apres la confirmation (reponse 200) du destinataire */
	public void sendToken(int to, TokenMessage message, Runnable onDelivered) {
		submit("TOKEN F" + message.fork(), to, () -> client.sendToken(to, message), tokenPolicy, onDelivered);
	}

	private void submit(String kind, int to, Runnable send, RetryPolicy policy, Runnable onDelivered) {
		executor.execute(() -> deliver(kind, to, send, policy, onDelivered));
	}

	private void deliver(String kind, int to, Runnable send, RetryPolicy policy, Runnable onDelivered) {
		Duration backoff = policy.initialBackoff();
		for (int attempt = 1; !closed; attempt++) {
			try {
				send.run();
				lastFailure.remove(to);
				if (onDelivered != null) {
					onDelivered.run();
				}
				return;
			} catch (PeerUnavailableException e) {
				lastFailure.put(to, Instant.now());
				if (policy.maxAttempts() > 0 && attempt >= policy.maxAttempts()) {
					abandoned.incrementAndGet();
					log.warn("{} vers P{} abandonne apres {} essais : {}", kind, to, attempt, e.getMessage());
					return;
				}
				retries.incrementAndGet();
				if (attempt == 1 || attempt % 10 == 0) {
					log.info("{} vers P{} : echec ({}), essai {} dans {} ms",
							kind, to, e.getMessage(), attempt + 1, backoff.toMillis());
				}
				if (!sleep(withJitter(backoff))) {
					return;
				}
				backoff = min(backoff.multipliedBy(2), policy.maxBackoff());
			} catch (RuntimeException e) {
				// Erreur non transitoire (message refuse par le pair) : retransmettre ne servirait a rien
				log.error("{} vers P{} refuse, non retransmis : {}", kind, to, e.toString());
				return;
			}
		}
	}

	/** +/- 20 % : evite que tous les philosophes retransmettent au meme instant. */
	private static Duration withJitter(Duration d) {
		long ms = d.toMillis();
		if (ms <= 1) {
			return d;
		}
		long delta = ms / 5;
		return Duration.ofMillis(ms - delta + ThreadLocalRandom.current().nextLong(2 * delta + 1));
	}

	private static Duration min(Duration a, Duration b) {
		return a.compareTo(b) <= 0 ? a : b;
	}

	private static boolean sleep(Duration d) {
		try {
			Thread.sleep(d);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/** Nombre total de retransmissions (metrique). */
	public long retries() {
		return retries.get();
	}

	public long abandoned() {
		return abandoned.get();
	}

	/** Pairs dont le dernier envoi a echoue, avec l'heure de l'echec. */
	public Map<Integer, Instant> unreachablePeers() {
		return Map.copyOf(lastFailure);
	}

	@Override
	public void close() {
		closed = true;
		if (executor instanceof AutoCloseable c) {
			try {
				c.close();
			} catch (Exception e) {
				log.debug("fermeture de l'executor : {}", e.toString());
			}
		}
	}
}
