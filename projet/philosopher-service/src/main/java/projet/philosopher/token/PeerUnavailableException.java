package projet.philosopher.token;

/** Le message n'a pas pu etre remis (pair inconnu, injoignable ou timeout). */
public class PeerUnavailableException extends RuntimeException {

	public PeerUnavailableException(String message) {
		super(message);
	}

	public PeerUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}
}
