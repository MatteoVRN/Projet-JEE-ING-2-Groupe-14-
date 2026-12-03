package projet.philosopher.supervisor;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param url               adresse du superviseur
 * @param retryDelay        attente avant de redemander une fourchette refusee
 * @param pauseBetweenForks pause entre la fourchette de gauche et celle de droite
 *                          (strategie naive) : 0 en usage normal, elargie en test
 *                          pour rendre l'interblocage reproductible
 * @param connectTimeout    timeout de connexion HTTP
 * @param readTimeout       timeout de lecture HTTP
 */
@ConfigurationProperties("philosopher.supervisor")
public record SupervisorProperties(
		@DefaultValue("http://localhost:8060") URI url,
		@DefaultValue("50ms") Duration retryDelay,
		@DefaultValue("0ms") Duration pauseBetweenForks,
		@DefaultValue("500ms") Duration connectTimeout,
		@DefaultValue("2s") Duration readTimeout) {
}
