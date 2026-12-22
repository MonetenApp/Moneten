// An answer of the bank that hbci4java cannot read (issue #658). hbci4java ends the loop of a dialog as soon as the
// status of a message holds an exception, so one such answer would lose the orders of every later account, and the second
// part of the transactions of every earlier one. The dialog itself is still good, so the helper notes the error at the
// order, clears it, and the dialog goes on, without a second login and without a second approval.
//
// Two calls of hbci4java into the helper make this possible. `Passport.shouldRetryWithTan` gets the status of each answer
// before the result of its order is read, which finds a message that does not parse (`message`). And hbci4java asks the
// callback whether to ignore an error in the result of an order (HAVE_ERROR), which finds a CAMT document that ends early
// (`result`).

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.kapott.hbci.GV.GVTAN2Step;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.GV_Result.HBCIJobResultImpl;
import org.kapott.hbci.dialog.DialogContext;
import org.kapott.hbci.dialog.HBCIMessage;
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
	/// refused the access in the same message, because then nothing more may go out. An answer that parses and still has an
	/// error, such as the number of another message, leaves the dialog in doubt, so it ends the dialog, and nothing of the
	/// answer counts. `raw` is null without an answer of the bank. No network, a cancel, and an error of the helper itself are
	/// none either.
	static void message(HBCIJob order, HBCIMsgStatus status, String raw, DialogContext dialog) {
		Exception[] errors = status.getExceptions();
		if (raw == null || errors.length == 0 || marked(order.getJobResult())) return;
		List<Throwable> causes = FinTSHelper.causes(errors[0]);
		if (SecondDialog.ended(causes)) return;
		mark(order.getJobResult(), "unreadable", null, TEXT);
		FinTSHelper.diagnostic(diagnostic(order, causes, raw));
		if (status.getData().containsKey(PARSED)) return;
		HBCIStatus message = new HBCIStatus(), segments = new HBCIStatus();
		for (HBCIRetVal r : returned(raw)) (r.segref == null ? message : segments).addRetVal(r);
		if (SecondDialog.refused(message, segments)) for (Exception e : errors) message.addException(e);
		status.globStatus = message;
		status.segStatus = segments;
		skipTAN(order, dialog);
	}

	/// An order whose result hbci4java cannot read, with `stack`, the trace of the error. The order asks for no further
	/// part of an answer whose first part does not read.
	static void result(HBCIJob order, String stack) {
		mark(order.getJobResult(), "unreadable", null, TEXT);
		if (order instanceof HBCIJobImpl<?> job) job.skip();
		FinTSHelper.diagnostic(diagnostic(order, stack));
	}

	/// The answer to the first message of an order with HKTAN holds the reference and the question for the TAN, so without
	/// it the second message must not go out.
	private static void skipTAN(HBCIJob order, DialogContext dialog) {
		if (dialog == null || dialog.getDialog() == null) return;
		for (HBCIMessage m : dialog.getDialog().getMessageQueue().getMessages()) {
			for (HBCIJobImpl<?> task : m.getTasks()) if (task instanceof GVTAN2Step tan && tan.belongToTask((HBCIJobImpl<?>) order)) tan.skip();
		}
	}

	/// The segments HIRMG and HIRMS of a message, without their heads: the segment of the request, and the return values. A
	/// "?" escapes the character after it.
	private static final Pattern RETURNS = Pattern.compile("(?:^|')HIRM[GS]:\\d+:\\d+(?::(\\d+))?\\+((?:\\?.|[^?'])*)(?=')", Pattern.DOTALL);

	/// The return values of a message that does not parse. The one that asks for the next part (3040) is left out, because
	/// the order is over.
	static List<HBCIRetVal> returned(String raw) {
		List<HBCIRetVal> all = new ArrayList<>();
		Matcher m = RETURNS.matcher(raw);
		while (m.find()) {
			for (String value : m.group(2).split("(?<!\\?)\\+")) {
				String[] parts = value.split("(?<!\\?):", -1);
				if (parts.length < 3 || !parts[0].matches("[0-9]{4}") || parts[0].equals("3040")) continue;
				all.add(new HBCIRetVal(m.group(1), null, null, parts[0], parts[2].replaceAll("\\?(.)", "$1"), null));
			}
		}
		return all;
	}

	/// The diagnostic of an answer that does not read: the order, the classes of the errors, the place in the code where the
	/// last one arose, and the shape of the answer. The texts of the errors can quote the answer, so they are left out.
	static String diagnostic(HBCIJob order, List<Throwable> causes, String raw) {
		StackTraceElement[] at = causes.get(causes.size() - 1).getStackTrace();
		return "FinTSHelper: the answer to " + code(order) + " does not read: " + String.join(", ", new java.util.LinkedHashSet<>(causes.stream().map(t -> t.getClass().getSimpleName()).toList()))
			+ (at.length == 0 ? "" : " at " + at[0]) + ", shape " + shape(raw);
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
	/// extra field, which hbci4java does not name, and no value of the bank. A binary field ends the list, because its text can
	/// hold any character.
	static String shape(String raw) {
		List<String> shapes = new ArrayList<>();
		for (String segment : raw.split("(?<!\\?)'")) {
			Matcher head = HEAD.matcher(segment);
			if (!head.lookingAt() || head.group(1).startsWith("HN") || head.group(1).startsWith("HIRM")) continue;
			int binary = segment.indexOf('@');
			String fields = (binary < 0 ? segment : segment.substring(0, binary)).substring(head.end());
			shapes.add(head.group(1) + " " + head.group(2) + fields.replaceAll("\\?.", "x").replaceAll("[^+:]*[^+:0-9,.][^+:]*", "x").replaceAll("[0-9,.]+", "0") + (binary < 0 ? "" : "@"));
			if (binary >= 0) break;
		}
		String all = String.join(" ", shapes);
		return all.length() > 300 ? all.substring(0, 300) + "…" : all;
	}

	private static final Pattern HEAD = Pattern.compile("([A-Z]{5,6}):\\d+:(\\d+)(?::\\d+)?");

	private static String code(HBCIJob order) {
		return order instanceof HBCIJobImpl<?> job ? job.getHBCICode() : "an order";
	}
}
