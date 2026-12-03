package projet.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import projet.common.EventType;
import projet.common.PhilosopherEvent;
import projet.common.TokenEvent;

/**
 * Test d'integration : un vrai broker Kafka (embarque dans le test, sans Docker)
 * et le vrai listener du moniteur. Le producteur utilise exactement la meme
 * configuration que philosopher-service (JacksonJsonSerializer, sans en-tete
 * de type) : on verifie que le moniteur sait relire ce que les philosophes envoient.
 */
@SpringBootTest(properties = {
		"spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
		"eureka.client.enabled=false"
})
@EmbeddedKafka(partitions = 3, topics = { PhilosopherEvent.TOPIC, TokenEvent.TOPIC })
class EventConsumerTest {

	@Autowired
	private EmbeddedKafkaBroker broker;

	@Autowired
	private EventStore store;

	@Autowired
	private TokenTracker tokens;

	@Test
	void leMoniteurRecoitEtDeserialiseLesEvenementsDesPhilosophes() {
		Map<String, Object> props = KafkaTestUtils.producerProps(broker);
		props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
		props.put("spring.json.add.type.headers", false);

		Instant t0 = Instant.parse("2026-01-01T12:00:00Z");
		try (KafkaProducer<String, PhilosopherEvent> producer = new KafkaProducer<>(props)) {
			// P1 et P2 sont voisins et mangent en meme temps : une violation attendue
			send(producer, new PhilosopherEvent(1, EventType.EATING, 1, t0));
			send(producer, new PhilosopherEvent(2, EventType.EATING, 1, t0.plusMillis(50)));
			send(producer, new PhilosopherEvent(1, EventType.DONE, 2, t0.plusMillis(100)));
			send(producer, new PhilosopherEvent(2, EventType.DONE, 2, t0.plusMillis(150)));
		}

		await().atMost(Duration.ofSeconds(20)).until(() -> store.events().size() == 4);

		PhilosopherEvent first = store.events().get(0);
		assertThat(first.type()).isEqualTo(EventType.EATING);
		assertThat(first.wallTime()).isIn(t0, t0.plusMillis(50)); // l'Instant a survecu au JSON
		assertThat(store.states()).containsEntry(1, "THINKING").containsEntry(2, "THINKING");
		assertThat(store.violations()).hasSize(1);
	}

	private static void send(KafkaProducer<String, PhilosopherEvent> producer, PhilosopherEvent event) {
		// meme cle que KafkaEventPublisher : l'id du philosophe
		producer.send(new ProducerRecord<>(PhilosopherEvent.TOPIC, String.valueOf(event.philosopherId()), event));
	}

	@Test
	void leMoniteurSuitLesJetonsSurLeSecondTopic() {
		Map<String, Object> props = KafkaTestUtils.producerProps(broker);
		props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
		props.put("spring.json.add.type.headers", false);

		try (KafkaProducer<String, TokenEvent> producer = new KafkaProducer<>(props)) {
			// meme cle que KafkaTokenEventPublisher : la fourchette
			producer.send(new ProducerRecord<>(TokenEvent.TOPIC, "2",
					new TokenEvent(2, TokenEvent.Type.SENT, 2, 1, 1, 5, Instant.now())));
			producer.send(new ProducerRecord<>(TokenEvent.TOPIC, "2",
					new TokenEvent(2, TokenEvent.Type.RECEIVED, 2, 1, 1, 7, Instant.now())));
		}

		await().atMost(Duration.ofSeconds(20)).until(() -> tokens.eventCount() >= 2);

		assertThat(tokens.tokens().get(2).holder()).isEqualTo(1);
		assertThat(tokens.duplicates()).isEmpty();
	}
}
