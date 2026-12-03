package projet.philosopher.token;

import java.util.concurrent.Executors;

import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.web.client.RestClient;

import projet.common.LamportClock;
import projet.common.TokenEvent;
import projet.philosopher.PhilosopherProperties;
import projet.philosopher.events.TokenEventPublisher;
import projet.philosopher.strategy.ForkStrategy;
import projet.philosopher.token.PeerMessenger.RetryPolicy;

/** Assemblage du protocole a jetons (profil token). */
@Configuration
@Profile("token")
public class TokenConfig {

	private static final Logger log = LoggerFactory.getLogger(TokenConfig.class);

	@Bean
	PeerDirectory peerDirectory(TokenProperties props, ObjectProvider<DiscoveryClient> discovery) {
		if (!props.peers().isEmpty()) {
			log.info("Pairs : liste statique {}", props.peers());
			return PeerDirectory.fixed(props.peers());
		}
		log.info("Pairs : annuaire Eureka");
		return PeerDirectory.eureka(discovery.getObject(), "philosopher-service");
	}

	@Bean
	PeerClient peerClient(RestClient.Builder builder, PeerDirectory directory, TokenProperties props) {
		return new HttpPeerClient(builder, directory, props);
	}

	@Bean(destroyMethod = "close")
	PeerMessenger peerMessenger(PeerClient client, TokenProperties p) {
		return new PeerMessenger(client, Executors.newVirtualThreadPerTaskExecutor(),
				new RetryPolicy(p.requestAttempts(), p.initialBackoff(), p.maxBackoff()),
				new RetryPolicy(p.releaseAttempts(), p.initialBackoff(), p.maxBackoff()),
				new RetryPolicy(0, p.initialBackoff(), p.maxBackoff())); // jetons : sans limite
	}

	@Bean
	TokenManager tokenManager(PhilosopherProperties philosopher, LamportClock clock, PeerMessenger messenger,
			TokenEventPublisher events, TokenProperties props) {
		return new TokenManager(philosopher.id(), philosopher.count(), clock, messenger, events,
				props.rebroadcastInterval());
	}

	@Bean
	ForkStrategy tokenStrategy(TokenManager tokens) {
		return new ForkStrategy() {
			@Override
			public void acquire() throws InterruptedException {
				tokens.acquire();
			}

			@Override
			public void release() {
				tokens.release();
			}
		};
	}

	@Bean
	@ConditionalOnProperty(name = "philosopher.events", havingValue = "kafka", matchIfMissing = true)
	NewTopic tokenEventsTopic() {
		return TopicBuilder.name(TokenEvent.TOPIC).partitions(3).replicas(1).build();
	}
}
