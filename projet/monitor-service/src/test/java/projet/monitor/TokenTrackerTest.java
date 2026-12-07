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
	void deuxReceivedArrivesDansLeDesordreNeSontPasUnDoublon() {
		// P1 recoit seq=4 puis cede a P2 qui recoit seq=5, mais les deux philosophes
		// publient sur Kafka de facon asynchrone : l'envoi de P1 peut arriver en dernier.
		tracker.add(ev(2, Type.RECEIVED, 3, 2, 5));
		tracker.add(ev(2, Type.RECEIVED, 2, 1, 4)); // numero plus petit, jamais vu : en retard

		assertThat(tracker.duplicates()).isEmpty();
		// le detenteur reste celui du plus grand numero
		assertThat(tracker.tokens().get(2).holder()).isEqualTo(2);
		assertThat(tracker.tokens().get(2).seq()).isEqualTo(5);
	}

	@Test
	void unNumeroEnRetardRepeteResteUnDoublon() {
		tracker.add(ev(2, Type.RECEIVED, 2, 1, 4));
		tracker.add(ev(2, Type.RECEIVED, 1, 2, 5));
		tracker.add(ev(2, Type.RECEIVED, 2, 3, 4)); // seq=4 deja recu par P1 : vrai doublon

		assertThat(tracker.duplicates()).singleElement().satisfies(d -> {
			assertThat(d.seq()).isEqualTo(4);
			assertThat(d.firstHolder()).isEqualTo(1);
			assertThat(d.secondHolder()).isEqualTo(3);
		});
		assertThat(tracker.tokens().get(2).holder()).isEqualTo(2);
	}

	@Test
	void unTransfertCompletEnDesordreNeCreePasDeDoublon() {
		// une sequence complete de transferts, publiee dans un ordre quelconque
		for (long seq : new long[] { 3, 1, 5, 2, 4 }) {
			tracker.add(ev(0, Type.RECEIVED, (int) ((seq - 1) % 5), (int) (seq % 5), seq));
		}

		assertThat(tracker.duplicates()).isEmpty();
		assertThat(tracker.tokens().get(0).seq()).isEqualTo(5);
	}

	@Test
	void resetRevientALEtatInitial() {
		tracker.add(ev(2, Type.RECEIVED, 2, 1, 1));
		tracker.reset();

		assertThat(tracker.tokens().get(2).holder()).isEqualTo(2);
		assertThat(tracker.eventCount()).isZero();
	}
}
