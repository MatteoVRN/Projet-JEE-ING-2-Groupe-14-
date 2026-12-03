package projet.philosopher;

import org.apache.kafka.clients.admin.NewTopic;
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

	/** Créé au démarrage s'il n'existe pas (la création est idempotente). */
	@Bean
	NewTopic philosopherEventsTopic() {
		return TopicBuilder.name(PhilosopherEvent.TOPIC).partitions(3).replicas(1).build();
	}
}
