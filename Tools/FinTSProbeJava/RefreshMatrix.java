// The matrix of issue #660: each variation of a real bank against each kind of account. The user sets up a login with
// eight accounts at the made-up bank and refreshes all of them in one dialog. A case names what each account must get. An
// account without an entry in the case gets everything, so a case also shows that no other account loses its data.
//
// A result comes from the spec of add-fints-banking, and never from what the helper does. A case that the helper does not
// meet yet is `known`: it holds the right result, the one of today, and the reason, and fails once the result changes.

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIUtilsInternal;
import org.kapott.hbci.structures.Konto;

final class RefreshMatrix {
	/// The kinds of accounts. The one in US dollars has the number of the giro account and no IBAN, and the subaccount has
	/// that number and the subnumber 01.
	enum Kind {
		GIRO("202051", "", ProbeSelfTest.FIRST, "1", "EUR", "C:100,01", "HKSAL HKCAZ HKSPA", "100.01 3 rows of 100.01 EUR"),
		SAVINGS("202099", "", ProbeSelfTest.DOLLARS, "10", "EUR", "C:400,04", "HKSAL HKKAZ HKSPA", "400.04 2 rows of 400.04 EUR"),
		CARD_DK(MadeUpBank.CARD, "", null, "50", "EUR", null, "DKKKU", "-1234.56 1 rows"),
		CARD_HK("6543210987654321", "", null, "50", "EUR", null, "HKKKU HKKKS", "-1234.56 5 rows"),
		SECURITIES("7654321987", "", null, "30", "EUR", null, "HKWPD", "1234.56 no rows"),
		LOAN("8877665544", "", null, "40", "EUR", "D:500,05", "HKSAL", "-500.05 no rows"),
		DOLLARS("202051", "", null, "1", "USD", "C:300,03:USD", "HKSAL HKKAZ", "300.03 2 rows of 300.03 USD"),
		SUBACCOUNT("202051", "01", ProbeSelfTest.SECOND, "1", "EUR", "C:200,02", "HKSAL HKCAZ HKSPA", "200.02 3 rows of 200.02 EUR");

		final String number, subnumber, iban, type, currency, balance, whole;
		final List<String> orders;

		Kind(String number, String subnumber, String iban, String type, String currency, String balance, String orders, String whole) {
			this.number = number;
			this.subnumber = subnumber;
			this.iban = iban;
			this.type = type;
			this.currency = currency;
			this.balance = balance;
			this.orders = List.of(orders.split(" "));
			this.whole = whole;
		}
	}

	static final List<Kind> ALL = List.of(Kind.values()), WITH_IBAN = ALL.stream().filter(k -> k.iban != null).toList(), CARDS = List.of(Kind.CARD_DK, Kind.CARD_HK);

	/// The fields of an entry of the account data (HIUPD 6) in their order.
	enum Field { ACCOUNT, IBAN, CUSTOMER, TYPE, CURRENCY, NAME, SECOND_NAME, PRODUCT, LIMIT, ORDERS, DATA }

	/// The bank codes of the access, of another bank, and of one that merged into the bank of the access, each with its BIC.
	/// The bank list of hbci4java has the first two.
	static final String OWN = MadeUpBank.CODE, OTHER = "30330800", MERGED = "12030001";
	static final Map<String, String> BICS = Map.of(OWN, "BYLADEM1001", OTHER, "BIWBDE33303", MERGED, "BYLADEM1001");

	/// How the bank treats the account number in an order that has a place for the IBAN.
	enum Number { FREE, REQUIRED, FORBIDDEN }

	/// The made-up bank with one account of each kind.
	static final class Login {
		final MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
			b.balanceVersions = List.of(6, 8);
			b.cardOrders = List.of("DKKKU", "HKKKU", "HKKKS");
		});
		final Map<Kind, EnumMap<Field, String>> entries = new EnumMap<>(Kind.class);
		final Map<Kind, String> codes = new EnumMap<>(Kind.class), ibans = new EnumMap<>(Kind.class);
		/// The orders of an account that the bank refuses each time, with the return code.
		final Map<Kind, String> refused = new EnumMap<>(Kind.class);
		Number number = Number.FREE;
		/// The bank sends the IBANs and the BICs with the SEPA account data.
		boolean sendsIBANs = true, sendsBICs = true;
		/// Entries for no account, before each account of the list.
		boolean withEmptyEntries;

		Login() {
			for (Kind k : ALL) {
				codes.put(k, OWN);
				if (k.iban != null) ibans.put(k, k.iban);
				entries.put(k, new EnumMap<>(Map.of(Field.ACCOUNT, account(k), Field.IBAN, k.iban == null ? "" : k.iban, Field.CUSTOMER, MadeUpBank.escaped(MadeUpBank.USER), Field.TYPE, k.type,
					Field.CURRENCY, k.currency, Field.NAME, k.name(), Field.PRODUCT, "Privatkonto", Field.ORDERS, orders(k.orders))));
			}
		}

		static String orders(List<String> codes) {
			return codes.stream().map(c -> c + ":1").collect(Collectors.joining("+"));
		}

		String account(Kind k) {
			return k.number + ":" + k.subnumber + ":280:" + codes.get(k);
		}

		/// Gives the account the bank code of another bank, and an IBAN with it.
		void move(Kind k, String code) {
			codes.put(k, code);
			entries.get(k).put(Field.ACCOUNT, account(k));
			if (k.iban == null) return;
			String iban = HBCIUtils.getIBANForKonto(new Konto("DE", code, k.iban.substring(12)));
			ibans.put(k, iban);
			entries.get(k).put(Field.IBAN, iban);
		}

		void leaveOut(Kind k, Field... fields) {
			for (Field f : fields) entries.get(k).put(f, "");
		}

		/// Gives the bank what the case says.
		void open() {
			bank.listed = new ArrayList<>();
			bank.sepaAccounts = new ArrayList<>();
			bank.offersSepaAccounts = sendsIBANs;
			bank.balances = new HashMap<>();
			for (Kind k : ALL) {
				if (withEmptyEntries) bank.listed.add("++" + MadeUpBank.escaped(MadeUpBank.USER) + "+++Erika Mustermann++++HKTAB:1");
				bank.listed.add(Arrays.stream(Field.values()).map(f -> entries.get(k).getOrDefault(f, "")).collect(Collectors.joining("+")).replaceAll("\\++$", ""));
				String iban = ibans.get(k), number = k.subnumber.isEmpty() ? k.number : k.number + "/" + k.subnumber;
				if (iban != null) bank.sepaAccounts.add("J:" + iban + ":" + (sendsBICs ? BICS.get(iban.substring(4, 12)) : "") + ":" + account(k));
				// The number alone names the account in dollars, and the IBAN names the one in euro.
				if (k.balance == null) continue;
				if (iban != null) bank.balances.put(iban, k.balance);
				bank.balances.put(number, k.balance);
			}
			bank.answering = Map.of(ibans.get(Kind.SUBACCOUNT), "01", "202051/01", "01");
			bank.rules = this::refusal;
		}

		/// The rules of a bank for an order: it names an account of the login by its own values and asks for what the account allows.
		private String refusal(List<List<String>> segment) {
			String code = Anonymizer.Message.code(segment), named = MadeUpBank.ordered(segment);
			List<String> account = segment.get(1);
			boolean byIBAN = ibans.containsValue(named), hasPlace = byIBAN || account.get(0).isEmpty();
			Kind kind = ALL.stream().filter(k -> byIBAN ? named.equals(ibans.get(k)) : named.equals(k.subnumber.isEmpty() ? k.number : k.number + "/" + k.subnumber))
				.reduce((a, b) -> b).orElse(null);
			if (kind == null) return "9010::Konto unbekannt";
			String bankCode = account.size() > 3 ? account.get(account.size() - 1) : "";
			if (!bankCode.isEmpty() && !bankCode.equals(codes.get(kind))) return "9010::Konto dieser Bank unbekannt";
			if (byIBAN && !account.get(1).equals(BICS.get(named.substring(4, 12)))) return "9160::BIC passt nicht zur IBAN";
			if (hasPlace && !CARDS.contains(kind)) {
				if (number == Number.REQUIRED && bankCode.isEmpty()) return "9160::Kontonummer fehlt";
				if (number == Number.FORBIDDEN && !bankCode.isEmpty()) return "9160::Kontonummer nicht erlaubt";
			}
			if (!kind.orders.contains(code)) return "9010::Auftrag f\u00fcr dieses Konto nicht erlaubt";
			if (refused.containsKey(kind)) return refused.get(kind);
			// The bank has no transaction of today.
			boolean today = segment.stream().skip(2).anyMatch(f -> f.get(0).equals(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)));
			return today ? "3010::Es liegen keine Ums\u00e4tze vor" : null;
		}
	}

	/// What the helper does today in place of the right result, and why it stays so.
	record Known(String now, String reason) { }

	/// One variation: what the bank does from the setup on, what it does after a usual setup, the results that are not the
	/// whole data, and how often the user approves an order.
	static final class Case {
		final String name;
		Consumer<Login> bank, later = l -> { };
		Consumer<Properties> earlier;
		String from = ProbeSelfTest.SINCE;
		final Map<Kind, String> results = new EnumMap<>(Kind.class);
		final Map<Kind, Known> known = new EnumMap<>(Kind.class);
		String asked;
		boolean inApp;

		Case(String name) {
			this.name = name;
		}

		/// The bank does it from the setup on. Without it the case goes on after the setup at the usual bank.
		Case bank(Consumer<Login> bank) {
			this.bank = bank;
			return this;
		}

		Case later(Consumer<Login> later) {
			this.later = later;
			return this;
		}

		/// Changes the account data of the state before the refresh, as an earlier version of the helper stored it.
		Case earlier(Consumer<Properties> earlier) {
			this.earlier = earlier;
			return this;
		}

		Case gets(String result, Kind... kinds) {
			for (Kind k : kinds) results.put(k, result);
			return this;
		}

		Case known(String now, String reason, Kind... kinds) {
			for (Kind k : kinds) known.put(k, new Known(now, reason));
			return this;
		}

		/// The requests to the user during the refresh, such as "3 approve".
		Case asks(String asked) {
			this.asked = asked;
			return this;
		}

		/// The user approves in the banking app, about which the bank allows 3 questions, and types no TAN.
		Case inApp() {
			inApp = true;
			return this;
		}

		Case fullHistory() {
			from = null;
			return this;
		}
	}

	static List<Case> cases() {
		List<Case> all = new ArrayList<>();
		all.add(new Case("a bank that answers as the specification reads").asks("nothing"));

		// The list of accounts (HIUPD).
		for (Kind k : WITH_IBAN) all.add(new Case("the entry of " + k + " has an IBAN and no account number").bank(l -> l.leaveOut(k, Field.ACCOUNT)));
		all.add(new Case("the state of an earlier version has entries without an account number").earlier(upd -> {
			for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).iban != null) for (String part : List.of("number", "KIK.blz", "KIK.country")) upd.remove(HBCIUtilsInternal.withCounter("KInfo", i) + ".KTV." + part);
		}));
		all.add(new Case("an entry for no account comes before each account").bank(l -> l.withEmptyEntries = true));
		for (Kind k : ALL) all.add(new Case(k + " has another bank code, and the bank sends no BIC").bank(l -> {
			l.move(k, OTHER);
			l.sendsBICs = false;
		}));
		all.add(new Case("each account has another bank code than its IBAN, and the bank sends no BIC").bank(l -> {
			for (Kind k : ALL) {
				l.codes.put(k, OTHER);
				l.entries.get(k).put(Field.ACCOUNT, l.account(k));
			}
			l.sendsBICs = false;
		}));
		all.add(new Case("each account has the bank code of a merged bank, and the bank sends no BIC").bank(l -> {
			ALL.forEach(k -> l.move(k, MERGED));
			l.sendsBICs = false;
		}));
		// The made-up bank takes all orders under the customer ID of the access. A bank that does not is #685.
		all.add(new Case("each account has a customer ID of its own").bank(l -> ALL.forEach(k -> l.entries.get(k).put(Field.CUSTOMER, "kunde" + k.ordinal()))));
		all.add(new Case("the bank fills every optional field").bank(l -> ALL.forEach(k -> l.entries.get(k).putAll(Map.of(Field.SECOND_NAME, "Max Mustermann", Field.LIMIT, "T:1000,:EUR", Field.DATA, "Muster")))));
		all.add(new Case("the list of allowed orders is not complete (UPA usage 1), and it names every order").bank(l -> l.bank.unlisted = "1"));
		all.add(new Case("the list of allowed orders is not complete (UPA usage 1), and it leaves out the transactions").bank(l -> {
			l.bank.unlisted = "1";
			for (Kind k : ALL) if (k.orders.contains("HKSAL")) l.entries.get(k).put(Field.ORDERS, "HKSAL:1");
			l.entries.get(Kind.CARD_HK).put(Field.ORDERS, "HKKKS:1");
		}));
		fields(all);
		cardsWithoutAList(all);
		incompleteLists(all);

		// The account number in the orders with an IBAN, at a bank whose orders all have a place for the IBAN.
		for (Number number : List.of(Number.REQUIRED, Number.FORBIDDEN)) {
			Case c = new Case("the account number beside the IBAN is " + number).bank(l -> {
				l.number = number;
				l.bank.allowsNationalNumber = number == Number.REQUIRED;
				l.bank.balanceVersions = List.of(8);
				l.bank.kazVersions = List.of(7);
			});
			all.add(number == Number.REQUIRED ? c : c.gets("fails: noIBAN", Kind.LOAN, Kind.DOLLARS));
		}

		// The approval of an order.
		all.add(new Case("each order needs HKTAN (9075) and no TAN").later(l -> l.bank.needTAN = Set.copyOf(MadeUpBank.ORDERS)).asks("nothing"));
		for (String order : MadeUpBank.ORDERS) {
			long accounts = ALL.stream().filter(k -> k.orders.contains(order)).count();
			// The bank answers these two in two parts, and the made-up bank asks for a TAN for each message with an order.
			if (TWO_PARTS.contains(order)) accounts *= 2;
			String tans = accounts + " tan";
			all.add(new Case(order + " needs HKTAN (9075) and a TAN").later(l -> {
				l.bank.needTAN = Set.of(order);
				l.bank.asksTANForOrders = true;
			}).asks(tans));
		}
		for (Kind k : ALL) {
			all.add(new Case("each order of " + k + " gets 9075 also with HKTAN").later(l -> l.refused.put(k, OrdersSelfTest.NEEDS_TAN))
				.gets("no balance no rows 9075" + (List.of(Kind.CARD_DK, Kind.SECURITIES, Kind.LOAN).contains(k) ? "" : " 9075"), k).asks("nothing"));
			String order = k == Kind.CARD_HK ? "HKKKU" : k.orders.contains("HKCAZ") ? "HKCAZ" : k.orders.contains("HKKAZ") ? "HKKAZ" : k.orders.get(0);
			boolean balance = !order.equals(k.orders.get(0)) || k == Kind.CARD_HK;
			all.add(new Case("no approval of " + order + " for " + k + " before the last allowed question").inApp().later(l -> {
				l.bank.needTAN = Set.of(order + " " + (k.iban != null && order.equals("HKCAZ") ? k.iban : k.subnumber.isEmpty() ? k.number : k.number + "/" + k.subnumber));
				l.bank.asksTANForOrders = true;
				l.bank.approvesAfter = 99;
				l.bank.waits = RECEIVED_AND_OPEN;
			}).gets((balance ? k.whole.substring(0, k.whole.indexOf(' ')) : "no balance") + " no rows approvalExpired", k).asks("1 approve"));
		}
		all.add(new Case("0010 beside 3956 while the approval of the login is open").inApp().later(l -> {
			l.bank.asksTANForLogins = true;
			l.bank.approvesAfter = 2;
			l.bank.waits = RECEIVED_AND_OPEN;
		}).asks("1 approve"));
		// One for the login, and one for each of the 16 messages with an order.
		for (String codes : List.of(RECEIVED + "+" + OTHER_CHANNEL, OTHER_CHANNEL + "+" + RECEIVED)) {
			all.add(new Case("an approval in the app of the login and of each order with " + codes).inApp().later(l -> {
				l.bank.asksTANForLogins = l.bank.asksTANForOrders = true;
				l.bank.needTAN = Set.copyOf(MadeUpBank.ORDERS);
				l.bank.asks = codes;
			}).asks("17 approve"));
		}
		all.add(new Case("an empty list of TAN media").bank(l -> l.bank.media = "0"));

		// The transactions. The owner decides whether a pending row without a date gets a day (#684).
		for (Kind k : List.of(Kind.GIRO, Kind.SUBACCOUNT)) {
			String amount = k.balance.substring(2).replace(',', '.');
			all.add(new Case("a pending CAMT transaction of " + k + " without a date").later(l -> l.bank.sends = (code, fields) ->
				code.equals("text") && fields.contains("PDNG") && fields.contains(">" + amount + "<") ? fields.replace(BOOKED, "").replace(VALUE, "") : fields).gets(amount + " no rows unreadable", k));
		}
		all.add(new Case("pending CAMT transactions with a value date alone").later(l -> l.bank.sends = (code, fields) ->
			code.equals("text") && fields.contains("PDNG") ? fields.replace(BOOKED, "") : fields));
		all.add(new Case("a normal refresh at a bank that offers 0 days").bank(l -> l.bank.days = "0"));
		all.add(new Case("the full history at a bank that offers 0 days").bank(l -> l.bank.days = "0").fullHistory());
		return all;
	}

	/// The optional fields of an entry (HIUPD), each left out for every account, and then all of them.
	private static void fields(List<Case> all) {
		for (Field f : List.of(Field.TYPE, Field.CURRENCY, Field.PRODUCT)) all.add(new Case("no entry has the field " + f).bank(l -> ALL.forEach(k -> l.leaveOut(k, f))));
		all.add(new Case("no entry has a bank code").bank(l -> ALL.forEach(k -> l.entries.get(k).put(Field.ACCOUNT, k.number + ":" + k.subnumber + ":280"))));
		// The balance names the subaccount 01, so the account without a subnumber gets nothing.
		all.add(new Case("no entry has a subnumber").bank(l -> l.entries.get(Kind.SUBACCOUNT).put(Field.ACCOUNT, Kind.SUBACCOUNT.number + "::280:" + OWN)).gets("fails: sameAccount", Kind.SUBACCOUNT));
		all.add(new Case("no entry has the IBAN, which comes with the SEPA account data").bank(l -> ALL.forEach(k -> l.leaveOut(k, Field.IBAN))));
		// Nothing tells the giro account from the one in dollars then (#685).
		all.add(new Case("the bank sends no IBAN").bank(l -> {
			ALL.forEach(k -> l.leaveOut(k, Field.IBAN));
			l.sendsIBANs = false;
		}).gets(ONE_ID, Kind.GIRO, Kind.DOLLARS).gets("200.02 no rows noIBAN", Kind.SUBACCOUNT));

		// Without a list of orders the helper asks for what the bank offers, and the bank refuses what the account does not allow.
		all.add(new Case("no entry has a list of orders").bank(l -> ALL.forEach(k -> l.leaveOut(k, Field.ORDERS)))
			.gets("400.04 no rows 9010", Kind.SAVINGS).gets("-500.05 no rows 9010", Kind.LOAN).gets(ONE_REFUSED, Kind.CARD_HK));
		Field[] optional = {Field.IBAN, Field.TYPE, Field.CURRENCY, Field.PRODUCT, Field.ORDERS};
		all.add(new Case("no entry has an optional field beside the account, and the IBAN comes with the SEPA account data").bank(l -> ALL.forEach(k -> l.leaveOut(k, optional)))
			.gets("400.04 no rows 9010", Kind.SAVINGS).gets("-500.05 no rows 9010", Kind.LOAN).gets(REFUSED, Kind.SECURITIES, Kind.CARD_DK, Kind.CARD_HK));
		all.add(new Case("no entry has an optional field beside the account, and the bank sends no IBAN").bank(l -> {
			ALL.forEach(k -> l.leaveOut(k, optional));
			l.sendsIBANs = false;
		}).gets(ONE_ID, Kind.GIRO, Kind.DOLLARS).gets("200.02 no rows 9010", Kind.SUBACCOUNT).gets("-500.05 no rows 9010", Kind.LOAN)
			.gets(REFUSED, Kind.SECURITIES, Kind.CARD_DK, Kind.CARD_HK));
	}

	/// Only the parameters of the bank tell which card statement a card without a list of orders gets (issue #683). The bank
	/// carries out DKKKU for the one card, and HKKKU and HKKKS for the other one.
	private static void cardsWithoutAList(List<Case> all) {
		all.add(withoutAList("DKKKU").gets(ONE_REFUSED, Kind.CARD_HK));
		all.add(withoutAList("HKKKU").gets(ONE_REFUSED, Kind.CARD_DK).gets("-987.65 5 rows", Kind.CARD_HK));
		all.add(withoutAList("HKKKU", "HKKKS").gets(REFUSED, Kind.CARD_DK));
		all.add(withoutAList("DKKKU", "HKKKU", "HKKKS").gets(ONE_REFUSED, Kind.CARD_HK));
		// Without a card statement the helper asks for the balance and the transactions, as for any other account.
		all.add(withoutAList().gets(REFUSED, Kind.CARD_DK, Kind.CARD_HK));
	}

	private static Case withoutAList(String... offered) {
		return new Case("no card has a list of orders, and the bank offers " + (offered.length == 0 ? "no card order" : String.join(", ", offered))).bank(l -> {
			l.bank.cardOrders = List.of(offered);
			CARDS.forEach(k -> l.leaveOut(k, Field.ORDERS));
		});
	}

	/// A list that leaves out the transactions (issue #682), which only the usage 1 opens. `UnlistedOrdersSelfTest` has the later refreshes.
	private static void incompleteLists(List<Case> all) {
		all.add(new Case("the list of allowed orders is complete (UPA usage 0), and it leaves out the transactions").bank(l -> balanceAlone(l, "0"))
			.gets("100.01 no rows", Kind.GIRO).gets("400.04 no rows", Kind.SAVINGS).gets("300.03 no rows", Kind.DOLLARS).gets("200.02 no rows", Kind.SUBACCOUNT));
		all.add(new Case("the transactions that the list leaves out need HKTAN (9075) and no TAN").bank(l -> balanceAlone(l, "1")).later(l -> l.bank.needTAN = Set.of("HKCAZ", "HKKAZ")).asks("nothing"));
		all.add(new Case("the transactions that the list leaves out need a TAN").bank(l -> balanceAlone(l, "1")).later(l -> {
			l.bank.needTAN = Set.of("HKCAZ", "HKKAZ");
			l.bank.asksTANForOrders = true;
		}).gets("100.01 no rows", Kind.GIRO).gets("400.04 no rows", Kind.SAVINGS).gets("300.03 no rows", Kind.DOLLARS).gets("200.02 no rows", Kind.SUBACCOUNT).asks("nothing"));
	}

	private static void balanceAlone(Login l, String usage) {
		l.bank.unlisted = usage;
		for (Kind k : ALL) if (k.orders.contains("HKSAL")) l.entries.get(k).put(Field.ORDERS, "HKSAL:1");
	}

	static final Set<String> TWO_PARTS = Set.of("HKKAZ", "HKKKU");
	static final String UNLISTED = "not listed", ONE_ID = "one ID for two accounts", REFUSED = "no balance no rows 9010 9010", ONE_REFUSED = "no balance no rows 9010";
	static final String RECEIVED = "0030::Auftrag empfangen", OTHER_CHANNEL = "3955::Freigabe in der App", RECEIVED_AND_OPEN = "0010::Auftrag entgegengenommen+3956::Freigabe steht noch aus";
	static final String BOOKED = "<BookgDt><Dt>2026-11-03</Dt></BookgDt>", VALUE = "<ValDt><Dt>2026-11-03</Dt></ValDt>";

	static void run() throws Exception {
		for (Case c : cases()) run(c);
	}

	/// The states and the accounts of the setup at the usual bank, by whether the user approves in the app.
	private static final Map<Boolean, String> usualStates = new HashMap<>();
	private static final Map<Boolean, List<Map<?, ?>>> usualAccounts = new HashMap<>();

	static void run(Case c) throws Exception {
		Login login = new Login();
		if (c.inApp) login.bank.approvalRequests = 3;
		if (c.bank != null) c.bank.accept(login);
		login.open();
		String state = usualStates.get(c.inApp);
		List<Map<?, ?>> listed = usualAccounts.get(c.inApp);
		if (c.bank != null || state == null) {
			ProbeSelfTest.stored = null;
			String setup = ProbeSelfTest.refreshes(login.bank, 1).get(0);
			state = ProbeSelfTest.lastState;
			listed = listed();
			if (listed.isEmpty()) ProbeSelfTest.expect(c.name + ": the setup", setup, "a list of accounts");
			if (c.bank == null) {
				usualStates.put(c.inApp, state);
				usualAccounts.put(c.inApp, listed);
			}
		}
		if (c.earlier != null) {
			FinTSHelper.Passport.State stored = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state));
			c.earlier.accept(stored.data().upd);
			state = Base64.getEncoder().encodeToString(FinTSHelper.Passport.serialize(stored.data(), stored.tanMedium()));
		}
		login.bank.approved = true;
		login.bank.approvalQuestions = 0;
		c.later.accept(login);
		Map<Kind, String> ids = new EnumMap<>(Kind.class);
		List<Object> requests = new ArrayList<>();
		for (Map<?, ?> a : listed) {
			// As `FinTSAccount` of the app: the IBAN is the ID, or else the number with the subnumber, and no currency is the euro.
			String iban = FinTSHelper.string(a, "iban"), number = FinTSHelper.string(a, "number"), subnumber = FinTSHelper.string(a, "subnumber"), currency = FinTSHelper.string(a, "currency");
			String id = iban != null ? iban : subnumber == null ? number : number + "/" + subnumber;
			Kind kind = Kind.valueOf(FinTSHelper.string(a, "owner").replaceAll(" .*", ""));
			// The IBAN of the subaccount has the subnumber behind the number.
			boolean joined = kind == Kind.SUBACCOUNT && login.entries.get(kind).get(Field.ACCOUNT).isEmpty();
			ProbeSelfTest.expect(c.name + ": the account number of " + kind + " in the setup", number, joined ? "20205101" : kind.number);
			String sent = login.ibans.get(kind), code = sent == null ? login.codes.get(kind) : sent.substring(4, 12);
			ProbeSelfTest.expect(c.name + ": the BIC of " + kind + " in the setup", FinTSHelper.string(a, "bic"), BICS.get(code));
			ids.put(kind, id);
			requests.add(FinTSHelper.message("account", "id", id, "iban", iban, "currency", currency == null ? "EUR" : currency, "from", c.from));
		}
		// The app asks for no account whose ID another one has (`FinTSConnector`).
		Predicate<String> shared = id -> ids.values().stream().filter(id::equals).count() > 1;
		requests.removeIf(r -> shared.test(FinTSHelper.string((Map<?, ?>) r, "id")));
		ProbeSelfTest.stored = state;
		String result = ProbeSelfTest.refreshes(login.bank, 1, requests.toArray()).get(0);
		List<String> parts = List.of(result.split(", "));
		for (Kind k : ALL) {
			String id = ids.get(k), right = c.results.getOrDefault(k, k.whole);
			String got = id == null ? UNLISTED : shared.test(id) ? ONE_ID : parts.stream().filter(p -> p.startsWith(id + " ")).map(p -> p.substring(id.length() + 1)).reduce((a, b) -> a + " and " + b).orElse(result);
			Known known = c.known.get(k);
			if (known == null) ProbeSelfTest.expect(c.name + ": " + k, got, right);
			else ProbeSelfTest.expect(c.name + ": " + k + ", known because " + known.reason() + (got.equals(right) ? " It is right now, so remove the mark" : ""), got, known.now());
		}
		if (c.asked != null) ProbeSelfTest.expect(c.name + ": the requests to the user", asked(), c.asked);
	}

	private static List<Map<?, ?>> listed() {
		List<Map<?, ?>> listed = new ArrayList<>();
		for (String line : ProbeSelfTest.lines) {
			if (FinTSHelper.Json.parse(line) instanceof Map<?, ?> m && "accounts".equals(m.get("type"))) for (Object a : (List<?>) m.get("accounts")) listed.add((Map<?, ?>) a);
		}
		return listed;
	}

	/// The kinds of requests to the user in the last run, each with its count, without the PIN and the TAN medium, which the
	/// self-test does not keep between two runs.
	private static String asked() {
		List<String> kinds = new ArrayList<>(ProbeSelfTest.asked);
		for (String line : ProbeSelfTest.lines) if (line.contains("\"kind\":\"approve\"")) kinds.add("approve");
		String counted = kinds.stream().filter(k -> !k.equals("pin") && !k.equals("tanMedium")).distinct().map(k -> kinds.stream().filter(k::equals).count() + " " + k).collect(Collectors.joining(", "));
		return counted.isEmpty() ? "nothing" : counted;
	}
}
