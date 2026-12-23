// The transactions that the list of allowed orders of an account leaves out (issue #682). The user parameters say how to
// read that list (HIUPA, "UPD-Verwendung"): with 0, an order that it leaves out is not allowed. With 1, only the bank can
// tell, so the refresh asks for the transactions once, when the bank offers them in its parameters.
//
// The question must cost nothing. So it goes out after all listed orders, never in a second dialog, for no more than the
// last 90 days, never with a TAN of the user, and an error of the bank to it stays out of the account. The state keeps the
// answer for each account and each order. An order that the bank carried out counts as a listed one from then on, with its
// full history, its TAN, and its errors.

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.dialog.DialogContext;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.structures.Konto;

final class UnlistedOrders {
	private static final Set<String> TRANSACTIONS = Set.of("HKCAZ", "HKKAZ", "DKKKU", "HKKKU");
	private static final String GIVEN = "given ", REFUSED = "refused ";

	/// The codes with which the bank does not take an order, now or later, by the FinTS return codes (Rueckmeldungscodes,
	/// 2026-02-03): it does not process it (9010), it does not accept the form of the order (9110 to 9180), which is the same
	/// each time, or the user has no right to it (9370, 9380). Any other code can be gone at the next refresh: 9210 also names
	/// the days or a TAN system that is down, and 9999 a technical reason.
	private static final Set<String> NOT_TAKEN = Set.of("9010", "9110", "9130", "9140", "9145", "9150", "9160", "9170", "9180", "9370", "9380");

	/// The jobs for the transactions of `k` that its list leaves out and the bank offers, the preferred one first. The
	/// look at bank parameters without a login (`Risks` of the probe) has no user parameters.
	private static List<String> offered(HBCIHandler handle, FinTSHelper.Passport passport, Konto k) {
		if (passport.getUPD() == null || !"1".equals(passport.getUPD().getProperty("UPA.usage")) || !FinTSHelper.hasList(k) || FinTSHelper.securities(k)
			|| k.allowedGVs.stream().anyMatch(TRANSACTIONS::contains)) return List.of();
		return Stream.of("KreditkartenUmsatzDK", "KreditkartenUmsatzHK", "KUmsAllCamt", "KUmsAll").filter(name -> FinTSHelper.card(k) || !card(name)).filter(handle::isSupported).toList();
	}

	private static boolean card(String name) {
		return name.startsWith("Kreditkarten");
	}

	/// The job for the transactions that the bank carried out for `k` although its list leaves it out, or none.
	static List<String> given(HBCIHandler handle, FinTSHelper.Passport passport, Konto k) {
		return offered(handle, passport, k).stream().filter(name -> answer(passport, name, k).startsWith(GIVEN)).limit(1).toList();
	}

	/// The jobs to ask for: none once the bank carried one out, and without the ones that it refused under its present parameters.
	static List<String> open(HBCIHandler handle, FinTSHelper.Passport passport, Konto k) {
		if (!given(handle, passport, k).isEmpty()) return List.of();
		return offered(handle, passport, k).stream().filter(name -> !answer(passport, name, k).equals(REFUSED + parameters(passport, k))).toList();
	}

	private static String answer(FinTSHelper.Passport passport, String name, Konto k) {
		return passport.unlisted.getOrDefault(name + " " + FinTSHelper.key(k), "");
	}

	private static void remember(FinTSHelper.Passport passport, String name, Konto k, String answer) {
		passport.unlisted.put(name + " " + FinTSHelper.key(k), answer + parameters(passport, k));
	}

	/// What makes an answer of the bank old: the version of the bank parameters, the one of the user parameters, and the list
	/// of the account itself, because a bank that gives its user parameters no version of their own sends 0 each time.
	private static String parameters(FinTSHelper.Passport passport, Konto k) {
		return passport.getBPDVersion() + " " + passport.getUPDVersion() + " " + k.allowedGVs;
	}

	/// The errors of the bank to the order itself. An end of the dialog (9800) beside them is no word about the order.
	private static List<HBCIRetVal> errors(HBCIJob job) {
		return FinTSHelper.errors(job.getJobResult().getJobStatus()).stream().filter(r -> !"9800".equals(r.code)).toList();
	}

	/// Whether the bank does not take the order. A block or a refused PIN in the same answer is no word about the order, and
	/// neither is the request of comdirect to send it again.
	private static boolean refused(HBCIJob job) {
		List<HBCIRetVal> errors = errors(job);
		return errors.stream().anyMatch(r -> NOT_TAKEN.contains(r.code)) && errors.stream().noneMatch(SecondDialog::endsDialog)
			&& !(CommerzbankGroup.comdirect(FinTSHelper.Callback.server) && CommerzbankGroup.resend(job.getJobResult()) != null);
	}

	/// The question for the transactions of one account in the first dialog of a refresh.
	static final class Question {
		private final FinTSHelper.Orders handle;
		private final FinTSHelper.Passport passport;
		private final FinTSHelper.Callback callback;
		private final FinTSHelper.Jobs jobs;
		private final int index;
		private final String from;
		private final Deque<String> left;
		private String name;
		/// The order without a look at its answer, and the one whose answer the user sees.
		private HBCIJob job, shown;

		private Question(FinTSHelper.Orders handle, FinTSHelper.Passport passport, FinTSHelper.Callback callback, FinTSHelper.Jobs jobs, int index) {
			this.handle = handle;
			this.passport = passport;
			this.callback = callback;
			this.jobs = jobs;
			this.index = index;
			from = FinTSHelper.from(jobs.from(), true, jobs.today());
			left = new ArrayDeque<>(handle.unlisted(jobs.account()));
		}

		/// Queues the next order that hbci4java can build. One that it cannot build, as without an IBAN, is only in the diagnostics.
		private boolean next() {
			while (!left.isEmpty()) {
				name = left.remove();
				try {
					HBCIJob order = handle.newJob(name, jobs.account());
					FinTSHelper.prepare(order, name, jobs.account(), from, jobs.today());
					// Checked before, because hbci4java forgets a running dialog without a message in its queue when `addToQueue` fails, and
					// the next question would start a second one with a login of its own.
					((HBCIJobImpl<?>) order).verifyConstraints();
					order.addToQueue();
					callback.jobs.put(order, index);
					job = order;
					return true;
				} catch (RuntimeException e) {
					FinTSHelper.unbuilt(jobs.account(), e);
				}
			}
			return false;
		}

		/// Looks at the answer once no part of the order is left to send, except the TAN.
		private void look(DialogContext dialog) {
			if (job != null && dialog.getDialog().getMessageQueue().getMessages().stream().noneMatch(m -> m.getTasks().contains(job))) {
				look(!UnreadableAnswer.waiting(dialog, Set.of(job)).isEmpty());
			}
		}

		/// The user sees transactions, an answer that does not read, a block, a refused PIN, and an end of the dialog without
		/// another error. After a refusal the next order for the same transactions can follow, as MT940 after CAMT. An order
		/// that wants a TAN counts as refused, and its challenge never reaches the user.
		private void look(boolean waits) {
			HBCIJob order = job;
			job = null;
			List<HBCIRetVal> errors = errors(order);
			Map<String, Object> marked = UnreadableAnswer.error(order.getJobResult());
			Object code = marked == null ? null : marked.get("code");
			boolean reads = !waits && FinTSHelper.reads(order.getJobResult());
			boolean wantsTAN = errors.isEmpty() ? waits : errors.stream().anyMatch(r -> "9075".equals(r.code));
			if (reads || code != null && !"9800".equals(code) || errors.isEmpty() && marked != null && (code != null || "unreadable".equals(marked.get("kind")))) shown = order;
			if (reads) remember(passport, name, jobs.account(), GIVEN);
			if (refused(order) || wantsTAN) remember(passport, name, jobs.account(), REFUSED);
			// Every other order for the same transactions would want a TAN too.
			if (wantsTAN) for (String other : left) remember(passport, other, jobs.account(), REFUSED);
			if (wantsTAN || !refused(order)) left.clear();
			if (waits) passport.dropChallenge();
			if (shown != null || errors.isEmpty() && !waits) return;
			// `UnreadableAnswer.skipTAN` keeps the rest of the TAN process of a marked order back.
			UnreadableAnswer.mark(order.getJobResult(), "refused", null, null);
			FinTSHelper.diagnostic("FinTSHelper: " + CommerzbankGroup.SEGMENTS.get(name) + " is not in the list of the account, and the bank "
				+ (wantsTAN ? "wants a TAN for it" : "answers " + String.join(" ", errors.stream().map(r -> r.code).toList())));
		}

		/// The jobs of the account with the order whose answer the user sees, or as they were.
		private FinTSHelper.Jobs settled(FinTSHelper.Jobs jobs) {
			if (job != null) look(false);
			if (shown == null) return jobs;
			return new FinTSHelper.Jobs(jobs.id(), jobs.account(), from, jobs.today(), jobs.balance(), card(name) ? jobs.statements() : shown, card(name) ? shown : jobs.card(), jobs.holdings(), jobs.unbuilt());
		}
	}

	/// Notes a question for each account of `all` that has one. Without a listed order the first question starts the dialog.
	static void ask(FinTSHelper.Orders handle, FinTSHelper.Passport passport, List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback) {
		for (int i = 0; i < all.size(); i++) {
			if (!handle.unlisted(all.get(i).account()).isEmpty()) callback.questions.add(new Question(handle, passport, callback, all.get(i), i));
		}
		if (callback.jobs.isEmpty()) next(callback);
	}

	/// Runs before each message of the first dialog. A question goes out only when nothing else is left to send, not even the
	/// next part of an answer (3040), so that no listed order is lost when the bank ends the dialog with its answer (9800).
	static void goOn(DialogContext dialog, FinTSHelper.Callback callback) {
		for (Question q : callback.questions) q.look(dialog);
		if (dialog.getDialog().getMessageQueue().getMessages().isEmpty()) next(callback);
	}

	private static void next(FinTSHelper.Callback callback) {
		for (Question q : callback.questions) if (q.next()) return;
	}

	/// The jobs of the accounts with the answers to `questions`. An order that counts as a listed one keeps its answer up to
	/// date: when the bank refuses it under other parameters than the ones under which it carried it out, it counts as refused.
	static List<FinTSHelper.Jobs> settle(FinTSHelper.Passport passport, List<FinTSHelper.Jobs> all, List<Question> questions) {
		List<FinTSHelper.Jobs> settled = new ArrayList<>();
		for (FinTSHelper.Jobs jobs : all) {
			Question asked = questions.stream().filter(q -> q.jobs.id().equals(jobs.id())).findFirst().orElse(null);
			settled.add(asked == null ? jobs : asked.settled(jobs));
			HBCIJob job = jobs.card() != null ? jobs.card() : jobs.statements();
			if (asked != null || job == null) continue;
			for (String name : CommerzbankGroup.SEGMENTS.keySet()) {
				String before = answer(passport, name, jobs.account());
				if (!before.startsWith(GIVEN)) continue;
				if (FinTSHelper.reads(job.getJobResult())) remember(passport, name, jobs.account(), GIVEN);
				else if (refused(job) && !before.equals(GIVEN + parameters(passport, jobs.account()))) remember(passport, name, jobs.account(), REFUSED);
			}
		}
		return settled;
	}
}
