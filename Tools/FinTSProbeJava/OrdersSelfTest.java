// Refreshes of the helper at the made-up bank: a credit card, an order that the bank wants with HKTAN after all, an
// account that the bank names by its number alone, and the first refresh after an update of hbci4java (issue #657).
// ProbeSelfTest runs them, and no message leaves the process.

import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.kapott.hbci.passport.storage.PassportData;

final class OrdersSelfTest {
	static final String IBAN = MadeUpBank.IBAN, CARD = MadeUpBank.CARD, NATIONAL = "202051::280:12030000", NAMED = IBAN + ":BYLADEM1001";
	static final String NEEDS_TAN = "9075::Starke Kundenauthentifizierung notwendig", RESEND = "9010::Bitte senden Sie die Anfrage erneut.";

	static void run() throws Exception {
		cards();
		cardWithHKTAN();
		repeatedWithHKTAN();
		repeatedAtComdirect();
		approvalsAtComdirect();
		consorsbank();
		fullHistory();
		nationalNumber();
		olderState();
	}

	static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect(name, actual, expected);
	}

	static String refresh(MadeUpBank bank, String account) throws Exception {
		return ProbeSelfTest.refreshes(bank, 1, ProbeSelfTest.requested(account, null)).get(0);
	}

	/// The segments of each message with orders, without their fields.
	static String sent(MadeUpBank bank) {
		return String.join(", ", bank.orders.stream().map(m -> String.join(" & ", java.util.Arrays.stream(m.split(" & ")).map(s -> s.substring(0, s.indexOf('+'))).toList())).toList());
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
			List.of("HKKKS:1+" + account, "HKKKU:1+" + account + "++20261001", "HKKKU:1+" + account + "++20261001+++SEITE2-CARD"));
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
			CARD + "/01 -987.65 5 rows HKKKU:1+::" + CARD + ":01:280:12030000+" + CARD + "+01+20261001");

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
		expect("nothing goes again after the bank ended the dialog", sent(ended), "HKSAL:6, HKCAZ:1");
		MadeUpBank gone = ProbeSelfTest.bankOf(b -> {
			b.needTAN = Set.of("HKCAZ");
			b.gone = true;
		});
		expect("transactions whose repeat never reached the bank are missing, and not a part", refresh(gone, IBAN), "HKSAL:6, HKCAZ:1, HKCAZ:1, " + IBAN + " 1234.56 no rows null");
		MadeUpBank half = withCard("HKKKU");
		half.gone = true;
		half.refusals.put("HKKKU", List.of("", NEEDS_TAN));
		expect("a card whose second part never came keeps what the app has", refresh(half, CARD), CARD + " no balance no rows null");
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
}
