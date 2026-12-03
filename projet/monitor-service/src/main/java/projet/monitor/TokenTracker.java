package projet.monitor;

import java.time.Instant;
import java.util.ArrayList;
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
 * - deux RECEIVED avec le meme numero (ou un numero deja depasse) = jeton DUPLIQUE.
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
				if (e.seq() <= t.receivedSeq) {
					duplicates.add(new Duplicate(e.forkId(), e.seq(), t.holder, e.to(), e.wallTime()));
				} else {
					t.receivedSeq = e.seq();
					t.holder = e.to();
				}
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
