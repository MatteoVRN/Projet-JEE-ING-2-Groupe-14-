package projet.monitor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;

/** Partie 6.4 : les oracles du moniteur exposes a Prometheus (alerte si > 0). */
@Configuration
public class MonitorMetrics {

	@Bean
	MeterBinder monitorOracles(EventStore store, TokenTracker tokens) {
		return registry -> {
			Gauge.builder("monitor.violations", store, s -> s.violations().size())
					.description("Voisins ayant mange en meme temps").register(registry);
			Gauge.builder("monitor.token.duplicates", tokens, t -> t.duplicates().size())
					.description("Jetons recus deux fois").register(registry);
			Gauge.builder("monitor.tokens.in-transit", tokens,
					t -> t.tokens().stream().filter(TokenTracker.TokenView::inTransit).count())
					.description("Jetons en transit").register(registry);
		};
	}
}
