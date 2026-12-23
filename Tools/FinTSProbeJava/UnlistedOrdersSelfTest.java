// The transactions that the list of allowed orders of an account leaves out (issue #682), over several refreshes of one
// access: what the bank gets, what the user sees, and what the state keeps. `RefreshMatrix` has one refresh of each kind
// of account. ProbeSelfTest runs it, and no message leaves the process.

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;

final class UnlistedOrdersSelfTest {
	static final String GIRO = OrdersSelfTest.GIRO, SAVINGS = OrdersSelfTest.SAVINGS, NOT_ALLOWED = "9010::Auftrag nicht erlaubt";
	/// The savings account, whose list names both of its orders, comes behind the giro account and gets everything each time.
	static final String BALANCES = "HKSAL:6, HKSAL:6, HKKAZ:5, HKKAZ:5", REST = SAVINGS + " -46.12 2 rows";
	static final String WHOLE = GIRO + " 1234.56 3 rows, " + REST, BALANCE = GIRO + " 1234.56 no rows, " + REST;

	static void run() throws Exception {
		completeList();
		rememberedRefusal();
		newParameters();
		carriedOut();
		olderTransactions();
		firstTransactions();
		withoutTheUser();
		withoutATAN();
		withoutATANMedium();
		otherErrors();
		endOfTheDialog();
		comdirect();
		unbuilt();
		nothingElseListed();
		cards();
		cardsWithoutAList();
	}

	private static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect("unlisted orders: " + name, actual, expected);
	}

	/// The orders of the giro account that the bank refuses with the return code.
	private static Map<String, String> refused = Map.of();

	/// A login whose first account has the list `orders`, at a bank that says nothing about the orders which the list leaves out.
	private static MadeUpBank bank(String orders, Consumer<MadeUpBank> rules) {
		refused = Map.of();
		ProbeSelfTest.stored = null;
		first = true;
		return ProbeSelfTest.bankOf(b -> {
			b.approved = true;
			b.unlisted = "1";
			b.userVersion = "3";
			b.rules = segment -> MadeUpBank.ordered(segment).equals(SAVINGS) ? null : refused.get(Anonymizer.Message.code(segment));
			list(b, "1", orders);
			rules.accept(b);
		});
	}

	private static void list(MadeUpBank b, String type, String orders) {
		String user = MadeUpBank.escaped(MadeUpBank.USER);
		String number = type.equals("50") ? MadeUpBank.CARD : "202051", iban = type.equals("50") ? "" : GIRO;
		b.listed = List.of(number + "::280:" + MadeUpBank.CODE + "+" + iban + "+" + user + "+" + type + "+EUR+Erika Mustermann++Privatkonto++" + orders,
			SAVINGS + "::280:" + MadeUpBank.CODE + "++" + user + "+1+EUR+Erika Mustermann++Privatkonto++HKSAL:1+HKKAZ:1");
	}

	private static boolean first;

	/// The next refresh of the access: the orders that the bank got, the results, and how often the user typed a TAN or approved.
	private static String refresh(MadeUpBank bank, String from) throws Exception {
		return refresh(bank, GIRO, from);
	}

	private static String refresh(MadeUpBank bank, String id, String from) throws Exception {
		bank.orders.clear();
		Object[] accounts = {FinTSHelper.message("account", "id", id, "iban", id.equals(GIRO) ? id : null, "from", from), ProbeSelfTest.requested(SAVINGS, null)};
		String result = (first ? ProbeSelfTest.refreshes(bank, 1, accounts) : ProbeSelfTest.goOn(bank, 1, false, accounts)).get(0);
		first = false;
		String results = String.join(", ", Arrays.stream(result.split(", ")).filter(r -> !r.matches("HK[A-Z]+:[0-9]+")).toList());
		long tans = ProbeSelfTest.asked.stream().filter("tan"::equals).count() + ProbeSelfTest.lines.stream().filter(l -> l.contains("\"kind\":\"approve\"")).count();
		media = ProbeSelfTest.asked.stream().filter("tanMedium"::equals).count();
		ProbeSelfTest.asked.clear();
		return OrdersSelfTest.sent(bank) + " | " + results + (tans == 0 ? "" : " | " + tans + " TANs");
	}

	/// The access after the refreshes with the complete list, so that the next one has the question and one login.
	private static MadeUpBank asking(Consumer<MadeUpBank> rules) throws Exception {
		MadeUpBank bank = bank("HKSAL:1", b -> b.unlisted = "0");
		refresh(bank);
		bank.unlisted = "1";
		bank.userVersion = "4";
		refresh(bank);
		bank.logins = 0;
		rules.accept(bank);
		return bank;
	}

	private static String refresh(MadeUpBank bank) throws Exception {
		return refresh(bank, ProbeSelfTest.SINCE);
	}

	/// With the usage 0 the list is complete, so an order that it leaves out never goes out.
	static void completeList() throws Exception {
		MadeUpBank bank = bank("HKSAL:1", b -> b.unlisted = "0");
		for (int i = 0; i < 2; i++) expect("a complete list gets its own orders alone", refresh(bank), BALANCES + " | " + BALANCE);
		bank = bank("HKSAL:1+HKCAZ:1", b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED);
		for (int i = 0; i < 2; i++) expect("a refused order of the list shows its error each time", refresh(bank), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 no rows 9010, " + REST);
	}

	/// The first refresh asks for each format that the bank offers, and no later one does.
	static void rememberedRefusal() throws Exception {
		MadeUpBank bank = bank("HKSAL:1", b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED, "HKKAZ", NOT_ALLOWED);
		expect("a loan refuses both formats, behind the orders of every account", refresh(bank), BALANCES + ", HKCAZ:1, HKKAZ:5 | " + BALANCE);
		for (int i = 0; i < 2; i++) expect("a later refresh does not ask again", refresh(bank), BALANCES + " | " + BALANCE);
		bank = bank("HKSAL:1", b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED);
		expect("MT940 follows a refused CAMT", refresh(bank), BALANCES + ", HKCAZ:1, HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 2 rows, " + REST);
		expect("and is an order as any other then", refresh(bank), "HKSAL:6, HKKAZ:5, HKSAL:6, HKKAZ:5, HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 2 rows, " + REST);
	}

	/// A refusal counts for the parameters under which the bank gave it. The login that brings new ones comes after the
	/// orders are chosen, so the refresh after it asks again.
	static void newParameters() throws Exception {
		List<Consumer<MadeUpBank>> changes = List.of(b -> b.userVersion = "4", b -> b.bankVersion = "79", b -> list(b, "1", "HKSAL:1+HKSPA:1"));
		for (int change = 0; change < changes.size(); change++) {
			String name = List.of("new user parameters", "new bank parameters", "another list of a bank without versions of the user parameters").get(change);
			String version = change == 2 ? "0" : "3";
			MadeUpBank bank = bank("HKSAL:1", b -> b.userVersion = version);
			refused = Map.of("HKCAZ", NOT_ALLOWED, "HKKAZ", NOT_ALLOWED);
			refresh(bank);
			expect(name + ": the refusal is remembered before", refresh(bank), BALANCES + " | " + BALANCE);
			changes.get(change).accept(bank);
			refused = Map.of();
			expect(name + " come with the login of this refresh", refresh(bank), BALANCES + " | " + BALANCE);
			expect(name + " forget the refusal", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
		}
		MadeUpBank bank = bank("HKSAL:1", b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED, "HKKAZ", NOT_ALLOWED);
		refresh(bank);
		FinTSHelper.Passport.State state = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(ProbeSelfTest.lastState));
		expect("the state holds both refusals", state.data().upd.keySet().removeIf(k -> k.toString().startsWith("_unlisted.")), true);
		ProbeSelfTest.stored = Base64.getEncoder().encodeToString(FinTSHelper.Passport.serialize(state.data(), state.tanMedium()));
		first = true;
		expect("the state of an earlier version has no refusal, so the refresh asks", refresh(bank), BALANCES + ", HKCAZ:1, HKKAZ:5 | " + BALANCE);
	}

	/// An order that the bank carried out counts as one of the list: its place, its errors, and its refusals.
	static void carriedOut() throws Exception {
		MadeUpBank bank = bank("HKSAL:1", b -> { });
		String usual = "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5 | ", error = GIRO + " 1234.56 no rows 9010, " + REST;
		expect("the bank carries out CAMT", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
		expect("and gets it beside the balance from then on", refresh(bank), usual + WHOLE);
		refused = Map.of("HKCAZ", NOT_ALLOWED);
		for (int i = 0; i < 2; i++) expect("a later refusal shows its error", refresh(bank), usual + error);
		refused = Map.of("HKCAZ", NOT_ALLOWED, "HKKAZ", NOT_ALLOWED);
		bank.userVersion = "4";
		for (int i = 0; i < 2; i++) expect("also with new user parameters", refresh(bank), usual + error);
	}

	/// The first refresh wants the full history, for which a bank can want a TAN, so the question is for 90 days.
	static void olderTransactions() throws Exception {
		MadeUpBank bank = bank("HKSAL:1", b -> { });
		String ninety = LocalDate.now().minusDays(90).toString();
		expect("the first refresh of the full history", refresh(bank, null), BALANCES + ", HKCAZ:1 | " + WHOLE);
		expect("the first order starts 90 days ago", bank.orders.get(4).contains(ninety.replace("-", "")), true);
		expect("and the app learns the first day", ((Map<?, ?>) result().get("transactions")).get("from"), ninety);
		bank.needTAN = Set.of("HKCAZ");
		bank.asksTANForOrders = true;
		expect("the full history then goes on as for any other account", refresh(bank, null), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKCAZ:1 & HKTAN:6, HKKAZ:5 | " + WHOLE + " | 1 TANs");
		expect("and has no first day", ((Map<?, ?>) result().get("transactions")).get("from"), null);
	}

	/// An account whose refreshes brought only the balance. Its first answer with transactions covers 90 days, and the app learns
	/// that it is the first one, whether the user asked or the list gained the order.
	static void firstTransactions() throws Exception {
		String ninety = LocalDate.now().minusDays(90).toString(), last = LocalDate.now().minusDays(14).toString();
		String listed = "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5 | ";
		MadeUpBank bank = bank("HKSAL:1", b -> { });
		refused = Map.of("HKCAZ", "9999::Zurzeit nicht verf\u00fcgbar");
		expect("the first refresh brings the balance alone", refresh(bank, null), BALANCES + ", HKCAZ:1 | " + BALANCE);
		refused = Map.of();
		expect("a later question brings the transactions", refresh(bank, last), BALANCES + ", HKCAZ:1 | " + WHOLE);
		expect("the question starts 90 days ago", bank.orders.get(4).contains(ninety.replace("-", "")), true);
		expect("and the app learns that these are the first transactions", transactions(), "from " + ninety + ", the first ones");
		expect("the next refresh goes on as for any account", refresh(bank, last), listed + WHOLE);
		expect("it starts at the day that the app names", bank.orders.get(1).contains(last.replace("-", "")), true);
		expect("and is not the first one", transactions(), "from " + last);
		for (String from : new String[] {last, null}) {
			String name = from == null ? "an enforced refresh" : "a refresh";
			bank = bank("HKSAL:1", b -> b.unlisted = "0");
			refresh(bank, null);
			list(bank, "1", "HKSAL:1+HKCAZ:1");
			bank.userVersion = "4";
			expect(name + ": the login brings a list with the transactions", refresh(bank, last), BALANCES + " | " + BALANCE);
			expect(name + " then asks for them", refresh(bank, from), listed + WHOLE);
			expect(name + " covers its days", transactions(), (from == null ? "everything" : "from " + ninety) + ", the first ones");
			expect(name + " sends the order for these days", bank.orders.get(1).contains(ninety.replace("-", "")), from != null);
			refresh(bank, last);
			expect(name + " comes before one as any other", transactions(), "from " + last);
		}
		// The login of the first refresh brings the longer list, so its orders are the ones of the setup.
		bank = bank("HKSAL:1", b -> b.unlisted = "0");
		ProbeSelfTest.refreshes(bank, 1);
		first = false;
		list(bank, "1", "HKSAL:1+HKCAZ:1");
		bank.userVersion = "4";
		expect("the list of the setup brings the balance alone", refresh(bank, null), BALANCES + " | " + BALANCE);
		refresh(bank, last);
		expect("the second refresh is the first one with transactions", transactions(), "from " + ninety + ", the first ones");
		// The list loses the transactions for one refresh, and an error of the bank is no balance alone.
		for (String error : List.of("", "HKSAL", "HKCAZ")) {
			bank = bank("HKSAL:1+HKCAZ:1", b -> b.unlisted = "0");
			refresh(bank, null);
			if (!error.equals("HKCAZ")) list(bank, "1", "HKSAL:1");
			bank.userVersion = "4";
			refresh(bank, last);
			refused = Map.of(error, NOT_ALLOWED);
			refresh(bank, last);
			refused = Map.of();
			list(bank, "1", "HKSAL:1+HKCAZ:1");
			bank.userVersion = "5";
			refused = Map.of(error, NOT_ALLOWED);
			refresh(bank, last);
			refused = Map.of();
			refresh(bank, last);
			expect("transactions that are back after " + (error.isEmpty() ? "the balance alone" : "an error of " + error), transactions(), error.isEmpty() ? "from " + ninety + ", the first ones" : "from " + last);
		}
		bank = bank("HKSAL:1+HKCAZ:1", b -> { });
		refresh(bank, last);
		expect("an account of an earlier version whose list has the transactions", transactions(), "from " + last);
		bank = bank("HKSAL:1", b -> OrdersSelfTest.text("</Document>", "").accept(b));
		refresh(bank, last);
		bank.sends = (code, text) -> text;
		refresh(bank, last);
		expect("an answer that does not read was not the first one", transactions(), "from " + ninety + ", the first ones");
	}

	/// The days that the transactions of the giro account cover, and whether they are the first ones.
	private static String transactions() {
		if (!(result().get("transactions") instanceof Map<?, ?> t)) return "none";
		return (t.get("from") == null ? "everything" : "from " + t.get("from")) + (Boolean.TRUE.equals(t.get("first")) ? ", the first ones" : "");
	}

	/// The bank can answer the question with a message to the phone of the user, so only a refresh that the user started asks.
	static void withoutTheUser() throws Exception {
		try {
			MadeUpBank bank = bank("HKSAL:1", b -> { });
			ProbeSelfTest.attended = false;
			for (int i = 0; i < 2; i++) expect("an automatic refresh sends no question", refresh(bank), BALANCES + " | " + BALANCE);
			ProbeSelfTest.attended = true;
			expect("a refresh of the user after it does", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
			ProbeSelfTest.attended = false;
			expect("an automatic refresh sends the order that the bank carried out", refresh(bank), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5 | " + WHOLE);
			bank = bank("HKSPA:1", b -> { });
			expect("an automatic refresh of an account whose list names nothing that the app reads", refresh(bank), "HKSAL:6, HKKAZ:5, HKKAZ:5 | " + GIRO + " fails: noJobs, " + REST);
		} finally {
			ProbeSelfTest.attended = true;
		}
	}

	private static Map<?, ?> result() {
		return ProbeSelfTest.lines.stream().map(l -> (Map<?, ?>) FinTSHelper.Json.parse(l)).filter(m -> "result".equals(m.get("type")) && GIRO.equals(m.get("account"))).findFirst().orElse(Map.of());
	}

	/// The user never types a TAN or approves for the question, and a bank that wants one is asked once.
	static void withoutATAN() throws Exception {
		for (boolean app : new boolean[] {false, true}) {
			String kind = app ? " (approval in the app)" : " (typed TAN)", tan = " & HKTAN:" + (app ? "7" : "6");
			MadeUpBank bank = bank("HKSAL:1", b -> {
				if (app) b.approvalRequests = 3;
				b.needTAN = Set.of("HKCAZ");
				b.asksTANForOrders = true;
			});
			expect("the bank refuses the order without HKTAN and then wants a TAN" + kind, refresh(bank), BALANCES + ", HKCAZ:1, HKCAZ:1" + tan + " | " + BALANCE);
			expect("the message after it is the end of the dialog, and no HKTAN goes out alone" + kind, bank.messages.subList(bank.messages.size() - 2, bank.messages.size()), "[HKCAZ HKTAN, HKEND]");
			expect("no later refresh asks" + kind, refresh(bank), BALANCES + " | " + BALANCE);
			bank = bank("HKSAL:1", b -> {
				if (app) b.approvalRequests = 3;
				b.saysTAN = Set.of("HKCAZ");
				b.asksTANForOrders = true;
			});
			expect("the bank parameters say that the order needs a TAN" + kind, refresh(bank), BALANCES + ", HKCAZ:1" + tan + " | " + BALANCE);
			expect("no later refresh asks then" + kind, refresh(bank), BALANCES + " | " + BALANCE);
			// The usual case of a bank that asks for a TAN at the login alone.
			bank = bank("HKSAL:1", b -> {
				if (app) b.approvalRequests = 3;
				b.saysTAN = Set.of("HKCAZ");
			});
			expect("the bank needs no TAN for the order after all (3076)" + kind, refresh(bank), BALANCES + ", HKCAZ:1" + tan + " | " + WHOLE);
			bank = bank("HKSAL:1", b -> {
				if (app) b.approvalRequests = 3;
				b.saysTAN = Set.of("HKCAZ");
				b.asksTANForOrders = true;
			});
			refused = Map.of("HKCAZ", NOT_ALLOWED);
			expect("a refusal of an order with HKTAN goes on with MT940" + kind, refresh(bank), BALANCES + ", HKCAZ:1" + tan + ", HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 2 rows, " + REST);
		}
		MadeUpBank two = bank("HKSAL:1", b -> {
			b.saysTAN = Set.of("HKCAZ");
			b.asksTANForOrders = true;
			b.listed = b.listed.stream().map(l -> l.replace("+HKKAZ:1", "")).toList();
		});
		expect("the question of the next account goes out without the TAN of the first one", refresh(two), "HKSAL:6, HKSAL:6, HKCAZ:1 & HKTAN:6, HKKAZ:5, HKKAZ:5 | " + BALANCE);
		MadeUpBank bank = bank("HKSAL:1", b -> { });
		refused = Map.of("HKCAZ", OrdersSelfTest.NEEDS_TAN);
		expect("the bank wants a TAN (9075) also with HKTAN", refresh(bank), BALANCES + ", HKCAZ:1, HKCAZ:1 & HKTAN:6 | " + BALANCE);
		expect("and is asked once", refresh(bank), BALANCES + " | " + BALANCE);
	}

	/// An HKTAN names the TAN medium of the user. From version 6 on, the login has one and asks for the medium when the state
	/// has none. A login at a bank with an older version has no HKTAN, so the question would open the dialog and stays away.
	static void withoutATANMedium() throws Exception {
		for (boolean known : new boolean[] {false, true}) {
			MadeUpBank bank = asking(b -> b.needTAN = Set.of("HKCAZ"));
			FinTSHelper.Passport.State state = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(ProbeSelfTest.lastState));
			Properties old = new Properties();
			state.data().bpd.forEach((key, value) -> old.setProperty(key.toString().replace("TAN2StepPar6", "TAN2StepPar5"), key.toString().matches(".*TAN2StepPar6\\.SegHead\\.version") ? "5" : value.toString()));
			state.data().bpd = old;
			ProbeSelfTest.stored = Base64.getEncoder().encodeToString(FinTSHelper.Passport.serialize(state.data(), known ? state.data().upd.getProperty("tanmedia.names") : null));
			first = true;
			expect("a bank with HKTAN 5, with " + (known ? "a" : "no") + " TAN medium in the state", refresh(bank) + " " + media, BALANCES + (known ? ", HKCAZ:1, HKCAZ:1 & HKTAN:5 | " + WHOLE : " | " + BALANCE) + " 0");
		}
	}

	/// How often the user chose a TAN medium in the last refresh.
	private static long media;

	/// No error of the bank to the question reaches the user. A code that says that the bank does not take the order for the
	/// account is a refusal, and any other one can be gone the next day, so the next refresh asks again.
	static void otherErrors() throws Exception {
		for (String code : List.of("9130", "9380")) {
			MadeUpBank bank = bank("", b -> list(b, "40", "HKSAL:1"));
			refused = Map.of("HKCAZ", code + "::Auftrag abgelehnt", "HKKAZ", code + "::Auftrag abgelehnt");
			expect("a loan refuses both formats with " + code, refresh(bank), BALANCES + ", HKCAZ:1, HKKAZ:5 | " + BALANCE);
			expect("and gets no question later after " + code, refresh(bank), BALANCES + " | " + BALANCE);
		}
		for (String code : List.of("9210", "9000", "9999")) {
			MadeUpBank bank = bank("", b -> list(b, "40", "HKSAL:1"));
			refused = Map.of("HKCAZ", code + "::Zurzeit nicht verf\u00fcgbar");
			for (int i = 0; i < 2; i++) expect("a loan shows no error with the code " + code + " that can be temporary", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
			refused = Map.of();
			expect("and the question after " + code + " stays open", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
		}
		MadeUpBank bank = bank("HKSAL:1", b -> {
			b.saysTAN = Set.of("HKCAZ");
			b.gone = true;
		});
		expect("a connection that breaks at the question is no error of the account", refresh(bank), BALANCES + ", HKCAZ:1 & HKTAN:6 | " + BALANCE);
		bank.gone = false;
		expect("and the next refresh asks again", refresh(bank), BALANCES + ", HKCAZ:1 & HKTAN:6 | " + WHOLE);
		bank = bank("HKSAL:1", b -> {
			b.saysTAN = Set.of("HKCAZ");
			b.asksTANForOrders = true;
		});
		refused = Map.of("HKCAZ", "9999::Zurzeit nicht verf\u00fcgbar");
		for (int i = 0; i < 2; i++) expect("a temporary error of an order with HKTAN", refresh(bank), BALANCES + ", HKCAZ:1 & HKTAN:6 | " + BALANCE);
		bank = bank("HKSAL:1", b -> b.saysTAN = Set.of("HKKAZ"));
		refused = Map.of("HKCAZ", NOT_ALLOWED);
		MadeUpBank parts = bank;
		bank.onOrder = () -> parts.gone = parts.orders.size() == 7;
		String tan = "HKSAL:6, HKSAL:6, HKKAZ:5 & HKTAN:6, HKKAZ:5 & HKTAN:6, ", question = "HKKAZ:5 & HKTAN:6, HKKAZ:5 & HKTAN:6 | ";
		expect("a connection that breaks between two parts leaves no half of the transactions", refresh(bank), tan + "HKCAZ:1, " + question + BALANCE);
		bank.onOrder = () -> { };
		bank.gone = false;
		expect("and the next refresh asks for both again", refresh(bank), tan + question + GIRO + " 1234.56 2 rows, " + REST);
		bank = bank("HKSAL:1", b -> OrdersSelfTest.text("</Document>", "").accept(b));
		for (int i = 0; i < 2; i++) expect("an answer with transactions that does not read shows its error", refresh(bank), BALANCES + ", HKCAZ:1 | " + GIRO + " 1234.56 no rows unreadable, " + REST);
		bank = bank("HKSAL:1", b -> { });
		refresh(bank);
		refused = Map.of("HKCAZ", "9999::Zurzeit nicht verf\u00fcgbar");
		expect("an error of an order that the bank carried out before shows", refresh(bank), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 no rows 9999, " + REST);
	}

	/// Only the end of the dialog, a block, and a wrong PIN stop it, and no listed order comes after the question.
	static void endOfTheDialog() throws Exception {
		MadeUpBank bank = bank("HKSAL:1", b -> b.closes = "HKCAZ");
		refused = Map.of("HKCAZ", NOT_ALLOWED);
		expect("the bank refuses the order and ends the dialog (9800)", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
		expect("the next refresh asks only for the other format after 9800", refresh(bank), BALANCES + ", HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 2 rows, " + REST);
		bank = bank("HKSAL:1", b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED + "+9800::Dialog abgebrochen");
		expect("both codes at the order", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
		expect("leave the other format open", refresh(bank), BALANCES + ", HKKAZ:5, HKKAZ:5 | " + GIRO + " 1234.56 2 rows, " + REST);
		bank = bank("HKSAL:1", b -> b.closes = "HKCAZ");
		refused = Map.of("HKCAZ", "9999::Zurzeit nicht verf\u00fcgbar");
		expect("a temporary error beside 9800 does not show", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
		expect("and the next refresh asks again after it", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
		bank = bank("HKSAL:1", b -> b.closes = "HKCAZ");
		expect("9800 without another error does not show", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
		expect("and the next refresh asks again after it", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
		bank = asking(b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED + "+9931::Der Zugang ist gesperrt");
		expect("a block beside the refusal shows, and nothing more goes out", refresh(bank), BALANCES + ", HKCAZ:1 | " + GIRO + " 1234.56 no rows 9931, " + REST);
		expect("no second login follows a block", bank.logins, 1);
		refused = Map.of();
		expect("a refusal beside a block is no answer about the order", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
	}

	/// comdirect can ask to send an order again, with 9010 too, which is no refusal. A second login only for the question could ask for a TAN.
	static void comdirect() throws Exception {
		MadeUpBank bank = asking(b -> b.host = "fints.comdirect.de/fints");
		refused = Map.of("HKCAZ", OrdersSelfTest.RESEND);
		expect("comdirect wants the question again", refresh(bank), BALANCES + ", HKCAZ:1 | " + BALANCE);
		expect("no second login follows", bank.logins, 1);
		refused = Map.of();
		expect("the next refresh asks again", refresh(bank), BALANCES + ", HKCAZ:1 | " + WHOLE);
		// The savings account, whose transactions are in the list, wants its order again.
		for (String answer : List.of("", NOT_ALLOWED, "9931::Der Zugang ist gesperrt")) {
			bank = asking(b -> b.host = "fints.comdirect.de/fints");
			MadeUpBank asked = bank;
			bank.rules = segment -> {
				String code = Anonymizer.Message.code(segment);
				if (code.equals("HKKAZ") && asked.logins == 1) return OrdersSelfTest.RESEND;
				return code.equals("HKCAZ") && !answer.isEmpty() ? answer : null;
			};
			bank.closes = "HKCAZ";
			boolean blocked = answer.startsWith("9931");
			expect("comdirect wants a listed order again, and ends the dialog at the question" + (answer.isEmpty() ? "" : " with " + answer.substring(0, 4)), refresh(bank) + " | logins " + bank.logins,
				"HKSAL:6, HKSAL:6, HKKAZ:5, HKCAZ:1" + (blocked ? " | " + GIRO + " 1234.56 no rows 9931, " + SAVINGS + " -46.12 no rows 9010 | logins 1" : ", HKKAZ:5, HKKAZ:5 | " + BALANCE + " | logins 2"));
		}
	}

	/// hbci4java cannot build CAMT for the first account, which has no IBAN. The question of the next account still goes out in the
	/// dialog of the refresh.
	static void unbuilt() throws Exception {
		MadeUpBank bank = asking(b -> {
			b.offersSepaAccounts = false;
			String user = MadeUpBank.escaped(MadeUpBank.USER);
			b.userVersion = "5";
			b.listed = List.of("8877665544::280:" + MadeUpBank.CODE + "++" + user + "+40+EUR+Erika Mustermann++Privatkonto++HKSAL:1",
				SAVINGS + "::280:" + MadeUpBank.CODE + "++" + user + "+1+EUR+Erika Mustermann++Privatkonto++HKSAL:1");
		});
		Object[] accounts = {ProbeSelfTest.requested("8877665544", null), ProbeSelfTest.requested(SAVINGS, null)};
		ProbeSelfTest.goOn(bank, 1, false, accounts);
		bank.orders.clear();
		bank.logins = 0;
		refused = Map.of("HKKAZ", NOT_ALLOWED);
		String result = ProbeSelfTest.goOn(bank, 1, false, accounts).get(0);
		expect("the questions of two accounts without an IBAN", OrdersSelfTest.sent(bank) + " | " + result.substring(result.indexOf("8877665544")) + " | logins " + bank.logins,
			"HKSAL:6, HKSAL:6, HKKAZ:5, HKKAZ:5, HKKAZ:5 | 8877665544 -46.12 no rows, " + REST + " | logins 1");
	}

	/// An account whose list names nothing that the app reads.
	static void nothingElseListed() throws Exception {
		String savings = "HKSAL:6, HKKAZ:5, HKKAZ:5";
		MadeUpBank bank = bank("HKSPA:1", b -> { });
		expect("the transactions alone", refresh(bank), savings + ", HKCAZ:1 | " + GIRO + " no balance 3 rows, " + REST);
		bank = bank("HKSPA:1", b -> { });
		refused = Map.of("HKCAZ", NOT_ALLOWED, "HKKAZ", NOT_ALLOWED);
		expect("fails as before after a refusal", refresh(bank), savings + ", HKCAZ:1, HKKAZ:5 | " + GIRO + " fails: noJobs, " + REST);
		expect("and also later", refresh(bank), savings + " | " + GIRO + " fails: noJobs, " + REST);
		bank = bank("HKSPA:1", b -> { });
		expect("without another account the question is the first order", ProbeSelfTest.refreshes(bank, 1, ProbeSelfTest.requested(GIRO, GIRO)), "[HKCAZ:1, " + GIRO + " no balance 3 rows]");
		bank = bank("HKWPD:1", b -> { });
		expect("a securities account gets no question", refresh(bank), "HKWPD:5, " + savings + " | " + GIRO + " 1234.56 no rows, " + REST);
	}

	/// A card without a list of orders (issue #683). One that has transactions keeps the order that brought them, because the rows of
	/// another statement have other texts and would come twice.
	static void cardsWithoutAList() throws Exception {
		String current = "HKSAL:6, HKKAZ:5, HKSAL:6, HKKAZ:5, HKKAZ:5, HKKAZ:5", dk = "DKKKU:2, HKSAL:6, HKKAZ:5, HKKAZ:5", hk = "HKKKU:1, HKSAL:6, HKKAZ:5, HKKKU:1, HKKAZ:5";
		MadeUpBank bank = withoutAList(List.of("DKKKU"));
		for (String from : new String[] {ProbeSelfTest.SINCE, null}) expect("a card that an earlier version read keeps its orders", card(bank, from, true), current);
		bank = withoutAList(List.of("DKKKU"));
		bank.listed = List.of(bank.listed.get(0).replace("+" + "+" + MadeUpBank.escaped(MadeUpBank.USER), "+" + GIRO + "+" + MadeUpBank.escaped(MadeUpBank.USER)).replace(MadeUpBank.CARD, "202051"), bank.listed.get(1));
		for (int i = 0; i < 2; i++) expect("a card with an IBAN keeps CAMT", refresh(bank), "HKSAL:6, HKCAZ:1, HKSAL:6, HKKAZ:5, HKKAZ:5 | " + WHOLE);
		bank = withoutAList(List.of("DKKKU"));
		expect("an enforced refresh as the first one after the earlier version", card(bank, null, true), current);
		bank = withoutAList(List.of("DKKKU"));
		expect("a new card gets the card statement", card(bank, null, false), dk);
		for (String from : new String[] {ProbeSelfTest.SINCE, null}) expect("and keeps it", card(bank, from, true), dk);
		bank = withoutAList(List.of("DKKKU"));
		refused = Map.of("DKKKU", NOT_ALLOWED);
		card(bank, null, false);
		expect("a card that never succeeded gets the card statement", card(bank, null, false), dk);
		bank = withoutAList(List.of("HKKKU"));
		card(bank, null, false);
		bank.cardOrders = List.of("DKKKU", "HKKKU");
		bank.bankVersion = "79";
		card(bank, ProbeSelfTest.SINCE, true);
		expect("a card with HKKKU keeps it when the bank also offers DKKKU", card(bank, ProbeSelfTest.SINCE, true), hk);
	}

	private static MadeUpBank withoutAList(List<String> offered) {
		return bank("", b -> {
			b.cardOrders = offered;
			b.balanceVersions = List.of(6);
			list(b, "50", "");
		});
	}

	/// The orders of a refresh for a card that the app refreshed before or not.
	private static String card(MadeUpBank bank, String from, boolean refreshed) throws Exception {
		bank.orders.clear();
		Object[] accounts = {FinTSHelper.message("account", "id", MadeUpBank.CARD, "from", from, "refreshed", refreshed), ProbeSelfTest.requested(SAVINGS, null)};
		if (first) ProbeSelfTest.refreshes(bank, 1, accounts);
		else ProbeSelfTest.goOn(bank, 1, false, accounts);
		first = false;
		return OrdersSelfTest.sent(bank);
	}

	/// A card gets the card statements first, and then the orders of any account.
	static void cards() throws Exception {
		expect("a card at a bank with DKKKU", card(List.of("DKKKU"), Map.of()), BALANCES + ", DKKKU:2");
		expect("a card at a bank with HKKKU", card(List.of("HKKKU"), Map.of()), BALANCES + ", HKKKU:1, HKKKU:1");
		expect("a card at a bank with both", card(List.of("DKKKU", "HKKKU"), Map.of()), BALANCES + ", DKKKU:2");
		expect("HKKKU follows a refused DKKKU", card(List.of("DKKKU", "HKKKU"), Map.of("DKKKU", NOT_ALLOWED)), BALANCES + ", DKKKU:2, HKKKU:1, HKKKU:1");
		expect("a card at a bank without card orders", card(List.of(), Map.of("HKCAZ", NOT_ALLOWED, "HKKAZ", NOT_ALLOWED)), BALANCES + ", HKKAZ:5");
	}

	private static String card(List<String> offered, Map<String, String> refusals) throws Exception {
		MadeUpBank bank = bank("", b -> {
			b.cardOrders = offered;
			list(b, "50", "HKSAL:1");
		});
		refused = refusals;
		String result = refresh(bank, MadeUpBank.CARD, ProbeSelfTest.SINCE);
		if (result.contains(" 9")) return result;
		return OrdersSelfTest.sent(bank);
	}
}
