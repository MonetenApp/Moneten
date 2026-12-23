// A bank that does not exist, for the self-test of the probe. It answers FinTS messages in memory, made up from the
// specification FinTS 3.0. It is no recording: every name, account, and amount is made up, the bank code and the IBAN
// are the test IBAN DE02120300000000202051 of the project, and no answer comes from a real bank.
//
// The login has a current account with CAMT, one with MT940 in two parts, and a securities account. The first login
// asks for a TAN, and the later ones do not.

import java.io.IOException;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.UnaryOperator;

final class MadeUpBank {
	enum Mode { ANSWERS, REFUSES, UNKNOWN_PRODUCT }

	static final String CODE = "12030000", IBAN = "DE02120300000000202051", USER = "erika'm77", PIN = "ge+heim?42", TAN = "836254", PRODUCT = "MADEUP0PRODUCT4711";

	/// Every personal value of the dialogs, as text. None of them may be in a recording.
	static final List<String> VALUES = List.of(CODE, IBAN, USER, PIN, TAN, PRODUCT, "Musterbank eG", "SYS:4711815", "DLG90817263", "REF5544332", "202051", "4711223344", "7654321987",
		"BYLADEM1001", "Erika Mustermann", "Mustermann", "Erikas Handy", "0171*****89", "Privatkonto", "Girokonto Plus", "Bitte Auftrag 5544332 freigeben", "Guten Tag Erika",
		"1234,56", "1234.56", "46,12", "46.12", "815,99", "77.77", "2230,1", "255,1", "20261103", "261103", "2026-11-03", "101559", "10:15:59",
		"M\u00fcller & S\u00f6hne", "M\u00fcller", "Bäckerei", "Miete Lindenweg", "RE-2026-1001", "RE-2026-1002", "MNDT-4711", "SEITE2-4711", "DE0001234567", "123456", "Musterwerke AG", "XETR");

	private final Mode mode;
	/// The user typed the TAN of the first login.
	boolean approved;

	/// Changes the texts of the answers before their lengths are counted, for a login with other amounts.
	private final UnaryOperator<String> edit;

	/// What the bank sends of the IBAN of the current account: in the account data (HIUPD), and in the SEPA account data
	/// (HKSPA), which it can leave out or send without a BIC.
	boolean sendsIBAN = true, offersSepaAccounts = true, sendsBIC = true;
	/// The bank answers the request of the SEPA account data without an account.
	boolean sendsSepaAccounts = true;
	/// The bank leaves out the IBAN of the account data after the first balance.
	boolean sendsIBANOnce;
	/// The versions of the balance (HKSAL) and of MT940 (HKKAZ) that the bank offers, and whether each account with CAMT also allows MT940.
	List<Integer> balanceVersions = List.of(5, 6), kazVersions = List.of(5);
	boolean allowsMT940;
	/// The bank refuses the balance.
	boolean refusesBalance;
	/// The bank allows an order that names the account by its number alone (HISPAS).
	boolean allowsNationalNumber;
	/// The address that hbci4java keeps, which decides the rules of a bank group.
	String host = "replay.invalid/fints";

	static final String CARD = "1234567890123456";
	/// The orders that the bank allows for the credit card `CARD`, or null for a login without a card, and the subnumber
	/// of the card in the account data. The card statement HKKKU comes in two parts.
	List<String> cardOrders;
	String cardSubnumber = "";

	/// The orders that the bank refuses without HKTAN (9075), although its parameters say that they need no TAN: the code, or
	/// the code and the account in the order for that account alone, such as "HKSAL 202051/01".
	Set<String> needTAN = Set.of();
	/// The bank wants the user to approve each order that comes with HKTAN, and else needs no approval for it (3076).
	boolean asksTANForOrders;
	/// Every login needs a TAN of the user, and not only the first one.
	boolean asksTANForLogins;
	/// The orders that need a TAN by the bank parameters (HIPINS).
	Set<String> saysTAN = Set.of();
	/// The bank has new parameters, which it sends with the next login.
	boolean newParameters;
	/// The bank knows no anonymous dialog, so it gives its parameters only in a login.
	boolean refusesAnonymous;
	/// The connection breaks when an order comes with HKTAN.
	boolean gone;
	/// The return codes with which the bank refuses the next requests of an order, one for each request. An empty one
	/// answers the request as usual.
	final Map<String, List<String>> refusals = new HashMap<>();
	/// The segments with orders of each message, joined by " & ", as the bank got them.
	final List<String> orders = new ArrayList<>();
	/// Changes the fields of each segment of an answer, by its code, and the text of each statement, by the code "text",
	/// before its length is counted. It makes an answer that does not read.
	BinaryOperator<String> sends = (code, fields) -> fields;
	/// The bank gives the next answer to an order with this code the number of another message.
	String misnumbers = "";
	/// The bank ends the dialog (9800) with the next answer to an order with this code.
	String closes = "";
	/// How many days of transactions and of card statements the bank offers by its parameters.
	String days = "360";
	/// The warning that comes with each answer to an order, by the code of the order.
	Map<String, String> warnings = Map.of();
	/// Runs when the bank gets an order, before it answers.
	Runnable onOrder = () -> { };
	/// The return code of the answer to the end of a dialog (HKEND) in place of 0100, by the count of such answers from 1 on.
	Map<Integer, String> ends = Map.of();
	private int ended;
	/// The transactions in CAMT come in parts, and this answer is not the last one.
	boolean moreCAMT;
	/// The user approves in the banking app: the bank offers the method 922 of HKTAN 7 and allows this many questions for the
	/// approval, each of which it answers with 3956 until `approvesAfter` of them came. Null for a TAN by text message.
	Integer approvalRequests;
	int approvesAfter;
	/// The bank allows the user a second TAN method with this number, of the same kind as the first one.
	String otherMethod;
	/// The TAN method of each login.
	final List<String> loginMethods = new ArrayList<>();
	/// The connection breaks after this many questions for the approval.
	int breaksAfter = Integer.MAX_VALUE;
	/// The return codes with which the bank refuses the next TAN or approval of an order.
	String refusesTAN = "";
	/// The bank refuses the login with this number (9800).
	int closesLogins;
	/// The bank refuses every login with this system ID (9391).
	String unknownSystem = "";
	/// The numbers of the next system IDs that the bank gives, one for each request, and then again the usual one.
	final List<String> newSystems = new ArrayList<>();
	/// The system ID of each login.
	final List<String> systems = new ArrayList<>();
	/// How often the bank was asked whether the user approved.
	int approvalQuestions;
	/// How often a dialog asked for the bank parameters.
	int parameterRequests;
	/// The segments of each message that the bank got, without the ones of the envelope and the signature.
	final List<String> messages = new ArrayList<>();
	/// The order that came with the HKTAN of the message, and the orders that wait for the TAN of the user, by the reference
	/// of the bank.
	private List<List<String>> asking;
	private final Map<String, List<List<String>>> waiting = new HashMap<>();

	static final List<String> ORDERS = List.of("HKSAL", "HKCAZ", "HKKAZ", "HKWPD", "DKKKU", "HKKKU", "HKKKS");

	/// The entries of the account data for the number of the current account, in place of the one entry: subaccounts, or
	/// accounts in two currencies with one number.
	List<Entry> entries;
	/// The entries of the SEPA account data (HISPA), in place of the one entry with the IBAN of the current account.
	List<String> sepaAccounts;
	/// The amounts of the balances in place of the usual ones, by the IBAN or by the number and the subnumber in the order,
	/// each with its currency behind a colon when it is not the euro. Each transaction of such an account has the same
	/// amount and the same currency, so that a test sees whose transactions they are.
	Map<String, String> balances = Map.of();
	/// The subnumber that the answer to an order for the balance names, by the IBAN or by the number and the subnumber in the
	/// order. Without it the answer names no subnumber.
	Map<String, String> answering = Map.of();
	/// The currency of the transactions in MT940, when it is not the one of the balance.
	String statementCurrency;
	/// The bank refuses the request for the SEPA account data.
	boolean refusesSepaAccounts;
	/// The version of the bank parameters. The bank sends them to a login that names another one.
	String bankVersion = "78";
	/// The version of the user parameters. The bank sends the account data to a login that names another one.
	String userVersion = "0";
	/// The fields of each entry of the account data (HIUPD), in place of all the usual entries.
	List<String> listed;
	/// What the bank says about the orders that an entry does not list (UPA usage): 0 for not allowed, or 1 for nothing.
	String unlisted = "0";
	/// The return code with which the bank refuses an order by its rules, or null. The rules read the segment of the order.
	Function<List<List<String>>, String> rules = segment -> null;
	/// The TAN media of the user (HITAB).
	String media = "0+M:1:::::::::::Erikas Handy:0171*****89";
	/// The return codes with which the bank asks for a TAN or an approval, and with which it still waits for the approval.
	String asks = "0030::Auftrag empfangen, bitte TAN eingeben", waits = "3956::Freigabe steht noch aus";
	/// How often the bank got a request for the SEPA account data (HKSPA), and a login.
	int sepaRequests, logins;

	/// One entry of the account data: its subnumber and its IBAN, which both can be empty, its currency, and its type.
	record Entry(String subnumber, String iban, String currency, String type) {
		Entry(String subnumber, String iban, String currency) {
			this(subnumber, iban, currency, "1");
		}
	}

	/// An entry of the SEPA account data for the number of the current account. Without an IBAN the bank marks it as not SEPA.
	static String sepa(String subnumber, String iban) {
		return (iban.isEmpty() ? "N::" : "J:" + iban + ":BYLADEM1001") + ":202051:" + subnumber + ":280:" + CODE;
	}

	MadeUpBank(Mode mode) {
		this(mode, UnaryOperator.identity());
	}

	MadeUpBank(Mode mode, UnaryOperator<String> edit) {
		this.mode = mode;
		this.edit = edit;
	}

	/// The segments of an answer. FinTS puts the return codes HIRMG and HIRMS first, and numbers the segments from 2 on.
	private final class Answer {
		private record Segment(String code, String tail) { }

		private final List<Segment> segments = new ArrayList<>();

		/// Adds the segment `code` in `version`, which answers the segment `to` of the request, or the whole message when `to` is empty.
		void add(String code, int version, String to, String fields) {
			segments.add(new Segment(code, ":" + version + (to.isEmpty() ? "" : ":" + to) + "+" + sends.apply(code, fields) + "'"));
		}

		int count() {
			return segments.size();
		}

		String text() {
			segments.sort(Comparator.comparing(s -> s.code().equals("HIRMG") ? 0 : s.code().equals("HIRMS") ? 1 : 2));
			StringBuilder text = new StringBuilder();
			for (int i = 0; i < segments.size(); i++) text.append(segments.get(i).code()).append(':').append(i + 2).append(segments.get(i).tail());
			return text.toString();
		}
	}

	static String escaped(String value) {
		return value.replaceAll("[?+:'@]", "?$0");
	}

	static String binary(String text) {
		return "@" + text.length() + "@" + text;
	}

	private String edited(String text) {
		return binary(sends.apply("text", edit.apply(text)));
	}

	/// The answer to one message, both without the Base64 of the transport.
	String answer(String request) throws IOException {
		Anonymizer.Message outer = Anonymizer.parse(request);
		List<List<List<String>>> asked = outer.flat();
		boolean encrypted = asked.size() != outer.segments().size();
		boolean anonymous = !encrypted, hangsUp = asked.stream().anyMatch(s -> Anonymizer.Message.code(s).equals("HKEND"));
		String number = asked.get(0).get(4).get(0);
		messages.add(String.join(" ", asked.stream().map(Anonymizer.Message::code).filter(c -> !c.startsWith("HN")).toList()));
		Answer a = new Answer();
		boolean refusesLogin = closesLogins == logins + 1 && asked.stream().anyMatch(s -> Anonymizer.Message.code(s).equals("HKVVB"));
		if ((mode != Mode.ANSWERS || refusesAnonymous && anonymous || refusesLogin) && !hangsUp) {
			a.add("HIRMG", 2, "", "9800::Dialog abgebrochen");
			boolean product = mode == Mode.UNKNOWN_PRODUCT;
			a.add("HIRMS", 2, product ? "3" : "2", product ? "9078::Produkt " + PRODUCT + " nicht registriert" : "9210::Anonymer Dialog nicht unterst\u00fctzt");
			return message(a, number, encrypted);
		}
		if (encrypted && codesOf(asked).contains("HKVVB")) systems.add(systemOf(asked));
		if (!unknownSystem.isEmpty() && codesOf(asked).contains("HKVVB") && systemOf(asked).equals(unknownSystem)) {
			a.add("HIRMG", 2, "", "9050::Die Nachricht enth\u00e4lt Fehler");
			a.add("HIRMS", 2, "3", "9391::Kundensystem-ID ung\u00fcltig");
			return message(a, number, encrypted);
		}
		boolean closed = !closes.isEmpty() && asked.stream().anyMatch(s -> Anonymizer.Message.code(s).equals(closes));
		if (closed) closes = "";
		a.add("HIRMG", 2, "", closed ? "9800::Dialog abgebrochen" : hangsUp ? ends.getOrDefault(++ended, "0100::Dialog beendet") : "0010::Nachricht entgegengenommen, Guten Tag Erika");
		if (asked.stream().anyMatch(s -> ORDERS.contains(Anonymizer.Message.code(s)))) {
			orders.add(String.join(" & ", asked.stream().filter(s -> ORDERS.contains(Anonymizer.Message.code(s)) || Anonymizer.Message.code(s).equals("HKTAN"))
				.map(s -> Anonymizer.Message.code(s) + ":" + s.get(0).get(2) + "+" + String.join("+", s.stream().skip(1).map(f -> String.join(":", f)).toList())).toList()));
			onOrder.run();
			if (gone && orders.get(orders.size() - 1).contains("HKTAN")) throw new ConnectException("Connection refused");
		}
		for (List<List<String>> segment : asked) if (!refused(a, segment, asked)) answer(a, segment, asked, anonymous);
		if (!misnumbers.isEmpty() && asked.stream().anyMatch(s -> Anonymizer.Message.code(s).equals(misnumbers))) {
			misnumbers = "";
			number = "99";
		}
		return message(a, number, encrypted);
	}

	private static List<String> codesOf(List<List<List<String>>> asked) {
		return asked.stream().map(Anonymizer.Message::code).toList();
	}

	/// The system ID that a login names (HKIDN).
	private static String systemOf(List<List<List<String>>> asked) {
		return asked.stream().filter(s -> Anonymizer.Message.code(s).equals("HKIDN")).findFirst().orElseThrow().get(3).get(0).replaceAll("\\?(.)", "$1");
	}

	/// Whether the bank does not carry out the order in `segment` now: it refuses it, or it waits for the TAN.
	private boolean refused(Answer a, List<List<String>> segment, List<List<List<String>>> asked) {
		String code = Anonymizer.Message.code(segment), to = segment.get(0).get(1);
		if (!ORDERS.contains(code)) return false;
		String refusal = rules.apply(segment);
		if (refusal != null) {
			a.add("HIRMS", 2, to, refusal);
			return true;
		}
		List<String> next = refusals.getOrDefault(code, List.of());
		if (!next.isEmpty()) {
			refusals.put(code, next.subList(1, next.size()));
			if (!next.get(0).isEmpty()) {
				a.add("HIRMS", 2, to, next.get(0));
				return true;
			}
		}
		boolean withTAN = asked.stream().anyMatch(s -> Anonymizer.Message.code(s).equals("HKTAN") && s.size() > 2 && s.get(2).get(0).equals(code));
		if ((needTAN.contains(code) || needTAN.contains(code + " " + ordered(segment))) && !withTAN) {
			a.add("HIRMS", 2, to, "9075::Starke Kundenauthentifizierung notwendig");
			return true;
		}
		if (withTAN && asksTANForOrders) asking = segment;
		return withTAN && asksTANForOrders;
	}

	private void answer(Answer a, List<List<String>> segment, List<List<List<String>>> asked, boolean anonymous) throws IOException {
		String to = segment.get(0).get(1), warning = warnings.get(Anonymizer.Message.code(segment));
		if (warning != null) a.add("HIRMS", 2, to, warning);
		switch (Anonymizer.Message.code(segment)) {
			case "HKVVB" -> {
				a.add("HIRMS", 2, to, "0020::Auftrag ausgef\u00fchrt" + (anonymous ? "" : "+3920::Zugelassene Verfahren f\u00fcr Erika Mustermann:" + (approvalRequests == null ? "921" : "922") + (otherMethod == null ? "" : ":" + otherMethod)));
				boolean asks = segment.get(1).get(0).equals("0");
				if (asks) parameterRequests++;
				if (!anonymous) {
					logins++;
					loginMethods.add(asked.stream().filter(s -> Anonymizer.Message.code(s).equals("HNSHK")).findFirst().orElseThrow().get(2).get(0));
				}
				if (asks || !anonymous && (newParameters || !segment.get(1).get(0).equals(bankVersion))) {
					newParameters = false;
					parameters(a, to);
				}
				if (approved && (segment.get(2).get(0).equals("0") || !segment.get(2).get(0).equals(userVersion))) accounts(a, to);
			}
			case "HKSYN" -> a.add("HISYN", 4, to, "SYS?:" + (newSystems.isEmpty() ? "4711815" : newSystems.remove(0)));
			case "HKTAN" -> tan(a, segment, to);
			case "HKTAB" -> a.add("HITAB", 4, to, media);
			case "HKSPA" -> {
				sepaRequests++;
				if (refusesSepaAccounts) {
					a.add("HIRMS", 2, to, "9010::SEPA-Kontoverbindung nicht verf\u00fcgbar");
					return;
				}
				if (!sendsSepaAccounts) a.add("HIRMS", 2, to, "3010::Keine Daten");
				else a.add("HISPA", 1, to, sepaAccounts != null ? String.join("+", sepaAccounts) : "J:" + IBAN + ":" + (sendsBIC ? "BYLADEM1001" : "") + ":202051::280:" + CODE);
			}
			case "HKSAL" -> {
				if (sendsIBANOnce) sendsIBAN = false;
				if (refusesBalance) {
					a.add("HIRMS", 2, to, "9010::Saldo nicht verf\u00fcgbar");
					return;
				}
				// From version 7 on the order names the account by its IBAN.
				int version = Integer.parseInt(segment.get(0).get(2));
				String account = segment.get(1).get(0).isEmpty() ? segment.get(1).get(2) : segment.get(1).get(0).equals(IBAN) ? "202051" : segment.get(1).get(0);
				String own = balances.get(ordered(segment)), subnumber = answering.get(ordered(segment)), named = String.join(":", segment.get(1).subList(0, 2));
				String answered = version < 7 ? account + ":" + (subnumber == null ? "" : subnumber) + ":280:" + CODE
					: subnumber == null ? String.join(":", segment.get(1)) : named + ":202051:" + subnumber + ":280:" + CODE;
				a.add("HISAL", version, to, answered + "+Girokonto Plus+EUR+" + edit.apply((own != null ? own : account.equals("202051") ? "C:1234,56" : "D:46,12")
					+ (own != null && own.matches(".*:[A-Z]{3}") ? "" : ":EUR") + ":20261103:101559++500,:EUR"));
			}
			case "HKCAZ" -> {
				if (moreCAMT) a.add("HIRMS", 2, to, "3040::Es liegen weitere Informationen vor:SEITE2-CAMT");
				a.add("HICAZ", 1, to, segment.get(1).get(0) + ":BYLADEM1001:202051::280:" + CODE + "+" + CAMT_FORMAT + "+" + edited(owned(segment, camt(entry("46.12", "DBIT", "BOOK", "RE-2026-1001")
				+ entry("1234.56", "CRDT", "BOOK", "RE-2026-1002")))) + "+" + edited(owned(segment, camt(entry("77.77", "DBIT", "PDNG", "RE-2026-1001")))));
			}
			case "HKKAZ" -> {
				boolean second = segment.size() > 6;
				if (!second) a.add("HIRMS", 2, to, "3040::Es liegen weitere Informationen vor:SEITE2-4711");
				a.add("HIKAZ", Integer.parseInt(segment.get(0).get(2)), to, edited(owned(segment, second ? mt940("RC815,99NTRFNONREF", "166?00GUTSCHRIFT?20SVWZ+Miete Lindenweg?32M\u00fcller & S\u00f6hne")
					: mt940("DR46,12NMSCKREF+4711", "105?00LASTSCHRIFT?10931?20EREF+RE-2026-1001?21MREF+MNDT-4711?22SVWZ+B\u00e4ckerei Einkauf?30BYLADEM1001?31" + IBAN + "?32Erika Mustermann"))));
			}
			case "HKWPD" -> a.add("HIWPD", 5, to, edited(HOLDINGS));
			case "DKKKU" -> a.add("DIKKU", 2, to, ordered(segment) + "++D:1234,56:EUR:20261112+++" + ordered(segment) + ":20261109:20261108::::::19,90:EUR:D:Streaming Beispiel:Musterstadt");
			case "HKKKU" -> {
				boolean second = segment.size() > 7;
				String card = segment.get(2).get(0);
				if (!second) a.add("HIRMS", 2, to, "3040::Es liegen weitere Informationen vor:SEITE2-CARD");
				a.add("HIKKU", 1, to, card + "++" + (second ? "" : "D:987,65:EUR:20261031") + "+++" + String.join("+", second
					? List.of(cardRow(card, "20261111", "20261111", "1,234:KWD:D", "3,69:EUR:D", "Kaffee Beispiel:Kuwait", "", "J"),
						cardRow(card, "20261111", "", "", "-5,00:EUR:D", "Geb\u00fchr Beispiel:", "", "J"))
					: List.of(cardRow(card, "20261109", "20261108", "", "19,90:EUR:D", "Streaming Beispiel:Musterstadt", "RE 4711", "J"),
						cardRow(card, "20261110", "20261110", "", "25,00:EUR:C", "Erstattung Beispiel:", "", ""),
						cardRow(card, "20261110", "20261110", "", "150,00:EUR:D", "Hotel Beispiel:", "", "N"))));
			}
			case "HKKKS" -> a.add("HIKKS", 1, to, segment.get(2).get(0) + "++D:1234,56:EUR:20261112+3765,44:EUR:C+150,:EUR+5000,:EUR");
			default -> { }
		}
	}

	/// The account of an order: its IBAN, or its number and its subnumber.
	static String ordered(List<List<String>> segment) {
		List<String> account = segment.get(1);
		// The number comes behind an empty IBAN and an empty BIC in an order that has a place for them.
		if (account.get(0).isEmpty()) account = account.subList(2, account.size());
		return account.get(0).matches("[0-9]+") && !account.get(1).isEmpty() ? account.get(0) + "/" + account.get(1) : account.get(0);
	}

	/// The transactions `text` with the amount and the currency of the balance of the account, when it has its own.
	private String owned(List<List<String>> segment, String text) {
		String own = balances.get(ordered(segment));
		if (own == null) return text;
		String[] parts = own.split(":");
		String currency = statementCurrency != null ? statementCurrency : parts.length > 2 ? parts[2] : "EUR";
		return text.replaceAll("46,12|815,99", parts[1]).replaceAll("46[.]12|1234[.]56|77[.]77", parts[1].replace(',', '.')).replace("EUR", currency);
	}

	/// The login with HKTAN: a TAN for the first one, and none for the later ones.
	private void tan(Answer a, List<List<String>> segment, String to) throws IOException {
		boolean typed = segment.get(1).get(0).equals("2");
		int version = Integer.parseInt(segment.get(0).get(2));
		if (segment.get(1).get(0).equals("S")) {
			typed = ++approvalQuestions > approvesAfter;
			if (approvalQuestions > breaksAfter) throw new ConnectException("Connection refused");
			if (!typed) {
				a.add("HIRMS", 2, to, waits);
				a.add("HITAN", version, to, "S++" + segment.get(5).get(0));
				return;
			}
		}
		if (asking != null) {
			String reference = "REF" + (7788990 + waiting.size());
			waiting.put(reference, asking);
			asking = null;
			a.add("HIRMS", 2, to, asks);
			a.add("HITAN", version, to, "4++" + reference + "+Bitte Auftrag 7788990 freigeben+++Erikas Handy");
			return;
		}
		String reference = typed && segment.size() > 5 ? segment.get(5).get(0) : "";
		if (waiting.containsKey(reference) && !refusesTAN.isEmpty()) {
			waiting.remove(reference);
			a.add("HIRMS", 2, to, refusesTAN);
			refusesTAN = "";
			return;
		}
		if (waiting.containsKey(reference)) {
			a.add("HIRMS", 2, to, "0020::TAN g\u00fcltig");
			a.add("HITAN", version, to, segment.get(1).get(0) + "++" + reference);
			List<List<String>> order = new ArrayList<>(waiting.remove(reference));
			order.set(0, List.of(order.get(0).get(0), to, order.get(0).get(2)));
			answer(a, order, List.of(), false);
			return;
		}
		approved |= typed;
		boolean free = approved && !asksTANForLogins;
		a.add("HIRMS", 2, to, typed ? "0020::TAN g\u00fcltig" : free ? "3076::Starke Kundenauthentifizierung nicht notwendig" : asks);
		a.add("HITAN", version, to, typed ? segment.get(1).get(0) + "++REF5544332" : free ? "4++noref+nochallenge" : "4++REF5544332+Bitte Auftrag 5544332 freigeben+++Erikas Handy");
		// The accounts, which the bank held back until the TAN.
		if (typed) accounts(a, to);
	}

	static final String CAMT_FORMAT = "urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08";

	private void parameters(Answer a, String to) {
		a.add("HIBPA", 3, to, bankVersion + "+280:" + CODE + "+Musterbank eG+3+1+300+9999");
		a.add("HISHV", 3, to, "J+PIN:1:2");
		for (int version : balanceVersions) a.add("HISALS", version, to, version == 5 ? "1+1" : version < 8 ? "1+1+1" : "1+1+1+N");
		for (int version : kazVersions) a.add("HIKAZS", version, to, (version == 5 ? "1+1+" : "1+1+1+") + days + ":J:N");
		a.add("HICAZS", 1, to, "1+1+1+" + days + ":N:N:" + CAMT_FORMAT);
		a.add("HIWPDS", 5, to, "1+1+J:N:N");
		if (offersSepaAccounts) a.add("HISPAS", 1, to, "1+1+1+J:" + (allowsNationalNumber ? "J" : "N") + ":N:sepade?:xsd?:pain.001.001.03.xsd");
		a.add("HITABS", 4, to, "1+1+1");
		String method = approvalRequests == null ? "921:2:mobileTAN:mobileTAN:1.0:smsTAN:6:1:TAN-Nummer:3:J:1:N:0:0:N:N:00:2:N:1"
			: "922:2:SealOne:Decoupled:1.0:Musterapp:::Freigabe in der App:3:N:1:N:0:0:N:N:00:0:N:1:" + approvalRequests + ":0:0:N:J";
		String methods = method + (otherMethod == null ? "" : ":" + otherMethod + method.substring(3));
		a.add("HITANS", approvalRequests == null ? 6 : 7, to, "1+1+1+" + (approvalRequests == null ? "J" : "N") + ":N:0:" + methods);
		String needtan = "HKSAL:N:HKKAZ:N:HKCAZ:N:HKWPD:N:HKSPA:N:HKTAB:N" + (cardOrders == null ? "" : ":DKKKU:N:HKKKU:N:HKKKS:N");
		for (String order : saysTAN) needtan = needtan.replace(order + ":N", order + ":J");
		a.add("HIPINS", 1, to, "1+1+1+5:20:6:Benutzername:Kundennummer:" + needtan);
		if (cardOrders == null) return;
		if (cardOrders.contains("DKKKU")) a.add("DIKKUS", 2, to, "1+1+1+" + days + ":N:N");
		if (cardOrders.contains("HKKKU")) a.add("HIKKUS", 1, to, "1+1+1+" + days + ":N:N:J");
		if (cardOrders.contains("HKKKS")) a.add("HIKKSS", 1, to, "1+1+1+J");
	}

	/// A row of HIKKU: the days of the booking and of the value, the original and the booked amount with their currencies
	/// and marks, where a missing original amount is one empty component, a description with its addition, the merchant, and whether a bill of the card holds the row.
	private static String cardRow(String card, String booked, String value, String original, String amount, String description, String merchant, String billed) {
		return String.join(":", card, "20261107", booked, "", value, original, "", amount, description, ":::::", "DE", merchant, "", billed, "4711");
	}

	private void accounts(Answer a, String to) {
		String user = escaped(USER);
		a.add("HIUPA", 4, to, user + "+" + userVersion + "+" + unlisted + "+Erika Mustermann");
		if (listed != null) {
			for (String fields : listed) a.add("HIUPD", 6, to, fields);
			return;
		}
		for (Entry e : entries != null ? entries : List.of(new Entry("", sendsIBAN ? IBAN : "", "EUR"))) {
			a.add("HIUPD", 6, to, "202051:" + e.subnumber() + ":280:" + CODE + "+" + e.iban() + "+" + user + "+" + e.type() + "+" + e.currency()
				+ "+Erika Mustermann++Privatkonto++" + (e.type().equals("30") ? "HKWPD:1" : "HKSAL:1+HKCAZ:1" + (allowsMT940 ? "+HKKAZ:1" : "") + "+HKSPA:1"));
		}
		a.add("HIUPD", 6, to, "4711223344::280:" + CODE + "++" + user + "+1+EUR+Erika Mustermann++Privatkonto++HKSAL:1+HKKAZ:1");
		a.add("HIUPD", 6, to, "7654321987::280:" + CODE + "++" + user + "+30+EUR+Erika Mustermann++Privatkonto++HKWPD:1");
		if (cardOrders != null) a.add("HIUPD", 6, to, CARD + ":" + cardSubnumber + ":280:" + CODE + "++" + user + "+50+EUR+Erika Mustermann++Kreditkarte++"
			+ String.join("+", cardOrders.stream().map(o -> o + ":1").toList()));
	}

	/// Wraps the segments into a message, in the envelope HNVSD when the request came in one.
	private static String message(Answer a, String number, boolean encrypted) {
		String inner = a.text(), end = "HNHBS:" + (a.count() + 2) + ":1+" + number + "'";
		String body = !encrypted ? inner : "HNVSK:998:3+PIN:1+998+1+2::SYS?:4711815+1:20261103:101559+2:2:13:@8@\0\0\0\0\0\0\0\0:5:1+280:" + CODE + ":" + escaped(USER) + ":V:0:0+0'"
			+ "HNVSD:999:1+" + binary(inner) + "'";
		String head = "HNHBK:1:3+%012d+300+DLG90817263+" + number + "+DLG90817263:" + number + "'";
		return head.formatted(head.formatted(0).length() + body.length() + end.length()) + body + end;
	}

	private static String mt940(String entry, String purpose) {
		return String.join("\r\n", "", ":20:STARTUMS", ":21:NONREF", ":25:" + CODE + "/4711223344EUR", ":28C:00012/001", ":60F:C261103EUR1234,56", ":61:2611031103" + entry,
			":86:" + purpose, ":62F:C261103EUR815,99", "-");
	}

	private static String camt(String entries) {
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.052.001.08\"><BkToCstmrAcctRpt><GrpHdr><MsgId>REF5544332</MsgId>"
			+ "<CreDtTm>2026-11-03T10:15:59+01:00</CreDtTm></GrpHdr><Rpt><Id>REF5544332</Id><CreDtTm>2026-11-03T10:15:59+01:00</CreDtTm><Acct><Id><IBAN>" + IBAN + "</IBAN></Id><Ccy>EUR</Ccy></Acct>"
			+ "<Bal><Tp><CdOrPrtry><Cd>PRCD</Cd></CdOrPrtry></Tp><Amt Ccy=\"EUR\">1234.56</Amt><CdtDbtInd>CRDT</CdtDbtInd><Dt><Dt>2026-11-03</Dt></Dt></Bal>" + entries + "</Rpt></BkToCstmrAcctRpt></Document>";
	}

	private static String entry(String amount, String mark, String status, String reference) {
		String name = "M\u00c3\u00bcller &amp; S\u00c3\u00b6hne", party = mark.equals("DBIT") ? "Cdtr" : "Dbtr";
		return "<Ntry><Amt Ccy=\"EUR\">" + amount + "</Amt><CdtDbtInd>" + mark + "</CdtDbtInd><Sts><Cd>" + status + "</Cd></Sts><BookgDt><Dt>2026-11-03</Dt></BookgDt><ValDt><Dt>2026-11-03</Dt></ValDt>"
			+ "<AcctSvcrRef>REF5544332</AcctSvcrRef><BkTxCd><Domn><Cd>PMNT</Cd><Fmly><Cd>RCDT</Cd><SubFmlyCd>ESCT</SubFmlyCd></Fmly></Domn></BkTxCd><NtryDtls><TxDtls><Refs><EndToEndId>" + reference
			+ "</EndToEndId><MndtId>MNDT-4711</MndtId></Refs><Amt Ccy=\"EUR\">" + amount + "</Amt><CdtDbtInd>" + mark + "</CdtDbtInd><RltdPties><" + party + "><Pty><Nm>" + name + "</Nm></Pty></" + party + "><"
			+ party + "Acct><Id><IBAN>" + IBAN + "</IBAN></Id></" + party + "Acct></RltdPties><RmtInf><Ustrd>Miete Lindenweg</Ustrd></RmtInf></TxDtls></NtryDtls><AddtlNtryInf>Gutschrift</AddtlNtryInf></Ntry>";
	}

	private static String position(String isin, String name, String units, String price, String value) {
		return String.join("\r\n", ":16R:FIN", ":35B:ISIN " + isin, "/DE/123456", name, ":90B::MRKT//ACTU/EUR" + price, ":94B::PRIC//LMAR/XETR", ":98C::PRIC//20261103101559", ":93B::AGGR//UNIT/" + units,
			":16R:SUBBAL", ":93C::TAVI//UNIT/AVAI/" + units, ":16S:SUBBAL", ":19A::HOLD//EUR" + value, ":70E::HOLD//1STK+AKTIE+++20261103", "255,1+EUR", ":16S:FIN", "");
	}

	private static final String HOLDINGS = String.join("\r\n", "", ":16R:GENL", ":28E:1/ONLY", ":20C::SEME//REF5544332", ":23G:NEWM", ":98C::PREP//20261103101559", ":98A::STAT//20261103",
		":22F::STTY//CUST", ":97A::SAFE//" + CODE + "/7654321987", ":17B::ACTI//Y", ":16S:GENL", "") + position("DE0001234567", "Musterwerke AG", "37,", "60,27", "2230,1")
		+ position("DE0001234567", "Mustermann Fonds", "4,125", "46,12", "815,99") + String.join("\r\n", ":16R:ADDINFO", ":19A::HOLP//EUR1234,56", ":16S:ADDINFO", "-");
}
