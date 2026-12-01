package projet.philosopher;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration d'un philosophe, lue depuis les proprietes "philosopher.*".
 *
 * Convention des fourchettes : le philosophe i a la fourchette i a sa gauche
 * et la fourchette (i + 1) mod N a sa droite.
 */
@ConfigurationProperties("philosopher")
public record PhilosopherProperties(
		int id,
		int count,
		Duration thinkMin,
		Duration thinkMax,
		Duration eatDuration) {

	public PhilosopherProperties {
		if (count < 2) {
			throw new IllegalArgumentException("philosopher.count doit etre >= 2");
		}
		if (id < 0 || id >= count) {
			throw new IllegalArgumentException("philosopher.id doit etre dans [0, " + (count - 1) + "]");
		}
		if (thinkMin.compareTo(thinkMax) > 0) {
			throw new IllegalArgumentException("think-min doit etre <= think-max");
		}
	}

	public int leftFork() {
		return id;
	}

	public int rightFork() {
		return (id + 1) % count;
	}
}
