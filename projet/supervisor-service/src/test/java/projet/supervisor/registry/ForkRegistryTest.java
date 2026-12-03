package projet.supervisor.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Comportement de base, identique pour les trois implementations (sans concurrence). */
class ForkRegistryTest {

	static Stream<ForkRegistry> registries() {
		return Stream.of(
				new NaiveForkRegistry(5, Duration.ZERO),
				new LockedForkRegistry(5, Duration.ZERO),
				new PerForkLockRegistry(5, Duration.ZERO));
	}

	@ParameterizedTest
	@MethodSource("registries")
	void toutesLesFourchettesSontLibresAuDepart(ForkRegistry registry) {
		for (int f = 0; f < 5; f++) {
			assertThat(registry.isFree(f)).isTrue();
		}
	}

	@ParameterizedTest
	@MethodSource("registries")
	void uneFourchettePriseEstRefuseeAuxAutres(ForkRegistry registry) {
		assertThat(registry.acquire(2, 1)).isTrue();
		assertThat(registry.owner(2)).isEqualTo(1);
		assertThat(registry.acquire(2, 2)).isFalse();
		assertThat(registry.owner(2)).isEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("registries")
	void releaseRendLaFourchette(ForkRegistry registry) {
		registry.acquire(2, 1);
		assertThat(registry.release(2, 1)).isTrue();
		assertThat(registry.isFree(2)).isTrue();
	}

	@ParameterizedTest
	@MethodSource("registries")
	void acquirePairPrendLesDeuxFourchettesDuPhilosophe(ForkRegistry registry) {
		assertThat(registry.acquirePair(4)).isTrue();
		assertThat(registry.owner(4)).isEqualTo(4);
		assertThat(registry.owner(0)).isEqualTo(4); // la droite de P4 est F0
	}

	@ParameterizedTest
	@MethodSource("registries")
	void acquirePairNePrendRienSiUneDesDeuxEstPrise(ForkRegistry registry) {
		registry.acquire(1, 0);
		assertThat(registry.acquirePair(1)).isFalse(); // P1 veut F1 et F2
		assertThat(registry.isFree(2)).isTrue();       // F2 n'a pas ete prise a moitie
	}

	@ParameterizedTest
	@MethodSource("registries")
	void deuxVoisinsNePeuventPasAvoirLeursPairesEnMemeTemps(ForkRegistry registry) {
		assertThat(registry.acquirePair(1)).isTrue();
		assertThat(registry.acquirePair(2)).isFalse(); // F2 commune
		assertThat(registry.acquirePair(3)).isTrue();  // F3, F4 : pas de conflit avec P1
	}

	@ParameterizedTest
	@MethodSource("registries")
	void releasePairLibereLesDeux(ForkRegistry registry) {
		registry.acquirePair(1);
		registry.releasePair(1);
		assertThat(registry.isFree(1)).isTrue();
		assertThat(registry.isFree(2)).isTrue();
	}
}
