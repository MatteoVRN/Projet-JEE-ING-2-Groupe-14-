package projet.supervisor;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param forkCount  nombre de fourchettes autour de la table
 * @param registry   naive, locked ou per-fork
 * @param raceWindow pause entre la verification et la reservation (elargit la fenetre de course)
 */
@ConfigurationProperties("supervisor")
public record SupervisorProperties(
		@DefaultValue("5") int forkCount,
		@DefaultValue("naive") String registry,
		@DefaultValue("0ms") Duration raceWindow) {
}
