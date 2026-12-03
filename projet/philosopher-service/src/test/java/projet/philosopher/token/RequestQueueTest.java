package projet.philosopher.token;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RequestQueueTest {

	private final RequestQueue queue = new RequestQueue();

	@Test
	void trieParHorlogePuisParId() {
		queue.add(new Request(3, 7, "a"));
		queue.add(new Request(1, 9, "b"));
		queue.add(new Request(0, 7, "c"));

		assertThat(queue.snapshot()).extracting(Request::philosopher).containsExactly(0, 3, 1);
	}

	@Test
	void ignoreLesDoublonsDUneRetransmission() {
		assertThat(queue.add(new Request(1, 5, "x"))).isTrue();
		assertThat(queue.add(new Request(1, 5, "x"))).isFalse();
		assertThat(queue.size()).isEqualTo(1);
	}

	@Test
	void completeRetireLaDemande() {
		queue.add(new Request(1, 5, "x"));
		queue.complete("x");
		assertThat(queue.size()).isZero();
	}

	@Test
	void unReleaseArriveAvantLeRequestEmpecheLaDemandeDeRevivre() {
		queue.complete("x");                                     // RELEASE arrive d'abord
		assertThat(queue.add(new Request(1, 5, "x"))).isFalse(); // REQUEST retarde : ignore
		assertThat(queue.size()).isZero();
	}

	@Test
	void bestRendLaPlusPrioritaireParmiCellesQuiBesoinDeLaFourchette() {
		queue.add(new Request(0, 1, "p0"));  // veut F0, F1
		queue.add(new Request(2, 2, "p2"));  // veut F2, F3
		queue.add(new Request(1, 3, "p1"));  // veut F1, F2

		assertThat(queue.best(r -> r.needs(2, 5))).map(Request::philosopher).contains(2);
		assertThat(queue.best(r -> r.needs(1, 5))).map(Request::philosopher).contains(0);
		assertThat(queue.best(r -> r.needs(4, 5))).isEmpty();
	}

	@Test
	void besoinsDuDernierPhilosophe() {
		Request p4 = new Request(4, 1, "p4");
		assertThat(p4.needs(4, 5)).isTrue();
		assertThat(p4.needs(0, 5)).isTrue();
		assertThat(p4.needs(3, 5)).isFalse();
	}
}
