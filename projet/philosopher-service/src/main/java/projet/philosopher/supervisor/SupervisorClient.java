package projet.philosopher.supervisor;

/**
 * Acces au superviseur des fourchettes (parties 2, 3.1 et 3.2).
 * Interface : en production c'est HTTP, en test un faux superviseur en memoire.
 * Toute methode peut lever une RestClientException si le superviseur est injoignable.
 */
public interface SupervisorClient {

	boolean isFree(int fork);

	boolean acquire(int fork, int philosopher);

	boolean release(int fork, int philosopher);

	boolean acquirePair(int philosopher);

	void releasePair(int philosopher);
}
