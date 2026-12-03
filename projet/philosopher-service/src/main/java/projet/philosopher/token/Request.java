package projet.philosopher.token;

import java.util.Comparator;

/**
 * Demande des deux fourchettes par un philosophe affame.
 *
 * Priorite : la demande au plus petit couple (ts, philosopher) passe en
 * premier. ts est l'horloge de Lamport au moment de la demande ; a egalite
 * d'horloge, le plus petit id gagne. C'est un ORDRE TOTAL : deux demandes
 * differentes ne sont jamais ex aequo, tous les philosophes les classent de
 * la meme facon.
 *
 * @param philosopher id du demandeur (il veut les fourchettes philosopher et philosopher+1 mod N)
 * @param ts          horloge de Lamport de la demande
 * @param reqId       identifiant unique (UUID) : sert a ignorer les doublons dus aux retransmissions
 */
public record Request(int philosopher, long ts, String reqId) implements Comparable<Request> {

	static final Comparator<Request> PRIORITY = Comparator
			.comparingLong(Request::ts)
			.thenComparingInt(Request::philosopher)
			.thenComparing(Request::reqId);

	@Override
	public int compareTo(Request other) {
		return PRIORITY.compare(this, other);
	}

	/** Cette demande a-t-elle besoin de la fourchette fork ? */
	public boolean needs(int fork, int count) {
		return fork == philosopher || fork == (philosopher + 1) % count;
	}
}
