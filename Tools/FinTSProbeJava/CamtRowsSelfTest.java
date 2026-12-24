// CAMT rows that hbci4java leaves out or gives no day: an entry whose details hold no transaction (issue #688), and a
// pending entry without a booking date and without a value date (issue #684), and an entry whose day comes with a time (issue
// #697). ProbeSelfTest runs them, and no message leaves the process.

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class CamtRowsSelfTest {
	private static final String GIRO = OrdersSelfTest.GIRO, ONE_LOGIN = " | logins 1 approvals 0", UNREAD = GIRO + " 1234.56 no rows unreadable" + ONE_LOGIN;
	private static final String BATCH = "<NtryDtls><Btch><NbOfTxs>3</NbOfTxs></Btch></NtryDtls>", EMPTY = "<NtryDtls/>";
	private static final String BOOKED = RefreshMatrix.BOOKED, VALUE = RefreshMatrix.VALUE;

	static void run() throws Exception {
		withoutTransactions();
		transactionsStay();
		formats();
		unreadParts();
		pendingWithoutADay();
		otherRowsWithoutADay();
		daysWithATime();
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

	/// The text of the entry is its booking text, as in a file, and an entry without details has it as the purpose too, as the
	/// app stored it before.
	private static void withoutTransactions() throws Exception {
		List<Object> usual = rows(b -> { });
		for (String details : List.of(BATCH, EMPTY, "", BATCH + EMPTY)) {
			for (String status : List.of("BOOK", "PDNG")) {
				boolean pending = status.equals("PDNG");
				String name = "an entry (" + status + ") with the details \"" + details + "\"";
				List<Object> rows = rows(with(status, entry(status, details)));
				Object row = rows.size() == 4 ? rows.remove(pending ? 3 : 1) : null;
				expect(name + " is one transaction at its place", row, "{type=row, booked=2026-11-04, value=2026-11-05, amount=-300, currency=EUR, purpose=" + (details.isEmpty() ? "Sammelauftrag" : "")
					+ ", bookingText=Sammelauftrag, pending=" + pending + "}");
				expect(name + " leaves the others as they are", rows, usual);
			}
		}
		// Two of them count twice, because both are real.
		expect("two equal entries without transactions", OrdersSelfTest.broken(OrdersSelfTest.usual(), with("BOOK", entry("BOOK", BATCH) + entry("BOOK", BATCH)), GIRO), GIRO + " 1234.56 5 rows" + ONE_LOGIN);
		// The made-up bank sends each character as one byte, so the text goes out as the bytes of UTF-8.
		String text = new String("Sammelauftrag 3 Posten\n  M\u00fcller &amp; S\u00f6hne".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
		rows(with("BOOK", entry("BOOK", BATCH).replace("Sammelauftrag", text)));
		expect("a long text of such an entry is whole", OrdersSelfTest.rows("bookingText").toString(), "[Gutschrift, Sammelauftrag 3 Posten\n  M\u00fcller & S\u00f6hne, Gutschrift, Gutschrift]");
		String latin = FinTSHelper.CamtJob.prepared("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>" + entry("BOOK", BATCH).replace("Sammelauftrag", "M\u00fcller"));
		expect("the text of a document in ISO 8859-1", FinTSHelper.path(FinTSHelper.xml(latin).getDocumentElement(), "AddtlNtryInf").getTextContent(), "M\u00fcller");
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

	/// The document with the `status` loses its dates and has `days` in their place.
	private static Consumer<MadeUpBank> dated(String status, String days) {
		return b -> b.sends = (code, fields) -> code.equals("text") && fields.contains(status) ? fields.replace(BOOKED + VALUE, days) : fields;
	}

	/// The day is the one of the refresh, and the row says that the bank sent none.
	private static void pendingWithoutADay() throws Exception {
		for (String days : List.of("", "<BookgDt/><ValDt/>", "<BookgDt><Dt></Dt></BookgDt>")) {
			LocalDate before = LocalDate.now();
			String result = OrdersSelfTest.broken(OrdersSelfTest.usual(), dated("PDNG", days), GIRO);
			String name = "a pending row with the dates \"" + days + "\"";
			expect(name, result, GIRO + " 1234.56 3 rows" + ONE_LOGIN);
			List<?> booked = OrdersSelfTest.rows("booked");
			// The day can change while the check runs.
			String day = !booked.isEmpty() && String.valueOf(booked.get(booked.size() - 1)).equals(before.toString()) ? before.toString() : LocalDate.now().toString();
			expect(name + " gets the day of the refresh", booked, "[2026-11-03, 2026-11-03, " + day + "]");
			expect(name + " has no value date", OrdersSelfTest.rows("value"), "[2026-11-03, 2026-11-03, null]");
			expect(name + " says that the bank sent no day", OrdersSelfTest.rows("undated"), "[null, null, true]");
		}
		String undated = entry("PDNG", BATCH).replaceAll("<BookgDt>.*</ValDt>", "");
		rows(with("PDNG", undated + undated));
		expect("two equal pending rows without a date", OrdersSelfTest.rows("amount") + " " + OrdersSelfTest.rows("undated"), "[-46.12, 1234.56, -77.77, -300, -300] [null, null, null, true, true]");
	}

	/// A booked row needs a date of the bank. A date that hbci4java does not read is no missing one.
	private static void otherRowsWithoutADay() throws Exception {
		expect("a booked row without a date", OrdersSelfTest.broken(OrdersSelfTest.usual(), dated("BOOK", ""), GIRO), UNREAD);
		for (String days : List.of("<BookgDt><DtTm>03.11.2026 10:15</DtTm></BookgDt>", "<BookgDt><DtTm>2026-02-30T10:15:59</DtTm></BookgDt>", "<ValDt><Dt>03.11.2026</Dt></ValDt>"))
			expect("a pending row with the date " + days, OrdersSelfTest.broken(OrdersSelfTest.usual(), dated("PDNG", days), GIRO), UNREAD);
	}

	/// The booking date and the value date of an entry are two days, so that neither can stand in for the other.
	private static String dates(String booking, String value) {
		return "<BookgDt>" + booking + "</BookgDt><ValDt>" + value + "</ValDt>";
	}

	/// A day with a time gives the row that the day alone gives, whatever the time and its zone are.
	private static void daysWithATime() throws Exception {
		String booking = "<Dt>2026-11-04</Dt>", value = "<Dt>2026-11-05</Dt>";
		for (String status : List.of("BOOK", "PDNG")) {
			List<Object> usual = rows(dated(status, dates(booking, value)));
			expect("the days of the rows (" + status + ")", OrdersSelfTest.rows("booked") + " " + OrdersSelfTest.rows("value"), status.equals("BOOK")
				? "[2026-11-04, 2026-11-04, 2026-11-03] [2026-11-05, 2026-11-05, 2026-11-03]" : "[2026-11-03, 2026-11-03, 2026-11-04] [2026-11-03, 2026-11-03, 2026-11-05]");
			String timedBooking = "<DtTm>2026-11-04T23:59:59Z</DtTm>", timedValue = "<DtTm>\n2026-11-05T00:00:00+14:00 </DtTm>";
			for (String days : List.of(dates(timedBooking, value), dates(booking, timedValue), dates(timedBooking, timedValue)))
				expect("the rows (" + status + ") with " + days, rows(dated(status, days)), usual);
			String only = "<DtTm>2026-11-04T23:59:59Z</DtTm>";
			expect("the rows (" + status + ") with a booking date alone", rows(dated(status, "<BookgDt>" + only + "</BookgDt>")), rows(dated(status, "<BookgDt>" + booking + "</BookgDt>")));
			expect("the rows (" + status + ") with a value date alone", rows(dated(status, "<ValDt>" + only + "</ValDt>")), rows(dated(status, "<ValDt>" + booking + "</ValDt>")));
		}
		for (int version = 1; version <= 9; version++) {
			String format = "camt.052.001.0" + version, root = version == 1 ? "BkToCstmrAcctRptV01" : "BkToCstmrAcctRpt";
			var dated = dated("BOOK", dates("<DtTm>2026-11-04T10:15:59+01:00</DtTm>", "<DtTm>2026-11-05T00:00:00+01:00</DtTm>"));
			rows(dated.andThen(b -> {
				var sends = b.sends;
				b.sends = (code, fields) -> code.equals("text") ? sends.apply(code, fields).replace("camt.052.001.08", format).replace("BkToCstmrAcctRpt", root) : fields;
			}));
			expect("the days with a time in " + format, OrdersSelfTest.rows("booked").toString(), "[2026-11-04, 2026-11-04, 2026-11-03]");
		}
		for (String time : List.of("T00:00:00", "T23:59:59.999", "T00:00:00Z", "T23:59:59Z", "T00:00:00+14:00", "T23:59:59-12:00"))
			expect("the day with the time " + time, FinTSHelper.CamtJob.prepared("<Ntry>" + dates("<DtTm>2026-11-04" + time + "</DtTm>", "<Dt>2026-11-05</Dt>") + "</Ntry>")
				.contains(dates("<Dt>2026-11-04</Dt>", "<Dt>2026-11-05</Dt>")), true);
		String both = "<Ntry>" + dates("<Dt>2026-11-04</Dt><DtTm>2026-11-06T10:15:59</DtTm>", "<Dt>2026-11-05</Dt>") + "</Ntry>";
		expect("a day beside another one with a time stays as the bank sent it", FinTSHelper.CamtJob.prepared(both) == both, true);
		String prefixed = "<c:Ntry xmlns:c=\"urn:example\"><c:BookgDt><c:DtTm>2026-11-04T10:15:59</c:DtTm></c:BookgDt></c:Ntry>";
		expect("a day with a time in a document with a prefix", FinTSHelper.CamtJob.prepared(prefixed).contains("<c:BookgDt><c:Dt>2026-11-04</c:Dt></c:BookgDt>"), true);
		String plain = entry("BOOK", "<NtryDtls>" + transaction("100", "Stadtwerke Musterstadt") + "</NtryDtls>");
		expect("a document with days alone stays as the bank sent it", FinTSHelper.CamtJob.prepared(plain) == plain, true);
	}
}
