package projet.philosopher;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import projet.common.LamportClock;
import projet.common.PhilosopherEvent;

@Configuration
public class PhilosopherConfig {

	/** Une horloge de Lamport par philosophe (une instance = un processus). */
	@Bean
	LamportClock lamportClock() {
		return new LamportClock();
	}

	/**
	 * Créé au démarrage s'il n'existe pas (la création est idempotente).
	 * Seulement si les événements partent sur Kafka (philosopher.events=kafka, par défaut).
	 */
	@Bean
	@ConditionalOnProperty(name = "philosopher.events", havingValue = "kafka", matchIfMissing = true)
	NewTopic philosopherEventsTopic() {
		return TopicBuilder.name(PhilosopherEvent.TOPIC).partitions(3).replicas(1).build();
	}
}
