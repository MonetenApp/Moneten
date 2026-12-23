// The second dialog of a refresh, which is also the last one, unless the user cancels its challenge for older transactions
// or changes the TAN method (`openOrders`). It takes the orders that the first dialog never sent, because an answer ended
// it (issue #658), and the orders that comdirect wants again (#229). An order that the bank answered in any way goes out
// again only at the request of comdirect.

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.exceptions.AbortedException;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.status.HBCIDialogStatus;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.status.HBCIMsgStatus;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.status.HBCIStatus;
import org.kapott.hbci.structures.Konto;

final class SecondDialog {
	static final String NOT_ASKED = "Moneten did not ask the bank for this account, because the connection ended before.";

	/// The jobs of the refresh after the first dialog, whose `status` says how it ended. The second dialog starts with a
	/// login of its own, for which the bank may ask for a TAN, so it starts only when it has an order, and never after an
	/// end that a login makes worse (`allowed`). An order that then still never went out is marked, and the next refresh gets it.
	///
	/// Every other job keeps its first answer. A second answer counts as any answer, and no job goes a third time. When
	/// the second dialog fails, an account with an order that comdirect wanted again fails with that error, and an order that
	/// never went out gets it, so that the other order of the account keeps its answer.
	/// The second dialog starts as a new one, so its challenges before its orders are for the login. An order for the full
	/// history keeps that mark, and a cancel of its challenge for older transactions leads to `openOrders`. Without such an
	/// order a cancel for older transactions counts as a failure of the second dialog and never restarts the run, which would
	/// send answered orders again. A cancel of the approval of the first dialog for older transactions that arrives only now
	/// belongs to the first dialog, which the bank answered, so the second dialog ignores it. A cancel ends the run, as in the
	/// first dialog, and a change of the TAN method leads to `openOrders`. A refresh sends no transfer, so no transfer takes this path.
	static List<FinTSHelper.Jobs> run(FinTSHelper.Orders handle, HBCIPassport passport, List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback, HBCIExecStatus status) {
		boolean allowed = allowed(passport, callback, status);
		Set<HBCIJob> late = unsent(all, callback, status), again = orders();
		if (!allowed) {
			notAsked(late);
			return all;
		}
		for (FinTSHelper.Jobs jobs : all) {
			HBCIJob[] slots = slots(jobs);
			for (int slot = 0; slot < slots.length; slot++) {
				String name = slots[slot] == null ? null : name(handle, jobs.account(), slot);
				if (name != null && CommerzbankGroup.wantsAgain(passport, slots[slot], name, jobs.from())) again.add(slots[slot]);
			}
		}
		if (late.isEmpty() && again.isEmpty()) return all;
		FinTSHelper.diagnostic("FinTSHelper: a second dialog for the orders that comdirect wants again or that never went out (" + late.size() + ")");
		Set<HBCIJob> due = orders();
		due.addAll(late);
		due.addAll(again);
		List<FinTSHelper.Jobs> result = queue(handle, all, callback, due, false);
		List<Integer> repeated = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			HBCIJob[] before = slots(all.get(i)), now = slots(result.get(i));
			for (int slot = 0; slot < now.length; slot++) {
				if (before[slot] == null || !again.contains(before[slot])) continue;
				callback.repeatedOrders.add(now[slot]);
				repeated.add(i);
			}
		}
		try {
			answer(handle, passport, result, callback);
			return result;
		} catch (RuntimeException e) {
			if (endsRun(e)) throw e;
			if (goesOn(callback)) return openOrders(handle, passport, result, callback);
			callback.skipHistory = false;
			List<FinTSHelper.Jobs> answered = new ArrayList<>();
			for (int i = 0; i < all.size(); i++) {
				if (!repeated.contains(i)) {
					markQueued(all.get(i), result.get(i), FinTSHelper.failure(e));
					answered.add(result.get(i));
					continue;
				}
				Map<String, Object> failed = FinTSHelper.failure(e);
				failed.put("type", "accountFailed");
				failed.put("account", all.get(i).id());
				FinTSHelper.send(failed);
			}
			return answered;
		}
	}

	/// The user changed the TAN method in the second dialog, or canceled its challenge for older transactions.
	private static boolean goesOn(FinTSHelper.Callback callback) {
		return callback.switchTo != null || callback.skipHistory && !callback.fullHistory.isEmpty();
	}

	/// A new dialog after a change of the TAN method in the second dialog or a canceled challenge for older transactions. It
	/// takes the orders that never went out, and the ones that the bank did not carry out to their last part: after a change
	/// of the method each one, and after a cancel only the ones for the full history, which then ask for the last 90 days. Every
	/// other order keeps its answer, and after a cancel one that still waits for a TAN or for its next part fails alone. Only the
	/// user starts one more dialog after it, by another change or cancel.
	private static List<FinTSHelper.Jobs> openOrders(FinTSHelper.Orders handle, HBCIPassport passport, List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback) {
		callback.withdrawApproval();
		boolean narrowed = callback.skipHistory && !callback.fullHistory.isEmpty();
		String method = callback.switchTo;
		if (passport instanceof FinTSHelper.Passport p) {
			// Before the change is forgotten, so that the old dialog asks the user nothing more.
			p.endOpenDialog();
			p.approvalEnd = null;
			if (method != null) p.setCurrentTANMethod(method);
		}
		callback.skipHistory = false;
		callback.switchTo = null;
		callback.narrowed |= narrowed;
		Set<HBCIJob> due = orders();
		for (FinTSHelper.Jobs jobs : all) {
			for (HBCIJob job : slots(jobs)) {
				if (job == null || UnreadableAnswer.marked(job.getJobResult())) continue;
				boolean open = callback.waitingOrders.contains(job) || FinTSHelper.incomplete(job) || job == callback.historyOrder && !FinTSHelper.reads(job.getJobResult());
				if (!callback.sentOrders.contains(job) || open && (method != null || callback.fullHistory.contains(job))) due.add(job);
				else if (open) notAsked(Set.of(job));
			}
		}
		if (due.isEmpty()) return all;
		FinTSHelper.diagnostic("FinTSHelper: a new dialog after a change of the TAN method or a canceled challenge for older transactions for " + due.size() + " orders");
		List<FinTSHelper.Jobs> result = queue(handle, all, callback, due, narrowed);
		try {
			answer(handle, passport, result, callback);
		} catch (RuntimeException e) {
			if (endsRun(e)) throw e;
			if (goesOn(callback)) return openOrders(handle, passport, result, callback);
			callback.skipHistory = false;
			for (int i = 0; i < all.size(); i++) markQueued(all.get(i), result.get(i), FinTSHelper.failure(e));
		}
		return result;
	}

	/// The jobs with a new order for each one in `due`, which the next dialog sends. With `narrowed` the transactions of a new
	/// order start 90 days ago in place of the full history.
	private static List<FinTSHelper.Jobs> queue(FinTSHelper.Orders handle, List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback, Set<HBCIJob> due, boolean narrowed) {
		Set<HBCIJob> full = orders();
		full.addAll(callback.fullHistory);
		callback.fullHistory.clear();
		List<FinTSHelper.Jobs> result = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			FinTSHelper.Jobs jobs = all.get(i);
			Konto k = jobs.account();
			HBCIJob[] slots = slots(jobs);
			String from = jobs.from();
			for (int slot = 0; slot < slots.length; slot++) {
				if (slots[slot] == null || !due.contains(slots[slot])) continue;
				String name = name(handle, k, slot);
				if (name == null) {
					// The new login brought parameters without the order.
					notAsked(Set.of(slots[slot]));
					continue;
				}
				boolean older = full.contains(slots[slot]);
				if (narrowed && (older || slot == CARD)) from = FinTSHelper.from(jobs.from(), true, jobs.today());
				HBCIJob job = handle.newJob(name, k);
				FinTSHelper.prepare(job, name, k, from, jobs.today());
				job.addToQueue();
				callback.jobs.put(job, i);
				if (older && !narrowed) callback.fullHistory.add(job);
				if (callback.repeatedOrders.contains(slots[slot])) callback.repeatedOrders.add(job);
				slots[slot] = job;
			}
			result.add(new FinTSHelper.Jobs(jobs.id(), k, from, jobs.today(), slots[0], slots[1], slots[2], slots[3], jobs.unbuilt()));
		}
		return result;
	}

	/// Runs a dialog for the queued orders, and marks each one that did not finish. It throws when the login failed.
	private static void answer(FinTSHelper.Orders handle, HBCIPassport passport, List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback) {
		if (passport instanceof FinTSHelper.Passport p) p.jobsSent = false;
		callback.lastApproval = null;
		callback.lastOrder = null;
		callback.historyOrder = null;
		callback.waitingOrders = List.of();
		HBCIExecStatus status = handle.execute();
		callback.withdrawApproval();
		callback.checkSwitch();
		FinTSHelper.requireLogin(status);
		notAsked(unsent(all, callback, status));
	}

	/// Whether an error of a later dialog ends the run.
	private static boolean endsRun(RuntimeException e) {
		return FinTSHelper.causes(e).stream().anyMatch(t -> t instanceof AbortedException);
	}

	/// Marks each order that `queue` replaced.
	private static void markQueued(FinTSHelper.Jobs before, FinTSHelper.Jobs after, Map<String, Object> error) {
		HBCIJob[] old = slots(before), now = slots(after);
		for (int slot = 0; slot < now.length; slot++) if (now[slot] != old[slot]) mark(now[slot], error);
	}

	private static void notAsked(Collection<HBCIJob> orders) {
		for (HBCIJob job : orders) UnreadableAnswer.mark(job.getJobResult(), "notAsked", null, NOT_ASKED);
	}

	private static void mark(HBCIJob job, Map<String, Object> error) {
		UnreadableAnswer.mark(job.getJobResult(), (String) error.get("kind"), (String) error.get("code"), (String) error.get("text"));
	}

	private static Set<HBCIJob> orders() {
		return Collections.newSetFromMap(new IdentityHashMap<>());
	}

	private static final int CARD = 2;

	private static HBCIJob[] slots(FinTSHelper.Jobs jobs) {
		return new HBCIJob[] {jobs.balance(), jobs.statements(), jobs.card(), jobs.holdings()};
	}

	/// The orders that a dialog never sent because it ended before. An order that hbci4java began to send counts as sent.
	/// A lost connection, and an error of the helper that ended the dialog, such as an approval that took too long, are the
	/// error of the last order. An order that still waits for its TAN or its approval at that end has no answer: the bank
	/// only confirmed that it got the order, which reads as an answer without transactions. So it fails for the same reason
	/// after an approval that took too long, and as not asked after any other end. An order whose next part (3040) or whose
	/// repeat with HKTAN never went out fails as not asked too, so that the other order of its account keeps its answer.
	private static Set<HBCIJob> unsent(List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback, HBCIExecStatus status) {
		Set<HBCIJob> unsent = orders();
		List<Exception> ends = messages(status).stream().flatMap(m -> java.util.Arrays.stream(m.getExceptions())).toList();
		if (ends.isEmpty()) return unsent;
		for (Exception e : ends) {
			List<Throwable> causes = FinTSHelper.causes(e);
			if (causes.stream().noneMatch(t -> t instanceof FinTSHelper.Failure || t instanceof IOException)) continue;
			Map<String, Object> error = FinTSHelper.failure(e);
			if (callback.lastOrder != null) mark(callback.lastOrder, error);
			if ("approvalExpired".equals(error.get("kind"))) for (HBCIJob job : callback.waitingOrders) mark(job, error);
		}
		notAsked(callback.waitingOrders);
		for (FinTSHelper.Jobs jobs : all) {
			for (HBCIJob job : slots(jobs)) {
				if (job == null) continue;
				if (!callback.sentOrders.contains(job)) unsent.add(job);
				else if (FinTSHelper.incomplete(job)) notAsked(Set.of(job));
			}
		}
		return unsent;
	}

	private static List<HBCIMsgStatus> messages(HBCIExecStatus status) {
		List<HBCIMsgStatus> messages = new ArrayList<>();
		for (String customer : status.getCustomerIds()) {
			HBCIDialogStatus dialog = status.getDialogStatus(customer);
			if (dialog != null && dialog.msgStatus != null) messages.addAll(List.of(dialog.msgStatus));
		}
		return messages;
	}

	/// The errors that ended the loop over the orders, with their causes.
	private static List<Throwable> end(HBCIExecStatus status) {
		List<Throwable> all = new ArrayList<>();
		for (HBCIMsgStatus message : messages(status)) for (Exception e : message.getExceptions()) all.addAll(FinTSHelper.causes(e));
		return all;
	}

	/// Whether a second login is right after the first dialog. A refused access must never get one more login, and a user
	/// who canceled or did not approve must not get one more challenge. A bank that only ends the dialog (9800) at a question for
	/// unlisted transactions refuses nothing that the user asked for, so the listed orders still go out again.
	private static boolean allowed(HBCIPassport passport, FinTSHelper.Callback callback, HBCIExecStatus status) {
		if (passport instanceof FinTSHelper.Passport p && p.block != null || callback.rejectedPIN != null || FinTSHelper.Inbox.canceled || ended(end(status))) return false;
		return messages(status).stream().noneMatch(m -> UnlistedOrders.asked(callback, m) ? FinTSHelper.errors(m.globStatus, m.segStatus).stream().anyMatch(r -> !"9800".equals(r.code) && refuses(r))
			: refused(m.globStatus, m.segStatus));
	}

	/// Whether a dialog ended without an answer of the bank: no network, a cancel or another choice of the user, or an
	/// error that the helper reports itself.
	static boolean ended(List<Throwable> causes) {
		return causes.stream().anyMatch(t -> t instanceof IOException || t instanceof AbortedException || t instanceof FinTSHelper.Failure
			|| t instanceof FinTSHelper.SwitchMethod || t instanceof FinTSHelper.SkipHistory);
	}

	/// Whether no other order may go out in the dialog after an answer that reads: the bank ended it (9800), blocked the
	/// access, or refused the PIN. A refused TAN is an error of its order alone, so the other accounts go on.
	static boolean endsDialog(HBCIRetVal r) {
		return "9800".equals(r.code) || FinTSHelper.ACCESS_REFUSED.contains(r.code) || FinTSHelper.blocking(r) || SavingsBanks.appBlocked(FinTSHelper.Callback.server, r.text);
	}

	/// Whether the user must act first, so that no second login may follow, and no other order after an answer that does not
	/// read: an end of the dialog (`endsDialog`), or any other urgent error, such as a refused TAN. A new login could ask for
	/// one more TAN, and an answer that does not read leaves open what else the bank refused.
	static boolean refused(HBCIStatus... statuses) {
		return FinTSHelper.errors(statuses).stream().anyMatch(SecondDialog::refuses);
	}

	private static boolean refuses(HBCIRetVal r) {
		return endsDialog(r) || FinTSHelper.URGENT.contains(r.code);
	}

	/// The name of the job in `slot` of FinTSHelper.Jobs (the balance, the transactions, the card statement, the holdings)
	/// for the account `k`.
	private static String name(FinTSHelper.Orders handle, Konto k, int slot) {
		String part = List.of("Saldo", "KUmsAll", "KreditkartenUmsatz", "WPDepotList").get(slot);
		return handle.jobs(k).stream().filter(n -> n.contains(part)).findFirst().orElse(null);
	}
}
