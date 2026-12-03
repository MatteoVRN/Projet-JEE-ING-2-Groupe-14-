package projet.monitor;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import projet.common.TokenEvent;
import projet.common.TokenEvent.Type;

class TokenTrackerTest {

	private final TokenTracker tracker = new TokenTracker(5);

	private static TokenEvent ev(int fork, Type type, int from, int to, long seq) {
		return new TokenEvent(fork, type, from, to, seq, 0, Instant.now());
	}

	@Test
	void auDepartChaqueJetonEstChezSonPhilosophe() {
		assertThat(tracker.tokens()).hasSize(5)
				.allSatisfy(t -> assertThat(t.holder()).isEqualTo(t.fork()))
				.noneMatch(TokenTracker.TokenView::inTransit);
	}

	@Test
	void unTransfertCompletChangeLeDetenteur() {
		tracker.add(ev(2, Type.SENT, 2, 1, 1));
		assertThat(tracker.tokens().get(2).inTransit()).isTrue();
		assertThat(tracker.tokens().get(2).transitTo()).isEqualTo(1);

		tracker.add(ev(2, Type.RECEIVED, 2, 1, 1));
		assertThat(tracker.tokens().get(2).holder()).isEqualTo(1);
		assertThat(tracker.tokens().get(2).inTransit()).isFalse();
	}

	@Test
	void receivedAvantSentEstAccepte() {
		// deux producteurs differents : l'ordre d'arrivee n'est pas garanti
		tracker.add(ev(2, Type.RECEIVED, 2, 1, 1));
		tracker.add(ev(2, Type.SENT, 2, 1, 1));

		assertThat(tracker.tokens().get(2).holder()).isEqualTo(1);
		assertThat(tracker.tokens().get(2).inTransit()).isFalse();
		assertThat(tracker.duplicates()).isEmpty();
	}

	@Test
	void detecteUnJetonRecuDeuxFois() {
		tracker.add(ev(2, Type.RECEIVED, 2, 1, 1));
		tracker.add(ev(2, Type.RECEIVED, 2, 3, 1)); // meme numero, autre philosophe : doublon

		assertThat(tracker.duplicates()).singleElement().satisfies(d -> {
			assertThat(d.fork()).isEqualTo(2);
			assertThat(d.firstHolder()).isEqualTo(1);
			assertThat(d.secondHolder()).isEqualTo(3);
		});
	}

	@Test
	void resetRevientALEtatInitial() {
		tracker.add(ev(2, Type.RECEIVED, 2, 1, 1));
		tracker.reset();

		assertThat(tracker.tokens().get(2).holder()).isEqualTo(2);
		assertThat(tracker.eventCount()).isZero();
	}
}
