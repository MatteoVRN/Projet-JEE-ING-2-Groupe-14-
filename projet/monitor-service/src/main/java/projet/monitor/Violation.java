package projet.monitor;

import java.time.Instant;

/**
 * Deux philosophes voisins (donc avec une fourchette en commun) qui ont mangé
 * en même temps entre {@code from} et {@code to}.
 *
 * @param philosopher le philosophe dont le DONE a révélé la violation
 * @param neighbour   le voisin avec qui le repas s'est chevauché
 * @param clock       horloge de Lamport du DONE de {@code philosopher}
 * @param from        début du chevauchement
 * @param to          fin du chevauchement
 */
public record Violation(int philosopher, int neighbour, long clock, Instant from, Instant to) {
}
