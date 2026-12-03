package projet.philosopher.token;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

/** Ou joindre le philosophe numero p. */
public interface PeerDirectory {

	Optional<URI> addressOf(int philosopher);

	/** Liste fixe, indexee par id (tests, ou deploiement sans annuaire). */
	static PeerDirectory fixed(List<URI> peers) {
		return p -> p >= 0 && p < peers.size() ? Optional.of(peers.get(p)) : Optional.empty();
	}

	/**
	 * Annuaire Eureka : chaque philosophe publie son id dans les metadonnees de
	 * son instance (eureka.instance.metadata-map.philosopher-id). Le client
	 * Eureka garde un cache local rafraichi toutes les 30 s : un pair qui vient
	 * de demarrer peut etre introuvable quelques secondes, les retransmissions
	 * couvrent ce cas.
	 */
	static PeerDirectory eureka(DiscoveryClient discovery, String serviceId) {
		return p -> discovery.getInstances(serviceId).stream()
				.filter(i -> String.valueOf(p).equals(i.getMetadata().get("philosopher-id")))
				.map(ServiceInstance::getUri)
				.findFirst();
	}
}
