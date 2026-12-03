package projet.philosopher.token;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration du protocole a jetons (profil token).
 *
 * @param peers               adresses des philosophes, indexees par id. Vide (defaut) :
 *                            les adresses viennent d'Eureka. Remplie : liste statique
 *                            (tests, deploiement sans Eureka).
 * @param rebroadcastInterval un philosophe affame rediffuse sa demande a cet intervalle
 * @param connectTimeout      timeout de connexion HTTP vers un pair
 * @param readTimeout         timeout de lecture HTTP vers un pair
 * @param requestAttempts     essais pour un REQUEST
 * @param releaseAttempts     essais pour un RELEASE
 * @param initialBackoff      premier delai avant retransmission (double a chaque echec)
 * @param maxBackoff          delai maximal entre deux retransmissions
 */
@ConfigurationProperties("philosopher.token")
public record TokenProperties(
		@DefaultValue({}) List<URI> peers,
		@DefaultValue("2s") Duration rebroadcastInterval,
		@DefaultValue("300ms") Duration connectTimeout,
		@DefaultValue("1s") Duration readTimeout,
		@DefaultValue("5") int requestAttempts,
		@DefaultValue("20") int releaseAttempts,
		@DefaultValue("50ms") Duration initialBackoff,
		@DefaultValue("2s") Duration maxBackoff) {
}
