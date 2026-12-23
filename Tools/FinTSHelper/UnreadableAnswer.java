// An answer of the bank that hbci4java cannot read (issue #658). hbci4java ends the loop of a dialog as soon as the
// status of a message holds an exception, so one such answer would lose the orders of every later account, and the second
// part of the transactions of every earlier one. The dialog itself is still good, so the helper notes the error at the
// order, clears it, and the dialog goes on, without a second login and without a second approval.
//
// Three calls of hbci4java into the helper make this possible. `Passport.shouldRetryWithTan` gets the status of each answer
// before the result of its order is read, which finds a message that does not parse (`message`). And hbci4java asks the
// callback whether to ignore an error in the result of an order (HAVE_ERROR), which finds a CAMT document that ends early
// (`result`). Before each message `Passport.onDialogEvent` sees the messages that are left (`skipTAN`, `waiting`).

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.kapott.hbci.GV.GVTAN2Step;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.GV_Result.HBCIJobResultImpl;
import org.kapott.hbci.dialog.DialogContext;
import org.kapott.hbci.dialog.HBCIMessage;
import org.kapott.hbci.exceptions.HBCI_Exception;
import org.kapott.hbci.status.HBCIMsgStatus;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.status.HBCIStatus;

final class UnreadableAnswer {
	static final String TEXT = "Moneten could not read the answer of the bank.";

	/// The keys under which the result of an order keeps an error that the bank did not send.
	private static final String KIND = "moneten.failed.kind", CODE = "moneten.failed.code", ERROR = "moneten.failed.text";

	/// The entry of the status that hbci4java adds once an answer parsed.
	private static final String PARSED = "_msg";

	/// Notes an error of the helper at the result of an order. The first one stays, because the later ones follow from it.
	static void mark(HBCIJobResult result, String kind, String code, String text) {
		if (!(result instanceof HBCIJobResultImpl r) || marked(result)) return;
		r.storeResult(KIND, kind);
		r.storeResult(CODE, code);
		r.storeResult(ERROR, text == null ? "" : text);
	}

	/// Whether an order failed without a refusal of the bank, so that nothing of its result counts.
	static boolean marked(HBCIJobResult result) {
		return result.getResultData().getProperty(ERROR) != null;
	}

	/// The error of `mark`, or null.
	static java.util.Map<String, Object> error(HBCIJobResult result) {
		if (!marked(result)) return null;
		java.util.Properties data = result.getResultData();
		return FinTSHelper.message("error", "kind", data.getProperty(KIND), "code", data.getProperty(CODE), "text", data.getProperty(ERROR));
	}

	/// Looks at an answer to `order` before hbci4java reads the result. A message that does not parse loses its data and
	/// keeps its return codes, so that a refusal in it shows the words of the bank. The error is cleared unless the bank
	/// refused the access, ended the dialog, or reported an error of the whole message in the same answer, because then no
	/// later order may go out in the dialog. An answer that parses and still has an error, such as the number of another
	/// message, leaves the dialog in doubt, so it ends the dialog, and nothing of the answer counts. A balance whose amount
	/// is no number (`readsBalance`) fails alone, and the dialog goes on. `raw` is null for a message that never went out,
	/// which then failed in the app. No network, a cancel, and an error of the helper itself are no answer either, and
	/// `SecondDialog` looks at them after the dialog.
	static void message(HBCIJob order, HBCIMsgStatus status, String raw) {
		Exception[] errors = status.getExceptions();
		if (marked(order.getJobResult())) return;
		if (errors.length == 0) {
			endOfDialog(order, status);
			if (readsBalance(raw)) return;
			mark(order.getJobResult(), "unreadable", null, TEXT);
			FinTSHelper.diagnostic("FinTSHelper: the amount in the answer to " + code(order) + " does not read, shape " + shape(raw));
			return;
		}
		List<Throwable> causes = new ArrayList<>();
		for (Exception e : errors) causes.addAll(FinTSHelper.causes(e));
		if (SecondDialog.ended(causes)) return;
		if (raw == null) {
			mark(order.getJobResult(), "orderNotBuilt", null, FinTSHelper.NOT_BUILT);
			FinTSHelper.diagnostic("FinTSHelper: the message with " + code(order) + " did not go out: " + thrown(causes));
			return;
		}
		mark(order.getJobResult(), "unreadable", null, TEXT);
		FinTSHelper.diagnostic(diagnostic(order, causes, raw));
		if (status.getData().containsKey(PARSED)) return;
		List<String> account = account(raw);
		if (account != null && order.getJobResult() instanceof HBCIJobResultImpl r) {
			r.storeResult(FinTSHelper.NUMBER, account.get(0));
			r.storeResult(FinTSHelper.SUBNUMBER, account.get(1));
		}
		HBCIStatus message = new HBCIStatus(), segments = new HBCIStatus();
		for (HBCIRetVal r : returned(raw)) (r.segref == null ? message : segments).addRetVal(r);
		if (message.hasErrors() || SecondDialog.refused(message, segments)) for (Exception e : errors) message.addException(e);
		status.globStatus = message;
		status.segStatus = segments;
	}

	/// The bank ended the dialog (9800, issue #669), blocked the access, or refused the PIN (issue #675) in an answer that
	/// reads. hbci4java would still send the later orders, so an error in the status ends the loop, as after such an answer
	/// that does not read. The order fails with the words of the bank, also when the answer asks for its next part. An error
	/// of the order alone, such as 9010 or a refused TAN, is none of these codes, and the dialog goes on. The answer to the end
	/// of a dialog (HKEND) never comes here, so a bank may send 9800 in it.
	private static void endOfDialog(HBCIJob order, HBCIMsgStatus status) {
		HBCIRetVal end = FinTSHelper.relevant(FinTSHelper.errors(status.globStatus, status.segStatus).stream().filter(SecondDialog::endsDialog).toList());
		if (end == null) return;
		mark(order.getJobResult(), FinTSHelper.kind(end.code, end.text), end.code, Out.withoutSecrets(end.text));
		status.addException(new HBCI_Exception("the bank ended the dialog or refused the access"));
	}

	/// An order whose result hbci4java cannot read, with `stack`, the trace of the error. The order asks for no further
	/// part of an answer whose first part does not read.
	static void result(HBCIJob order, String stack) {
		mark(order.getJobResult(), "unreadable", null, TEXT);
		if (order instanceof HBCIJobImpl<?> job) job.skip();
		FinTSHelper.diagnostic(diagnostic(order, stack));
	}

	/// Skips every HKTAN of an order whose answer does not read, before the next message goes out. The first answer to an
	/// order with HKTAN holds the reference and the question for the TAN, so without it the second message must not go out.
	/// And hbci4java repeats an order that asked for its next part (3040) with an HKTAN of its own, which would go out alone.
	static void skipTAN(DialogContext dialog, Set<HBCIJob> orders) {
		List<HBCIJob> failed = orders.stream().filter(o -> marked(o.getJobResult())).toList();
		for (HBCIMessage m : dialog.getDialog().getMessageQueue().getMessages()) {
			boolean repeats = m.getTasks().stream().anyMatch(failed::contains);
			for (HBCIJobImpl<?> task : m.getTasks()) {
				if (task instanceof GVTAN2Step tan && (repeats || failed.stream().anyMatch(o -> tan.belongToTask((HBCIJobImpl<?>) o)))) tan.skip();
			}
		}
	}

	/// The orders whose TAN process has a message left in the queue of the dialog, so that the bank did not carry them out yet.
	static List<HBCIJob> waiting(DialogContext dialog, Set<HBCIJob> orders) {
		List<HBCIJob> waiting = new ArrayList<>();
		for (HBCIMessage m : dialog.getDialog().getMessageQueue().getMessages()) {
			for (HBCIJobImpl<?> task : m.getTasks()) {
				if (task instanceof GVTAN2Step tan && !tan.skipped()) orders.stream().filter(o -> tan.belongToTask((HBCIJobImpl<?>) o)).forEach(waiting::add);
			}
		}
		return waiting;
	}

	/// Stands for a binary field in `segments`.
	private static final String BINARY = "@";

	/// The segments of a message that does not parse, with their fields and the parts of each field, by the syntax of FinTS:
	/// "?" takes the special meaning from the character after it, and "@length@" starts a binary field, which can hold any
	/// character. A length that does not end at the end of a field is wrong, so the text after it is read as any other, because a
	/// block that is lost is worse than one that was never there.
	private static List<List<List<String>>> segments(String raw) {
		List<List<List<String>>> all = new ArrayList<>();
		List<List<String>> segment = new ArrayList<>(List.of(new ArrayList<>()));
		StringBuilder part = new StringBuilder();
		for (int i = 0; i <= raw.length(); i++) {
			char c = i < raw.length() ? raw.charAt(i) : '\'';
			if (c == '?' && i + 1 < raw.length()) {
				part.append(raw.charAt(++i));
				continue;
			}
			int end = c == '@' && part.isEmpty() ? binaryEnd(raw, i) : -1;
			if (end >= 0) {
				part.append(BINARY);
				i = end - 1;
				continue;
			}
			if (c != ':' && c != '+' && c != '\'') {
				part.append(c);
				continue;
			}
			segment.get(segment.size() - 1).add(part.toString());
			part.setLength(0);
			if (c == '+') segment.add(new ArrayList<>());
			if (c != '\'') continue;
			all.add(segment);
			segment = new ArrayList<>(List.of(new ArrayList<>()));
		}
		return all;
	}

	/// The end of the binary field that starts at `start`, or -1 when none does.
	private static int binaryEnd(String raw, int start) {
		Matcher m = LENGTH.matcher(raw).region(start, raw.length());
		if (!m.lookingAt()) return -1;
		int end = m.end() + Integer.parseInt(m.group(1));
		return end == raw.length() || end < raw.length() && ":+'".indexOf(raw.charAt(end)) >= 0 ? end : -1;
	}

	private static final Pattern LENGTH = Pattern.compile("@([0-9]{1,8})@");

	/// The return values of a message that does not parse, from its segments HIRMG and HIRMS. The one that asks for the next
	/// part (3040) is left out, because the order is over.
	static List<HBCIRetVal> returned(String raw) {
		List<HBCIRetVal> all = new ArrayList<>();
		for (List<List<String>> segment : segments(raw)) {
			List<String> head = segment.get(0);
			if (!head.get(0).equals("HIRMG") && !head.get(0).equals("HIRMS")) continue;
			for (List<String> value : segment.subList(1, segment.size())) {
				if (value.size() < 3 || !value.get(0).matches("[0-9]{4}") || value.get(0).equals("3040")) continue;
				all.add(new HBCIRetVal(head.size() > 3 ? head.get(3) : null, null, null, value.get(0), value.get(2), null));
			}
		}
		return all;
	}

	/// The number and the subnumber of the account that a balance (HISAL) names, or null, so that `FinTSHelper.checkAccount` also fails an
	/// account whose balance does not read and names another subaccount. From version 7 on, the IBAN and the BIC come first.
	private static List<String> account(String raw) {
		for (List<List<String>> segment : segments(raw)) {
			List<String> head = segment.get(0);
			if (!head.get(0).equals("HISAL") || head.size() < 3 || segment.size() < 2) continue;
			int place = head.get(2).matches("[1-6]") ? 1 : 3;
			if (segment.get(1).size() > place) return segment.get(1).subList(place - 1, place + 1);
		}
		return null;
	}

	/// Whether the amount of the balance (HISAL) in an answer that parses is a number as a whole. hbci4java reads it up to the
	/// first character that does not fit, so it takes "1.234,56" for 1 and "1234.56" for 1234, and does not say so (issue
	/// #666). A number of FinTS has a decimal comma and no separator of thousands. The balance is the fifth field in every
	/// version, and its amount comes after the mark of debit or credit. Only the first balance of each order counts,
	/// because `FinTSHelper.balance` stores no other one. The head of the segment names the order that it answers.
	static boolean readsBalance(String raw) {
		java.util.Set<String> answered = new java.util.HashSet<>();
		return segments(raw).stream().filter(s -> s.get(0).get(0).equals("HISAL") && answered.add(s.get(0).size() > 3 ? s.get(0).get(3) : "")).allMatch(s -> s.get(4).get(1).strip().matches("-?[0-9]*,?[0-9]*"));
	}

	/// The diagnostic of an answer that does not read: the order, the classes of the errors, the place in the code where the
	/// last one arose, and the shape of the answer. The texts of the errors can quote the answer, so they are left out.
	static String diagnostic(HBCIJob order, List<Throwable> causes, String raw) {
		StackTraceElement[] at = causes.get(causes.size() - 1).getStackTrace();
		return "FinTSHelper: the answer to " + code(order) + " does not read: " + thrown(causes)
			+ (at.length == 0 ? "" : " at " + at[0]) + ", shape " + shape(raw);
	}

	private static String thrown(List<Throwable> causes) {
		return String.join(", ", new java.util.LinkedHashSet<>(causes.stream().map(t -> t.getClass().getSimpleName()).toList()));
	}

	private static final Pattern THROWN = Pattern.compile("(?m)(?:^|^Caused by: |: )((?:[a-z][\\w]*\\.)+[A-Z][\\w$]*(?:Exception|Error))\\b(?=:|\\s*$)");
	private static final Pattern FRAME = Pattern.compile("(?m)^\\s+at ([\\w.$/@<>]+\\([\\w.: ]*\\))");

	/// The same from the trace of the error, which is all that hbci4java gives to the callback.
	static String diagnostic(HBCIJob order, String stack) {
		List<String> classes = new ArrayList<>();
		int last = 0;
		for (Matcher m = THROWN.matcher(stack); m.find(); last = m.end()) classes.add(m.group(1).substring(m.group(1).lastIndexOf('.') + 1));
		Matcher frame = FRAME.matcher(stack);
		return "FinTSHelper: the answer to " + code(order) + " does not read: " + String.join(", ", new java.util.LinkedHashSet<>(classes)) + (frame.find(last) ? " at " + frame.group(1) : "");
	}

	/// The segments of an answer without the ones of the envelope and the return codes, with their versions and the shape of
	/// their fields: every number is "0", every other text is "x", and an empty field stays empty. It shows a missing or an
	/// extra field, which hbci4java does not name, and no value of the bank. A binary field ends the list, because its length
	/// can be wrong.
	static String shape(String raw) {
		List<String> shapes = new ArrayList<>();
		for (List<List<String>> segment : segments(raw)) {
			List<String> head = segment.get(0);
			if (head.size() < 3 || !head.get(0).matches("(?!HN|HIRM)[A-Z]{5,6}") || !head.get(2).matches("[0-9]+")) continue;
			String fields = segment.subList(1, segment.size()).stream().map(field -> "+" + String.join(":", field.stream().map(UnreadableAnswer::shapeOf).toList()))
				.collect(java.util.stream.Collectors.joining());
			int binary = fields.indexOf(BINARY);
			shapes.add(head.get(0) + " " + head.get(2) + (binary < 0 ? fields : fields.substring(0, binary + 1)));
			if (binary >= 0) break;
		}
		String all = String.join(" ", shapes);
		return all.length() > 300 ? all.substring(0, 300) + "…" : all;
	}

	private static String shapeOf(String part) {
		return part.isEmpty() || part.equals(BINARY) ? part : part.matches("[0-9,.]+") ? "0" : "x";
	}

	private static String code(HBCIJob order) {
		return order instanceof HBCIJobImpl<?> job ? job.getHBCICode() : "an order";
	}
}
