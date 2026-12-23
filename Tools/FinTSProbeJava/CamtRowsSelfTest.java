// CAMT rows that hbci4java leaves out: an entry whose details hold no transaction (issue #688). ProbeSelfTest runs them,
// and no message leaves the process.

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class CamtRowsSelfTest {
	private static final String GIRO = OrdersSelfTest.GIRO, ONE_LOGIN = " | logins 1 approvals 0", UNREAD = GIRO + " 1234.56 no rows unreadable" + ONE_LOGIN;
	private static final String BATCH = "<NtryDtls><Btch><NbOfTxs>3</NbOfTxs></Btch></NtryDtls>", EMPTY = "<NtryDtls/>";

	static void run() throws Exception {
		withoutTransactions();
		transactionsStay();
		formats();
		unreadParts();
	}

	private static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect(name, actual, expected);
	}

	/// An entry of 300 euros with `details`, booked on 4 November with the value date 5 November.
	private static String entry(String status, String details) {
		return "<Ntry><Amt Ccy=\"EUR\">300.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>" + status + "</Cd></Sts><BookgDt><Dt>2026-11-04</Dt></BookgDt><ValDt><Dt>2026-11-05</Dt></ValDt>"
			+ details + "<AddtlNtryInf>Sammelauftrag</AddtlNtryInf></Ntry>";
	}

	private static String transaction(String amount, String name) {
		return "<TxDtls><Refs><EndToEndId>RE-" + amount + "</EndToEndId></Refs><Amt Ccy=\"EUR\">" + amount + ".00</Amt><RltdPties><Cdtr><Pty><Nm>" + name + "</Nm></Pty></Cdtr></RltdPties></TxDtls>";
	}

	/// The bank sends `entry` between its two booked entries, or behind its pending one.
	private static Consumer<MadeUpBank> with(String status, String entry) {
		return b -> b.sends = (code, fields) -> !code.equals("text") || !fields.contains(status) ? fields
			: status.equals("BOOK") ? fields.replaceFirst("</Ntry><Ntry>", "</Ntry>" + entry + "<Ntry>") : fields.replace("</Rpt>", entry + "</Rpt>");
	}

	/// The rows of a refresh, with every field that the app gets.
	private static List<Object> rows(Consumer<MadeUpBank> breaks) throws Exception {
		OrdersSelfTest.broken(OrdersSelfTest.usual(), breaks, GIRO);
		return new ArrayList<>(OrdersSelfTest.result().get("transactions") instanceof Map<?, ?> t ? (List<?>) t.get("rows") : List.of());
	}

	private static void withoutTransactions() throws Exception {
		List<Object> usual = rows(b -> { });
		for (String details : List.of(BATCH, EMPTY, "", BATCH + EMPTY)) {
			for (String status : List.of("BOOK", "PDNG")) {
				boolean pending = status.equals("PDNG");
				String name = "an entry (" + status + ") with the details \"" + details + "\"";
				List<Object> rows = rows(with(status, entry(status, details)));
				Object row = rows.size() == 4 ? rows.remove(pending ? 3 : 1) : null;
				expect(name + " is one transaction at its place", row, "{type=row, booked=2026-11-04, value=2026-11-05, amount=-300, currency=EUR, purpose=Sammelauftrag, bookingText=Sammelauftrag, pending=" + pending + "}");
				expect(name + " leaves the others as they are", rows, usual);
			}
		}
		// Two of them count twice, because both are real.
		expect("two equal entries without transactions", OrdersSelfTest.broken(OrdersSelfTest.usual(), with("BOOK", entry("BOOK", BATCH) + entry("BOOK", BATCH)), GIRO), GIRO + " 1234.56 5 rows" + ONE_LOGIN);
		rows(with("BOOK", entry("BOOK", "<AmtDtls><InstdAmt><Amt Ccy=\"USD\">330.00</Amt></InstdAmt></AmtDtls>" + BATCH)));
		expect("the original amount of such an entry", OrdersSelfTest.rows("originalAmount"), "[null, 330.00, null, null]");
		expect("an amount of such an entry that does not read", OrdersSelfTest.broken(OrdersSelfTest.usual(), with("BOOK", entry("BOOK", BATCH).replace("300.00", "abc")), GIRO), UNREAD);
	}

	/// The first transaction names the counterparty, as before, and the amount is the one of the entry.
	private static void transactionsStay() throws Exception {
		String one = transaction("100", "Stadtwerke Musterstadt"), two = transaction("200", "Hausverwaltung Muster");
		for (String details : List.of("<NtryDtls>" + one + two + "</NtryDtls>", "<NtryDtls><Btch><NbOfTxs>2</NbOfTxs></Btch>" + one + two + "</NtryDtls>", "<NtryDtls>" + one + "</NtryDtls>",
			"<NtryDtls>" + one + "</NtryDtls><NtryDtls>" + two + "</NtryDtls>", "<NtryDtls>" + one + "</NtryDtls>" + BATCH, BATCH + "<NtryDtls>" + one + "</NtryDtls>")) {
			rows(with("BOOK", entry("BOOK", details)));
			expect("the amounts with the details " + details, OrdersSelfTest.rows("amount"), "[-46.12, -300, 1234.56, -77.77]");
			expect("the name and the reference with the details " + details, OrdersSelfTest.rows("name").subList(1, 2) + " " + OrdersSelfTest.rows("endToEnd").subList(1, 2), "[Stadtwerke Musterstadt] [RE-100]");
		}
	}

	/// hbci4java has a parser for each version of CAMT. The first version has no NtryDtls.
	private static void formats() throws Exception {
		for (int version = 2; version <= 9; version++) {
			String format = "camt.052.001.0" + version;
			expect("an entry without transactions in " + format, OrdersSelfTest.broken(OrdersSelfTest.usual(), with("BOOK", entry("BOOK", BATCH)).andThen(b -> {
				var sends = b.sends;
				b.sends = (code, fields) -> code.equals("text") ? sends.apply(code, fields).replace("camt.052.001.08", format) : fields;
			}), GIRO), GIRO + " 1234.56 4 rows" + ONE_LOGIN);
		}
	}

	/// The diagnostic of a refused entry names the part, and nothing of the bank.
	private static void unreadParts() throws Exception {
		String entry = entry("BOOK", "");
		for (List<String> c : List.of(List.of(entry, "null"), List.of(entry.replace("300.00", "abc"), "the amount"), List.of(entry.replace("300.00", ""), "the amount"),
			List.of(entry.replace("DBIT", "XXXX"), "the mark of debit or credit")))
			expect("what does not read in " + c.get(0), FinTSHelper.unreadPart(FinTSHelper.xml(c.get(0)).getDocumentElement()), c.get(1));
	}
}
