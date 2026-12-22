// The second dialog of a refresh, which is also the last one. It takes the orders that the first dialog never sent,
// because an answer ended it (issue #658), and the orders that comdirect wants again (#229). An order that the bank
// answered in any way goes out again only at the request of comdirect.

import java.io.IOException;
import java.util.ArrayList;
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
	/// The second dialog starts as a new one: its challenges before its orders are for the login, and none is for the
	/// full history. So a cancel of the challenge for older transactions cannot come from it, and if it comes anyway, it
	/// counts as a failure of the second dialog and never restarts the run, which would send answered orders again. A
	/// cancel of the approval of the first dialog for older transactions that arrives only now belongs to the first
	/// dialog, which the bank answered, so the second dialog ignores it. A cancel and a change of the TAN method end or
	/// restart the run, as in the first dialog. A refresh sends no transfer, so no transfer takes this path.
	static List<FinTSHelper.Jobs> run(FinTSHelper.Orders handle, HBCIPassport passport, List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback, HBCIExecStatus status) {
		boolean allowed = allowed(passport, callback, status);
		Set<HBCIJob> unsent = unsent(all, callback, status);
		List<FinTSHelper.Jobs> result = new ArrayList<>(all);
		List<HBCIJob> late = new ArrayList<>();
		boolean[] again = new boolean[all.size()];
		boolean any = false;
		for (int i = 0; i < all.size(); i++) {
			FinTSHelper.Jobs jobs = all.get(i);
			Konto k = jobs.account();
			HBCIJob[] slots = {jobs.balance(), jobs.statements(), jobs.card(), jobs.holdings()};
			for (int slot = 0; slot < slots.length; slot++) {
				if (slots[slot] == null) continue;
				String name = name(handle, k, slot);
				boolean wanted = name != null && CommerzbankGroup.wantsAgain(passport, slots[slot], name, jobs.from());
				if (!allowed || name == null || !(wanted || unsent.contains(slots[slot]))) {
					if (unsent.contains(slots[slot])) UnreadableAnswer.mark(slots[slot].getJobResult(), "notAsked", null, NOT_ASKED);
					continue;
				}
				HBCIJob job = handle.newJob(name, k);
				FinTSHelper.prepare(job, name, k, jobs.from());
				job.addToQueue();
				callback.jobs.put(job, i);
				slots[slot] = job;
				if (wanted) {
					again[i] = true;
					callback.repeatedOrders.add(job);
				} else {
					late.add(job);
				}
				any = true;
			}
			result.set(i, new FinTSHelper.Jobs(jobs.id(), k, jobs.from(), slots[0], slots[1], slots[2], slots[3], jobs.unbuilt()));
		}
		if (!any) return all;
		FinTSHelper.diagnostic("FinTSHelper: a second dialog for the orders that comdirect wants again or that never went out (" + late.size() + ")");
		if (passport instanceof FinTSHelper.Passport p) p.jobsSent = false;
		callback.fullHistory.clear();
		callback.lastApproval = null;
		callback.lastOrder = null;
		try {
			HBCIExecStatus second = handle.execute();
			callback.withdrawApproval();
			callback.checkSwitch();
			FinTSHelper.requireLogin(second);
			for (HBCIJob job : unsent(result, callback, second)) UnreadableAnswer.mark(job.getJobResult(), "notAsked", null, NOT_ASKED);
		} catch (RuntimeException e) {
			for (Throwable t : FinTSHelper.causes(e)) {
				if (t instanceof FinTSHelper.SwitchMethod || t instanceof AbortedException) throw e;
			}
			callback.skipHistory = false;
			Map<String, Object> error = FinTSHelper.failure(e);
			for (HBCIJob job : late) UnreadableAnswer.mark(job.getJobResult(), (String) error.get("kind"), (String) error.get("code"), (String) error.get("text"));
			List<FinTSHelper.Jobs> answered = new ArrayList<>();
			for (int i = 0; i < all.size(); i++) {
				if (!again[i]) {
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
		return result;
	}

	/// The orders that a dialog never sent because it ended before. An order that hbci4java began to send counts as sent.
	/// An error of the helper that ended the dialog, such as an approval that took too long, is the error of the last order.
	private static Set<HBCIJob> unsent(List<FinTSHelper.Jobs> all, FinTSHelper.Callback callback, HBCIExecStatus status) {
		Set<HBCIJob> unsent = Collections.newSetFromMap(new IdentityHashMap<>());
		List<Throwable> end = end(status);
		if (end.isEmpty()) return unsent;
		for (Throwable t : end) {
			if (t instanceof FinTSHelper.Failure f && callback.lastOrder != null) UnreadableAnswer.mark(callback.lastOrder.getJobResult(), f.kind, f.code, f.getMessage());
		}
		for (FinTSHelper.Jobs jobs : all) {
			for (HBCIJob job : new HBCIJob[] {jobs.balance(), jobs.statements(), jobs.card(), jobs.holdings()}) {
				if (job != null && !callback.sentOrders.contains(job)) unsent.add(job);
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
	/// who canceled or did not approve must not get one more challenge.
	private static boolean allowed(HBCIPassport passport, FinTSHelper.Callback callback, HBCIExecStatus status) {
		if (passport instanceof FinTSHelper.Passport p && p.block != null || callback.rejectedPIN != null || ended(end(status))) return false;
		return messages(status).stream().noneMatch(m -> refused(m.globStatus, m.segStatus));
	}

	/// Whether a dialog ended without an answer of the bank: no network, a cancel or another choice of the user, or an
	/// error that the helper reports itself.
	static boolean ended(List<Throwable> causes) {
		return causes.stream().anyMatch(t -> t instanceof IOException || t instanceof AbortedException || t instanceof FinTSHelper.Failure
			|| t instanceof FinTSHelper.SwitchMethod || t instanceof FinTSHelper.SkipHistory);
	}

	/// Whether the bank refused the access or a TAN, so that the user must act first.
	static boolean refused(HBCIStatus... statuses) {
		for (HBCIRetVal r : FinTSHelper.errors(statuses)) {
			if (FinTSHelper.URGENT.contains(r.code) || FinTSHelper.blocking(r) || FinTSHelper.kind(r.code, r.text) != null) return true;
		}
		return false;
	}

	/// The name of the job in `slot` of FinTSHelper.Jobs (the balance, the transactions, the card statement, the holdings)
	/// for the account `k`.
	private static String name(FinTSHelper.Orders handle, Konto k, int slot) {
		String part = List.of("Saldo", "KUmsAll", "KreditkartenUmsatz", "WPDepotList").get(slot);
		return handle.jobs(k).stream().filter(n -> n.contains(part)).findFirst().orElse(null);
	}
}
