package projet.philosopher.zookeeper;

import java.util.List;

import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.recipes.locks.InterProcessMultiLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import projet.philosopher.strategy.ForkStrategy;

/**
 * Partie 3.4 : les fourchettes sont des verrous distribues ZooKeeper.
 *
 * - Un InterProcessMutex (recette Curator) par fourchette, sur le chemin /forks/i.
 *   Prendre le verrou = creer un noeud EPHEMERE et SEQUENTIEL sous /forks/i ;
 *   le plus petit numero detient le verrou, les autres surveillent leur
 *   predecesseur (file d'attente equitable, FIFO).
 * - InterProcessMultiLock prend les deux verrous comme un seul.
 *
 * Piege : InterProcessMultiLock prend ses verrous DANS L'ORDRE DE LA LISTE,
 * en gardant le premier pendant qu'il attend le second. Avec l'ordre
 * (gauche, droite), on retrouverait l'interblocage de la strategie naive.
 * On trie donc les chemins par numero de fourchette croissant (ordre global
 * sur les ressources) : P4 prend /forks/0 avant /forks/4, ce qui casse le cycle.
 *
 * Tolerance aux pannes : si le philosophe meurt, sa session ZooKeeper expire
 * et ses noeuds ephemeres disparaissent : ses verrous sont liberes
 * automatiquement. Le protocole a jetons ne sait pas faire ca.
 */
public class ZookeeperStrategy implements ForkStrategy {

	private static final Logger log = LoggerFactory.getLogger(ZookeeperStrategy.class);

	private final InterProcessMultiLock lock;
	private final int id;

	public ZookeeperStrategy(CuratorFramework client, int id, int left, int right) {
		this.id = id;
		int first = Math.min(left, right);
		int second = Math.max(left, right);
		this.lock = new InterProcessMultiLock(client, List.of("/forks/" + first, "/forks/" + second));
	}

	@Override
	public void acquire() throws InterruptedException {
		while (true) {
			try {
				lock.acquire();
				return;
			} catch (InterruptedException e) {
				throw e;
			} catch (Exception e) {
				// Perte de connexion a ZooKeeper : on ne mange pas sans les verrous, on reessaie.
				// ZooKeeper est ici le point central dont tout depend (a repliquer en production).
				log.warn("[P{}] verrous ZooKeeper indisponibles ({}), nouvel essai dans 1 s", id, e.toString());
				Thread.sleep(1000);
			}
		}
	}

	@Override
	public void release() {
		try {
			lock.release();
		} catch (Exception e) {
			// Si la session a expire, ZooKeeper a deja supprime nos noeuds ephemeres
			log.warn("[P{}] liberation des verrous : {}", id, e.toString());
		}
	}
}
