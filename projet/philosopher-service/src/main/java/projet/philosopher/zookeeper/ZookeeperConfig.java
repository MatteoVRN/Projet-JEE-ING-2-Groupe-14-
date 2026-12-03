package projet.philosopher.zookeeper;

import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import projet.philosopher.PhilosopherProperties;
import projet.philosopher.strategy.ForkStrategy;

/** Profil zookeeper : un client Curator par philosophe et la strategie a verrous. */
@Configuration
@Profile("zookeeper")
public class ZookeeperConfig {

	@Bean(destroyMethod = "close")
	CuratorFramework curator(@Value("${philosopher.zookeeper.connect:localhost:2181}") String connect,
			@Value("${philosopher.zookeeper.session-timeout-ms:10000}") int sessionTimeoutMs) {
		CuratorFramework client = CuratorFrameworkFactory.builder()
				.connectString(connect)
				// au-dela, ZooKeeper considere le philosophe mort et supprime ses noeuds ephemeres
				.sessionTimeoutMs(sessionTimeoutMs)
				.connectionTimeoutMs(5000)
				.retryPolicy(new ExponentialBackoffRetry(100, 5))
				.build();
		client.start();
		return client;
	}

	@Bean
	ForkStrategy zookeeperStrategy(CuratorFramework curator, PhilosopherProperties props) {
		return new ZookeeperStrategy(curator, props.id(), props.leftFork(), props.rightFork());
	}
}
