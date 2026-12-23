// Amounts that are not a number (issue #666), in each answer from which the app stores an amount: the part of the account
// with such an amount fails, and the rest of the refresh stays. Beside each one stands a true zero, which banks send and
// which stays. A CAMT row without a mark of debit or credit fails in the same way. ProbeSelfTest runs
// them, and no message leaves the process.

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

final class AmountsSelfTest {
	private static final String GIRO = OrdersSelfTest.GIRO, SAVINGS = OrdersSelfTest.SAVINGS, HOLDINGS = OrdersSelfTest.HOLDINGS, CARD = MadeUpBank.CARD;
	private static final String[] ALL = {GIRO, SAVINGS, HOLDINGS};
	private static final String ONE_LOGIN = " | logins 1 approvals 0", AMOUNT = "<Ntry><Amt Ccy=\"EUR\">", END = "</Amt>";

	static void run() throws Exception {
		camtRows();
		camtMarks();
		camtFormats();
		firstRefresh();
		camtBalances();
		mt940();
		balances();
		cards();
		holdings();
	}

	static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect(name, actual, expected);
	}

	/// Refreshes all accounts, whose answers read except for what `breaks` changes. `others` has the
	/// results that differ from the whole data.
	private static void refresh(String name, Consumer<MadeUpBank> breaks, Map<String, String> others) throws Exception {
		expect(name, OrdersSelfTest.broken(OrdersSelfTest.usual(), breaks, ALL), OrdersSelfTest.results(ALL, others) + ONE_LOGIN);
	}

	private static Consumer<MadeUpBank> segment(String code, String from, String to) {
		return b -> b.sends = (c, fields) -> c.equals(code) ? fields.replace(from, to) : fields;
	}

	/// The first element `Amt` of the row with `amount` becomes `sent`.
	private static Consumer<MadeUpBank> camt(String amount, String sent) {
		return camt(fields -> fields.replace(AMOUNT + amount + END, "<Ntry>" + sent));
	}

	/// The current account has three booked rows, of -46.12, 1234.56, and -5.00, and a pending one of -77.77.
	private static Consumer<MadeUpBank> camt(UnaryOperator<String> change) {
		return b -> b.sends = (code, fields) -> {
			if (!code.equals("text")) return fields;
			int entry = fields.indexOf("<Ntry>");
			if (fields.contains("BOOK")) {
				String first = fields.substring(entry, fields.indexOf("</Ntry>") + 7);
				fields = fields.replace("</Rpt>", first.replace("46.12", "5.00") + "</Rpt>");
			}
			return change.apply(fields);
		};
	}

	/// The debit with `amount` gets the mark `entry`, and its transaction details get the mark `details`.
	private static Consumer<MadeUpBank> marks(String amount, String entry, String details) {
		return camt(fields -> fields.replace(AMOUNT + amount + END + mark("DBIT"), AMOUNT + amount + END + entry)
			.replace(amount + END + mark("DBIT") + "<RltdPties>", amount + END + details + "<RltdPties>"));
	}

	private static String mark(String text) {
		return "<CdtDbtInd>" + text + "</CdtDbtInd>";
	}

	private static String element(String amount) {
		return "<Amt Ccy=\"EUR\">" + amount + END;
	}

	private static void camtRows() throws Exception {
		refresh("three booked rows and a pending one in CAMT", camt("46.12", element("46.12")), Map.of(GIRO, " 1234.56 4 rows"));
		Map<String, String> failed = Map.of(GIRO, " 1234.56 no rows unreadable");
		for (Map.Entry<String, String> row : Map.of("46.12", "first", "5.00", "last", "77.77", "pending").entrySet()) {
			refresh("the amount \"abc\" in the " + row.getValue() + " row of CAMT", camt(row.getKey(), element("abc")), failed);
			refresh("no amount in the " + row.getValue() + " row of CAMT", camt(row.getKey(), ""), failed);
		}
		for (String amount : List.of("", " ", "46,12", "1 046.12", "1,046.12", "46.12 EUR")) refresh("the amount \"" + amount + "\" in a row of CAMT", camt("46.12", element(amount)), failed);
		for (List<String> right : List.of(List.of("0.00", "0"), List.of("0", "0"), List.of(" 0.00 ", "0"), List.of(" 46.12\n", "-46.12"), List.of("+46.12", "-46.12"), List.of("46", "-46"),
			List.of("46.12000", "-46.12"))) {
			OrdersSelfTest.broken(OrdersSelfTest.usual(), camt("46.12", element(right.get(0))), GIRO);
			expect("the amount \"" + right.get(0) + "\" in a row of CAMT stays", OrdersSelfTest.rows("amount"), "[" + right.get(1) + ", 1234.56, -5, -77.77]");
		}
	}

	/// hbci4java takes the mark of debit or credit only from the entry, and reads a missing or an unknown one, also " DBIT ",
	/// as a credit.
	private static void camtMarks() throws Exception {
		Map<String, String> failed = Map.of(GIRO, " 1234.56 no rows unreadable");
		// `camtRows` shows that every row is checked, so one booked row and one pending row are enough here.
		for (Map.Entry<String, String> row : Map.of("46.12", "first", "77.77", "pending").entrySet()) {
			for (String details : List.of("", mark("DBIT"))) {
				for (String entry : List.of("", "<CdtDbtInd/>", mark("XXXX")))
					refresh("the mark \"" + entry + "\" in the " + row.getValue() + " row of CAMT with \"" + details + "\" in its details", marks(row.getKey(), entry, details), failed);
			}
		}
		refresh("the mark \" DBIT \" in a row of CAMT", marks("46.12", mark(" DBIT "), mark("CRDT")), failed);
		refresh("a reversal without a mark in CAMT", marks("46.12", "<RvslInd>true</RvslInd>", ""), failed);
		for (List<String> right : List.of(List.of(mark("DBIT"), "", "-46.12"), List.of(mark("CRDT"), "", "46.12"), List.of(mark(" CRDT "), "", "46.12"), List.of(mark("DBIT"), mark("CRDT"), "-46.12"),
			List.of("", mark("CRDT"), "46.12"), List.of(mark("DBIT") + "<RvslInd>true</RvslInd>", "", "-46.12"), List.of(mark("CRDT") + "<RvslInd>true</RvslInd>", "", "46.12"))) {
			OrdersSelfTest.broken(OrdersSelfTest.usual(), marks("46.12", right.get(0), right.get(1)), GIRO);
			expect("the mark \"" + right.get(0) + "\" in a row of CAMT with \"" + right.get(1) + "\" in its details", OrdersSelfTest.rows("amount"), "[" + right.get(2) + ", 1234.56, -5, -77.77]");
		}
		// Two transactions of one entry, of which only one says that it is a credit, leave the sign of the entry open.
		String credit = "<TxDtls>" + mark("CRDT") + "</TxDtls>", open = "<TxDtls></TxDtls>";
		for (List<String> c : List.of(List.of(credit + credit, " 1234.56 4 rows"), List.of(credit + open, " 1234.56 no rows unreadable")))
			refresh("no mark in a row of CAMT with the details " + c.get(0), camt(fields -> fields.replaceFirst(mark("DBIT") + "(.*?)<TxDtls>.*?</TxDtls>", "$1" + c.get(0))), Map.of(GIRO, c.get(1)));
	}

	/// hbci4java has a parser for each version of CAMT, and each one reads such an amount as 0.
	private static void camtFormats() throws Exception {
		for (int version = 1; version <= 9; version++) {
			String format = "camt.052.001.0" + version, root = version == 1 ? "BkToCstmrAcctRptV01" : "BkToCstmrAcctRpt";
			for (List<String> c : List.of(List.of("abc", " 1234.56 no rows unreadable"), List.of("0.00", " 1234.56 3 rows"))) {
				expect("the amount " + c.get(0) + " in " + format, OrdersSelfTest.broken(OrdersSelfTest.usual(), b -> b.sends = (code, fields) -> code.equals("text")
					? fields.replace("camt.052.001.08", format).replace("BkToCstmrAcctRpt", root).replace(AMOUNT + "46.12", AMOUNT + c.get(0)) : fields, GIRO), GIRO + c.get(1) + ONE_LOGIN);
			}
		}
	}

	/// The first refresh of an access asks for the full history. After an answer that does not read, the next one still gets
	/// every row.
	private static void firstRefresh() throws Exception {
		MadeUpBank bank = ProbeSelfTest.bankOf(camt("46.12", element("abc")));
		Object[] accounts = Arrays.stream(ALL).map(a -> FinTSHelper.message("account", "id", a)).toArray();
		expect("the first refresh with an amount that does not read", results(ProbeSelfTest.refreshes(bank, 1, accounts)), OrdersSelfTest.results(ALL, Map.of(GIRO, " 1234.56 no rows unreadable")));
		camt("46.12", element("0.00")).accept(bank);
		expect("the refresh after it", results(ProbeSelfTest.goOn(bank, 1, false, accounts)), OrdersSelfTest.results(ALL, Map.of(GIRO, " 1234.56 4 rows")));
	}

	/// The results of a run without the orders before them.
	private static String results(List<String> run) {
		return run.get(0).substring(run.get(0).indexOf(GIRO));
	}

	/// The app stores no balance of a statement in CAMT or MT940. hbci4java fails the statement when it does not read.
	private static void camtBalances() throws Exception {
		String balance = "</Tp><Amt Ccy=\"EUR\">";
		for (String amount : List.of("abc", "", "1234,56"))
			refresh("the balance \"" + amount + "\" in CAMT", OrdersSelfTest.text(balance + "1234.56", balance + amount), Map.of(GIRO, " 1234.56 no rows unreadable"));
		refresh("the balance 0.00 in CAMT", OrdersSelfTest.text(balance + "1234.56", balance + "0.00"), Map.of());
	}

	private static void mt940() throws Exception {
		Map<String, String> failed = Map.of(SAVINGS, " -46.12 no rows unreadable");
		for (String amount : List.of("abc", "", "46,12x", "1.046,12", "46,12 ")) {
			refresh("the amount \"" + amount + "\" in the first row of MT940", OrdersSelfTest.text("DR46,12N", "DR" + amount + "N"), failed);
			refresh("the amount \"" + amount + "\" in the last row of MT940", OrdersSelfTest.text("RC815,99N", "RC" + amount + "N"), failed);
		}
		for (String field : List.of(":60F:C261103EUR1234,56", ":62F:C261103EUR815,99")) for (String amount : List.of("abc", ""))
			refresh("the balance \"" + amount + "\" of MT940 in " + field.substring(0, 5), OrdersSelfTest.text(field, field.substring(0, 15) + amount), failed);
		OrdersSelfTest.broken(OrdersSelfTest.usual(), OrdersSelfTest.text("DR46,12N", "DR0,00N"), SAVINGS);
		expect("the amount 0,00 in a row of MT940 stays", OrdersSelfTest.rows("amount"), "[0, -815.99]");
	}

	/// hbci4java reads a number of FinTS up to the first character that does not fit, so "1.234,56" is 1 for it.
	private static void balances() throws Exception {
		for (int version : new int[] {5, 6, 7, 8}) {
			for (List<String> c : List.of(List.of("1.234,56", "no balance 3 rows unreadable"), List.of("0,", "0 3 rows"))) {
				MadeUpBank bank = ProbeSelfTest.bankOf(b -> b.balanceVersions = version < 7 ? List.of(version) : List.of(6, version));
				expect("the balance \"" + c.get(0) + "\" in HISAL " + version, OrdersSelfTest.broken(bank, segment("HISAL", "1234,56", c.get(0)), ALL),
					OrdersSelfTest.results(ALL, Map.of(GIRO, " " + c.get(1))) + ONE_LOGIN);
			}
		}
		for (String amount : List.of("abc", "", "12abc", "1234.56", "1 234,56", "1234,56-", "1234,56x"))
			refresh("the balance \"" + amount + "\"", segment("HISAL", "1234,56", amount), Map.of(GIRO, " no balance 3 rows unreadable"));
		for (List<String> right : List.of(List.of("0,", "0"), List.of("0,00", "0"), List.of("0", "0"), List.of("1234", "1234"), List.of("1234,5", "1234.5"), List.of(",56", "0.56"), List.of("-1234,56", "-1234.56"),
			List.of("1234,56 ", "1234.56")))
			refresh("the balance \"" + right.get(0) + "\"", segment("HISAL", "1234,56", right.get(0)), Map.of(GIRO, " " + right.get(1) + " 3 rows"));
		// The app stores the first balance of an answer, so only that one must read.
		for (List<String> c : List.of(List.of("1234,56", "1.234,56", "1234.56 3 rows"), List.of("1.234,56", "1234,56", "no balance 3 rows unreadable")))
			refresh("the balance " + c.get(0) + " before the balance " + c.get(1), b -> b.sends = (code, fields) -> code.equals("HISAL")
				? fields.replace("1234,56", c.get(0)) + "'HISAL:9:6:3+" + fields.replace("1234,56", c.get(1)) : fields, Map.of(GIRO, " " + c.get(2)));
		// hbci4java sends one order in a message. An answer to two of them would hold the first balance of each.
		String first = "HISAL:5:6:3+202051::280:12030000+Giro+EUR+C:1234,56:EUR:20261103'", second = "HISAL:6:6:4+4711223344::280:12030000+Spar+EUR+C:46,12:EUR:20261103'";
		for (List<Object> c : List.<List<Object>>of(List.of(first + second, true), List.of(first + second.replace("46,12", "1.046,12"), false), List.of(first.replace("1234,56", "1.234,56") + second, false),
			List.of(first + first.replace("1234,56", "1.234,56") + second, true)))
			expect("whether the balances read in " + c.get(0), UnreadableAnswer.readsBalance((String) c.get(0)), c.get(1));
		MadeUpBank asks = ProbeSelfTest.bankOf(b -> b.needTAN = java.util.Set.of("HKSAL"));
		expect("a balance that needs a TAN and does not read", OrdersSelfTest.broken(asks, segment("HISAL", "1234,56", "1.234,56").andThen(b -> b.asksTANForOrders = true), ALL),
			OrdersSelfTest.results(ALL, Map.of(GIRO, " no balance 3 rows unreadable")) + " | logins 1 approvals 2");
	}

	private static void card(String name, List<String> orders, Consumer<MadeUpBank> breaks, String result) throws Exception {
		expect(name, OrdersSelfTest.broken(OrdersSelfTest.withCard(orders.toArray(String[]::new)), breaks, CARD, GIRO), CARD + " " + result + ", " + GIRO + OrdersSelfTest.WHOLE.get(GIRO) + ONE_LOGIN);
	}

	private static void cards() throws Exception {
		List<String> dk = List.of("DKKKU"), common = List.of("HKKKU", "HKKKS");
		for (String amount : List.of("abc", "", "19,90x")) {
			card("the amount \"" + amount + "\" in a row of DKKKU", dk, segment("DIKKU", "19,90", amount), "fails: unreadable");
			card("the amount \"" + amount + "\" in the first row of HKKKU", common, segment("HIKKU", "19,90", amount), "-1234.56 no rows unreadable");
			card("the amount \"" + amount + "\" in the last row of HKKKU", common, segment("HIKKU", "-5,00", amount), "-1234.56 no rows unreadable");
			card("the balance \"" + amount + "\" of HKKKS", common, segment("HIKKS", "1234,56", amount), "-987.65 5 rows unreadable");
		}
		card("the balance abc of DKKKU", dk, segment("DIKKU", "1234,56", "abc"), "no balance 1 rows");
		card("the amount 0,00 in a row of DKKKU", dk, segment("DIKKU", "19,90", "0,00"), "-1234.56 1 rows");
		expect("stays", OrdersSelfTest.rows("amount"), "[0.00]");
		card("the amount 0,00 in a row of HKKKU", common, segment("HIKKU", "19,90", "0,00"), "-1234.56 5 rows");
		card("the balance 0,00 of HKKKS", common, segment("HIKKS", "1234,56", "0,00"), "0.00 5 rows");
	}

	private static void holdings() throws Exception {
		Map<String, List<String>> fields = Map.of("quantity", List.of("//UNIT/", "37,"), "price", List.of("//ACTU/EUR", "60,27"), "value", List.of("::HOLD//EUR", "2230,1"),
			"accrued interest", List.of("::ACRU//EUR", "7,5"), "purchase price", List.of("+20261103\r\n2", "55,1"), "total", List.of("::HOLP//EUR", "1234,56"));
		for (Map.Entry<String, List<String>> field : fields.entrySet()) {
			String start = field.getValue().get(0), value = field.getValue().get(1);
			for (String amount : List.of("abc", "", "12abc", "0,00")) {
				boolean zero = amount.equals("0,00"), total = field.getKey().equals("total");
				refresh("the " + field.getKey() + " \"" + amount + "\" of a securities account", b -> b.sends = (code, text) -> code.equals("text")
					? text.replaceFirst(":70E:", ":19A::ACRU//EUR7,5\r\n:70E:").replace(start + value, start + amount) : text,
					!zero ? Map.of(HOLDINGS, " no balance no rows unreadable") : total ? Map.of(HOLDINGS, " 0.00 no rows") : Map.of());
			}
		}
	}
}
