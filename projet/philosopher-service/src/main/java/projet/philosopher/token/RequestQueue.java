package projet.philosopher.token;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * File des demandes en attente connues d'un philosophe, triee par priorite (ts, id).
 *
 * - add ignore les doublons (meme reqId deja en file) et les demandes deja
 *   terminees : une retransmission tardive ne fait pas revivre une demande ;
 * - complete retire une demande et memorise son reqId, meme si la demande n'a
 *   jamais ete vue (le RELEASE peut arriver avant le REQUEST : les envois sont
 *   paralleles et retransmis).
 *
 * PAS thread-safe : toujours utilisee sous le verrou du TokenManager.
 */
public class RequestQueue {

	private static final int MAX_COMPLETED = 10_000;

	private final TreeSet<Request> pending = new TreeSet<>();
	private final Map<String, Request> byId = new HashMap<>();

	/** reqId des demandes terminees (les plus anciennes sont oubliees au-dela de MAX_COMPLETED). */
	private final Map<String, Boolean> completed = new LinkedHashMap<>(16, 0.75f, false) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
			return size() > MAX_COMPLETED;
		}
	};

	/** @return true si la demande a ete ajoutee, false si c'est un doublon ou une demande terminee */
	public boolean add(Request request) {
		if (byId.containsKey(request.reqId()) || completed.containsKey(request.reqId())) {
			return false;
		}
		pending.add(request);
		byId.put(request.reqId(), request);
		return true;
	}

	/** Marque la demande comme terminee et la retire si elle etait en file. */
	public void complete(String reqId) {
		completed.put(reqId, Boolean.TRUE);
		Request r = byId.remove(reqId);
		if (r != null) {
			pending.remove(r);
		}
	}

	/** Demande la plus prioritaire qui satisfait le filtre. */
	public Optional<Request> best(Predicate<Request> filter) {
		return pending.stream().filter(filter).findFirst();
	}

	public boolean contains(String reqId) {
		return byId.containsKey(reqId);
	}

	public int size() {
		return pending.size();
	}

	/** Copie triee, pour l'affichage et les tests. */
	public List<Request> snapshot() {
		return List.copyOf(pending);
	}
}
