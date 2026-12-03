package projet.philosopher.zookeeper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import projet.philosopher.PhilosopherApplication;
import projet.philosopher.PhilosopherLoop;
import projet.philosopher.strategy.ForkStrategy;

/** Le profil zookeeper de bout en bout : deux philosophes Spring complets et un vrai ZooKeeper. */
class ZookeeperProfileTest {

	@Test
	void leProfilZookeeperBrancheLaStrategieEtLesPhilosophesMangent() throws Exception {
		try (TestingServer zk = new TestingServer(true)) {
			List<ConfigurableApplicationContext> contexts = new ArrayList<>();
			try {
				for (int id = 0; id < 2; id++) {
					contexts.add(new SpringApplicationBuilder(PhilosopherApplication.class)
							.profiles("zookeeper")
							.run("--philosopher.id=" + id, "--philosopher.count=2",
									"--server.port=0",
									"--philosopher.zookeeper.connect=" + zk.getConnectString(),
									"--philosopher.events=log",
									"--philosopher.think-min=5ms", "--philosopher.think-max=10ms",
									"--philosopher.eat-duration=5ms",
									"--eureka.client.enabled=false", "--spring.main.banner-mode=off"));
				}
				assertThat(contexts.get(0).getBean(ForkStrategy.class)).isInstanceOf(ZookeeperStrategy.class);
				await().atMost(Duration.ofSeconds(30)).until(() -> contexts.stream()
						.allMatch(c -> c.getBean(PhilosopherLoop.class).getMeals() >= 5));
			} finally {
				contexts.forEach(ConfigurableApplicationContext::close);
			}
		}
	}
}
