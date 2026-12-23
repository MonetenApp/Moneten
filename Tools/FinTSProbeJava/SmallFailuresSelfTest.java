// Small failures that other FinTS projects report (issue #662): a challenge beside the end of the dialog, a new system ID
// before a refresh that fails, a connection that breaks in the TLS handshake, a name in UTF-8, the turn of the year, and a
// FinTS address with a second slash. ProbeSelfTest runs them, and no message leaves the process.

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import javax.crypto.AEADBadTagException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

import org.kapott.hbci.passport.storage.PassportData;

final class SmallFailuresSelfTest {
	static final String GIRO = OrdersSelfTest.GIRO, SAVINGS = OrdersSelfTest.SAVINGS, LOGIN = "HKIDN HKVVB HKTAN";

	static void run() throws Exception {
		challengeOfAnEndedDialog();
		challengeOfAnEndedLogin();
		newSystemID();
		systemIDWithoutAState();
		handshake();
		names();
		turnOfTheYear();
		secondSlash();
	}

	static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect(name, actual, expected);
	}

	/// A bank whose user types a TAN, or approves in the banking app.
	private static MadeUpBank withTANs(boolean app, Consumer<MadeUpBank> rules) {
		return ProbeSelfTest.bankOf(b -> {
			if (app) b.approvalRequests = 3;
			rules.accept(b);
		});
	}

	/// The bank sends a challenge and ends the dialog in the same answer. hbci4java would ask the user for the TAN while it
	/// signs the end of the dialog.
	static void challengeOfAnEndedDialog() throws Exception {
		for (boolean app : new boolean[] {false, true}) {
			String kind = app ? " (approval in the app)" : " (typed TAN)";
			MadeUpBank bank = withTANs(app, b -> b.saysTAN = Set.of("HKCAZ"));
			expect("a challenge for an order in an answer that ends the dialog" + kind, OrdersSelfTest.broken(bank, b -> {
				b.asksTANForOrders = true;
				b.closes = "HKCAZ";
			}, GIRO, SAVINGS), GIRO + " 1234.56 no rows 9800, " + SAVINGS + " no balance no rows notAsked notAsked | logins 1 approvals 0");
			expect("sends no order after it" + kind, bank.messages, List.of(LOGIN, "HKSAL", "HKCAZ HKTAN", "HKEND"));
		}
	}

	/// The same in the answer to a login. Nothing can go on in the dialog, so the refresh fails with the words of the bank.
	static void challengeOfAnEndedLogin() throws Exception {
		for (boolean app : new boolean[] {false, true}) {
			String kind = app ? " (approval in the app)" : " (typed TAN)";
			MadeUpBank bank = withTANs(app, b -> { });
			expect("a challenge for the login in an answer that ends the dialog" + kind, OrdersSelfTest.broken(bank, b -> {
				b.asksTANForLogins = true;
				b.closes = "HKVVB";
			}, GIRO), "failed: Dialog abgebrochen | logins 1 approvals 0");
			expect("sends no TAN after it" + kind, bank.messages.stream().filter(m -> m.equals("HKTAN")).count(), 0);
		}
	}

	private static PassportData data(String state) {
		return FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state)).data();
	}

	private static String system() {
		return data(ProbeSelfTest.lastState).sysId;
	}

	/// The bank no longer knows the system ID (9391), so hbci4java gets a new one, and the refresh fails all the same. The app
	/// keeps the new ID, or else the bank sees a new device with each refresh.
	static void newSystemID() throws Exception {
		MadeUpBank bank = OrdersSelfTest.usual();
		String[] before = new String[1];
		String failed = OrdersSelfTest.broken(bank, b -> {
			before[0] = ProbeSelfTest.lastState;
			b.unknownSystem = "SYS:4711815";
			b.newSystems.add("4711816");
			b.newSystems.add("4711817");
			b.systems.clear();
		}, GIRO);
		expect("a refresh with a system ID that the bank does not know", failed, "failed: Die Nachricht enth\u00e4lt Fehler | logins 1 approvals 0");
		expect("keeps the new system ID", system(), "SYS:4711816");
		PassportData old = data(before[0]), kept = data(ProbeSelfTest.lastState);
		expect("and changes nothing else in the state", kept.bpd.equals(old.bpd) + " " + kept.upd.equals(old.upd) + " " + kept.tanMethod + " " + kept.customerId,
			"true true " + old.tanMethod + " " + old.customerId);
		expect("the next refresh logs in with it", ProbeSelfTest.goOn(bank, 1, false, ProbeSelfTest.requested(GIRO, null)).get(0), "HKSAL:6, HKCAZ:1, " + GIRO + " 1234.56 3 rows");
		expect("and the bank gives no other one", bank.systems + " " + bank.newSystems, "[SYS:4711815, 0, SYS:4711816] [4711817]");
		OrdersSelfTest.broken(OrdersSelfTest.usual(), b -> b.closesLogins = 1, GIRO);
		expect("a failed refresh without a new system ID stores nothing", ProbeSelfTest.lines.stream().filter(l -> l.contains("\"state\"")).count(), 0);
	}

	/// The first refresh of an access without a state, such as one from a backup, logs in once for the system ID and then for
	/// the parameters or the orders.
	static void systemIDWithoutAState() throws Exception {
		for (int refused : new int[] {1, 2, 4}) {
			MadeUpBank bank = ProbeSelfTest.bankOf(b -> {
				b.newSystems.addAll(List.of("4711816", "4711817"));
				b.closesLogins = refused;
			});
			String login = " (login " + refused + " fails)";
			expect("a first refresh that fails" + login, OrdersSelfTest.refresh(bank, GIRO), "failed: Dialog abgebrochen");
			expect("keeps the system ID, if the bank gave one" + login, ProbeSelfTest.lastState == null ? null : system(), refused == 1 ? null : "SYS:4711816");
			bank.closesLogins = 0;
			expect("the next refresh works" + login, ProbeSelfTest.goOn(bank, 1, false, ProbeSelfTest.requested(GIRO, null)).get(0), "HKSAL:6, HKCAZ:1, " + GIRO + " 1234.56 3 rows");
			expect("and needs no second system ID" + login, bank.newSystems, "[4711817]");
		}
	}

	private static IOException badTag() {
		SSLException e = new SSLException("Tag mismatch");
		e.initCause(new AEADBadTagException("Tag mismatch"));
		return e;
	}

	/// Fails the step with the next of `errors` once `after` steps went well.
	private static Replay.Step failing(int after, List<IOException> errors) {
		int[] step = {0};
		List<IOException> left = new ArrayList<>(errors);
		return () -> {
			if (step[0]++ < after || left.isEmpty()) return;
			IOException e = left.remove(0);
			e.fillInStackTrace();
			throw e;
		};
	}

	private static String connection(Consumer<List<IOException>> errors, String step, MadeUpBank bank) throws Exception {
		List<IOException> thrown = new ArrayList<>();
		errors.accept(thrown);
		try {
			return OrdersSelfTest.broken(bank, b -> {
				Replay.Step failing = failing(1, thrown);
				switch (step) {
					case "connect" -> Replay.connecting = failing;
					case "send" -> Replay.sending = failing;
					default -> Replay.receiving = failing;
				}
			}, GIRO);
		} finally {
			Replay.connecting = Replay.sending = Replay.receiving = () -> { };
		}
	}

	/// The TLS handshake fails now and then with a wrong tag (hbci4j/hbci4java#143). Nothing of the message went out then, so
	/// it goes once more over a new connection. After any other error the bank may have the message, or a new try is no help.
	static void handshake() throws Exception {
		MadeUpBank once = OrdersSelfTest.usual();
		expect("a wrong tag in the handshake", connection(e -> e.add(badTag()), "connect", once), GIRO + " 1234.56 3 rows | logins 1 approvals 0");
		expect("sends each message once", once.messages, List.of(LOGIN, "HKSAL", "HKCAZ", "HKEND"));
		MadeUpBank twice = OrdersSelfTest.usual();
		expect("a wrong tag in two handshakes in a row", connection(e -> e.addAll(List.of(badTag(), badTag())), "connect", twice),
			GIRO + " no balance no rows network notAsked | logins 1 approvals 0");
		MadeUpBank sending = OrdersSelfTest.usual();
		connection(e -> e.add(badTag()), "send", sending);
		expect("a wrong tag while the message goes out sends it not again", sending.messages.stream().filter(m -> m.equals("HKSAL")).count(), 0);
		MadeUpBank receiving = OrdersSelfTest.usual();
		connection(e -> e.add(badTag()), "receive", receiving);
		expect("a wrong tag in the answer sends the message not again", receiving.messages.stream().filter(m -> m.equals("HKSAL")).count(), 1);
		for (IOException other : List.of(new SSLHandshakeException("PKIX path building failed"), new java.net.ConnectException("Connection refused"), new SSLException("Tag mismatch"))) {
			MadeUpBank bank = OrdersSelfTest.usual();
			connection(e -> e.add(other), "connect", bank);
			expect("no second try after " + other, bank.messages.contains("HKSAL"), false);
		}
	}

	/// The names of a statement in MT940 whose name fields are `fields`.
	private static List<?> names(String fields) throws Exception {
		OrdersSelfTest.broken(OrdersSelfTest.usual(), OrdersSelfTest.text("?32M\u00fcller & S\u00f6hne", fields), SAVINGS);
		return OrdersSelfTest.rows("name").subList(1, 2);
	}

	/// The bytes of `text` in UTF-8, read as ISO 8859-1, as hbci4java reads every answer.
	private static String misread(String text) {
		return new String(text.getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.charset.StandardCharsets.ISO_8859_1);
	}

	static void names() throws Exception {
		expect("a name in ISO 8859-1", names("?32M\u00fcller & S\u00f6hne"), "[M\u00fcller & S\u00f6hne]");
		expect("a name in UTF-8", names("?32" + misread("M\u00fcller & S\u00f6hne")), "[M\u00fcller & S\u00f6hne]");
		expect("a name in UTF-8 with a capital and a sharp s", names("?32" + misread("\u00d6zg\u00fcr Gro\u00df")), "[\u00d6zg\u00fcr Gro\u00df]");
		for (String right : List.of("JO\u00c3O", "S\u00c3O PAULO", "\u00c3", "Caf\u00e9 M\u00fcller", "M\u00fcller " + misread("S\u00f6hne")))
			expect("a name that stays as it is: " + right, names("?32" + right), List.of(right));
	}

	/// The booking and the value date of the only row of a statement whose field :61: starts with `dates`.
	private static String days(String dates) throws Exception {
		OrdersSelfTest.broken(OrdersSelfTest.usual(), b -> b.sends = (code, fields) -> code.equals("text") ? fields.replaceAll(":61:2611031103", ":61:" + dates)
			.replaceAll(":60F:C261103", ":60F:C261230") : fields, SAVINGS);
		return OrdersSelfTest.rows("booked").get(0) + " " + OrdersSelfTest.rows("value").get(0);
	}

	static void turnOfTheYear() throws Exception {
		expect("booked on 30 December with a value date in January", days("2701021230"), "2026-12-30 2027-01-02");
		expect("booked on 2 January with a value date in December", days("2612300102"), "2027-01-02 2026-12-30");
		expect("booked and valued in December", days("2612301230"), "2026-12-30 2026-12-30");
		expect("without a booking date, on the day of the opening balance", days("270102"), "2026-12-30 2027-01-02");
	}

	/// The path of a FinTS address goes to the bank as the bank list has it, also with two slashes in a row.
	static void secondSlash() throws Exception {
		FinTSHelper.Callback callback = new FinTSHelper.Callback(Map.of("bankCode", MadeUpBank.CODE));
		Replay.start(callback);
		org.kapott.hbci.manager.BankInfo bank = org.kapott.hbci.manager.HBCIUtils.getBankInfo(MadeUpBank.CODE);
		String before = bank.getPinTanAddress();
		try {
			bank.setPinTanAddress("https://fints.musterbank.example//fints//30?a=1");
			callback.connect();
		} finally {
			bank.setPinTanAddress(before);
			FinTSHelper.Callback.server = null;
			org.kapott.hbci.manager.HBCIUtils.done();
		}
		MadeUpBank slashes = ProbeSelfTest.bankOf(b -> b.host = callback.host);
		expect("a refresh at an address with a second slash", OrdersSelfTest.refresh(slashes, GIRO), "HKSAL:6, HKCAZ:1, " + GIRO + " 1234.56 3 rows");
		expect("the address of its messages", Replay.address, "https://fints.musterbank.example:443//fints//30?a=1");
	}
}
