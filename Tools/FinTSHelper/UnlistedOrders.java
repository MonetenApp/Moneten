// The transactions that the list of allowed orders of an account leaves out (issue #682). The user parameters say how to
// read that list (HIUPA, "UPD-Verwendung"): with 0, an order that it leaves out is not allowed. With 1, only the bank can
// tell, so the refresh asks for the transactions once, when the bank offers them in its parameters.
//
// The question must cost nothing that the listed orders bring. So it goes out after all of them, never in a second dialog,
// for no more than the last 90 days, and never with a TAN of the user. The state keeps the answer for each account and each
// order. An order that the bank carried out counts as a listed one from then on, with its full history, its TAN, and its errors.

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

	/// The jobs for the transactions of `k` that its list leaves out and the bank offers, the preferred one first. A
	/// card whose list has the common card balance (HKKKS) gets the common card statement first.
	private static List<String> offered(HBCIHandler handle, FinTSHelper.Passport passport, Konto k) {
		if (passport.getUPD() == null || !"1".equals(passport.getUPD().getProperty("UPA.usage")) || !FinTSHelper.hasList(k) || FinTSHelper.securities(k)
			|| k.allowedGVs.stream().anyMatch(TRANSACTIONS::contains)) return List.of();
		Stream<String> cards = !FinTSHelper.card(k) ? Stream.of()
			: k.allowedGVs.contains("HKKKS") ? Stream.of("KreditkartenUmsatzHK", "KreditkartenUmsatzDK") : Stream.of("KreditkartenUmsatzDK", "KreditkartenUmsatzHK");
		List<String> statements = cards.filter(handle::isSupported).toList();
		if (!statements.isEmpty()) return statements;
		boolean byNumber = !FinTSHelper.international(k) && FinTSHelper.national(passport.getBPD(), "HIKAZS");
		return (byNumber ? Stream.of("KUmsAll", "KUmsAllCamt") : Stream.of("KUmsAllCamt", "KUmsAll")).filter(handle::isSupported).toList();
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
		return passport.unlisted.getOrDefault(key(name, k), "");
	}

	private static String key(String name, Konto k) {
		return CommerzbankGroup.SEGMENTS.get(name) + " " + FinTSHelper.key(k);
	}

	private static void remember(FinTSHelper.Passport passport, String name, Konto k, String answer) {
		passport.unlisted.put(key(name, k), answer + parameters(passport, k));
	}

	/// What makes an answer of the bank old: the version of the bank parameters, the one of the user parameters, and the list
	/// of the account itself, because a bank that gives its user parameters no version of their own sends 0 each time. The
	/// login can have brought a new list after `k` was read.
	private static String parameters(FinTSHelper.Passport passport, Konto k) {
		List<String> key = FinTSHelper.key(k);
		Konto now = Stream.of(passport.getAccounts()).filter(o -> FinTSHelper.key(o).equals(key)).findFirst().orElse(k);
		return passport.getBPDVersion() + " " + passport.getUPDVersion() + " " + (FinTSHelper.hasList(now) ? String.join(",", now.allowedGVs) : "");
	}

	/// Whether the bank refused the order itself. A block or a refused PIN in the same answer is no word about the order, and
	/// neither is the request of comdirect to send it again.
	private static boolean refused(HBCIJob job) {
		List<HBCIRetVal> errors = FinTSHelper.errors(job.getJobResult().getJobStatus());
		return has(errors, "9010") && !again(job) && errors.stream().noneMatch(r -> !"9800".equals(r.code) && SecondDialog.endsDialog(r));
	}

	private static boolean has(List<HBCIRetVal> errors, String code) {
		return errors.stream().anyMatch(r -> code.equals(r.code));
	}

	private static boolean again(HBCIJob job) {
		return CommerzbankGroup.comdirect(FinTSHelper.Callback.server) && CommerzbankGroup.resend(job.getJobResult()) != null;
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
		private HBCIJob job;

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
				String next = left.remove();
				try {
					HBCIJob order = handle.newJob(next, jobs.account());
					FinTSHelper.prepare(order, next, jobs.account(), from, jobs.today());
					// Checked before, because hbci4java forgets a running dialog without a message in its queue when `addToQueue` fails, and
					// the next question would start a second one with a login of its own.
					((HBCIJobImpl<?>) order).verifyConstraints();
					order.addToQueue();
					callback.jobs.put(order, index);
					name = next;
					job = order;
					return true;
				} catch (RuntimeException e) {
					FinTSHelper.unbuilt(jobs.account(), e);
				}
			}
			return false;
		}

		/// Looks at the answer. After a refusal the next order for the same transactions can follow, as MT940 after CAMT. An
		/// order that wants a TAN counts as refused, and its challenge never reaches the user. The order is marked, so that
		/// `UnreadableAnswer.skipTAN` keeps the rest of its TAN process back.
		private void look(DialogContext dialog) {
			if (job == null || !callback.sentOrders.contains(job) || dialog.getDialog().getMessageQueue().getMessages().stream().anyMatch(m -> m.getTasks().contains(job))) return;
			boolean refused = refused(job);
			if (!UnreadableAnswer.marked(job.getJobResult())) {
				boolean waits = !UnreadableAnswer.waiting(dialog, Set.of(job)).isEmpty(), wantsTAN = !refused && (waits || has(FinTSHelper.errors(job.getJobResult().getJobStatus()), "9075"));
				if (waits) passport.dropChallenge();
				if (refused || wantsTAN) {
					remember(passport, name, jobs.account(), REFUSED);
					UnreadableAnswer.mark(job.getJobResult(), "refused", null, null);
				}
				if (wantsTAN) {
					FinTSHelper.diagnostic("FinTSHelper: " + CommerzbankGroup.SEGMENTS.get(name) + " is not in the list of the account and wants a TAN, so it is left out");
					// Every other order for the same transactions would want one too.
					for (String other : left) remember(passport, other, jobs.account(), REFUSED);
				}
			}
			if (!refused) left.clear();
		}

		/// The jobs of the account with the order that the bank carried out, or with one that failed for another reason than a
		/// refusal, whose error the user sees. Without such an answer they stay as they are, and the next refresh asks again.
		private FinTSHelper.Jobs settled(FinTSHelper.Jobs jobs) {
			if (job == null || !callback.sentOrders.contains(job)) return jobs;
			Map<String, Object> marked = UnreadableAnswer.error(job.getJobResult());
			boolean reads = FinTSHelper.reads(job.getJobResult()) && !FinTSHelper.incomplete(job);
			if (refused(job)) remember(passport, name, jobs.account(), REFUSED);
			else if (reads) remember(passport, name, jobs.account(), GIVEN);
			boolean failed = marked != null ? "unreadable".equals(marked.get("kind")) || marked.get("code") != null
				: !FinTSHelper.errors(job.getJobResult().getJobStatus()).isEmpty();
			if (refused(job) || again(job) || !reads && !failed) return jobs;
			boolean card = name.startsWith("Kreditkarten");
			return new FinTSHelper.Jobs(jobs.id(), jobs.account(), from, jobs.today(), jobs.balance(), card ? jobs.statements() : job, card ? job : jobs.card(), jobs.holdings(), jobs.unbuilt());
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
