package projet.philosopher.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import projet.common.LamportClock;
import projet.common.TokenEvent;
import projet.philosopher.token.PeerMessages.ReleaseMessage;
import projet.philosopher.token.PeerMessages.RequestMessage;
import projet.philosopher.token.PeerMessages.TokenMessage;
import projet.philosopher.token.PeerMessenger.RetryPolicy;

/**
 * Decision garder / ceder, sans reseau : Mockito remplace PeerClient et les
 * envois sont faits immediatement sur le thread du test (executor direct).
 */
class TokenManagerTest {

	private static final int N = 5;

	private final PeerClient peers = mock(PeerClient.class);
	private final List<TokenEvent> tokenEvents = new CopyOnWriteArrayList<>();

	private TokenManager manager(int id) {
		RetryPolicy policy = new RetryPolicy(3, Duration.ofMillis(1), Duration.ofMillis(2));
		PeerMessenger messenger = new PeerMessenger(peers, Runnable::run, policy, policy,
				new RetryPolicy(0, Duration.ofMillis(1), Duration.ofMillis(2)));
		return new TokenManager(id, N, new LamportClock(), messenger, tokenEvents::add, Duration.ofSeconds(5));
	}

	@Test
	void auDepartLePhilosopheDetientLeJetonDeSaFourchetteDeGauche() {
		assertThat(manager(2).state().held()).containsExactly(2);
	}

	@Test
	void unPhilosopheQuiPenseCedeSonJetonAuDemandeur() {
		TokenManager p2 = manager(2);

		p2.onRequest(new RequestMessage(1, 4, "r1")); // P1 veut F1 et F2

		verify(peers).sendToken(eq(1), argThat(t -> t.fork() == 2 && t.from() == 2 && t.to() == 1 && t.seq() == 1));
		assertThat(p2.state().held()).isEmpty();
		assertThat(tokenEvents).extracting(TokenEvent::type).containsExactly(TokenEvent.Type.SENT);
	}

	@Test
	void unDemandeurQuiNaPasBesoinDuJetonNeLeRecoitPas() {
		TokenManager p2 = manager(2);

		p2.onRequest(new RequestMessage(4, 1, "r4")); // P4 veut F4 et F0

		verify(peers, never()).sendToken(anyInt(), any());
		assertThat(p2.state().held()).containsExactly(2);
	}

	@Test
	void entreDeuxDemandeursLePlusPetitTsGagne() {
		TokenManager p0 = manager(0);
		p0.onRequest(new RequestMessage(1, 9, "r1")); // P1 veut F1 F2 : (9, 1)
		p0.onRequest(new RequestMessage(2, 8, "r2")); // P2 veut F2 F3 : (8, 2)

		p0.onToken(new TokenMessage(2, 3, 0, 1, 1, null));  // P0 recoit le jeton de F2

		verify(peers).sendToken(eq(2), argThat(m -> m.fork() == 2));
		verify(peers, never()).sendToken(eq(1), any());
	}

	@Test
	void aEgaliteDHorlogeLePlusPetitIdGagne() {
		TokenManager p0 = manager(0);
		p0.onRequest(new RequestMessage(2, 7, "r2"));
		p0.onRequest(new RequestMessage(1, 7, "r1"));

		p0.onToken(new TokenMessage(2, 3, 0, 1, 1, null));

		verify(peers).sendToken(eq(1), argThat(m -> m.fork() == 2));
		verify(peers, never()).sendToken(eq(2), any());
	}

	@Test
	void aLaFinDuRepasIlCedeChaqueJetonDemande() throws Exception {
		TokenManager p2 = manager(2);
		// Pour bloquer la cession pendant qu'on empile les demandes, P2 mange
		p2.onToken(new TokenMessage(3, 3, 2, 1, 1, null));
		Thread t = Thread.ofPlatform().start(() -> {
			try {
				p2.acquire();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		t.join(2000);
		assertThat(p2.state().eating()).isTrue();

		p2.onRequest(new RequestMessage(1, 50, "r1")); // P1 : (50, 1), veut F1 F2
		p2.onRequest(new RequestMessage(3, 40, "r3")); // P3 : (40, 3), veut F3 F4
		p2.release();

		// F2 -> P1 (seul a la vouloir), F3 -> P3 (seul a la vouloir)
		verify(peers).sendToken(eq(1), argThat(m -> m.fork() == 2));
		verify(peers).sendToken(eq(3), argThat(m -> m.fork() == 3));
	}

	@Test
	void unPhilosopheAffamePlusPrioritaireGardeSonJeton() throws Exception {
		TokenManager p2 = manager(2);
		Thread t = Thread.ofPlatform().start(() -> {
			try {
				p2.acquire(); // demande avec ts = 1, il lui manque F3
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		await().until(() -> p2.state().hungry());

		p2.onRequest(new RequestMessage(1, 100, "r1")); // moins prioritaire : (100, 1) > (1, 2)

		verify(peers, never()).sendToken(anyInt(), any());
		assertThat(p2.state().held()).containsExactly(2);
		t.interrupt();
	}

	@Test
	void unPhilosopheAffameMoinsPrioritaireCedeSonJeton() throws Exception {
		TokenManager p2 = manager(2);
		p2.onRequest(new RequestMessage(3, 50, "r3")); // horloge de P2 avancee a 51
		Thread t = Thread.ofPlatform().start(() -> {
			try {
				p2.acquire(); // demande avec ts > 51
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		await().until(() -> p2.state().hungry());

		p2.onRequest(new RequestMessage(1, 3, "r1")); // plus prioritaire

		await().untilAsserted(() -> verify(peers).sendToken(eq(1), argThat(m -> m.fork() == 2)));
		t.interrupt();
	}

	@Test
	void acquireRendLaMainQuandLesDeuxJetonsSontLa() throws Exception {
		TokenManager p2 = manager(2);
		Thread t = Thread.ofPlatform().start(() -> {
			try {
				p2.acquire();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		await().until(() -> p2.state().hungry());
		verify(peers, times(4)).sendRequest(anyInt(), any()); // diffusee aux 4 autres

		p2.onToken(new TokenMessage(3, 3, 2, 1, 1, null));

		t.join(2000);
		assertThat(t.isAlive()).isFalse();
		assertThat(p2.state().eating()).isTrue();
		assertThat(p2.state().held()).containsExactly(2, 3);

		p2.release();
		verify(peers, times(4)).sendRelease(anyInt(), any(ReleaseMessage.class));
	}

	@Test
	void unJetonRecuDeuxFoisNestCompteQuUneFois() {
		TokenManager p2 = manager(2);
		TokenMessage f3 = new TokenMessage(3, 3, 2, 1, 1, null);

		p2.onToken(f3);
		p2.onToken(f3); // retransmission : P3 n'a pas recu notre 200

		assertThat(p2.state().held()).containsExactly(2, 3);
		assertThat(p2.state().duplicatesIgnored()).isEqualTo(1);
		assertThat(tokenEvents).hasSize(1);
	}

	@Test
	void unVieuxJetonNeFaitPasRevenirUneFourchetteCedee() {
		TokenManager p2 = manager(2);
		p2.onRequest(new RequestMessage(1, 4, "r1")); // F2 part chez P1 avec seq=1

		p2.onToken(new TokenMessage(2, 3, 2, 1, 1, null)); // un jeton F2 seq=1 : deja vu

		assertThat(p2.state().held()).isEmpty();
	}

	@Test
	void leJetonResteEnTransitJusquALaConfirmation() {
		doThrow(new PeerUnavailableException("timeout"))
				.doThrow(new PeerUnavailableException("timeout"))
				.doNothing()
				.when(peers).sendToken(eq(1), any());
		TokenManager p2 = manager(2);

		p2.onRequest(new RequestMessage(1, 4, "r1"));

		// meme jeton, meme numero de sequence a chaque essai : le destinataire dedoublonne
		verify(peers, times(3)).sendToken(eq(1), argThat(m -> m.fork() == 2 && m.seq() == 1));
		assertThat(p2.state().inTransit()).isEmpty();
		assertThat(p2.state().retries()).isEqualTo(2);
	}

	@Test
	void uneDemandeTermineeNeRecoitPlusDeJeton() {
		TokenManager p2 = manager(2);
		p2.onRelease(new ReleaseMessage(1, 3, "r1")); // RELEASE arrive avant le REQUEST
		p2.onRequest(new RequestMessage(1, 2, "r1"));

		verify(peers, never()).sendToken(anyInt(), any());
	}

	@Test
	void unJetonPourUneDemandeTermineeDeclencheUnReleaseVersLEmetteur() {
		TokenManager p2 = manager(2);
		// P3 a manque notre RELEASE de "vieille-demande" et nous cede F3 pour elle
		p2.onToken(new TokenMessage(3, 3, 2, 1, 1, "vieille-demande"));

		verify(peers).sendRelease(eq(3), argThat(m -> m.reqId().equals("vieille-demande") && m.from() == 2));
		assertThat(p2.state().staleRepairs()).isEqualTo(1);
		assertThat(p2.state().held()).containsExactly(2, 3); // le jeton n'est pas perdu pour autant
	}

	@Test
	void refuseLesMessagesDUnPhilosopheInconnu() {
		TokenManager p2 = manager(2);

		assertThatThrownBy(() -> p2.onRequest(new RequestMessage(9, 1, "x")))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> p2.onToken(new TokenMessage(7, 1, 2, 1, 1, null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> p2.onRequest(new RequestMessage(2, 1, "moi-meme")))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void interrompuPendantLAttenteIlRetireSaDemande() throws Exception {
		TokenManager p2 = manager(2);
		Thread t = Thread.ofPlatform().start(() -> {
			try {
				p2.acquire();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		await().until(() -> p2.state().hungry());

		t.interrupt();
		t.join(2000);

		assertThat(p2.state().hungry()).isFalse();
		assertThat(p2.state().queue()).isEmpty();
		verify(peers, times(4)).sendRelease(anyInt(), any());
	}
}
