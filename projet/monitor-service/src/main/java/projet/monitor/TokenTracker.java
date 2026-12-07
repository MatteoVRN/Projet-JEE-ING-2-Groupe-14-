package projet.monitor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import projet.common.TokenEvent;

/**
 * Partie 4.3 : suivi des jetons a partir des evenements TOKEN SENT / RECEIVED.
 *
 * On ne se fie pas a l'ordre d'arrivee : SENT est publie par l'emetteur et
 * RECEIVED par le destinataire, deux producteurs differents dont les messages
 * peuvent arriver dans n'importe quel ordre. On s'appuie sur le numero de
 * sequence, incremente a chaque transfert :
 * - le detenteur d'un jeton est celui qui a RECU le plus grand numero ;
 * - le jeton est "en transit" si un SENT porte un numero plus grand que le dernier RECEIVED ;
 * - un meme (fourchette, seq) RECU DEUX FOIS = jeton DUPLIQUE.
 *
 * Attention : un numero plus petit que le maximum deja vu n'est PAS un doublon.
 * Les RECEIVED d'une meme fourchette sont publies par des philosophes differents,
 * de facon asynchrone : un envoi lent peut faire arriver seq=4 apres seq=5. Comparer
 * au maximum deja vu comptait ces inversions comme des doublons (mesure reelle :
 * 25 faux doublons pour 349 transferts, alors qu'aucun jeton n'avait ete duplique).
 * On memorise donc les numeros deja vus, et seule une vraie repetition compte.
 *
 * Etat initial suppose : le jeton de la fourchette i chez le philosophe i, numero 0.
 */
@Component
public class TokenTracker {

	public record TokenView(int fork, int holder, long seq, boolean inTransit, Integer transitTo) {
	}

	public record Duplicate(int fork, long seq, int firstHolder, int secondHolder, Instant wallTime) {
	}

	private static final class Token {
		int holder;
		long receivedSeq;
		long sentSeq;
		int sentTo = -1;
		/** Numeros deja recus pour cette fourchette : seq -> premier destinataire. */
		final Map<Long, Integer> seenReceived = new HashMap<>();
	}

	private final int count;
	private final Map<Integer, Token> tokens = new TreeMap<>();
	private final List<Duplicate> duplicates = new ArrayList<>();
	private long events;

	public TokenTracker(@Value("${monitor.philosopher-count:5}") int count) {
		this.count = count;
		reset();
	}

	public synchronized void reset() {
		tokens.clear();
		duplicates.clear();
		events = 0;
		for (int f = 0; f < count; f++) {
			Token t = new Token();
			t.holder = f;
			tokens.put(f, t);
		}
	}

	public synchronized void add(TokenEvent e) {
		Token t = tokens.get(e.forkId());
		if (t == null) {
			return; // fourchette inconnue (mauvais nombre de philosophes configure)
		}
		events++;
		switch (e.type()) {
			case SENT -> {
				if (e.seq() > t.sentSeq) {
					t.sentSeq = e.seq();
					t.sentTo = e.to();
				}
			}
			case RECEIVED -> {
				Integer first = t.seenReceived.putIfAbsent(e.seq(), e.to());
				if (first != null) {
					// Ce numero a deja ete recu : le jeton existe en deux exemplaires.
					duplicates.add(new Duplicate(e.forkId(), e.seq(), first, e.to(), e.wallTime()));
				} else if (e.seq() > t.receivedSeq) {
					t.receivedSeq = e.seq();
					t.holder = e.to();
				}
				// Sinon : numero jamais vu mais inferieur au maximum, donc publie en retard.
				// Le detenteur reste celui du plus grand numero : rien a faire.
			}
		}
	}

	/** Un jeton par fourchette, chacun chez un seul philosophe (ou en transit). */
	public synchronized List<TokenView> tokens() {
		List<TokenView> view = new ArrayList<>();
		tokens.forEach((fork, t) -> {
			boolean transit = t.sentSeq > t.receivedSeq;
			view.add(new TokenView(fork, t.holder, t.receivedSeq, transit, transit ? t.sentTo : null));
		});
		return view;
	}

	public synchronized List<Duplicate> duplicates() {
		return List.copyOf(duplicates);
	}

	public synchronized long eventCount() {
		return events;
	}
}
