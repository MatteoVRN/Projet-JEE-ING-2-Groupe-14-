package projet.philosopher.token;

import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;

/**
 * Envoi d'UN message a UN pair, en une seule tentative.
 * Les retransmissions sont gerees au-dessus, par PeerMessenger.
 * En production : HTTP. En test : un mock Mockito ou un reseau en memoire.
 *
 * @throws PeerUnavailableException si le pair est inconnu, injoignable, ou trop lent
 */
public interface PeerClient {

	void sendRequest(int to, RequestMessage message);

	void sendRelease(int to, ReleaseMessage message);

	void sendToken(int to, TokenMessage message);
}
