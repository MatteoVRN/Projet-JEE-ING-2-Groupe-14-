package projet.philosopher.token;

/** Les trois messages du protocole, echanges en JSON entre philosophes. */
public final class PeerMessages {

	private PeerMessages() {
	}

	/** REQUEST : "j'ai faim", diffuse a tous les pairs. */
	public record RequestMessage(int from, long ts, String reqId) {
		Request toRequest() {
			return new Request(from, ts, reqId);
		}
	}

	/** RELEASE : "j'ai fini de manger" (ou "j'abandonne ma demande"), diffuse a tous. */
	public record ReleaseMessage(int from, long ts, String reqId) {
	}

	/**
	 * TOKEN : transfert du jeton d'une fourchette, envoye au seul destinataire.
	 * seq est incremente a chaque transfert : le destinataire ignore un jeton
	 * dont il a deja vu ce numero (retransmission apres un timeout).
	 * forReqId est la demande pour laquelle le jeton est cede (null si inconnue) :
	 * si le destinataire a deja termine cette demande, c'est que l'emetteur a
	 * manque son RELEASE ; le destinataire le lui renvoie (auto-reparation).
	 */
	public record TokenMessage(int fork, int from, int to, long seq, long ts, String forReqId) {
	}
}
