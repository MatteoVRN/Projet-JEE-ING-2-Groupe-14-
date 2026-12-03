package projet.philosopher.token;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import projet.common.LamportClock;
import projet.common.TokenEvent;
import projet.philosopher.events.TokenEventPublisher;
import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;

/**
 * Partie 3.3 : protocole distribue par jetons, sans superviseur.
 * La specification complete est dans docs/protocole.md.
 *
 * Resume :
 * - il y a un jeton par fourchette ; au depart, le philosophe i detient le jeton de la fourchette i ;
 * - le philosophe i mange quand il detient les jetons de ses fourchettes i et (i+1) mod N ;
 * - un philosophe affame diffuse REQUEST(id, ts, reqId) a TOUS les pairs ;
 * - chaque philosophe range les demandes connues dans une file triee par (ts, id) ;
 * - REGLE DE TRANSFERT : un detenteur qui ne mange pas cede chaque jeton a la
 *   demande la plus prioritaire qui en a besoin ; s'il mange, il garde tout et
 *   reevalue a la fin du repas ; s'il est lui-meme la demande la plus prioritaire,
 *   il garde le jeton ;
 * - fin du repas : RELEASE(reqId) diffuse a tous, puis reevaluation.
 *
 * Concurrence : tout l'etat est protege par UN verrou (la "section critique de
 * la partie 3.2, transposee dans chaque philosophe"). La decision garder/ceder
 * est prise sous ce verrou ; les envois reseau partent APRES l'avoir relache
 * (jamais d'appel reseau en tenant le verrou : pas d'interblocage entre deux
 * philosophes qui s'enverraient des messages en meme temps).
 */
public class TokenManager {

	private static final Logger log = LoggerFactory.getLogger(TokenManager.class);

	private final int id;
	private final int count;
	private final int left;
	private final int right;
	private final LamportClock clock;
	private final PeerMessenger messenger;
	private final TokenEventPublisher events;
	private final Duration rebroadcastInterval;

	private final ReentrantLock lock = new ReentrantLock();
	private final Condition changed = lock.newCondition();

	// ---- etat protege par lock ----
	/** Jetons detenus : fourchette -> numero de sequence. */
	private final Map<Integer, Long> held = new TreeMap<>();
	/** Plus grand numero de sequence vu pour chaque fourchette (detection des doublons). */
	private final Map<Integer, Long> lastSeq = new HashMap<>();
	/** Jetons cedes dont le destinataire n'a pas encore confirme la reception. */
	private final Map<Integer, TokenMessage> inTransit = new TreeMap<>();
	private final RequestQueue queue = new RequestQueue();
	private Request myRequest;
	private boolean eating;
	private Instant hungrySince;
	private long tokensSent;
	private long tokensReceived;
	private long duplicatesIgnored;
	private long staleRepairs;

	public TokenManager(int id, int count, LamportClock clock, PeerMessenger messenger,
			TokenEventPublisher events, Duration rebroadcastInterval) {
		if (id < 0 || id >= count) {
			throw new IllegalArgumentException("id hors de [0, " + count + ")");
		}
		this.id = id;
		this.count = count;
		this.left = id;
		this.right = (id + 1) % count;
		this.clock = clock;
		this.messenger = messenger;
		this.events = events;
		this.rebroadcastInterval = rebroadcastInterval;
		// Etat initial : chaque philosophe detient le jeton de sa fourchette de gauche
		held.put(id, 0L);
		lastSeq.put(id, 0L);
	}

	// =====================================================================
	// Cote boucle du philosophe
	// =====================================================================

	/** Bloque jusqu'a detenir les deux jetons. */
	public void acquire() throws InterruptedException {
		List<Runnable> out = new ArrayList<>();
		lock.lock();
		try {
			if (myRequest != null) {
				throw new IllegalStateException("une demande est deja en cours");
			}
			myRequest = new Request(id, clock.tick(), UUID.randomUUID().toString());
			hungrySince = Instant.now();
			queue.add(myRequest);
			log.info("[P{}] REQUEST ts={} (detient {})", id, myRequest.ts(), held.keySet());
			out.addAll(broadcastRequest(myRequest));
			out.addAll(evaluate());
		} finally {
			lock.unlock();
		}
		send(out);

		try {
			while (true) {
				out = new ArrayList<>();
				lock.lock();
				try {
					if (holdsBoth()) {
						// Invariant : hors repas, chaque jeton detenu va a la demande la plus
						// prioritaire qui en a besoin. Detenir les deux = etre prioritaire pour les deux.
						eating = true;
						return;
					}
					if (!changed.await(rebroadcastInterval.toMillis(), TimeUnit.MILLISECONDS)) {
						// Retransmission periodique : un pair qui a manque la demande
						// (demarrage tardif, message abandonne) finira par la recevoir.
						out.addAll(broadcastRequest(myRequest));
						warnIfStarving();
					}
				} finally {
					lock.unlock();
				}
				send(out);
			}
		} catch (InterruptedException e) {
			// Arret pendant l'attente : on retire la demande, les jetons restent ici
			finish(false);
			throw e;
		}
	}

	/** Fin du repas : retire la demande, previent les pairs, cede les jetons demandes. */
	public void release() {
		finish(true);
	}

	private void finish(boolean ate) {
		List<Runnable> out = new ArrayList<>();
		lock.lock();
		try {
			eating = false;
			Request done = myRequest;
			myRequest = null;
			hungrySince = null;
			if (done != null) {
				queue.complete(done.reqId());
				ReleaseMessage msg = new ReleaseMessage(id, clock.tick(), done.reqId());
				for (int p = 0; p < count; p++) {
					if (p != id) {
						int to = p;
						out.add(() -> messenger.sendRelease(to, msg));
					}
				}
				log.info("[P{}] RELEASE{}", id, ate ? "" : " (demande abandonnee)");
			}
			out.addAll(evaluate());
		} finally {
			lock.unlock();
		}
		send(out);
	}

	// =====================================================================
	// Cote reseau : appele par PeerController (threads Tomcat)
	// =====================================================================

	public void onRequest(RequestMessage m) {
		checkPeer(m.from());
		clock.update(m.ts());
		List<Runnable> out = List.of();
		lock.lock();
		try {
			if (queue.add(m.toRequest())) {
				out = evaluate();
			}
		} finally {
			lock.unlock();
		}
		send(out);
	}

	public void onRelease(ReleaseMessage m) {
		checkPeer(m.from());
		clock.update(m.ts());
		List<Runnable> out;
		lock.lock();
		try {
			queue.complete(m.reqId());
			out = evaluate();
		} finally {
			lock.unlock();
		}
		send(out);
	}

	public void onToken(TokenMessage m) {
		checkPeer(m.from());
		if (m.fork() < 0 || m.fork() >= count) {
			throw new IllegalArgumentException("fourchette inconnue : " + m.fork());
		}
		clock.update(m.ts());
		List<Runnable> out = List.of();
		lock.lock();
		try {
			long last = lastSeq.getOrDefault(m.fork(), -1L);
			if (m.seq() <= last) {
				// Retransmission d'un jeton deja recu (l'emetteur n'a pas eu notre 200) : ignore
				duplicatesIgnored++;
				log.info("[P{}] jeton F{} seq={} deja recu, ignore", id, m.fork(), m.seq());
				return;
			}
			lastSeq.put(m.fork(), m.seq());
			held.put(m.fork(), m.seq());
			tokensReceived++;
			events.publish(new TokenEvent(m.fork(), TokenEvent.Type.RECEIVED, m.from(), id, m.seq(),
					clock.tick(), Instant.now()));
			log.info("[P{}] recoit F{} de P{} (seq={})", id, m.fork(), m.from(), m.seq());
			out = new ArrayList<>();
			if (m.forReqId() != null && (myRequest == null || !myRequest.reqId().equals(m.forReqId()))) {
				// Jeton cede pour une demande que nous avons deja terminee : l'emetteur
				// n'a pas recu notre RELEASE (perdu ou abandonne). Sans reaction, il
				// continuerait a nous envoyer ses jetons et nous a les lui renvoyer.
				// On lui renvoie le RELEASE de cette demande.
				staleRepairs++;
				queue.complete(m.forReqId());
				ReleaseMessage repair = new ReleaseMessage(id, clock.tick(), m.forReqId());
				int to = m.from();
				out.add(() -> messenger.sendRelease(to, repair));
				log.info("[P{}] F{} recu pour une demande terminee : RELEASE renvoye a P{}", id, m.fork(), to);
			}
			out.addAll(evaluate());
			changed.signalAll();
		} finally {
			lock.unlock();
		}
		send(out);
	}

	// =====================================================================
	// Coeur du protocole (toujours sous le verrou)
	// =====================================================================

	/**
	 * Regle de transfert. Si on ne mange pas, chaque jeton detenu va a la
	 * demande la plus prioritaire (plus petit (ts, id)) qui en a besoin ; on le
	 * garde si cette demande est la notre ou s'il n'y en a aucune.
	 *
	 * @return les envois a faire une fois le verrou relache
	 */
	private List<Runnable> evaluate() {
		if (eating) {
			return List.of(); // on cedera a la fin du repas
		}
		List<Runnable> out = new ArrayList<>();
		for (int fork : List.copyOf(held.keySet())) {
			Optional<Request> best = queue.best(r -> r.needs(fork, count));
			if (best.isEmpty() || best.get().philosopher() == id) {
				continue;
			}
			int to = best.get().philosopher();
			long seq = held.remove(fork) + 1;
			lastSeq.put(fork, seq);
			TokenMessage msg = new TokenMessage(fork, id, to, seq, clock.tick(), best.get().reqId());
			inTransit.put(fork, msg); // on ne l'oublie qu'apres la confirmation
			tokensSent++;
			events.publish(new TokenEvent(fork, TokenEvent.Type.SENT, id, to, seq, msg.ts(), Instant.now()));
			log.info("[P{}] cede F{} a P{} (seq={}, demande ts={})", id, fork, to, seq, best.get().ts());
			out.add(() -> messenger.sendToken(to, msg, () -> delivered(msg)));
		}
		if (myRequest != null && holdsBoth()) {
			changed.signalAll();
		}
		return out;
	}

	private void delivered(TokenMessage msg) {
		lock.lock();
		try {
			inTransit.remove(msg.fork(), msg);
		} finally {
			lock.unlock();
		}
	}

	private List<Runnable> broadcastRequest(Request r) {
		RequestMessage msg = new RequestMessage(id, r.ts(), r.reqId());
		List<Runnable> out = new ArrayList<>();
		for (int p = 0; p < count; p++) {
			if (p != id) {
				int to = p;
				out.add(() -> messenger.sendRequest(to, msg));
			}
		}
		return out;
	}

	private boolean holdsBoth() {
		return held.containsKey(left) && held.containsKey(right);
	}

	private void warnIfStarving() {
		if (hungrySince != null && Duration.between(hungrySince, Instant.now()).toSeconds() >= 10) {
			Map<Integer, Instant> unreachable = messenger.unreachablePeers();
			log.warn("[P{}] affame depuis {} s, detient {} ; pairs injoignables : {}",
					id, Duration.between(hungrySince, Instant.now()).toSeconds(), held.keySet(),
					unreachable.isEmpty() ? "aucun" : unreachable.keySet());
		}
	}

	private void checkPeer(int from) {
		if (from < 0 || from >= count || from == id) {
			throw new IllegalArgumentException("philosophe inconnu : " + from);
		}
	}

	private static void send(List<Runnable> out) {
		out.forEach(Runnable::run);
	}

	// =====================================================================
	// Observation (tests, endpoint /peer/state)
	// =====================================================================

	public record State(int id, boolean hungry, boolean eating, List<Integer> held,
			List<Integer> inTransit, List<Request> queue, long tokensSent, long tokensReceived,
			long duplicatesIgnored, long staleRepairs, long retries) {
	}

	public State state() {
		lock.lock();
		try {
			return new State(id, myRequest != null, eating, List.copyOf(held.keySet()),
					List.copyOf(inTransit.keySet()), queue.snapshot(), tokensSent, tokensReceived,
					duplicatesIgnored, staleRepairs, messenger.retries());
		} finally {
			lock.unlock();
		}
	}

	public int id() {
		return id;
	}
}
