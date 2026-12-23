// Refreshes of the helper at the made-up bank: a credit card, an order that the bank wants with HKTAN after all, an
// account that the bank names by its number alone, the first refresh after an update of hbci4java (issue #657), and
// answers that do not read (issue #658).
// ProbeSelfTest runs them, and no message leaves the process.

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;

import org.kapott.hbci.passport.storage.PassportData;

final class OrdersSelfTest {
	static final String IBAN = MadeUpBank.IBAN, CARD = MadeUpBank.CARD, NATIONAL = "202051::280:12030000", NAMED = IBAN + ":BYLADEM1001";
	static final String NEEDS_TAN = "9075::Starke Kundenauthentifizierung notwendig", RESEND = "9010::Bitte senden Sie die Anfrage erneut.";
	/// The first day of a normal refresh, as an order holds it.
	static final String SINCE = ProbeSelfTest.SINCE.replace("-", "");

	static void run() throws Exception {
		cards();
		cardWithHKTAN();
		repeatedWithHKTAN();
		repeatedAtComdirect();
		approvalsAtComdirect();
		consorsbank();
		fullHistory();
		offeredDays();
		daysOfLaterDialogs();
		nationalNumber();
		olderState();
		unreadableAnswers();
	}

	static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect(name, actual, expected);
	}

	static String refresh(MadeUpBank bank, String account) throws Exception {
		return ProbeSelfTest.refreshes(bank, 1, ProbeSelfTest.requested(account, null)).get(0);
	}

	/// The segments of each message with orders, without their fields.
	static String sent(MadeUpBank bank) {
		return String.join(", ", bank.orders.stream().map(m -> String.join(" & ", Arrays.stream(m.split(" & ")).map(s -> s.substring(0, s.indexOf('+'))).toList())).toList());
	}

	/// How often the user typed a TAN.
	static long approvals() {
		return ProbeSelfTest.asked.stream().filter(k -> k.equals("tan")).count();
	}

	/// The result of the last run for the app.
	static Map<?, ?> result() {
		return (Map<?, ?>) FinTSHelper.Json.parse(ProbeSelfTest.lines.stream().filter(l -> l.startsWith("{\"type\":\"result\"")).findFirst().orElse("{}"));
	}

	/// A field of each row of the last run.
	static List<?> rows(String field) {
		return result().get("transactions") instanceof Map<?, ?> t ? ((List<?>) t.get("rows")).stream().map(r -> ((Map<?, ?>) r).get(field)).toList() : List.of();
	}

	static MadeUpBank withCard(String... orders) {
		return ProbeSelfTest.bankOf(b -> b.cardOrders = List.of(orders));
	}

	static void cards() throws Exception {
		MadeUpBank bank = withCard("HKKKU", "HKKKS");
		expect("a card with HKKKU and HKKKS gets its balance and the rows of both parts", refresh(bank, CARD), CARD + " -1234.56 5 rows");
		String account = "::" + CARD + "::280:12030000+" + CARD;
		expect("the orders of the card name it by its number and carry the first day", bank.orders,
			List.of("HKKKS:1+" + account, "HKKKU:1+" + account + "++" + SINCE, "HKKKU:1+" + account + "++" + SINCE + "+++SEITE2-CARD"));
		expect("a debit is negative, a refund positive, and the mark of the bank decides about a signed amount", rows("amount"), "[-19.90, 25.00, -150.00, -3.69, -5.00]");
		expect("a row that no bill of the card holds yet is booked", rows("pending"), "[false, false, false, false, false]");
		expect("the days of the rows, the last one without a value date", rows("booked") + " " + rows("value"),
			"[2026-11-09, 2026-11-10, 2026-11-10, 2026-11-11, 2026-11-11] [2026-11-08, 2026-11-10, 2026-11-10, 2026-11-11, null]");
		expect("the name of a row is its first description, and the purpose holds the merchant too", rows("name") + " " + rows("purpose"),
			"[Streaming Beispiel, Erstattung Beispiel, Hotel Beispiel, Kaffee Beispiel, Gebühr Beispiel]"
				+ " [RE 4711 / Streaming Beispiel / Musterstadt, Erstattung Beispiel, Hotel Beispiel, Kaffee Beispiel / Kuwait, Gebühr Beispiel]");
		expect("an amount in another currency keeps every decimal place", rows("originalAmount") + " " + rows("originalCurrency"), "[null, null, null, -1.234, null] [null, null, null, KWD, null]");
		expect("the balance is what the user owes, on its day", result().get("balance"), "{type=balance, amount=-1234.56, currency=EUR, date=2026-11-12}");

		MadeUpBank withoutBalance = withCard("HKKKU");
		expect("a card with HKKKU alone gets the balance of the card statement", refresh(withoutBalance, CARD) + " " + sent(withoutBalance), CARD + " -987.65 5 rows HKKKU:1, HKKKU:1");
		MadeUpBank onlyBalance = withCard("HKKKS");
		expect("a card with HKKKS alone gets its balance", refresh(onlyBalance, CARD) + " " + sent(onlyBalance), CARD + " -1234.56 no rows HKKKS:1");
		MadeUpBank refusedBalance = withCard("HKKKU", "HKKKS");
		refusedBalance.refusals.put("HKKKS", List.of("9010::Saldo nicht verfügbar"));
		expect("a balance that the bank refuses leaves the rows and the balance of the card statement", refresh(refusedBalance, CARD), CARD + " -987.65 5 rows 9010");
		MadeUpBank refusedRows = withCard("HKKKU", "HKKKS");
		refusedRows.refusals.put("HKKKU", List.of("9010::Umsätze nicht verfügbar"));
		expect("rows that the bank refuses leave the balance", refresh(refusedRows, CARD), CARD + " -1234.56 no rows 9010");
		MadeUpBank empty = withCard("HKKKU", "HKKKS");
		empty.refusals.put("HKKKU", List.of("3010::Es liegen keine Umsätze vor"));
		expect("a card without new rows has no error", refresh(empty, CARD), CARD + " -1234.56 0 rows");
		MadeUpBank subaccount = withCard("HKKKU");
		subaccount.cardSubnumber = "01";
		expect("a subnumber of the account data goes with the card", refresh(subaccount, CARD + "/01") + " " + String.join(" & ", subaccount.orders.stream().limit(1).toList()),
			CARD + "/01 -987.65 5 rows HKKKU:1+::" + CARD + ":01:280:12030000+" + CARD + "+01+" + SINCE);

		MadeUpBank named = withCard("HKSAL", "HKKKU");
		expect("a card with HKSAL and HKKKU", refresh(named, CARD), "HKSAL:6, " + CARD + " -46.12 5 rows");
		named.answering = Map.of(CARD, "01");
		expect("a balance of another subaccount fails the card", refresh(named, CARD), "HKSAL:6, " + CARD + " fails: sameAccount");

		// The rows of HIKKU have other texts than those of DIKKU and no ID that both share, so a card that changes from one
		// to the other would store every transaction twice.
		MadeUpBank both = withCard("DKKKU", "HKKKU", "HKKKS");
		expect("a card with both statements stays with DKKKU", refresh(both, CARD) + " " + sent(both), CARD + " -1234.56 1 rows DKKKU:2");
		MadeUpBank list = withCard("HKSAL", "HKKAZ", "HKKKU", "HKKKS");
		refresh(list, CARD);
		expect("a card with a transaction list sends no card statement", sent(list), "HKSAL:6, HKKAZ:5, HKKAZ:5");
	}

	static void cardWithHKTAN() throws Exception {
		MadeUpBank bank = withCard("HKKKU", "HKKKS");
		bank.refusals.put("HKKKU", List.of("", NEEDS_TAN));
		expect("the second part of a card statement that the bank wants with HKTAN comes once", refresh(bank, CARD) + " " + rows("amount"),
			CARD + " -1234.56 5 rows [-19.90, 25.00, -150.00, -3.69, -5.00]");
		expect("only that part goes again", bank.orders.stream().filter(m -> m.contains("SEITE2")).count() + " " + bank.orders.size(), "2 4");
	}

	/// hbci4java sends an order once more with HKTAN when the bank answers 9075 (hbci4j/hbci4java#159).
	static void repeatedWithHKTAN() throws Exception {
		for (boolean asks : new boolean[] {false, true}) {
			MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
				b.needTAN = Set.of("HKSAL");
				b.asksTANForOrders = asks;
			});
			expect("a balance that the bank wants with HKTAN", refresh(bank, IBAN), "HKSAL:6, HKCAZ:1, HKSAL:6, " + IBAN + " 1234.56 3 rows");
			expect("goes once more, and the transactions go once", sent(bank), "HKSAL:6, HKCAZ:1, HKSAL:6 & HKTAN:6");
			// The first login needs a TAN of its own.
			expect("the user approves the order " + (asks ? "once" : "not at all"), approvals() - 1, asks ? 1 : 0);
		}
		MadeUpBank refusing = ProbeSelfTest.bankOf(b -> b.refusals.put("HKSAL", List.of(NEEDS_TAN, NEEDS_TAN)));
		expect("a second 9075 is the error of the order", refresh(refusing, IBAN) + " | " + sent(refusing),
			"HKSAL:6, HKCAZ:1, HKSAL:6, " + IBAN + " no balance 3 rows 9075 | HKSAL:6, HKCAZ:1, HKSAL:6 & HKTAN:6");
		MadeUpBank ended = ProbeSelfTest.bankOf(b -> b.refusals.put("HKSAL", List.of(NEEDS_TAN + "+9800::Dialog abgebrochen")));
		refresh(ended, IBAN);
		expect("nothing goes out after the bank ended the dialog", sent(ended), "HKSAL:6");
		MadeUpBank gone = ProbeSelfTest.bankOf(b -> {
			b.needTAN = Set.of("HKCAZ");
			b.gone = true;
		});
		expect("transactions whose repeat never reached the bank are missing, and not a part", refresh(gone, IBAN), "HKSAL:6, HKCAZ:1, HKCAZ:1, " + IBAN + " 1234.56 no rows network");
		MadeUpBank half = withCard("HKKKU");
		half.gone = true;
		half.refusals.put("HKKKU", List.of("", NEEDS_TAN));
		expect("a card whose second part never came keeps what the app has", refresh(half, CARD), CARD + " no balance no rows network");
	}

	/// comdirect gets an order twice at most, once by hbci4java or once by CommerzbankGroup.again.
	static void repeatedAtComdirect() throws Exception {
		MadeUpBank first = ProbeSelfTest.bankOf(b -> {
			b.host = "fints.comdirect.de/fints";
			b.refusals.put("HKSAL", List.of(NEEDS_TAN, RESEND));
		});
		refresh(first, IBAN);
		expect("an order that went again with HKTAN goes no third time", sent(first), "HKSAL:6, HKCAZ:1, HKSAL:6 & HKTAN:6");
		MadeUpBank second = ProbeSelfTest.bankOf(b -> {
			b.host = "fints.comdirect.de/fints";
			b.refusals.put("HKSAL", List.of(RESEND, NEEDS_TAN));
		});
		expect("an order that comdirect asked for again fails with its second answer", refresh(second, IBAN), "HKSAL:6, HKCAZ:1, HKSAL:6, " + IBAN + " no balance 3 rows 9075");
		expect("and goes no third time", sent(second), "HKSAL:6, HKCAZ:1, HKSAL:6");
		MadeUpBank card = withCard("HKKKU", "HKKKS");
		card.host = "fints.comdirect.de/fints";
		card.refusals.put("HKKKS", List.of(RESEND));
		card.refusals.put("HKKKU", List.of(RESEND));
		expect("comdirect asks for the orders of a card again", refresh(card, CARD) + " " + sent(card), CARD + " -1234.56 5 rows HKKKS:1, HKKKU:1, HKKKS:1, HKKKU:1, HKKKU:1");
	}

	/// A login of comdirect that needs a TAN each time: the order that hbci4java sends again with HKTAN needs one more, and
	/// the second dialog another one for its login.
	static void approvalsAtComdirect() throws Exception {
		MadeUpBank bank = ProbeSelfTest.bankOf(b -> b.host = "fints.comdirect.de/fints");
		refresh(bank, IBAN);
		bank.asksTANForLogins = bank.asksTANForOrders = true;
		bank.needTAN = Set.of("HKSAL");
		bank.refusals.put("HKCAZ", List.of(RESEND));
		ProbeSelfTest.stored = ProbeSelfTest.lastState;
		expect("a balance that comdirect wants with HKTAN, and transactions that it wants again", refresh(bank, IBAN), "HKSAL:6, HKCAZ:1, HKSAL:6, HKCAZ:1, " + IBAN + " 1234.56 3 rows");
		expect("the user approves each login and the balance, once each", ProbeSelfTest.challenges, "[login, download, login]");
	}

	/// The orders go to Consorsbank with HKTAN at once, so that none needs a second message, and the holdings without it.
	/// The bank parameters say the opposite of each, also the ones that the bank sends in a login.
	static void consorsbank() throws Exception {
		Object[] accounts = {ProbeSelfTest.requested(IBAN, null), ProbeSelfTest.requested("4711223344", null), ProbeSelfTest.requested("7654321987", null)};
		String run = "HKSAL:6 & HKTAN:6, HKCAZ:1 & HKTAN:6, HKSAL:6 & HKTAN:6, HKKAZ:5 & HKTAN:6, HKWPD:5, HKKAZ:5 & HKTAN:6";
		MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
			b.host = "brokerage-hbci.consorsbank.de/hbci";
			b.needTAN = Set.of("HKSAL", "HKKAZ", "HKCAZ");
			b.saysTAN = Set.of("HKWPD");
		});
		String results = IBAN + " 1234.56 3 rows, 4711223344 -46.12 2 rows, 7654321987 1234.56 no rows";
		expect("Consorsbank wants the balance and the transactions with HKTAN, and the holdings without",
			ProbeSelfTest.refreshes(bank, 2, accounts).stream().map(r -> r.substring(r.indexOf(IBAN))).toList(), Collections.nCopies(2, results));
		expect("each order goes to Consorsbank once in each run", sent(bank), run + ", " + run);

		bank.newParameters = true;
		consorsbankAgain("a login that brings new parameters", bank, ProbeSelfTest.lastState, accounts, results, run);
		bank.refusesAnonymous = true;
		consorsbankAgain("the first refresh after an update, at a bank without anonymous dialogs", bank, stateOf4_1_17(), accounts, results, run);
	}

	/// A refresh at Consorsbank from the state `state`, whose bank sends its parameters in the login of the orders.
	static void consorsbankAgain(String what, MadeUpBank bank, String state, Object[] accounts, String results, String run) throws Exception {
		bank.orders.clear();
		ProbeSelfTest.stored = state;
		String result = ProbeSelfTest.refreshes(bank, 1, accounts).get(0);
		expect("Consorsbank keeps its rules in " + what, sent(bank), run);
		expect("the result of " + what, result.substring(result.indexOf(IBAN)), results);
	}

	/// Only the transactions can hold older ones, so only their TAN lets the user skip them. A skip at the TAN of the
	/// balance would start a new dialog, which asks for the same TAN again.
	static void fullHistory() throws Exception {
		MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
			b.needTAN = Set.of("HKSAL", "HKCAZ");
			b.asksTANForOrders = true;
		});
		String result = ProbeSelfTest.refreshes(bank, 1, FinTSHelper.message("account", "id", IBAN)).get(0);
		expect("a refresh of the full history whose orders the bank wants with HKTAN", result, "HKSAL:6, HKCAZ:1, HKSAL:6, HKCAZ:1, " + IBAN + " 1234.56 3 rows");
		expect("only the TAN of the transactions may be for older ones", ProbeSelfTest.challenges, "[login, download, download older transactions]");
	}

	/// A refresh asks for no more days than the bank offers, and names the first day that its answer covers (issue #659).
	/// Each statement has bank parameters of its own.
	static void offeredDays() throws Exception {
		for (String order : List.of("HKCAZ", "HKKAZ", "DKKKU", "HKKKU")) {
			boolean card = order.endsWith("KKU"), camt = order.equals("HKCAZ");
			String account = card ? CARD : camt ? IBAN : SAVINGS;
			java.util.function.Function<String, MadeUpBank> offering = days -> ProbeSelfTest.bankOf(b -> {
				b.days = days;
				if (card) b.cardOrders = List.of(order);
			});
			expect(order + " after 60 days without a refresh at a bank that offers 30", days(offering.apply("30"), account, 74), "order 30 from 30");
			expect(order + " after 10 days without a refresh at a bank that offers 30", days(offering.apply("30"), account, 24), "order 24 from 24");
			expect(order + " from the first day that the bank offers", days(offering.apply("30"), account, 30), "order 30 from 30");
			expect(order + " at a bank that offers more days", days(offering.apply("360"), account, 74), "order 74 from 74");
			expect(order + " at a bank that offers 0 days", days(offering.apply("0"), account, 74), "order 74 from 74");
			// hbci4java itself gives CAMT the first day that the bank offers. The other orders name no day. The bookings of this
			// bank are older than 30 days, so the answer covers more days than the bank offers. Its older pending row counts for nothing.
			long oldest = ChronoUnit.DAYS.between(LocalDate.parse(card ? "2026-11-09" : "2026-11-03"), LocalDate.now());
			MadeUpBank older = offering.apply("30");
			if (camt) older.sends = (kind, text) -> kind.equals("text") && text.contains("PDNG") ? text.replace("2026-11-03", "2026-10-01") : text;
			expect(order + " for the full history covers the days from the oldest booking on", days(older, account, null),
				(camt ? "order 30" : "order null") + " covers " + oldest);
			expect(order + " for the full history covers the days that the bank offers without an older booking", days(offering.apply("9000"), account, null),
				(camt ? "order 9000" : "order null") + " covers 9000");
			expect(order + " answered after midnight covers the day that it asked for", overMidnight(offering.apply("30"), account), "order 30 from 30");
			expect(order + " for the full history at a bank that offers 0 days", days(offering.apply("0"), account, null), "order null");

			MadeUpBank warning = offering.apply("30");
			// The return codes of FinTS have none for a shorter range, so the parameters decide and not the warning.
			warning.warnings = Map.of(order, "3000::Zeitraum verk\u00fcrzt");
			expect(order + " with the warning of a shorter answer", days(warning, account, 74), "order 30 from 30");

			MadeUpBank unknown = offering.apply("30");
			refresh(unknown, account);
			ProbeSelfTest.stored = withoutDays();
			expect(order + " with bank parameters without a number of days", days(unknown, account, 74), "order 74 from 74");

			MadeUpBank shorter = offering.apply("360");
			refresh(shorter, account);
			ProbeSelfTest.stored = ProbeSelfTest.lastState;
			shorter.days = "30";
			shorter.bankVersion = "79";
			shorter.refusesAnonymous = true;
			// Such a bank gives new parameters only in the login, after the order was built.
			expect(order + " covers no more days than new parameters offer", days(shorter, account, 74), "order 74 from 30");
		}
	}

	/// An order that goes out in the second dialog keeps the day of its order, also after midnight. After a change of the TAN
	/// method there, each complete answer keeps the days that it covers.
	static void daysOfLaterDialogs() throws Exception {
		MadeUpBank second = usual();
		second.days = "30";
		second.misnumbers = "HKSAL";
		expect("an order of the second dialog after midnight covers the day that it asked for", overMidnight(second, GIRO) + " logins " + second.logins, "order 30 from 30 logins 6");

		MadeUpBank changed = ProbeSelfTest.bankOf(b -> {
			b.otherMethod = "931";
			b.saysTAN = Set.of("HKKAZ");
			b.days = "30";
		});
		LocalDate today = LocalDate.now();
		Object[] accounts = {FinTSHelper.message("account", "id", GIRO, "from", today.minusDays(24).toString()), FinTSHelper.message("account", "id", SAVINGS, "from", today.minusDays(74).toString())};
		String result = broken(changed, b -> {
			b.misnumbers = "HKSAL";
			b.asksTANForOrders = true;
			ProbeSelfTest.switches.add("931");
		}, accounts);
		expect("a change of the TAN method after a complete answer of the second dialog", result, GIRO + " no balance 3 rows unreadable, " + SAVINGS + WHOLE.get(SAVINGS) + " | logins 3 approvals 3");
		expect("sends the complete one once", sent(changed), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5 & HKTAN:6, HKKAZ:5 & HKTAN:6, HKKAZ:5 & HKTAN:6");
		expect("each answer covers the days of its own order", ProbeSelfTest.lines.stream().filter(l -> l.startsWith("{\"type\":\"result\"")).map(l -> (Map<?, ?>) ((Map<?, ?>) FinTSHelper.Json.parse(l)).get("transactions"))
			.map(t -> ChronoUnit.DAYS.between(LocalDate.parse(t.get("from").toString()), today)).toList(), "[24, 30]");
	}

	/// The first day of the last order for transactions, and the one that the result names for the app, each as the number
	/// of days before today. `since` is the day that the app asks for, or null for the full history.
	private static String days(MadeUpBank bank, String account, Integer since) throws Exception {
		LocalDate today = LocalDate.now();
		bank.orders.clear();
		ProbeSelfTest.refreshes(bank, 1, FinTSHelper.message("account", "id", account, "from", since == null ? null : today.minusDays(since).toString()));
		String order = bank.orders.stream().flatMap(m -> Arrays.stream(m.split(" & "))).filter(o -> o.matches("(HKCAZ|HKKAZ|DKKKU|HKKKU):.*")).reduce((a, b) -> b).orElse("");
		String day = Arrays.stream(order.split("\\+")).filter(f -> f.matches("20[0-9]{6}")).findFirst().orElse(null);
		Map<?, ?> transactions = (Map<?, ?>) result().get("transactions");
		String days = "order " + (day == null ? null : ChronoUnit.DAYS.between(LocalDate.parse(day, DateTimeFormatter.BASIC_ISO_DATE), today));
		for (String key : List.of("from", "covers")) {
			if (transactions.get(key) != null) days += " " + key + " " + ChronoUnit.DAYS.between(LocalDate.parse(transactions.get(key).toString()), today);
		}
		return days;
	}

	/// `days` for a refresh from 74 days ago whose answer comes on the day after the order was built, counted from the day of
	/// the order. The two time zones are 24 hours apart, so the day of the Mac changes whatever the time is.
	private static String overMidnight(MadeUpBank bank, String account) throws Exception {
		TimeZone zone = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+12"));
			bank.onOrder = () -> TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT-12"));
			return days(bank, account, 74);
		} finally {
			TimeZone.setDefault(zone);
		}
	}

	/// The state of the last run, whose bank parameters say for no order how many days the bank offers.
	private static String withoutDays() throws Exception {
		FinTSHelper.Passport.State state = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(ProbeSelfTest.lastState));
		state.data().bpd.keySet().removeIf(k -> k.toString().endsWith(".timerange"));
		return Base64.getEncoder().encodeToString(FinTSHelper.Passport.serialize(state.data(), state.tanMedium()));
	}

	/// An account whose IBAN neither the bank nor the app knows, at a bank whose orders all name the IBAN by their version.
	static void nationalNumber() throws Exception {
		for (boolean allowed : new boolean[] {true, false}) {
			MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
				b.sendsIBAN = false;
				b.offersSepaAccounts = true;
				b.sendsSepaAccounts = false;
				b.allowsNationalNumber = allowed;
				b.balanceVersions = List.of(8);
			});
			expect("orders for the IBAN at a bank that " + (allowed ? "allows" : "forbids") + " the number alone", refresh(bank, "202051"),
				allowed ? "HKSAL:8, HKCAZ:1, 202051 1234.56 3 rows" : "202051 fails: noIBAN");
			// A BIC of the bank directory without an IBAN names no account, and a bank may refuse it with 9160.
			if (allowed) expect("such an order holds no BIC without an IBAN", String.join(" & ", bank.orders).startsWith("HKSAL:8+::" + NATIONAL + "+"), true);
			expect("the IBAN of the app goes first", ProbeSelfTest.dialogs(bank, 1, true, ProbeSelfTest.requested("202051", IBAN)),
				List.of("HKSAL:8 " + NAMED + (allowed ? ":" + NATIONAL : "") + ", HKCAZ:1 " + NAMED + (allowed ? ":" + NATIONAL : "") + ", 202051 1234.56 3 rows"));
			bank.balanceVersions = List.of(5, 6, 8);
			bank.allowsMT940 = true;
			expect("an older version for the number comes before a new one without the IBAN", refresh(bank, "202051"), "HKSAL:6, HKKAZ:5, 202051 1234.56 2 rows");
		}
	}

	/// The names of the card orders in the bank parameters of this hbci4java, and the ones that hbci4java 4.1.17 stores:
	/// another one for DKKKU, and a template without names for the orders that it does not know.
	static final List<List<String>> NAMES_OF_4_1_17 = List.of(List.of("KreditkartenUmsatzDK", "KreditkartenUmsatz"),
		List.of("KreditkartenUmsatzHKPar1.", "Template2DPar."), List.of("KreditkartenSaldoHKPar1.", "Template2DPar."),
		List.of("ParKreditkartenUmsatzHK.timerange", "ParTemplate2D.dummy"), List.of("ParKreditkartenUmsatzHK.canmaxentries", "ParTemplate2D.dummy_2"),
		List.of("ParKreditkartenUmsatzHK.canrange", "ParTemplate2D.dummy_3"), List.of("ParKreditkartenUmsatzHK.needaccount", "ParTemplate2D.dummy_4"),
		List.of("ParKreditkartenSaldoHK.needaccount", "ParTemplate2D.dummy"));

	/// The state of the last run as hbci4java 4.1.17 stores it.
	static String stateOf4_1_17() throws Exception {
		FinTSHelper.Passport.State state = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(ProbeSelfTest.lastState));
		PassportData d = state.data();
		Properties older = new Properties();
		d.bpd.forEach((key, value) -> {
			String name = key.toString();
			for (List<String> names : NAMES_OF_4_1_17) name = name.replace(names.get(0), names.get(1));
			if (!name.startsWith("_moneten")) older.setProperty(name, value.toString());
		});
		d.bpd = older;
		return Base64.getEncoder().encodeToString(FinTSHelper.Passport.serialize(d, state.tanMedium()));
	}

	/// The state of an access keeps the bank parameters by the names of the hbci4java that read them. The first refresh with
	/// another hbci4java must know the old names, because it builds the orders before the login, and a bank without
	/// anonymous dialogs gives new parameters only in the login. The access has only the card, so no other account logs in.
	static void olderState() throws Exception {
		for (List<String> orders : List.of(List.of("DKKKU"), List.of("HKKKU", "HKKKS"))) {
			for (boolean refuses : new boolean[] {false, true}) {
				MadeUpBank bank = withCard(orders.toArray(new String[0]));
				refresh(bank, CARD);
				ProbeSelfTest.stored = stateOf4_1_17();
				bank.parameterRequests = 0;
				bank.refusesAnonymous = refuses;
				String what = orders + " with the state of an older hbci4java" + (refuses ? " at a bank without anonymous dialogs" : "");
				expect("a card with " + what, ProbeSelfTest.refreshes(bank, 3, ProbeSelfTest.requested(CARD, null)),
					Collections.nCopies(3, CARD + (orders.contains("DKKKU") ? " -1234.56 1 rows" : " -1234.56 5 rows")));
				expect("the parameters are read once, and the user approves nothing, " + what, bank.parameterRequests + " " + approvals(), "1 0");
			}
		}
	}

	static final String GIRO = IBAN, SAVINGS = "4711223344", HOLDINGS = "7654321987";
	/// What each account gets when nothing breaks.
	static final Map<String, String> WHOLE = Map.of(GIRO, " 1234.56 3 rows", SAVINGS, " -46.12 2 rows", HOLDINGS, " 1234.56 no rows");
	static final String COMDIRECT = "fints.comdirect.de/fints", BLOCKED = "9930::Zugang gesperrt", ENDED = "9800::Dialog abgebrochen";

	/// Refreshes `accounts` after a refresh in which nothing breaks, so that the bank already knows the login: the result of
	/// each account, and how many logins and approvals the refresh needed. `breaks` changes the bank between the two.
	static String broken(MadeUpBank bank, Consumer<MadeUpBank> breaks, String... accounts) throws Exception {
		return broken(bank, breaks, Arrays.stream(accounts).map(a -> ProbeSelfTest.requested(a, null)).toArray());
	}

	/// The same for the full history of each account.
	static String brokenFull(MadeUpBank bank, Consumer<MadeUpBank> breaks, String... accounts) throws Exception {
		return broken(bank, breaks, Arrays.stream(accounts).map(a -> (Object) FinTSHelper.message("account", "id", a)).toArray());
	}

	private static String broken(MadeUpBank bank, Consumer<MadeUpBank> breaks, Object[] requested) throws Exception {
		ProbeSelfTest.refreshes(bank, 1, requested);
		ProbeSelfTest.stored = ProbeSelfTest.lastState;
		bank.orders.clear();
		bank.messages.clear();
		bank.loginMethods.clear();
		bank.logins = bank.approvalQuestions = 0;
		breaks.accept(bank);
		String result = ProbeSelfTest.refreshes(bank, 1, requested).get(0);
		long approvals = ProbeSelfTest.lines.stream().filter(l -> l.contains("\"kind\":\"approve\"")).count() + approvals();
		return String.join(", ", Arrays.stream(result.split(", ")).filter(r -> r.contains(" ")).toList()) + " | logins " + bank.logins + " approvals " + approvals;
	}

	static MadeUpBank usual() {
		return ProbeSelfTest.bankOf(b -> { });
	}

	/// The results of `accounts`: the one in `others`, or everything.
	static String results(String[] accounts, Map<String, String> others) {
		return String.join(", ", Arrays.stream(accounts).map(a -> a + others.getOrDefault(a, WHOLE.get(a))).toList());
	}

	/// The orders of a refresh of all accounts, by its first account.
	static final Map<String, String> ORDERS = Map.of(GIRO, "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKWPD:5, HKKAZ:5", SAVINGS, "HKSAL:6, HKKAZ:5, HKSAL:6, HKCAZ:1, HKWPD:5, HKKAZ:5",
		HOLDINGS, "HKWPD:5, HKSAL:6, HKKAZ:5, HKSAL:6, HKCAZ:1, HKKAZ:5");
	static final String[][] PLACES = {{GIRO, SAVINGS, HOLDINGS}, {SAVINGS, GIRO, HOLDINGS}, {HOLDINGS, SAVINGS, GIRO}};

	/// A bank whose balance of `account` has no date.
	static Consumer<MadeUpBank> undated(String... accounts) {
		return b -> b.sends = (code, fields) -> code.equals("HISAL") && Arrays.stream(accounts).anyMatch(a -> fields.contains(a.equals(GIRO) ? "202051:" : a))
			? fields.replace(":20261103:101559", "") : fields;
	}

	static Consumer<MadeUpBank> text(String from, String to) {
		return b -> b.sends = (code, fields) -> code.equals("text") ? fields.replace(from, to) : fields;
	}

	/// One answer that does not read (issue #658) costs the account that part and nothing else: no other account, no other
	/// message, no second login, and no approval.
	static void unreadableAnswers() throws Exception {
		for (String[] accounts : PLACES) {
			String place = " in the refresh of " + String.join(", ", accounts);
			for (int version : new int[] {6, 7, 8}) {
				MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
					b.balanceVersions = version == 6 ? List.of(6) : List.of(6, version);
				});
				expect("a balance (HISAL " + version + ") without its date" + place, broken(bank, undated(GIRO), accounts),
					results(accounts, Map.of(GIRO, " no balance 3 rows unreadable")) + " | logins 1 approvals 0");
				expect("sends the orders of a refresh that reads" + place, sent(bank).replace("HKSAL:" + version, "HKSAL:6"), ORDERS.get(accounts[0]));
			}
			MadeUpBank bank = usual();
			expect("a CAMT document that ends early" + place, broken(bank, text("</Document>", ""), accounts),
				results(accounts, Map.of(GIRO, " 1234.56 no rows unreadable")) + " | logins 1 approvals 0");
			expect("sends six messages with orders" + place, bank.orders.size(), 6);
			expect("a CAMT entry without a date" + place, broken(usual(), text("<BookgDt><Dt>2026-11-03</Dt></BookgDt><ValDt><Dt>2026-11-03</Dt></ValDt>", ""), accounts),
				results(accounts, Map.of(GIRO, " 1234.56 no rows unreadable")) + " | logins 1 approvals 0");
			expect("two balances without a date" + place, broken(usual(), undated(GIRO, SAVINGS), accounts),
				results(accounts, Map.of(GIRO, " no balance 3 rows unreadable", SAVINGS, " no balance 2 rows unreadable")) + " | logins 1 approvals 0");
			expect("a balance and the transactions of one account" + place, broken(usual(), undated(GIRO).andThen(b -> {
				BinaryOperator<String> sends = b.sends;
				b.sends = (code, fields) -> code.equals("text") ? fields.replace("</Document>", "") : sends.apply(code, fields);
			}), accounts), results(accounts, Map.of(GIRO, " no balance no rows unreadable unreadable")) + " | logins 1 approvals 0");
		}
		expect("a statement whose first part does not read has no second part", broken(usual(), b -> b.sends = (code, fields) ->
			code.equals("HIKAZ") ? "@x@" : fields, GIRO, SAVINGS, HOLDINGS), results(PLACES[0], Map.of(SAVINGS, " -46.12 no rows unreadable")) + " | logins 1 approvals 0");
		MadeUpBank parts = usual();
		expect("a CAMT document that ends early, in the first of several answers", broken(parts, text("</Document>", "").andThen(b -> b.moreCAMT = true), GIRO, HOLDINGS),
			GIRO + " 1234.56 no rows unreadable, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 1 approvals 0");
		expect("asks for no further part", sent(parts), "HKSAL:6, HKCAZ:1, HKWPD:5");
		expect("a row of MT940 that does not read", broken(usual(), text(":61:2611031103DR", ":61:26ab031103DR"), SAVINGS, GIRO),
			SAVINGS + " -46.12 no rows unreadable, " + GIRO + WHOLE.get(GIRO) + " | logins 1 approvals 0");
		expect("holdings that do not read", broken(usual(), b -> b.sends = (code, fields) -> code.equals("HIWPD") ? "@x@" : fields, HOLDINGS, SAVINGS, GIRO),
			results(PLACES[2], Map.of(HOLDINGS, " no balance no rows unreadable")) + " | logins 1 approvals 0");
		diagnostics();
		unreadableCards();
		unreadableWithTAN();
		unreadableAtComdirect();
		secondDialog();
		expiredApproval();
		endOfTheBank();
		returnCodes();
		canceledBetweenDialogs();
		changedMethod();
		changedMethodInSecondDialog();
		otherSubaccount();
		fullHistoryInSecondDialog();
		unreadableAfterTAN();
		unsendable();
	}

	/// The bank ends the dialog (9800) in an answer, so nothing more goes out and no second login starts.
	static void endOfTheBank() throws Exception {
		MadeUpBank unreadable = usual();
		expect("a balance that does not read in an answer that ends the dialog", broken(unreadable, undated(GIRO).andThen(b -> b.closes = "HKSAL"), GIRO, SAVINGS, HOLDINGS),
			GIRO + " no balance no rows 9800 notAsked, " + SAVINGS + " no balance no rows notAsked notAsked, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 0");
		expect("sends one order and the end of the dialog", unreadable.messages, "[HKIDN HKVVB HKTAN, HKSAL, HKEND]");
		MadeUpBank comdirect = ProbeSelfTest.bankOf(b -> b.host = COMDIRECT);
		expect("a request of comdirect to send again in an answer that ends the dialog", broken(comdirect, b -> {
			b.refusals.put("HKCAZ", List.of(RESEND));
			b.closes = "HKCAZ";
		}, GIRO), GIRO + " 1234.56 no rows 9010 | logins 1 approvals 0");
		expect("sends the transactions once", comdirect.messages, "[HKIDN HKVVB HKTAN, HKSAL, HKCAZ, HKEND]");
		MadeUpBank other = usual();
		expect("another error of the message in an answer that does not read ends the dialog, and the rest goes out in a second one",
			broken(other, undated(GIRO).andThen(b -> {
				BinaryOperator<String> sends = b.sends;
				b.sends = (code, fields) -> sends.apply(code, fields) + (code.equals("HISAL") && fields.startsWith("202051") ? "'HIRMG:9:2+9050::Teilweise fehlerhaft" : "");
			}), GIRO, SAVINGS), GIRO + " no balance 3 rows 9050, " + SAVINGS + WHOLE.get(SAVINGS) + " | logins 2 approvals 0");
		expect("no order goes twice after it", sent(other), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5");
		endOfTheBankThatReads();
		blockThatReads();
		refusedTAN();
		endOfTheSetup();
	}

	/// The same in an answer that reads (issue #669). The order of that answer fails with the words of the bank, as before,
	/// and every order after it never goes out.
	static void endOfTheBankThatReads() throws Exception {
		String login = "HKIDN HKVVB HKTAN";
		MadeUpBank first = usual();
		expect("the end of the dialog in the first answer", broken(first, b -> b.closes = "HKSAL", GIRO, SAVINGS, HOLDINGS),
			GIRO + " no balance no rows 9800 notAsked, " + SAVINGS + " no balance no rows notAsked notAsked, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 0");
		expect("sends no order after the first one", first.messages, List.of(login, "HKSAL", "HKEND"));
		MadeUpBank second = usual();
		expect("the end of the dialog in the second answer keeps the first one", broken(second, b -> b.closes = "HKCAZ", GIRO, SAVINGS, HOLDINGS),
			GIRO + " 1234.56 no rows 9800, " + SAVINGS + " no balance no rows notAsked notAsked, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 0");
		expect("sends no order after the second one", second.messages, List.of(login, "HKSAL", "HKCAZ", "HKEND"));
		MadeUpBank part = usual();
		expect("the end of the dialog in the first part of a statement", broken(part, b -> b.closes = "HKKAZ", SAVINGS, HOLDINGS),
			SAVINGS + " -46.12 no rows 9800, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 0");
		expect("asks for no second part", part.messages, List.of(login, "HKSAL", "HKKAZ", "HKEND"));
		MadeUpBank between = usual();
		expect("the end of the dialog between two parts of a statement keeps the balance", broken(between, b -> b.closes = "HKWPD", SAVINGS, HOLDINGS),
			SAVINGS + " -46.12 no rows notAsked, " + HOLDINGS + " no balance no rows 9800 | logins 1 approvals 0");
		expect("asks for no second part after it", between.messages, List.of(login, "HKSAL", "HKKAZ", "HKWPD", "HKEND"));

		// hbci4java asks for a typed TAN before it sends the next order, so only an approval in the banking app stays open.
		MadeUpBank waiting = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 3;
			b.needTAN = Set.of("HKCAZ", "HKKAZ");
		});
		expect("the end of the dialog while the approval of another order is open", broken(waiting, b -> {
			b.asksTANForOrders = true;
			b.approvesAfter = 99;
			b.refusals.put("HKKAZ", List.of(NEEDS_TAN, "9800::Dialog abgebrochen"));
		}, GIRO, SAVINGS), GIRO + " 1234.56 no rows notAsked, " + SAVINGS + " -46.12 no rows 9800 | logins 1 approvals 1");
		expect("asks for no other approval, and not again for the first one", waiting.messages,
			List.of(login, "HKSAL", "HKCAZ", "HKSAL", "HKKAZ", "HKCAZ HKTAN", "HKTAN", "HKKAZ HKTAN", "HKEND"));
		MadeUpBank repeated = ProbeSelfTest.bankOf(b -> b.needTAN = Set.of("HKCAZ"));
		expect("the end of the dialog before an order goes again with HKTAN", broken(repeated, b -> b.closes = "HKWPD", GIRO, HOLDINGS),
			GIRO + " 1234.56 no rows notAsked, " + HOLDINGS + " no balance no rows 9800 | logins 1 approvals 0");
		expect("does not send it again", repeated.messages, List.of(login, "HKSAL", "HKCAZ", "HKWPD", "HKEND"));

		MadeUpBank last = usual();
		expect("the end of the dialog in the last answer", broken(last, b -> b.closes = "HKWPD", GIRO, HOLDINGS),
			GIRO + WHOLE.get(GIRO) + ", " + HOLDINGS + " no balance no rows 9800 | logins 1 approvals 0");
		expect("comes after every order", last.messages, List.of(login, "HKSAL", "HKCAZ", "HKWPD", "HKEND"));

		// A bank may send 9800 in the answer to the end of the dialog (HKEND) each time, which is no error.
		MadeUpBank normal = usual();
		expect("9800 at the normal end of a dialog", broken(normal, b -> b.closes = "HKEND", GIRO, SAVINGS, HOLDINGS), results(PLACES[0], Map.of()) + " | logins 1 approvals 0");
		expect("comes after every order of the refresh", sent(normal), ORDERS.get(GIRO));
		MadeUpBank comdirect = ProbeSelfTest.bankOf(b -> b.host = COMDIRECT);
		expect("9800 at the normal end of the first dialog leaves the second one", broken(comdirect, b -> {
			b.refusals.put("HKCAZ", List.of(RESEND));
			b.closes = "HKEND";
		}, GIRO), GIRO + WHOLE.get(GIRO) + " | logins 2 approvals 0");
		MadeUpBank later = usual();
		expect("the end of the bank in the second dialog", broken(later, b -> {
			b.misnumbers = "HKSAL";
			b.closes = "HKCAZ";
		}, GIRO, SAVINGS), GIRO + " no balance no rows unreadable 9800, " + SAVINGS + " no balance no rows notAsked notAsked | logins 2 approvals 0");
		expect("sends nothing after it either", sent(later), "HKSAL:6, HKCAZ:1");
	}

	/// The bank blocks the access in an answer that reads (issue #675), so nothing more goes out and no second login starts.
	/// A refused TAN is an error of its order alone (`refusedTAN`).
	static void blockThatReads() throws Exception {
		String login = "HKIDN HKVVB HKTAN", after = ", " + SAVINGS + " no balance no rows notAsked notAsked, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 0";
		for (String refusal : new String[] {BLOCKED, "9942::PIN falsch"}) {
			String code = refusal.substring(0, 4);
			MadeUpBank first = usual();
			expect("the code " + code + " in the first answer", broken(first, b -> b.refusals.put("HKSAL", List.of(refusal)), GIRO, SAVINGS, HOLDINGS),
				GIRO + " no balance no rows " + code + " notAsked" + after);
			expect("sends no order after the code " + code, first.messages, List.of(login, "HKSAL", "HKEND"));
			expect("asks the user nothing after the code " + code, ProbeSelfTest.lines.stream().filter(l -> l.contains("\"type\":\"ask\"")).count(), 0L);
		}
		MadeUpBank message = usual();
		expect("a block of the whole message", broken(message, b -> b.sends = (code, fields) -> code.equals("HIRMG") && b.messages.size() == 2 ? BLOCKED : fields, GIRO, SAVINGS, HOLDINGS),
			GIRO + " no balance no rows 9930 notAsked" + after);
		expect("sends no order after it", message.messages, List.of(login, "HKSAL", "HKEND"));
		// The bank can name the signature as the reason (HIRMS for segment 2) and refuse the order with another code.
		MadeUpBank signature = usual();
		expect("a block beside another error of the order", broken(signature, b -> b.refusals.put("HKSAL", List.of("9010::Abgelehnt'HIRMS:4:2:2+" + BLOCKED)), GIRO, SAVINGS, HOLDINGS),
			GIRO + " no balance no rows 9930 notAsked" + after);
		expect("sends no order after that one", signature.messages, List.of(login, "HKSAL", "HKEND"));
		MadeUpBank second = usual();
		expect("a block in the second answer keeps the first one", broken(second, b -> b.refusals.put("HKCAZ", List.of(BLOCKED)), GIRO, SAVINGS, HOLDINGS), GIRO + " 1234.56 no rows 9930" + after);
		expect("sends no order after the second answer", second.messages, List.of(login, "HKSAL", "HKCAZ", "HKEND"));
		MadeUpBank last = usual();
		expect("a block in the last answer", broken(last, b -> b.refusals.put("HKWPD", List.of(BLOCKED)), GIRO, HOLDINGS),
			GIRO + WHOLE.get(GIRO) + ", " + HOLDINGS + " no balance no rows 9930 | logins 1 approvals 0");
		expect("comes after every order of the refresh, and no login follows", last.messages, List.of(login, "HKSAL", "HKCAZ", "HKWPD", "HKEND"));

		MadeUpBank order = usual();
		expect("an error of one order leaves the others", broken(order, b -> {
			b.refusals.put("HKSAL", List.of("9010::Auftrag f\u00fcr dieses Konto nicht erlaubt"));
			b.sends = (code, fields) -> code.equals("HIRMG") && b.messages.size() == 2 ? "9050::Teilweise fehlerhaft" : fields;
		}, GIRO, SAVINGS, HOLDINGS), results(PLACES[0], Map.of(GIRO, " no balance 3 rows 9010")) + " | logins 1 approvals 0");
		expect("sends every order after an error of one order", sent(order), ORDERS.get(GIRO));
	}

	/// The bank refuses the approval or the typed TAN of the first account in an answer that reads. The other accounts still
	/// get their data, also the one that needs an approval of its own. A block in the same answer ends the dialog.
	static void refusedTAN() throws Exception {
		for (Integer approvals : new Integer[] {3, null}) {
			String kind = approvals == null ? "typed TAN" : "approval";
			expect("a refused " + kind + " of the first account", broken(withTANs(approvals), b -> {
				b.asksTANForOrders = true;
				b.refusesTAN = "9941::TAN abgelehnt";
			}, GIRO, SAVINGS, HOLDINGS), results(PLACES[0], Map.of(GIRO, " 1234.56 no rows " + (approvals == null ? "9941" : "approvalDeclined"))) + " | logins 1 approvals 3");
			MadeUpBank blocked = withTANs(approvals);
			expect("a block beside the refused " + kind, broken(blocked, b -> {
				b.asksTANForOrders = true;
				b.refusesTAN = "9941::TAN abgelehnt+" + BLOCKED;
			}, GIRO, SAVINGS, HOLDINGS), GIRO + " 1234.56 no rows 9930, " + SAVINGS + " -46.12 no rows notAsked, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 1 approvals 1");
			expect("sends nothing after the block", blocked.messages, List.of("HKIDN HKVVB HKTAN", "HKSAL", "HKCAZ", "HKSAL", "HKKAZ", "HKWPD", "HKCAZ HKTAN", "HKTAN", "HKEND"));
		}
	}

	/// The bank ends the dialogs of the setup with 9800, without a stored state: the one that asks for the system ID (HKSYN,
	/// the first one), and the one that brings the bank and the user parameters (the third one). Any other error there fails
	/// the setup with the words of the bank.
	static void endOfTheSetup() throws Exception {
		MadeUpBank usual = usual();
		String listed = setUp(usual);
		List<String> messages = List.copyOf(usual.messages);
		for (Map<Integer, String> ends : List.of(Map.of(1, ENDED), Map.of(3, ENDED), Map.of(1, ENDED, 3, ENDED))) {
			MadeUpBank bank = ProbeSelfTest.bankOf(b -> b.ends = ends);
			expect("the setup at a bank that sends 9800 at the end of the dialogs " + ends.keySet(), setUp(bank), listed);
			expect("sends the same messages, " + ends.keySet(), bank.messages, messages);
			expect("the accounts refresh after it, " + ends.keySet(), ProbeSelfTest.goOn(bank, 1, false, ProbeSelfTest.requested(GIRO, null), ProbeSelfTest.requested(HOLDINGS, null)),
				List.of("HKSAL:6, HKCAZ:1, HKWPD:5, " + GIRO + WHOLE.get(GIRO) + ", " + HOLDINGS + WHOLE.get(HOLDINGS)));
		}
		for (int end : new int[] {1, 3}) {
			expect("a block at the end of the dialog " + end, setUp(ProbeSelfTest.bankOf(b -> b.ends = Map.of(end, BLOCKED))), "[failed: Zugang gesperrt]");
			expect("shows the code of the block", ProbeSelfTest.lines.stream().filter(l -> l.contains("\"failed\"")).toList(), "[{\"type\":\"failed\",\"code\":\"9930\",\"text\":\"Zugang gesperrt\"}]");
			expect("a block beside 9800 at the end of the dialog " + end, setUp(ProbeSelfTest.bankOf(b -> b.ends = Map.of(end, ENDED + "+" + BLOCKED))), "[failed: Zugang gesperrt]");
			expect("another error at the end of the dialog " + end, setUp(ProbeSelfTest.bankOf(b -> b.ends = Map.of(end, "9010::Nicht verf\u00fcgbar"))), "[failed: Nicht verf\u00fcgbar]");
		}
		// The bank parameters of an older state come in an anonymous dialog, whose end is the first one of the refresh.
		MadeUpBank older = usual();
		setUp(older);
		older.ends = Map.of(1 + Collections.frequency(older.messages, "HKEND"), ENDED);
		older.messages.clear();
		older.parameterRequests = 0;
		ProbeSelfTest.stored = stateOf4_1_17();
		expect("9800 at the end of the anonymous dialog", ProbeSelfTest.refreshes(older, 1, ProbeSelfTest.requested(GIRO, null)), "[HKSAL:6, HKCAZ:1, " + GIRO + WHOLE.get(GIRO) + "]");
		expect("asks for the bank parameters once", older.parameterRequests + " " + older.messages, "1 [HKIDN HKVVB HKTAN, HKEND, HKIDN HKVVB HKTAN, HKSAL, HKCAZ, HKEND]");
	}

	/// The accounts that a setup without a stored state lists, or its error.
	private static String setUp(MadeUpBank bank) throws Exception {
		return ProbeSelfTest.refreshes(bank, 1).toString();
	}

	/// A bank that wants a TAN for the transactions of each account.
	private static MadeUpBank withTANs(Integer approvalRequests) {
		return ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = approvalRequests;
			b.needTAN = Set.of("HKCAZ", "HKKAZ");
		});
	}

	/// The return codes of an answer that does not parse, by the rules of FinTS for "?" and for binary data.
	static void returnCodes() throws Exception {
		MadeUpBank bank = usual();
		expect("a block after an escaped question mark", broken(bank, undated(GIRO).andThen(b -> {
			BinaryOperator<String> sends = b.sends;
			b.sends = (code, fields) -> sends.apply(code, fields) + (code.equals("HISAL") ? "'HIRMS:9:2:3+9050::Fehler??+" + BLOCKED : "");
		}), GIRO, SAVINGS), GIRO + " no balance no rows 9930 notAsked, " + SAVINGS + " no balance no rows notAsked notAsked | logins 1 approvals 0");
		expect("sends nothing after it", sent(bank), "HKSAL:6");
		for (String[] c : new String[][] {
			{"HIRMS:9:2:3+9050::Fehler??+9930::Zugang gesperrt'", "[3 9050 Fehler?, 3 9930 Zugang gesperrt]"},
			{"HIRMS:9:2:3+9050::Fehler?+9930?:?:Zugang'", "[3 9050 Fehler+9930::Zugang]"},
			{"HIRMS:9:2:3+9050::Fehler???'+9930::Zugang gesperrt'", "[3 9050 Fehler?', 3 9930 Zugang gesperrt]"},
			{"HIRMG:2:2+0010::Name ??'HIRMS:3:2:4+9930::Zugang gesperrt'", "[null 0010 Name ?, 4 9930 Zugang gesperrt]"},
			{"HIKAZ:4:5:3+@28@'HIRMS:9:2:3+9930::Gesperrt''HIRMS:5:2:3+9010::Abgelehnt'", "[3 9010 Abgelehnt]"},
			{"HIKAZ:4:5:3+@2900@ab'HIRMS:5:2:3+9930::Zugang gesperrt'", "[3 9930 Zugang gesperrt]"},
			{"HIRMS:5:2:3+9930::Zugang gesperrt", "[3 9930 Zugang gesperrt]"},
		}) expect("the return codes of " + c[0], UnreadableAnswer.returned(c[0]).stream().map(r -> r.segref + " " + r.code + " " + r.text).toList(), c[1]);
	}

	/// The user cancels the refresh after the last answer of the first dialog.
	static void canceledBetweenDialogs() throws Exception {
		MadeUpBank bank = usual();
		try {
			expect("no second login after a cancel between the dialogs", broken(bank, b -> {
				b.misnumbers = "HKSAL";
				b.sends = (code, fields) -> {
					if (code.equals("HISAL")) FinTSHelper.Inbox.canceled = true;
					return fields;
				};
			}, GIRO), GIRO + " no balance no rows unreadable notAsked | logins 1 approvals 0");
		} finally {
			FinTSHelper.Inbox.canceled = false;
		}
	}

	/// A bank that allows the user the method 931 beside the usual one, and wants a TAN for the transactions in CAMT.
	private static MadeUpBank withOtherMethod(Integer approvalRequests) {
		return ProbeSelfTest.bankOf(b -> {
			b.otherMethod = "931";
			b.approvalRequests = approvalRequests;
			b.saysTAN = Set.of("HKCAZ");
		});
	}

	/// The user changes the TAN method in the first dialog, so the whole refresh starts anew.
	static void changedMethod() throws Exception {
		MadeUpBank bank = withOtherMethod(null);
		expect("a change of the TAN method in the first dialog", broken(bank, b -> {
			b.asksTANForOrders = true;
			ProbeSelfTest.switches.add("931");
		}, GIRO, HOLDINGS), GIRO + WHOLE.get(GIRO) + ", " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 2 approvals 2");
		expect("sends every order again", sent(bank) + " " + bank.loginMethods, "HKSAL:6, HKCAZ:1 & HKTAN:6, HKSAL:6, HKCAZ:1 & HKTAN:6, HKWPD:5 [921, 931]");
	}

	/// The user changes the TAN method in the second dialog (issue #670), so one more dialog with the new method takes the
	/// orders without a complete answer, and every other answer stays.
	static void changedMethodInSecondDialog() throws Exception {
		MadeUpBank bank = withOtherMethod(null);
		expect("a change of the TAN method at an order of the second dialog", broken(bank, b -> {
			b.misnumbers = "HKSAL";
			b.asksTANForOrders = true;
			ProbeSelfTest.switches.add("931");
		}, HOLDINGS, SAVINGS, GIRO), results(PLACES[2], Map.of(SAVINGS, " no balance 2 rows unreadable")) + " | logins 3 approvals 2");
		expect("sends only that order again, and the statement whose second part is missing", sent(bank) + " " + bank.loginMethods,
			"HKWPD:5, HKSAL:6, HKKAZ:5, HKSAL:6, HKCAZ:1 & HKTAN:6, HKKAZ:5, HKCAZ:1 & HKTAN:6, HKKAZ:5 [921, 921, 931]");
		FinTSHelper.Passport.State state = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(ProbeSelfTest.lastState));
		expect("the next refresh starts with the new method", state.data().tanMethod, "931");

		MadeUpBank login = withOtherMethod(null);
		expect("two changes at the login of the second dialog", broken(login, b -> {
			b.misnumbers = "HKSAL";
			b.asksTANForOrders = true;
			b.sends = (code, fields) -> {
				b.asksTANForLogins |= code.equals("HISAL");
				return fields;
			};
			ProbeSelfTest.switches.addAll(List.of("931", "921"));
		}, GIRO, HOLDINGS), GIRO + " no balance 3 rows unreadable, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 4 approvals 4");
		expect("send each order once", sent(login) + " " + login.loginMethods, "HKSAL:6, HKCAZ:1 & HKTAN:6, HKWPD:5 [921, 921, 931, 921]");

		MadeUpBank approved = withOtherMethod(null);
		expect("a change at the login of the second dialog, after a TAN for an order of the first one", broken(approved, b -> {
			b.asksTANForOrders = true;
			b.sends = (code, fields) -> {
				if (code.equals("HICAZ") && b.logins == 1) {
					b.misnumbers = "HKSAL";
					b.asksTANForLogins = true;
					ProbeSelfTest.switches.add("931");
				}
				return fields;
			};
		}, GIRO, SAVINGS, HOLDINGS), results(PLACES[0], Map.of(SAVINGS, " no balance 2 rows unreadable")) + " | logins 3 approvals 3");
		expect("asks for no second TAN for that order", ProbeSelfTest.challenges, "[download, login, login]");
		expect("and sends each order once", sent(approved), "HKSAL:6, HKCAZ:1 & HKTAN:6, HKSAL:6, HKKAZ:5, HKWPD:5, HKKAZ:5");

		MadeUpBank comdirect = withOtherMethod(null);
		comdirect.host = COMDIRECT;
		comdirect.saysTAN = Set.of();
		expect("a change at the login for an order that comdirect wants again", broken(comdirect, b -> {
			b.refusals.put("HKSAL", List.of(RESEND));
			b.sends = (code, fields) -> {
				b.asksTANForLogins |= code.equals("HICAZ");
				return fields;
			};
			ProbeSelfTest.switches.add("931");
		}, GIRO), GIRO + WHOLE.get(GIRO) + " | logins 3 approvals 2");
		expect("sends it twice in all, and the transactions once", sent(comdirect), "HKSAL:6, HKCAZ:1, HKSAL:6");

		MadeUpBank approval = withOtherMethod(3);
		expect("a change while an approval waits in the second dialog, and then an answer that does not read", broken(approval, b -> {
			b.misnumbers = "HKSAL";
			b.asksTANForOrders = true;
			b.approvesAfter = 1;
			ProbeSelfTest.switches.add("931");
			text("</Document>", "").accept(b);
		}, GIRO, HOLDINGS), GIRO + " no balance no rows unreadable unreadable, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 3 approvals 2");
		expect("sends the holdings once", sent(approval), "HKSAL:6, HKCAZ:1 & HKTAN:7, HKCAZ:1 & HKTAN:7, HKWPD:5");

		MadeUpBank refused = withOtherMethod(null);
		expect("a refused login after the change keeps every answer", broken(refused, b -> {
			b.misnumbers = "HKSAL";
			b.asksTANForOrders = true;
			b.closesLogins = 3;
			ProbeSelfTest.switches.add("931");
		}, HOLDINGS, SAVINGS, GIRO), results(PLACES[2], Map.of(SAVINGS, " no balance no rows unreadable 9800", GIRO, " 1234.56 no rows 9800")) + " | logins 2 approvals 1");
	}

	/// A balance that names another subaccount (issue #656) fails its account also when it comes in the second dialog or does
	/// not read, so nothing of the other subaccount lands on it.
	static void otherSubaccount() throws Exception {
		String first = ProbeSelfTest.FIRST, second = ProbeSelfTest.SECOND, right = second + " 200.02 3 rows of 200.02 EUR";
		Consumer<MadeUpBank> other = b -> {
			b.answering = Map.of(first, "00", second, "00", "202051/00", "00", "202051/01", "00");
			b.balances = Map.of(first, "C:100,01", second, "C:100,01", "202051/00", "C:100,01", "202051/01", "C:100,01");
		};
		expect("the balance of a subaccount in the second dialog", broken(subaccounts(), b -> b.misnumbers = "HKSAL", first, second),
			first + " no balance 3 rows of 100.01 EUR unreadable, " + right + " | logins 2 approvals 0");
		expect("a balance of another subaccount in the second dialog", broken(subaccounts(), other.andThen(b -> b.misnumbers = "HKSAL"), first, second),
			first + " no balance 3 rows of 100.01 EUR unreadable, " + second + " fails: sameAccount | logins 2 approvals 0");
		for (List<Integer> versions : List.of(List.of(6), List.of(8))) {
			String name = " (HISAL " + versions.get(0) + ")";
			Consumer<MadeUpBank> undated = b -> b.sends = (code, fields) -> code.equals("HISAL") && b.messages.stream().filter("HKSAL"::equals).count() == 2
				? fields.replace(":20261103:101559", "") : fields;
			MadeUpBank own = subaccounts(), wrong = subaccounts();
			own.balanceVersions = wrong.balanceVersions = versions;
			expect("a balance without its date that names its subaccount" + name, broken(own, undated, first, second),
				first + " 100.01 3 rows of 100.01 EUR, " + second + " no balance 3 rows of 200.02 EUR unreadable | logins 1 approvals 0");
			expect("a balance without its date that names another subaccount" + name, broken(wrong, other.andThen(undated), first, second),
				first + " 100.01 3 rows of 100.01 EUR, " + second + " fails: sameAccount | logins 1 approvals 0");
		}
		String wrong = " fails: sameAccount | logins 1 approvals 0", whole = " 200.02 3 rows of 200.02 EUR | logins 1 approvals 0";
		// The number and the subnumber of the account in one, as in an IBAN. Only the IBAN says where the subnumber starts.
		for (String[] listed : new String[][] {{"20205101:02", "20205101/02"}, {"20205101:", "20205101"}, {"2020:", "2020"}}) {
			expect("the bank lists " + listed[1] + " without an IBAN and answers for 202051/01", broken(entry(listed[0], ""), b -> b.sends = (code, fields) ->
				code.equals("HISAL") ? fields.replaceFirst("^[0-9]+:[0-9]*:", "202051:01:") : fields, listed[1]), listed[1] + wrong);
		}
		for (String named : new String[] {"01", "1"}) {
			expect("the bank lists an account by its IBAN alone and answers with the subnumber " + named, broken(entry("", second), b -> b.answering = Map.of(second, named), second), second + whole);
		}
		for (String named : new String[] {"00", "0", "02"}) {
			expect("the bank lists an account by its IBAN alone and answers for 202051/" + named, broken(entry("", second), b -> b.answering = Map.of(second, named), second), second + wrong);
		}
		for (String listed : new String[] {"20205101:02", "202051:00", "202051:02", "202051:"}) {
			expect("the bank lists " + listed + " with the IBAN of 202051/01 and answers for that one", broken(entry(listed, second), b -> { }, second), second + wrong);
		}
		Consumer<MadeUpBank> undated = b -> b.sends = (code, fields) -> code.equals("HISAL") ? fields.replace(":20261103:101559", "") : fields;
		expect("a balance without its date for an account by its IBAN alone", broken(entry("", second), undated, second), second + " no balance 3 rows of 200.02 EUR unreadable | logins 1 approvals 0");
		expect("a balance without its date for another subaccount of its number", broken(entry("", second), undated.andThen(b -> b.answering = Map.of(second, "02")), second), second + wrong);
	}

	/// A bank that lists one account: `account` is its number and its subnumber, or empty.
	private static MadeUpBank entry(String account, String iban) {
		MadeUpBank bank = ProbeSelfTest.listing(List.of());
		bank.listed = List.of((account.isEmpty() ? "" : account + ":280:" + MadeUpBank.CODE) + "+" + iban + "+" + MadeUpBank.escaped(MadeUpBank.USER)
			+ "+1+EUR+Erika Mustermann++Privatkonto++HKSAL:1+HKCAZ:1+HKSPA:1");
		return bank;
	}

	/// The subaccounts 00 and 01 of one number, each with its IBAN and its own amounts.
	private static MadeUpBank subaccounts() {
		return ProbeSelfTest.listing(ProbeSelfTest.entries("00", "01"), MadeUpBank.sepa("00", ProbeSelfTest.FIRST), MadeUpBank.sepa("01", ProbeSelfTest.SECOND));
	}

	/// Orders for the full history that never went out in the first dialog. In the second one their TAN may still be for
	/// older transactions, and the user can cancel it for the last 90 days.
	static void fullHistoryInSecondDialog() throws Exception {
		Consumer<MadeUpBank> breaks = b -> {
			b.misnumbers = "HKSAL";
			b.asksTANForOrders = true;
		};
		MadeUpBank typed = ProbeSelfTest.bankOf(b -> b.saysTAN = Set.of("HKCAZ"));
		expect("the full history in the second dialog", brokenFull(typed, breaks, HOLDINGS, SAVINGS, GIRO),
			results(PLACES[2], Map.of(SAVINGS, " no balance 2 rows unreadable")) + " | logins 2 approvals 1");
		expect("its TAN may be for older transactions", ProbeSelfTest.challenges, "[download older transactions]");
		MadeUpBank skipped = ProbeSelfTest.bankOf(b -> b.saysTAN = Set.of("HKCAZ"));
		ProbeSelfTest.skips = false;
		expect("a cancel of that TAN fetches the last 90 days and keeps every other answer", brokenFull(skipped, breaks.andThen(b -> ProbeSelfTest.skips = true), HOLDINGS, SAVINGS, GIRO),
			results(PLACES[2], Map.of(SAVINGS, " no balance 2 rows unreadable")) + " | logins 3 approvals 2");
		expect("the second TAN is not for older transactions", ProbeSelfTest.challenges, "[download older transactions, download]");
		expect("only the canceled order and the one that waits for its second part go again", sent(skipped),
			"HKWPD:5, HKSAL:6, HKKAZ:5, HKSAL:6, HKCAZ:1 & HKTAN:6, HKKAZ:5, HKCAZ:1 & HKTAN:6, HKKAZ:5");
		String from = java.time.LocalDate.now().minusDays(90).toString();
		expect("their transactions start 90 days ago", ProbeSelfTest.lines.stream().filter(l -> l.contains("\"type\":\"result\""))
			.map(l -> l.contains("\"from\":\"" + from + "\"")).toList(), "[false, true, true]");
		MadeUpBank fewer = ProbeSelfTest.bankOf(b -> {
			b.saysTAN = Set.of("HKCAZ");
			b.days = "30";
		});
		brokenFull(fewer, breaks.andThen(b -> ProbeSelfTest.skips = true), HOLDINGS, SAVINGS, GIRO);
		String offered = java.time.LocalDate.now().minusDays(30).toString();
		expect("or on the first day that the bank offers", ProbeSelfTest.lines.stream().filter(l -> l.contains("\"type\":\"result\""))
			.map(l -> l.contains("\"from\":\"" + offered + "\"")).toList(), "[false, true, true]");
		MadeUpBank refused = ProbeSelfTest.bankOf(b -> b.saysTAN = Set.of("HKCAZ"));
		expect("a refused login after that cancel keeps every answer", brokenFull(refused, breaks.andThen(b -> {
			ProbeSelfTest.skips = true;
			b.closesLogins = 3;
		}), HOLDINGS, SAVINGS, GIRO), results(PLACES[2], Map.of(SAVINGS, " no balance no rows unreadable 9800", GIRO, " 1234.56 no rows 9800")) + " | logins 2 approvals 1");
	}

	/// An answer that comes after a TAN and does not read asks for its next part (3040), which the app does not get.
	static void unreadableAfterTAN() throws Exception {
		MadeUpBank bank = ProbeSelfTest.bankOf(b -> b.saysTAN = Set.of("HKCAZ"));
		expect("a CAMT document that ends early after a TAN, in the first of several answers", broken(bank, text("</Document>", "").andThen(b -> {
			b.moreCAMT = true;
			b.asksTANForOrders = true;
		}), GIRO, HOLDINGS), GIRO + " 1234.56 no rows unreadable, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 1 approvals 1");
		expect("sends no HKTAN without an order", bank.messages, "[HKIDN HKVVB HKTAN, HKSAL, HKCAZ HKTAN, HKTAN, HKWPD, HKEND]");
	}

	/// A message that fails before it goes out has no answer, also not the one of the message before.
	static void unsendable() throws Exception {
		MadeUpBank bank = usual();
		expect("transactions that hbci4java cannot send", broken(bank, b -> ProbeSelfTest.unsendable = "HKCAZ", GIRO, SAVINGS),
			GIRO + " 1234.56 no rows orderNotBuilt, " + SAVINGS + WHOLE.get(SAVINGS) + " | logins 2 approvals 0");
		expect("sends only the other orders", sent(bank), "HKSAL:6, HKSAL:6, HKKAZ:5, HKKAZ:5");
		MadeUpBank rows = usual();
		expect("a row without a date in an account without a balance", broken(rows, text("<BookgDt><Dt>2026-11-03</Dt></BookgDt><ValDt><Dt>2026-11-03</Dt></ValDt>", "")
			.andThen(b -> b.refusesBalance = true), GIRO), GIRO + " fails: unreadable | logins 1 approvals 0");
	}

	/// The diagnostic says what does not read, and quotes nothing of the answer.
	static void diagnostics() {
		expect("the shape of an answer", UnreadableAnswer.shape("HNHBK:1:3+000000000999+300+DLG90817263+2'HIRMG:2:2+0010::Guten Tag Erika'HISAL:5:6:3+202051::280:12030000+Girokonto Plus+EUR+C:1234,56:EUR++500,:EUR+M?'?+?:1'HNHBS:6:1+2'"),
			"HISAL 6+0::0:0+x+x+x:0:x++0:x+x");
		expect("the shape of an answer with a statement", UnreadableAnswer.shape("HIKAZ:3:5:3+@25@:86:Miete'HISAL:1:1+Erika'"), "HIKAZ 5+@");
		String stack = "error while storing job result data of job KUmsAllCamt: org.kapott.hbci.exceptions.HBCI_Exception: Erika 1234,56\n\tat org.kapott.hbci.GV.GVKUmsAllCamt.extractResults(GVKUmsAllCamt.java:211)\n"
			+ "Caused by: java.lang.NumberFormatException: For input string: \"Erika 1234,56\"\n\tat java.base/java.math.BigDecimal.<init>(BigDecimal.java:1)\n\tat org.kapott.hbci.structures.Value.<init>(Value.java:57)\n\t... 9 more";
		expect("the classes and the place of an error", UnreadableAnswer.diagnostic(null, stack),
			"FinTSHelper: the answer to an order does not read: HBCI_Exception, NumberFormatException at java.base/java.math.BigDecimal.<init>(BigDecimal.java:1)");
		expect("the return values of an answer that does not parse", UnreadableAnswer.returned("HNHBK:1:3+2'HIRMG:2:2+9050::Teilweise fehlerhaft?+mehr'HIRMS:3:2:4+9930::Zugang gesperrt+3040::mehr:SEITE2'HISAL:4:6+x'").stream()
			.map(r -> r.segref + " " + r.code + " " + r.text).toList(), "[null 9050 Teilweise fehlerhaft+mehr, 4 9930 Zugang gesperrt]");
	}

	static void unreadableCards() throws Exception {
		expect("a balance of a card that does not read leaves its rows, and the balance of the statement",
			broken(withCard("HKKKU", "HKKKS"), b -> b.sends = (code, fields) -> code.equals("HIKKS") ? fields.replace("1234,56", "1234,5x") : fields, CARD, GIRO),
			CARD + " -987.65 5 rows unreadable, " + GIRO + WHOLE.get(GIRO) + " | logins 1 approvals 0");
		expect("a row of a card that does not read leaves the balance of its own order",
			broken(withCard("HKKKU", "HKKKS"), b -> b.sends = (code, fields) -> code.equals("HIKKU") ? fields.replace("150,00", "") : fields, CARD, GIRO),
			CARD + " -1234.56 no rows unreadable, " + GIRO + WHOLE.get(GIRO) + " | logins 1 approvals 0");
	}

	/// The answer that does not read belongs to an order with HKTAN: its first message, or the one with the TAN.
	static void unreadableWithTAN() throws Exception {
		MadeUpBank asks = ProbeSelfTest.bankOf(b -> b.needTAN = Set.of("HKSAL"));
		expect("a balance that needs a TAN and does not read", broken(asks, undated(GIRO).andThen(b -> b.asksTANForOrders = true), GIRO, SAVINGS, HOLDINGS),
			results(PLACES[0], Map.of(GIRO, " no balance 3 rows unreadable")) + " | logins 1 approvals 2");
		MadeUpBank free = ProbeSelfTest.bankOf(b -> b.saysTAN = Set.of("HKSAL"));
		expect("a balance with HKTAN that needs no TAN and does not read", broken(free, undated(GIRO), GIRO, SAVINGS, HOLDINGS),
			results(PLACES[0], Map.of(GIRO, " no balance 3 rows unreadable")) + " | logins 1 approvals 0");
	}

	static void unreadableAtComdirect() throws Exception {
		MadeUpBank both = ProbeSelfTest.bankOf(b -> b.host = COMDIRECT);
		expect("a balance that does not read, and transactions that comdirect wants again",
			broken(both, undated(GIRO).andThen(b -> b.refusals.put("HKCAZ", List.of(RESEND))), GIRO, SAVINGS, HOLDINGS),
			results(PLACES[0], Map.of(GIRO, " no balance 3 rows unreadable")) + " | logins 2 approvals 0");
		expect("only the transactions go again", sent(both), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKWPD:5, HKKAZ:5, HKCAZ:1");

		MadeUpBank blocked = ProbeSelfTest.bankOf(b -> b.host = COMDIRECT);
		expect("a balance that does not read, transactions that comdirect wants again, and then a block",
			broken(blocked, undated(GIRO).andThen(b -> {
				b.refusals.put("HKCAZ", List.of(RESEND));
				b.refusals.put("HKKAZ", List.of(BLOCKED));
			}), GIRO, SAVINGS), GIRO + " no balance no rows unreadable 9010, " + SAVINGS + " -46.12 no rows 9930 | logins 1 approvals 0");
		MadeUpBank refused = usual();
		expect("a block in an answer that does not read ends the refresh with the words of the bank", broken(refused, undated(GIRO).andThen(b -> {
			BinaryOperator<String> sends = b.sends;
			b.sends = (code, fields) -> sends.apply(code, fields) + (code.equals("HISAL") ? "'HIRMS:9:2:3+" + BLOCKED : "");
		}), GIRO, SAVINGS, HOLDINGS), GIRO + " no balance no rows 9930 notAsked, " + SAVINGS + " no balance no rows notAsked notAsked, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 0");
		expect("and nothing goes out after the block", sent(refused), "HKSAL:6");
	}

	/// An answer with the number of another message ends the dialog, so the orders after it go out in a second one, once.
	static void secondDialog() throws Exception {
		MadeUpBank bank = usual();
		expect("an answer that ends the dialog", broken(bank, b -> b.misnumbers = "HKSAL", GIRO, SAVINGS, HOLDINGS),
			results(PLACES[0], Map.of(GIRO, " no balance 3 rows unreadable")) + " | logins 2 approvals 0");
		expect("no order goes twice", sent(bank), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKWPD:5, HKKAZ:5");
		MadeUpBank twice = usual();
		expect("two answers that each end a dialog", broken(twice, b -> {
			b.misnumbers = "HKCAZ";
			b.sends = (code, fields) -> {
				if (code.equals("HIKAZ")) b.misnumbers = "HKKAZ";
				return fields;
			};
		}, GIRO, SAVINGS, HOLDINGS), GIRO + " 1234.56 no rows unreadable, " + SAVINGS + " -46.12 no rows unreadable, " + HOLDINGS + " no balance no rows notAsked | logins 2 approvals 0");
		expect("start no third dialog", sent(twice), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5");
		MadeUpBank comdirect = ProbeSelfTest.bankOf(b -> b.host = COMDIRECT);
		expect("an order that never went out and one that comdirect wants again share the second dialog", broken(comdirect, b -> {
			b.misnumbers = "HKCAZ";
			b.refusals.put("HKSAL", List.of(RESEND));
		}, GIRO, SAVINGS), GIRO + " 1234.56 no rows unreadable, " + SAVINGS + WHOLE.get(SAVINGS) + " | logins 2 approvals 0");
		MadeUpBank unapproved = ProbeSelfTest.bankOf(b -> b.approvalRequests = 2);
		expect("a second login that the user does not approve leaves what the first dialog got", broken(unapproved, b -> {
			b.misnumbers = "HKCAZ";
			b.sends = (code, fields) -> {
				if (code.equals("HICAZ")) {
					b.asksTANForLogins = true;
					b.approvesAfter = 99;
				}
				return fields;
			};
		}, GIRO, SAVINGS), GIRO + " 1234.56 no rows unreadable, " + SAVINGS + " no balance no rows approvalExpired approvalExpired | logins 2 approvals 1");
		MadeUpBank gone = ProbeSelfTest.bankOf(b -> b.needTAN = Set.of("HKCAZ"));
		expect("no second login without a network", broken(gone, b -> {
			b.saysTAN = Set.of();
			b.gone = true;
		}, GIRO), GIRO + " 1234.56 no rows network | logins 1 approvals 0");
		MadeUpBank canceling = ProbeSelfTest.bankOf(b -> b.saysTAN = Set.of("HKSAL"));
		try {
			expect("no second login after a cancel of the user", broken(canceling, b -> {
				b.asksTANForOrders = true;
				ProbeSelfTest.cancels = true;
			}, GIRO, SAVINGS, HOLDINGS), GIRO + " no balance no rows notAsked notAsked, " + SAVINGS + " no balance no rows notAsked notAsked, " + HOLDINGS + " no balance no rows notAsked | logins 1 approvals 1");
		} finally {
			ProbeSelfTest.cancels = false;
		}
		expect("sends nothing after the cancel", sent(canceling), "HKSAL:6 & HKTAN:6");
	}

	/// An approval in the banking app that takes longer than the bank allows.
	static void expiredApproval() throws Exception {
		MadeUpBank inTime = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 3;
			b.approvesAfter = 2;
		});
		expect("an approval in time", broken(inTime, b -> b.asksTANForLogins = true, GIRO, SAVINGS), GIRO + WHOLE.get(GIRO) + ", " + SAVINGS + WHOLE.get(SAVINGS) + " | logins 1 approvals 1");
		MadeUpBank unlimited = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 0;
			b.approvesAfter = 4;
		});
		expect("a bank that sets no limit", broken(unlimited, b -> b.asksTANForLogins = true, GIRO), GIRO + WHOLE.get(GIRO) + " | logins 1 approvals 1");
		MadeUpBank login = ProbeSelfTest.bankOf(b -> b.approvalRequests = 3);
		String result = broken(login, b -> {
			b.asksTANForLogins = true;
			b.approvesAfter = 99;
		}, GIRO, SAVINGS);
		expect("an approval of the login that never comes", result, "failed: " + FinTSHelper.APPROVAL_EXPIRED + " | logins 1 approvals 1");
		MadeUpBank order = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 3;
			b.needTAN = Set.of("HKSAL");
		});
		Consumer<MadeUpBank> never = b -> {
			b.asksTANForOrders = true;
			b.approvesAfter = 99;
		};
		expect("an approval of an order that never comes, after the other orders", broken(order, never, GIRO, HOLDINGS),
			GIRO + " no balance 3 rows approvalExpired, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 1 approvals 1");
		MadeUpBank first = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 3;
			b.saysTAN = Set.of("HKSAL");
			b.host = COMDIRECT;
		});
		// hbci4java sends the other orders before it asks again whether the user approved.
		expect("an approval of the first order that never comes", broken(first, never, GIRO, HOLDINGS),
			GIRO + " no balance 3 rows approvalExpired, " + HOLDINGS + WHOLE.get(HOLDINGS) + " | logins 1 approvals 1");
		expect("asks as often as the bank allows, and once more after the first wait", first.approvalQuestions, 4);
		MadeUpBank both = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 3;
			b.needTAN = Set.of("HKCAZ", "HKKAZ");
		});
		expect("an order that waits for its own approval when another one expires is no empty answer", broken(both, never, GIRO, SAVINGS),
			GIRO + " 1234.56 no rows approvalExpired, " + SAVINGS + " -46.12 no rows approvalExpired | logins 1 approvals 2");
		MadeUpBank lost = ProbeSelfTest.bankOf(b -> {
			b.approvalRequests = 3;
			b.needTAN = Set.of("HKCAZ", "HKKAZ");
		});
		expect("nor is one that waits when the connection breaks", broken(lost, never.andThen(b -> b.breaksAfter = 2), GIRO, SAVINGS),
			GIRO + " 1234.56 no rows network, " + SAVINGS + " -46.12 no rows notAsked | logins 1 approvals 2");
	}
}
