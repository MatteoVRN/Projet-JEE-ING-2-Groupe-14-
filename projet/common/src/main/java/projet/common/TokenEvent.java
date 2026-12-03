package projet.common;

import java.time.Instant;

/**
 * Evenement du protocole a jetons (partie 3.3), publie sur Kafka pour que le
 * moniteur verifie l'unicite des jetons.
 *
 * La cle Kafka est forkId : tous les evenements d'un meme jeton vont dans la
 * meme partition et restent ordonnes ENTRE EUX (meme s'ils viennent de
 * philosophes differents, l'ordre d'envoi a Kafka n'est pas garanti : le
 * moniteur s'appuie donc sur le numero de sequence, pas sur l'ordre d'arrivee).
 *
 * @param forkId   fourchette dont c'est le jeton
 * @param type     SENT (cede par from) ou RECEIVED (recu par to)
 * @param from     philosophe qui cede le jeton
 * @param to       philosophe qui le recoit
 * @param seq      numero de sequence du jeton, incremente a chaque transfert
 * @param clock    horloge de Lamport du philosophe qui publie
 * @param wallTime heure de publication
 */
public record TokenEvent(int forkId, Type type, int from, int to, long seq, long clock, Instant wallTime) {

	public static final String TOPIC = "token-events";

	public enum Type {
		SENT,
		RECEIVED
	}
}
