package projet.supervisor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import projet.supervisor.registry.ForkRegistry;
import projet.supervisor.registry.LockedForkRegistry;
import projet.supervisor.registry.NaiveForkRegistry;
import projet.supervisor.registry.PerForkLockRegistry;

@Configuration
public class RegistryConfig {

	private static final Logger log = LoggerFactory.getLogger(RegistryConfig.class);

	@Bean
	ForkRegistry forkRegistry(SupervisorProperties props) {
		ForkRegistry registry = switch (props.registry()) {
			case "naive" -> new NaiveForkRegistry(props.forkCount(), props.raceWindow());
			case "locked" -> new LockedForkRegistry(props.forkCount(), props.raceWindow());
			case "per-fork" -> new PerForkLockRegistry(props.forkCount(), props.raceWindow());
			default -> throw new IllegalArgumentException(
					"supervisor.registry inconnu : " + props.registry() + " (naive, locked ou per-fork)");
		};
		log.info("Registre des fourchettes : {} ({} fourchettes, fenetre de course {})",
				props.registry(), props.forkCount(), props.raceWindow());
		return registry;
	}
}
