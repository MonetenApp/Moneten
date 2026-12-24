// FinTSHelper runs hbci4java for FinTSConnector (ADR 0014). The app starts it once per command and
// talks to it with one JSON object per line. stderr carries only masked diagnostics.
//
// The app sends one command first: banks, accounts, or refresh. Then it sends only answers
// ({"type":"answer","id":1,"value":"…"}) and cancel. A closed stdin counts as cancel. A command may carry
// bankList, the text of a newer bank list that the app checked against the update key, which the helper
// then uses in place of the one in the jar of hbci4java.
//
// The helper sends:
// - ask: a request for the user, with id and kind pin, tanMethod, tanMedium, tan, or approve. An
//   approval gets no answer. The helper sends withdraw with its id when hbci4java goes on. A pin
//   request carries the PIN rules of the bank parameters, and a tan or approve request the methods
//   that the bank allows the user, also a single one, which the user can change to. An answer with "method" in place of "value" to a tan or approve
//   request changes the TAN method: the helper ends the dialog and starts a new one with that method,
//   which requests a new challenge. A tan or approve request with "history" comes while the refresh asks
//   for the full history of an account. An answer with "skip" to it ends the dialog, and the helper starts a
//   new one that asks for the last 90 days of those accounts.
// - trust: the certificates of a server, leaf first, in Base64, with the host and an id. The app
//   answers "trusted" or the reason why macOS does not trust them.
// - alive, when hbci4java sends a message to the bank and when the answer arrives, so that the app
//   can tell a silent bank from a long answer in many parts.
// - progress, notice, banks, accounts, result, accountFailed, state, and failed.
// It ends with status 0 after its last message, also after failed.
//
// It connects to a bank only with the argument --connect, which FinTSConnector passes (issue #668).
//
// A refresh with "attended" was started by the user. Only then the helper asks the bank for transactions that the list of an
// account leaves out (`UnlistedOrders`). Without the field the refresh counts as an automatic one. An account with
// "refreshed" brought data before. A result whose transactions have "first" is the first one with transactions, although the
// app has a balance of an earlier refresh.
//
// The passport of hbci4java stays in memory. The command brings it as the bytes of the last state,
// and the helper returns the new bytes in the state message. The state also holds the TAN medium
// that the user chose, so that the next refresh uses it while the bank offers it.

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OptionalDataException;
import java.io.PrintStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

import org.kapott.hbci.GV.GVKreditkartenSaldoHK;
import org.kapott.hbci.GV.GVKreditkartenUmsatzDK;
import org.kapott.hbci.GV.GVKreditkartenUmsatzHK;
import org.kapott.hbci.GV.GVTAN2Step;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.GV_Result.GVRKreditkartenUmsatzHK;
import org.kapott.hbci.GV_Result.GVRKUms.UmsLine;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.GV_Result.GVRWPDepotList;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.callback.AbstractHBCICallback;
import org.kapott.hbci.comm.Comm;
import org.kapott.hbci.dialog.DialogContext;
import org.kapott.hbci.dialog.KnownReturncode;
import org.kapott.hbci.dialog.DialogEvent;
import org.kapott.hbci.dialog.HBCIDialogEnd;
import org.kapott.hbci.dialog.KnownDialogTemplate;
import org.kapott.hbci.exceptions.AbortedException;
import org.kapott.hbci.exceptions.HBCI_Exception;
import org.kapott.hbci.exceptions.ProcessException;
import org.kapott.hbci.manager.BankInfo;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUser;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIUtilsInternal;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.manager.HHDVersion;
import org.kapott.hbci.manager.MatrixCode;
import org.kapott.hbci.manager.QRCode;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.passport.AbstractPinTanPassport;
import org.kapott.hbci.passport.HBCIPassportPinTan;
import org.kapott.hbci.passport.storage.PassportData;
import org.kapott.hbci.status.HBCIDialogStatus;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.status.HBCIMsgStatus;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.status.HBCIStatus;
import org.kapott.hbci.structures.BigDecimalValue;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Value;
import org.kapott.hbci.tools.StringUtil;

public class FinTSHelper {
	/// The lines to the app. The self-test reads them here in place of the pipe.
	static PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
	static final PrintStream err = new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8);

	/// A failure that the helper reports as it is: kind "network", "unsupported", or null for the bank.
	static final class Failure extends RuntimeException {
		final String kind, code;

		Failure(String kind, String code, String text) {
			super(text);
			this.kind = kind;
			this.code = code;
		}
	}

	/// The user changed the TAN method of the challenge on screen. The run ends the dialog and starts a
	/// new one with that method.
	static final class SwitchMethod extends RuntimeException {
		final String method;

		SwitchMethod(String method) {
			super("the user changed the TAN method");
			this.method = method;
		}
	}

	/// The user canceled the challenge for older transactions. The run ends the dialog and starts a new one
	/// that asks for the last 90 days in place of the full history.
	static final class SkipHistory extends RuntimeException {
		SkipHistory() {
			super("the user canceled the challenge for older transactions");
		}
	}

	static final String NOT_BUILT = "Moneten could not build the request for this account from the data that the bank sent.";
	static final String APPROVAL_EXPIRED = "The approval in the banking app took longer than the bank allows.";

	/// A masked diagnostic on stderr.
	static void diagnostic(String text) {
		err.println(Out.bank(text));
	}

	/// The commands of the app and the messages of the helper: objects, arrays, strings, numbers,
	/// booleans, and null.
	static final class Json {
		final String s;
		int i;

		Json(String s) {
			this.s = s;
		}

		static Object parse(String text) {
			Json j = new Json(text);
			Object value = j.value();
			j.space();
			if (j.i != text.length()) throw new IllegalArgumentException("unexpected text after the JSON value");
			return value;
		}

		void space() {
			while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
		}

		char next() {
			space();
			if (i >= s.length()) throw new IllegalArgumentException("unexpected end of the line");
			return s.charAt(i);
		}

		void expect(char c) {
			if (next() != c) throw new IllegalArgumentException("expected " + c + " at " + i);
			i++;
		}

		Object value() {
			char c = next();
			if (c == '{') {
				i++;
				Map<String, Object> map = new LinkedHashMap<>();
				if (next() == '}') { i++; return map; }
				do {
					String key = string();
					expect(':');
					map.put(key, value());
				} while (comma());
				expect('}');
				return map;
			}
			if (c == '[') {
				i++;
				List<Object> list = new ArrayList<>();
				if (next() == ']') { i++; return list; }
				do list.add(value()); while (comma());
				expect(']');
				return list;
			}
			if (c == '"') return string();
			for (String word : new String[] {"true", "false", "null"}) {
				if (s.startsWith(word, i)) {
					i += word.length();
					return word.equals("null") ? null : Boolean.valueOf(word);
				}
			}
			int start = i;
			while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
			if (start == i) throw new IllegalArgumentException("unexpected character at " + i);
			return new BigDecimal(s.substring(start, i));
		}

		boolean comma() {
			if (next() != ',') return false;
			i++;
			return true;
		}

		String string() {
			expect('"');
			StringBuilder b = new StringBuilder();
			while (true) {
				if (i >= s.length()) throw new IllegalArgumentException("unterminated string");
				char c = s.charAt(i++);
				if (c == '"') return b.toString();
				if (c != '\\') { b.append(c); continue; }
				char e = s.charAt(i++);
				switch (e) {
					case 'n' -> b.append('\n');
					case 't' -> b.append('\t');
					case 'r' -> b.append('\r');
					case 'b' -> b.append('\b');
					case 'f' -> b.append('\f');
					case 'u' -> { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
					default -> b.append(e);
				}
			}
		}

		static String write(Object v) {
			StringBuilder b = new StringBuilder();
			write(v, b);
			return b.toString();
		}

		static void write(Object v, StringBuilder b) {
			if (v == null) b.append("null");
			else if (v instanceof Boolean || v instanceof Number) b.append(v);
			else if (v instanceof Map<?, ?> map) {
				b.append('{');
				boolean first = true;
				for (Map.Entry<?, ?> e : map.entrySet()) {
					if (e.getValue() == null) continue;
					if (!first) b.append(',');
					first = false;
					write(e.getKey().toString(), b);
					b.append(':');
					write(e.getValue(), b);
				}
				b.append('}');
			} else if (v instanceof List<?> list) {
				b.append('[');
				for (int k = 0; k < list.size(); k++) {
					if (k > 0) b.append(',');
					write(list.get(k), b);
				}
				b.append(']');
			} else {
				b.append('"');
				for (char c : v.toString().toCharArray()) {
					switch (c) {
						case '"' -> b.append("\\\"");
						case '\\' -> b.append("\\\\");
						case '\n' -> b.append("\\n");
						case '\r' -> b.append("\\r");
						case '\t' -> b.append("\\t");
						default -> {
							if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
							else b.append(c);
						}
					}
				}
				b.append('"');
			}
		}
	}

	static Map<String, Object> message(String type, Object... keysAndValues) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", type);
		for (int k = 0; k < keysAndValues.length; k += 2) m.put((String) keysAndValues[k], keysAndValues[k + 1]);
		return m;
	}

	static synchronized void send(Map<String, Object> message) {
		out.println(Json.write(message));
	}

	static String string(Map<?, ?> map, String key) {
		Object v = map.get(key);
		return v == null ? null : v.toString();
	}

	/// Days are calendar days in the time zone in which hbci4java parsed them, so a booking on
	/// 9 November stays on 9 November.
	static String day(Date date) {
		return date == null ? null : new SimpleDateFormat("yyyy-MM-dd").format(date);
	}

	static Date date(String day) {
		try {
			SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd");
			format.setLenient(false);
			return day == null ? null : format.parse(day);
		} catch (ParseException e) {
			throw new IllegalArgumentException("not a day: " + day);
		}
	}

	static boolean present(String s) {
		return s != null && !s.isBlank();
	}

	static String text(String s) {
		return present(s) ? s.trim() : null;
	}

	/// The answers of the app, read on their own thread while hbci4java waits in a callback.
	static final class Inbox {
		static final Map<String, Object> CANCEL = Map.of();
		static final LinkedBlockingQueue<Map<String, Object>> queue = new LinkedBlockingQueue<>();
		static volatile boolean canceled;

		static void start(BufferedReader in) {
			Thread reader = new Thread(() -> {
				try {
					for (String line; (line = in.readLine()) != null; ) {
						Map<?, ?> m = (Map<?, ?>) Json.parse(line);
						if ("cancel".equals(m.get("type"))) break;
						@SuppressWarnings("unchecked") Map<String, Object> answer = (Map<String, Object>) m;
						queue.add(answer);
					}
				} catch (IOException | RuntimeException e) {
					diagnostic("FinTSHelper: unreadable input from the app, canceling");
				}
				canceled = true;
				queue.add(CANCEL);
			}, "inbox");
			reader.setDaemon(true);
			reader.start();
		}

		static String answer(int id) {
			while (true) {
				Map<String, Object> m;
				try {
					m = queue.take();
				} catch (InterruptedException e) {
					throw new AbortedException("interrupted");
				}
				if (m == CANCEL) {
					queue.add(CANCEL);
					throw new AbortedException("canceled");
				}
				if (!Integer.valueOf(id).toString().equals(string(m, "id"))) continue;
				if (m.get("method") != null) throw new SwitchMethod(string(m, "method"));
				if (Boolean.TRUE.equals(m.get("skip"))) throw new SkipHistory();
				return string(m, "value");
			}
		}

		/// The method that the user changed to while the dialog of the approval `id` waits, or null.
		static String switchFor(Integer id) {
			if (id == null) return null;
			for (Map<String, Object> m : queue) {
				if (m == CANCEL || !id.toString().equals(string(m, "id")) || m.get("method") == null) continue;
				queue.remove(m);
				return string(m, "method");
			}
			return null;
		}

		/// Whether the user canceled the approval `id` because it was for older transactions.
		static boolean skipped(Integer id) {
			if (id == null) return false;
			for (Map<String, Object> m : queue) {
				if (m == CANCEL || !id.toString().equals(string(m, "id")) || !Boolean.TRUE.equals(m.get("skip"))) continue;
				queue.remove(m);
				return true;
			}
			return false;
		}

		static void check() {
			if (canceled) throw new AbortedException("canceled");
		}
	}

	/// A PIN/TAN passport that hbci4java never writes to a file. It starts from the data of the last
	/// state, which hbci4java reads in its constructor, before the fields of a subclass exist.
	static final class Passport extends HBCIPassportPinTan {
		static PassportData loaded;
		/// Whether this process may open a connection. Only three places set it: `main` with --connect, `run` of the probe in a terminal,
		/// and `Replay.install`, after which https no longer leaves the process. The self-tests use the addresses of real
		/// banks, so a run that forgets the made-up bank must not reach them (issue #668).
		static boolean mayConnect;
		/// The login name of the command, which replaces the user ID of the state, so that a login name that
		/// the app sends in another form reaches the bank: a VR-Kennung in capitals, the first 16 digits of a
		/// login name of 17 digits that an older access of a savings bank stored, or a login name without the
		/// spaces that an older access of the Deutsche Bank group stored. A customer ID that was the user ID
		/// follows it.
		static String user;

		record State(PassportData data, String tanMedium) { }

		/// The entries of the bank parameters with the time at which hbci4java read them, which it writes itself, and with
		/// the version of the hbci4java that read them.
		private static final String READ_AT = "_lastupdate", READ_BY = "_moneten_hbci4java";

		/// The IBANs that the bank sent, by the account (`key`), and the BICs by their IBAN. hbci4java loses both with the
		/// next account data, and it asks for the SEPA account data only once.
		final Map<List<String>, String> ibans = new HashMap<>();
		final Map<String, String> bics = new HashMap<>();

		/// The state holds this property since the helper places the IBANs of the SEPA account data itself. With a dot and an
		/// IBAN behind it, it holds the account for which an earlier build listed this IBAN.
		static final String PLACED = "_ibansPlaced";

		/// The account (`key`) for which an earlier build listed an IBAN, by the IBAN (`forgetMisplacedIBANs`).
		final Map<String, String> listedFor = new HashMap<>();

		/// The accounts that the SEPA account data names for an IBAN (`owner`), also those that the account data does not list. The
		/// bank sends it only once, so the state keeps them.
		static final String OWNERS = "_ibansOwners.";
		final Map<String, String> owners = new HashMap<>();

		/// The version of the bank parameters with which the bank refused the SEPA account data. Each request takes a login of
		/// its own, which can ask for a TAN, so only a setup or other bank parameters ask again (`askAgain`).
		static final String REFUSED = "_ibansRefused";
		private String refused;

		/// What the bank answered to the orders for transactions that the list of an account leaves out (`UnlistedOrders`), by the
		/// order and the account.
		static final String UNLISTED = "_unlisted.";
		final Map<String, String> unlisted = new HashMap<>();

		/// The code of the order that last brought the transactions of an account, or `NONE` when its last refresh brought the
		/// balance alone, by the account.
		static final String STATEMENTS = "_statements.", NONE = "none";
		final Map<String, String> statements = new HashMap<>();

		/// The state of an earlier build waits for the SEPA account data, and the bank sent it.
		private boolean healing, answered;

		/// Whether the rules of the server (`tanRules`) replace what its parameters say about a TAN. The probe turns them off
		/// to show and to follow what the bank says.
		boolean appliesTanRules = true;

		Passport() {
			super("PinTan");
			Properties upd = getUPD();
			if (upd == null) return;
			completeEntries(upd, "");
			for (String name : upd.stringPropertyNames()) {
				if (name.startsWith(PLACED + ".")) listedFor.put(name.substring(PLACED.length() + 1), upd.getProperty(name));
				if (name.startsWith(OWNERS)) owners.put(name.substring(OWNERS.length()), upd.getProperty(name));
				if (name.startsWith(UNLISTED)) unlisted.put(name.substring(UNLISTED.length()), upd.getProperty(name));
				if (name.startsWith(STATEMENTS)) statements.put(name.substring(STATEMENTS.length()), upd.getProperty(name));
			}
			refused = upd.getProperty(REFUSED);
			if (!getBPDVersion().equals(refused)) askAgain();
			if (upd.getProperty(PLACED) == null && upd.getProperty(HBCIUser.UPD_KEY_FETCH_SEPAINFO) != null) forgetMisplacedIBANs(upd);
			healing = !listedFor.isEmpty() && upd.getProperty(HBCIUser.UPD_KEY_FETCH_SEPAINFO) == null;
		}

		/// All parameters of the bank come through here: the ones of the state, of an anonymous dialog, and of a login, which
		/// replace the others right before the orders go out. A bank that offers 0 days of transactions names no number of days,
		/// because the specification wants more than 0. hbci4java would ask for the full history in CAMT from today on.
		@Override
		public void setBPD(Properties bpd) {
			if (bpd != null && appliesTanRules) applyTanRules(getHost(), bpd);
			if (bpd != null) bpd.entrySet().removeIf(e -> e.getKey().toString().endsWith(".timerange") && e.getValue().toString().matches("0+"));
			super.setBPD(bpd);
		}

		/// Gives each entry of the account data (HIUPD) an account number and a bank code, which are optional there. hbci4java ends
		/// the list of the accounts at the first entry without a number, and builds no order by the number without a bank code. A
		/// German IBAN holds both, and else the account is one of the bank of the login. An entry without a number and without
		/// such an IBAN belongs to no account, so its number is empty and `Bank.accounts` leaves it out. `data` is an answer,
		/// whose names start with `prefix`, or the account data of a state.
		private void completeEntries(Properties data, String prefix) {
			for (int i = 0; data.getProperty(prefix + info(i) + ".SegHead.code") != null; i++) {
				String iban = electronic(data.getProperty(prefix + info(i) + ".iban")), account = prefix + info(i) + ".KTV.";
				boolean german = iban != null && iban.matches("DE[0-9]{20}");
				if (!present(data.getProperty(account + "number"))) {
					data.setProperty(account + "number", german ? iban.substring(12).replaceFirst("^0+(?=.)", "") : "");
					data.setProperty(account + "KIK.country", "DE");
				}
				if (!present(data.getProperty(account + "KIK.blz"))) data.setProperty(account + "KIK.blz", german ? iban.substring(4, 12) : getBLZ());
			}
		}

		/// Asks for the SEPA account data again that the bank refused for a state of an earlier build.
		void askAgain() {
			if (refused == null) return;
			refused = null;
			getUPD().remove(HBCIUser.UPD_KEY_FETCH_SEPAINFO);
			healing = true;
		}

		private static String info(int index) {
			return HBCIUtilsInternal.withCounter("KInfo", index);
		}

		/// Heals a state of an earlier build, in which hbci4java gave the IBANs of the SEPA account data to the first account
		/// with the number (issue #656). When accounts share a number and one got its IBAN that way, they lose their IBANs, and
		/// the dialog that asks for the SEPA account data again also brings the account data (`takeAccountData`).
		private void forgetMisplacedIBANs(Properties upd) {
			List<Konto> accounts = List.of(getAccounts());
			List<Integer> shared = new ArrayList<>();
			for (int i = 0; i < accounts.size(); i++) {
				Konto k = accounts.get(i);
				if (accounts.stream().anyMatch(o -> o != k && sameNumber(o, k))) shared.add(i);
			}
			if (shared.stream().noneMatch(i -> present(upd.getProperty(info(i) + ".KTV.iban")))) return;
			for (int i : shared) {
				Konto k = accounts.get(i);
				if (present(k.iban)) listedFor.putIfAbsent(electronic(k.iban), key(k).toString());
				for (String part : new String[] {".iban", ".KTV.iban", ".KTV.bic"}) upd.remove(info(i) + part);
			}
			upd.remove(HBCIUser.UPD_KEY_FETCH_SEPAINFO);
			upd.setProperty("UPA.version", "0");
		}

		/// Takes the account data from an answer that has it. hbci4java ignores it in the dialog for the SEPA account data. In a
		/// login it takes it after this, and copies the IBAN of the first account with a number to the others. It finds none
		/// here, because `keepIBANs` puts the IBANs back later.
		private void takeAccountData(Properties answer) {
			if (getUPD() == null || answer.getProperty("UPD.KInfo.KTV.number") == null) return;
			Properties next = new Properties();
			for (String name : answer.stringPropertyNames()) if (name.startsWith("UPD.")) next.setProperty(name.substring(4), answer.getProperty(name));
			for (String name : getUPD().stringPropertyNames()) {
				if (name.startsWith("_") || name.equals(HBCIUser.UPD_KEY_TANMEDIA)) next.setProperty(name, getUPD().getProperty(name));
			}
			setUPD(next);
		}

		/// Gives an IBAN of an earlier build back to the account for which it was listed, when no account has it after the
		/// login, unless the SEPA account data named another owner. The app may know the account by this IBAN.
		void keepListedIBANs() {
			List<Konto> accounts = List.of(getAccounts());
			for (Konto k : accounts) {
				for (Map.Entry<String, String> listed : listedFor.entrySet()) {
					String iban = listed.getKey();
					if (present(k.iban) || !listed.getValue().equals(key(k).toString()) || !securities(k) && (namesOther(iban, k) || ownedByOther(iban, k, owners))) continue;
					if (accounts.stream().noneMatch(o -> iban.equals(electronic(o.iban)))) ibans.put(key(k), iban);
				}
			}
			keepIBANs();
		}

		/// Notes the IBANs and the BICs of the account data, and puts a noted one back into an account that lost it. An IBAN
		/// that the bank sends stays. An IBAN that the account data has twice does not count. Of two accounts that nothing tells
		/// apart, only the first one counts.
		void keepIBANs() {
			Properties upd = getUPD();
			if (upd == null) return;
			Konto[] accounts = getAccounts();
			List<List<String>> keys = java.util.Arrays.stream(accounts).map(FinTSHelper::key).toList();
			List<String> sent = java.util.Arrays.stream(accounts).map(k -> present(k.iban) ? k.iban : "").toList();
			for (int i = 0; i < accounts.length; i++) {
				String iban = sent.get(i), noted = ibans.get(keys.get(i));
				if (keys.indexOf(keys.get(i)) == i) {
					if (present(iban)) {
						if (Collections.frequency(sent, iban) == 1) ibans.put(keys.get(i), iban);
					} else if (noted != null && !sent.contains(noted)) {
						upd.setProperty(info(i) + ".KTV.iban", noted);
						iban = noted;
					}
				}
				if (!present(iban)) continue;
				if (present(accounts[i].bic)) bics.put(iban, accounts[i].bic);
				else if (bics.containsKey(iban)) upd.setProperty(info(i) + ".KTV.bic", bics.get(iban));
			}
		}

		/// Gives the IBANs of the SEPA account data in `answer` to their accounts (`sepaEntry`), in place of hbci4java, which
		/// ignores the subnumber. An IBAN of the account data stays.
		private void placeIBANs(Properties answer) {
			Properties upd = getUPD();
			Set<List<String>> entries = new LinkedHashSet<>();
			for (int i = 0; ; i++) {
				String entry = HBCIUtilsInternal.withCounter("SEPAInfoRes1.Acc", i), sepa = answer.getProperty(entry + ".sepa");
				if (!present(sepa)) break;
				List<String> values = new ArrayList<>();
				for (String part : new String[] {".KIK.country", ".KIK.blz", ".number", ".subnumber", ".iban", ".bic"}) values.add(answer.getProperty(entry + part, ""));
				if (sepa.equals("N")) values.set(4, "");
				entries.add(values);
			}
			// hbci4java reads the entries up to the first one without this value.
			answer.remove("SEPAInfoRes1.Acc.sepa");
			if (upd == null || entries.isEmpty()) return;
			answered = true;
			List<Konto> listed = entries.stream().map(values -> {
				Konto k = new Konto(values.get(0), values.get(1), values.get(2), values.get(3));
				k.iban = values.get(4);
				k.bic = values.get(5);
				return k;
			}).toList();
			for (Konto k : listed) {
				if (!present(k.iban)) continue;
				owners.merge(electronic(k.iban), owner(k), (a, b) -> a + " " + b);
				if (present(k.bic)) bics.put(k.iban, k.bic);
			}
			List<Konto> accounts = List.of(getAccounts());
			for (int i = 0; i < accounts.size(); i++) {
				// `keepListedIBANs` gave it back while the bank did not answer.
				String before = upd.getProperty(info(i) + ".KTV.iban");
				if (before == null || !listedFor.containsKey(before) || present(upd.getProperty(info(i) + ".iban"))) continue;
				upd.remove(info(i) + ".KTV.iban");
				ibans.remove(key(accounts.get(i)));
			}
			for (int i = 0; i < accounts.size(); i++) {
				Konto own = sepaEntry(accounts.get(i), accounts, listed, listedFor, owners);
				if (own == null) continue;
				if (present(upd.getProperty(info(i) + ".iban"))) continue;
				upd.remove(info(i) + ".KTV.iban");
				ibans.put(key(accounts.get(i)), own.iban);
			}
			keepIBANs();
		}

		/// Ends the block of an account with the IBAN of another subaccount, because the setup showed the user which account has
		/// the IBAN. An empty text in `listedFor` still says that another request for this account comes first. The block stays
		/// for an IBAN of an account that the account data does not list.
		void endHealing(Konto[] accounts) {
			for (String iban : List.copyOf(listedFor.keySet())) {
				String before = listedFor.get(iban);
				Konto holder = java.util.Arrays.stream(accounts).filter(k -> iban.equals(electronic(k.iban))).findFirst().orElse(null);
				if (holder == null && java.util.Arrays.stream(accounts).anyMatch(k -> before.equals(key(k).toString()) && ownedByOther(iban, k, owners))) continue;
				if (holder != null && before.equals(key(holder).toString())) listedFor.remove(iban);
				else listedFor.put(iban, "");
			}
		}

		/// Every connection of hbci4java starts here, before it looks up the host. The refusal is an error and no exception,
		/// because hbci4java goes on after an exception of the anonymous dialog. `failure` reads the cause.
		@Override
		public Comm getCommInstance() {
			if (mayConnect) return new Connection(this, super.getCommInstance());
			String text = "The FinTS helper may not open a connection, because it was started without --connect. Nothing was sent to the bank.";
			throw new AssertionError(text, new Failure("unsupported", null, text));
		}

		@Override
		protected void create() {
		}

		@Override
		protected void read() {
			PassportData d = loaded;
			if (d == null) return;
			setCountry(d.country);
			setBLZ(d.blz);
			setHost(d.host);
			setPort(d.port);
			// A passport that a self-test builds without a command keeps the user ID of its state.
			boolean replaced = present(user);
			setUserId(replaced ? user : d.userId);
			setSysId(d.sysId);
			// hbci4java keeps the parameters by the names of its own version. So another version reads them again before its
			// first login, as every version does after a week. A bank without anonymous dialogs gives them only in the login,
			// which comes after the orders are built, so the old ones must do until then.
			if (d.bpd != null && !HBCIUtils.version().equals(d.bpd.getProperty(READ_BY))) {
				d.bpd.remove(READ_AT);
				renameCardOrders(d.bpd);
			}
			setBPD(d.bpd);
			setUPD(d.upd);
			setHBCIVersion(d.hbciVersion);
			setCustomerId(replaced && sameLogin(d.customerId, d.userId, d.host) ? user : d.customerId);
			setFilterType(d.filter);
			setAllowedTwostepMechanisms(d.twostepMechs);
			setCurrentTANMethod(d.tanMethod);
		}

		/// The names of the parameters of the card orders in hbci4java 4.1.19, by the code of their segment: the segment, and
		/// the group with its fields in the order of the specification.
		private static final Map<String, List<String>> CARD_ORDERS = Map.of(
			"DIKKUS:2", List.of("KreditkartenUmsatzDKPar2", "ParKreditkartenUmsatzDK", "timerange", "canmaxentries", "canrange"),
			"HIKKUS:1", List.of("KreditkartenUmsatzHKPar1", "ParKreditkartenUmsatzHK", "timerange", "canmaxentries", "canrange", "needaccount"),
			"HIKKSS:1", List.of("KreditkartenSaldoHKPar1", "ParKreditkartenSaldoHK", "needaccount"));

		/// Gives the card orders of bank parameters that hbci4java 4.1.17 read the names of 4.1.19. The older version calls
		/// DKKKU "KreditkartenUmsatz", and keeps HKKKU and HKKKS, which it does not know, as a template with the fields
		/// "dummy", "dummy_2", and so on. No other name of a parameter changed.
		static void renameCardOrders(Properties bpd) {
			for (String key : bpd.stringPropertyNames()) {
				if (!key.endsWith(".SegHead.code")) continue;
				String segment = key.substring(0, key.length() - "SegHead.code".length());
				List<String> names = CARD_ORDERS.get(bpd.getProperty(key) + ":" + bpd.getProperty(segment + "SegHead.version"));
				if (names == null) continue;
				String renamed = segment.substring(0, segment.indexOf('.') + 1) + names.get(0) + ".";
				for (String old : bpd.stringPropertyNames()) {
					if (!old.startsWith(segment)) continue;
					String field = old.substring(segment.length()).replaceFirst("^ParKreditkartenUmsatz\\.", names.get(1) + ".");
					for (int i = 2; i < names.size(); i++) {
						if (field.equals("ParTemplate2D.dummy" + (i == 2 ? "" : "_" + (i - 1)))) field = names.get(1) + "." + names.get(i);
					}
					Object value = bpd.remove(old);
					bpd.setProperty(renamed + field, value.toString());
				}
			}
		}

		/// Whether the customer ID of a state names the login of its user ID: the same text, on a server of the
		/// cooperative banks the same VR-Kennung, which FinTSServer.loginName of the app sends in capitals, or on a
		/// server of the Deutsche Bank group the same text without white space, which the app sends without spaces.
		/// A customer ID that differs in case only is one of its own, because a bank may tell them apart. A
		/// savings bank needs no rule here: the state stores the 17 digits as both IDs, which are the same text,
		/// and the customer ID follows the 16 digits of the command.
		/// Commerzbank needs none either: the state stores the 8 digits of a participant number as both IDs, and the
		/// customer ID follows the 10 digits of the command.
		static boolean sameLogin(String customerId, String userId, String host) {
			if (customerId == null || userId == null) return false;
			if (customerId.equals(userId)) return true;
			if (DeutscheBankGroup.group(host) && DeutscheBankGroup.withoutSpaces(customerId).equals(DeutscheBankGroup.withoutSpaces(userId))) return true;
			String vrk = vrKennung(customerId);
			return cooperative(host) && vrk != null && vrk.equals(vrKennung(userId));
		}

		/// A VR-Kennung, "VRK" and digits, in capitals and without spaces, or null for any other login name. It removes
		/// every Unicode white space, as Character.isWhitespace in FinTSServer.loginName of the app does.
		static String vrKennung(String name) {
			String joined = name.replaceAll("(?U)\\s", "").toUpperCase(java.util.Locale.ROOT);
			return joined.matches("VRK[0-9]+") ? joined : null;
		}

		/// The FinTS servers of Atruvia and of apoBank, by the host of the address that hbci4java keeps with its path.
		static boolean cooperative(String address) {
			if (address == null) return false;
			String host = address.trim().toLowerCase(java.util.Locale.ROOT);
			int end = host.indexOf('/');
			if (end >= 0) host = host.substring(0, end);
			return host.endsWith(".atruvia.de") || host.endsWith(".bankenit.de") || host.equals("fints.apobank.de");
		}

		/// The challenge data of the last challenge, which hbci4java removes before the callback. A
		/// flicker code without it cannot tell a manual method from data that does not read.
		String hhduc;

		@Override
		public void setPersistentData(String id, Object o) {
			if (KEY_PD_HHDUC.equals(id) && o != null) hhduc = o.toString();
			super.setPersistentData(id, o);
		}

		String takeHHDuc() {
			String taken = hhduc;
			hhduc = null;
			return taken;
		}

		/// hbci4java ended the login of the dialog and sends the orders. Every challenge from then on is for
		/// the download.
		boolean jobsSent;

		/// The text of the answer to the last message, for `UnreadableAnswer`: null until the message went out, and empty while
		/// the answer has no text that can be read.
		private String answer;
		/// The callback of the run, which knows the orders. The probe runs without one.
		Callback callback;

		/// Whether hbci4java sends an order again with HKTAN, once, because the bank answered it without HKTAN with 9075. An
		/// order that went to the bank in the dialog before does not go twice in this one. hbci4java asks before it reads the
		/// result of an order, so this is also the place to look at an answer that does not read.
		@Override
		public boolean shouldRetryWithTan(HBCIJobImpl task, HBCIMsgStatus status, int segment) {
			if (callback != null && callback.reads(task)) {
				UnreadableAnswer.message(callback.lastOrder, status, answer);
				if (UnreadableAnswer.marked(callback.lastOrder.getJobResult()) || callback.repeatedOrders.contains(task)) return false;
			}
			return super.shouldRetryWithTan(task, status, segment);
		}

		/// The number of times that the app may ask the bank whether the user approved, or null for no limit, which FinTS
		/// writes as 0 and hbci4java takes for "never".
		@Override
		public Integer getDecoupledMaxRefreshes() {
			Integer most = super.getDecoupledMaxRefreshes();
			return most == null || most == 0 ? null : most;
		}

		/// Asks for the approval once more, or fails with an error of its own once the bank allows no further question.
		/// `approvalEnd` keeps the reason, because hbci4java wraps it into the error of the order.
		@Override
		public boolean shouldPerformDecoupledRefresh(HBCIStatus status) {
			Integer most = getDecoupledMaxRefreshes();
			try {
				if (status != null && most != null && decoupledRefreshes >= most && KnownReturncode.W3956.searchReturnValue(status.getWarnings()) != null) {
					throw new Failure("approvalExpired", null, APPROVAL_EXPIRED);
				}
				return super.shouldPerformDecoupledRefresh(status);
			} catch (RuntimeException e) {
				approvalEnd = e;
				throw e;
			}
		}

		/// Why the wait for an approval ended without the bank: it took too long, or the user canceled or chose otherwise.
		RuntimeException approvalEnd;

		/// The dialog whose last message the bank answered, until it ends. After a change of the TAN
		/// method or a canceled challenge for older transactions hbci4java leaves it open at the bank, where a
		/// challenge may still wait.
		DialogContext open;

		/// The answer of a dialog initialization after which no order succeeds (`blocking`): the warning 3938, or the
		/// answer of the Deutsche Bank group to a replaced login. hbci4java counts a warning as a successful login and
		/// would send the orders and further dialogs, so every later message and order fails with it.
		Failure block;

		@Override
		public void onDialogEvent(DialogEvent event, DialogContext ctx) {
			// Before hbci4java replaces the account data with the ones of the answer.
			if (event == DialogEvent.MSG_SENT) {
				keepIBANs();
				if (ctx.getMsgStatus().getData() != null) {
					completeEntries(ctx.getMsgStatus().getData(), "UPD.");
					takeAccountData(ctx.getMsgStatus().getData());
					placeIBANs(ctx.getMsgStatus().getData());
				}
			}
			// Recorded before hbci4java handles the answer, because a change of the method throws there.
			if (event == DialogEvent.MSG_SENT && present(ctx.getDialogId()) && !"0".equals(ctx.getDialogId())) open = ctx;
			if (event == DialogEvent.JOBS_CREATED) jobsSent = true;
			if (event == DialogEvent.MSG_SENT && block == null) {
				HBCIRetVal w = blocking(ctx.getMsgStatus());
				if (w != null) block = new Failure(kind(w.code, w.text), w.code, Out.withoutSecrets(w.text));
			}
			if (block != null) throw block;
			// Before hbci4java adds HKTAN to the orders of the queue.
			if (event == DialogEvent.JOBS_CREATED && callback != null) UnlistedOrders.goOn(ctx, callback);
			super.onDialogEvent(event, ctx);
			if (event == DialogEvent.MSG_SENT) dropEndedChallenge(ctx);
			if (event == DialogEvent.JOBS_CREATED && callback != null) {
				UnreadableAnswer.skipTAN(ctx, callback.jobs.keySet());
				callback.waitingOrders = UnreadableAnswer.waiting(ctx, callback.jobs.keySet());
			}
		}

		/// Goes on without the challenge of a login when the bank ended the dialog or refused the access in the same answer.
		/// hbci4java looks only for the challenge, so it would ask the user and send the TAN to a dialog that is over. Without
		/// the repeat the login fails with the error of the answer.
		private void dropEndedChallenge(DialogContext ctx) {
			HBCIMsgStatus status = ctx.getMsgStatus();
			if (!ctx.isRepeat() || ctx.getDialogInit() == null || ctx.getDialogInit().getTemplate() != KnownDialogTemplate.INIT_SCA || status == null) return;
			if (errors(status.globStatus, status.segStatus).stream().noneMatch(SecondDialog::endsDialog)) return;
			ctx.setRepeat(false);
			dropChallenge();
		}

		/// Forgets a challenge that hbci4java keeps for the signature of the next message.
		void dropChallenge() {
			setPersistentData(KEY_PD_CHALLENGE, null);
			setPersistentData(KEY_PD_HHDUC, null);
			takeHHDuc();
		}

		/// Fails the setup login when a dialog of it carried the warning 3938, also when hbci4java kept the failure
		/// to itself, as it does for the request of the TAN media.
		void requireUnblocked() {
			if (block != null) throw block;
		}

		/// Ends the open dialog at the bank after a change of the TAN method or a canceled challenge for older
		/// transactions, so that its challenge does not wait there while the next dialog requests the challenge
		/// of the new method or asks for 90 days.
		void endOpenDialog() {
			DialogContext dialog = open;
			open = null;
			if (dialog == null) return;
			try {
				new HBCIDialogEnd(HBCIDialogEnd.Flag.ACCEPT_ERROR).execute(dialog);
			} catch (RuntimeException e) {
				diagnostic("FinTSHelper: ending the dialog after a change of the TAN method or a canceled challenge for older transactions failed: "
					+ e.getMessage());
			}
		}

		@Override
		public void saveChanges() {
		}

		byte[] state(String tanMedium) throws IOException {
			return serialize(data(), tanMedium);
		}

		PassportData data() {
			keepIBANs();
			if (getUPD() != null) {
				getUPD().keySet().removeIf(name -> name.toString().startsWith("_ibans"));
				getUPD().setProperty(PLACED, "true");
				listedFor.forEach((iban, account) -> getUPD().setProperty(PLACED + "." + iban, account));
				owners.forEach((iban, accounts) -> getUPD().setProperty(OWNERS + iban, accounts));
				unlisted.forEach((order, answer) -> getUPD().setProperty(UNLISTED + order, answer));
				statements.forEach((account, order) -> getUPD().setProperty(STATEMENTS + account, order));
				// hbci4java notes the request also when the bank refused it. The login can have read new bank parameters before it.
				if (healing && !answered) refused = getBPDVersion();
				if (refused != null) getUPD().setProperty(REFUSED, refused);
			}
			PassportData d = new PassportData();
			d.country = getCountry();
			d.blz = getBLZ();
			d.host = getHost();
			d.port = getPort();
			d.userId = getUserId();
			d.sysId = getSysId();
			d.bpd = getBPD();
			if (d.bpd != null && d.bpd.containsKey(READ_AT)) d.bpd.setProperty(READ_BY, HBCIUtils.version());
			d.upd = getUPD();
			d.hbciVersion = getHBCIVersion();
			d.customerId = getCustomerId();
			d.filter = getFilterType();
			d.twostepMechs = new ArrayList<>(getAllowedTwostepMechanisms());
			try {
				d.tanMethod = getCurrentTANMethod(false);
			} catch (RuntimeException e) {
				diagnostic("FinTSHelper: the TAN method was not saved: " + e.getMessage());
			}
			return d;
		}

		static byte[] serialize(PassportData d, String tanMedium) throws IOException {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ObjectOutputStream o = new ObjectOutputStream(bytes)) {
				o.writeObject(d);
				o.writeObject(tanMedium);
			}
			return bytes.toByteArray();
		}

		/// Reads a state of an earlier run. A state that does not read starts a new passport, and
		/// the bank then registers a new system ID. The limits keep a crafted state from exhausting
		/// the stack or the memory of the helper (issue #327).
		static State deserialize(byte[] bytes) {
			try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
				in.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
					"org.kapott.hbci.passport.storage.PassportData;java.util.Properties;java.util.Hashtable;java.util.Map$Entry;java.util.ArrayList;java.lang.*;!*;"
					+ "maxdepth=20;maxarray=100000;maxrefs=100000"));
				PassportData data = (PassportData) in.readObject();
				String tanMedium = null;
				try {
					tanMedium = (String) in.readObject();
				} catch (EOFException | OptionalDataException e) {
					// A state of an earlier build ends after the passport.
				}
				return new State(data, tanMedium);
			} catch (IOException | ClassNotFoundException | ClassCastException e) {
				diagnostic("FinTSHelper: the saved state does not read, starting without it");
				return null;
			}
		}
	}

	/// Answers the callbacks of hbci4java through the app.
	static class Callback extends AbstractHBCICallback {
		/// One message of the bank in a log line of hbci4java. A line can hold several, so the text of each ends where
		/// the next message starts, and a rule that reads the text sees only its own message.
		static final Pattern PIN_ERROR = Pattern.compile("Meldung der Bank: (\\d{4}): (.*?)(?=[;,]?\\s*Meldung der Bank: \\d{4}:|$)", Pattern.MULTILINE);
		final Map<?, ?> command;
		String host;
		int port;
		/// The orders of the refresh that ask for the full history of an account, so that their challenge may be for
		/// transactions older than 90 days.
		final Set<HBCIJob> fullHistory = Collections.newSetFromMap(new IdentityHashMap<>());
		/// The order that hbci4java sent last, or whose answer it reads. A challenge of the download is for it.
		HBCIJob lastOrder;
		/// The orders that hbci4java began to send, and the ones of the second dialog that the bank got in the first one.
		final Set<HBCIJob> sentOrders = Collections.newSetFromMap(new IdentityHashMap<>()), repeatedOrders = Collections.newSetFromMap(new IdentityHashMap<>());
		/// The orders that wait for their TAN or their approval, as they were before the last message of the dialog.
		List<HBCIJob> waitingOrders = List.of();
		/// The questions for transactions that the list of an account leaves out, while the first dialog runs, and their orders.
		final List<UnlistedOrders.Question> questions = new ArrayList<>();
		final List<HBCIJob> unlistedOrders = new ArrayList<>();
		/// The order of the last challenge that may be for older transactions.
		HBCIJob historyOrder;
		/// The user canceled the challenge for older transactions. Every request after it ends the dialog.
		boolean skipHistory;
		/// The next dialog asks for the last 90 days in place of the full history.
		boolean narrowed;
		int lastID;
		/// The decoupled approval that waits for the bank, until hbci4java goes on.
		Integer approval;
		/// The last decoupled approval of the dialog, also after hbci4java went on: the user may cancel it for
		/// older transactions while the answer of the bank is on its way.
		Integer lastApproval;
		Map<String, Object> rejectedPIN;
		Map<String, Object> pinError;
		/// The messages of the bank since the start of the dialog or the last rejected PIN, the newest first. `pinError` is the one that
		/// `relevant` picks, so a later wrong PIN does not hide a block or the request of ING before it.
		final List<HBCIRetVal> pinErrors = new ArrayList<>();
		/// The PIN of this run. A new dialog after a change of the TAN method uses it again, unless the
		/// bank rejected it.
		String pin;
		/// The method that the user changed to. Every request after it ends the dialog.
		String switchTo;
		/// The last challenge of the run was an approval in the app, so a refused TAN means that the approval
		/// did not happen. One helper runs one command, so the field can be static for `failure`.
		static volatile boolean approvalAsked;
		/// The host of the bank with its path, as `connect` sets it, for the rules of a bank group in `failure`.
		static volatile String server;
		/// The TAN medium of the state, or the one the user chose in this run. hbci4java asks for it
		/// before every order that needs a TAN.
		String tanMedium;
		final Map<HBCIJob, Integer> jobs = new IdentityHashMap<>();
		int jobCount, lastProgress = -1;

		Callback(Map<?, ?> command) {
			this.command = command;
		}

		/// The FinTS address of a dialog is the one that the bank directory of hbci4java holds now, so that an
		/// update of the directory reaches every access without a new setup. hbci4java takes the host with
		/// the path and the query, and the port on its own.
		void connect() {
			String bankCode = string(command, "bankCode");
			BankInfo bank = present(bankCode) ? HBCIUtils.getBankInfo(bankCode) : null;
			if (bank == null || !present(bank.getPinTanAddress())) throw new Failure("unsupported", null, "The bank offers no FinTS address.");
			URI url = https(bank.getPinTanAddress());
			String path = url.getRawPath() == null || url.getRawPath().isEmpty() ? "/" : url.getRawPath();
			host = url.getHost() + path + (url.getRawQuery() == null ? "" : "?" + url.getRawQuery());
			port = url.getPort() > 0 ? url.getPort() : 443;
			server = host;
		}

		/// Whether the user must choose one of the `media` for the next HKTAN. A bank that lists no media, as apoBank for
		/// apoTAN, keeps the name that the user typed, also an empty one.
		boolean asksForMedium(List<?> media) {
			return tanMedium == null || !media.isEmpty() && !media.contains(tanMedium);
		}

		String ask(Map<String, Object> request) {
			int id = ++lastID;
			request.put("id", id);
			send(request);
			try {
				return Inbox.answer(id);
			} catch (SwitchMethod e) {
				switchTo = e.method;
				throw e;
			} catch (SkipHistory e) {
				skipHistory = true;
				throw e;
			}
		}

		/// Notes the order that hbci4java sends now, or whose answer it reads next. The answer to HKTAN is for the order that it belongs to, and not
		/// always for the one sent last: while an approval waits, hbci4java sends the other orders before it asks the bank
		/// again. False for a request that is no order of the refresh.
		boolean reads(HBCIJobImpl<?> task) {
			for (HBCIJob job : jobs.keySet()) {
				if (job != task && !(task instanceof GVTAN2Step tan && job instanceof HBCIJobImpl<?> order && tan.belongToTask(order))) continue;
				lastOrder = job;
				return true;
			}
			return false;
		}

		/// Ends the dialog when the user changed the TAN method or canceled the challenge for older transactions,
		/// also when hbci4java kept the exception of the callback in a status instead of throwing it.
		void checkSwitch() {
			if (switchTo != null) throw new SwitchMethod(switchTo);
			if (skipHistory) throw new SkipHistory();
		}

		/// The dialog ends for a new one: the user changed the TAN method or canceled the challenge for older
		/// transactions.
		boolean restarts() {
			return switchTo != null || skipHistory;
		}

		/// Prepares the next dialog after a change of the TAN method or a canceled challenge for older
		/// transactions. After the cancel the next dialog asks for 90 days, and nothing of the old dialog asks the
		/// user again.
		void restart() {
			withdrawApproval();
			switchTo = null;
			if (skipHistory) narrowed = true;
			skipHistory = false;
			fullHistory.clear();
			sentOrders.clear();
			repeatedOrders.clear();
			waitingOrders = List.of();
			questions.clear();
			historyOrder = null;
			lastOrder = null;
			lastApproval = null;
			approvalAsked = false;
			jobs.clear();
			jobCount = 0;
			lastProgress = -1;
		}

		/// hbci4java went on after a decoupled approval, so the bank has it. A cancel of the user for older
		/// transactions that came before counts, also when the bank answered first, as when the user rejected
		/// the approval in the banking app and canceled it in Moneten before the next check.
		void withdrawApproval() {
			takeSkip();
			if (approval == null) return;
			send(message("withdraw", "id", approval));
			approval = null;
		}

		/// Takes a cancel of the user for the last approval from the inbox: the dialog then ends for a new one
		/// that asks for 90 days. A refusal of the bank without that cancel fails as before.
		void takeSkip() {
			if (Inbox.skipped(lastApproval)) skipHistory = true;
		}

		/// A challenge before hbci4java sends the orders is for the login, also the one of the dialog start
		/// in `execute`, and every later one is for the download.
		static String purpose(HBCIPassport passport) {
			return passport instanceof Passport p && p.jobsSent ? "download" : "login";
		}

		/// Whether the bank may ask for the challenge because of transactions older than 90 days. The challenge of another
		/// order, such as a balance that hbci4java sent again with HKTAN, would come again after a skip.
		Boolean history(HBCIPassport passport) {
			if (!"download".equals(purpose(passport)) || !fullHistory.contains(lastOrder)) return null;
			historyOrder = lastOrder;
			return true;
		}

		@Override
		public void log(String msg, int level, Date date, StackTraceElement trace) {
			if (msg == null) return;
			Matcher m = PIN_ERROR.matcher(msg);
			boolean found = false;
			while (m.find()) {
				pinErrors.add(0, new HBCIRetVal(null, null, null, m.group(1), m.group(2).trim(), null));
				found = true;
			}
			if (found) {
				HBCIRetVal r = relevant(pinErrors);
				pinError = message("rejected", "kind", kind(r.code, r.text), "code", r.code, "text", Out.withoutSecrets(r.text));
			}
			if (level <= 2) diagnostic("[" + (level <= 1 ? "error" : "warning") + "] " + msg);
		}

		@Override
		public void callback(HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
			if (reason != NEED_PT_DECOUPLED_RETRY) withdrawApproval();
			if (AFTER_SWITCH.contains(reason)) checkSwitch();
			switch (reason) {
				case NEED_PASSPHRASE_LOAD, NEED_PASSPHRASE_SAVE, NEED_CONNECTION, CLOSE_CONNECTION -> { }
				case NEED_COUNTRY -> set(retData, "DE");
				case NEED_BLZ -> set(retData, string(command, "bankCode"));
				case NEED_USERID -> set(retData, string(command, "user"));
				case NEED_CUSTOMERID -> set(retData, string(command, "user"));
				case NEED_HOST -> set(retData, host);
				case NEED_PORT -> set(retData, String.valueOf(port));
				case NEED_FILTER -> set(retData, "Base64");
				case WRONG_PIN -> {
					rejectedPIN = pinError != null ? pinError : message("rejected", "text", "The bank did not accept the PIN.");
					pinErrors.clear();
					pin = null;
				}
				case NEED_PT_PIN -> {
					if (pin == null || rejectedPIN != null) {
						pin = ask(message("ask", "kind", "pin", "rejected", rejectedPIN, "rules", rules(passport)));
						rejectedPIN = null;
						Out.secret(pin);
					}
					set(retData, pin);
				}
				case NEED_PT_SECMECH -> {
					List<Object> methods = new ArrayList<>();
					for (String token : retData.toString().split("\\|")) {
						int colon = token.indexOf(':');
						String id = colon < 0 ? token : token.substring(0, colon);
						methods.add(method(passport, id, colon < 0 ? token : token.substring(colon + 1)));
					}
					set(retData, ask(message("ask", "kind", "tanMethod", "purpose", purpose(passport), "methods", methods)));
				}
				case NEED_PT_TANMEDIA -> {
					List<Object> media = new ArrayList<>();
					for (String name : retData.toString().split("\\|")) if (present(name)) media.add(name);
					if (asksForMedium(media)) {
						tanMedium = ask(message("ask", "kind", "tanMedium", "purpose", purpose(passport), "media", media));
					}
					set(retData, tanMedium);
				}
				case NEED_PT_TAN, NEED_PT_PHOTOTAN, NEED_PT_QRTAN -> {
					approvalAsked = false;
					String image = null, flicker = null;
					String hhduc = passport instanceof Passport p ? p.takeHHDuc() : null;
					try {
						if (reason == NEED_PT_PHOTOTAN) image = Base64.getEncoder().encodeToString(new MatrixCode(retData.toString()).getImage());
						if (reason == NEED_PT_QRTAN) image = Base64.getEncoder().encodeToString(new QRCode(retData.toString(), msg).getImage());
					} catch (Exception e) {
						throw new Failure(null, null, "The bank sent an image that Moneten cannot read.");
					}
					if (reason == NEED_PT_TAN && retData.length() > 0) flicker = retData.toString();
					// hbci4java leaves out the flicker code, or an image it could not read, when the challenge data does not read.
					if (reason == NEED_PT_TAN && flicker == null && present(hhduc)) {
						throw new Failure("invalidChallenge", null, "The bank responded with an invalid challenge.");
					}
					Map<String, Object> request = message("ask", "kind", "tan", "purpose", purpose(passport), "prompt", challenge(msg), "image", image, "flicker", flicker,
						"history", history(passport));
					tanMethod(passport, request);
					String tan = ask(choices(passport, request));
					Out.secret(tan);
					set(retData, tan);
				}
				case NEED_PT_DECOUPLED -> {
					if (passport instanceof Passport p) p.takeHHDuc();
					approvalAsked = true;
					approval = ++lastID;
					lastApproval = approval;
					send(choices(passport, message("ask", "id", approval, "kind", "approve", "purpose", purpose(passport), "prompt", challenge(msg), "method", firstLine(msg),
						"history", history(passport))));
				}
				case NEED_PT_DECOUPLED_RETRY -> {
					String method = Inbox.switchFor(approval);
					if (method != null) {
						switchTo = method;
						throw new SwitchMethod(method);
					}
					if (Inbox.skipped(approval)) {
						skipHistory = true;
						throw new SkipHistory();
					}
					Inbox.check();
				}
				// Whether hbci4java ignores an error at the end of a dialog or in the result of an order. An empty answer means yes.
				case HAVE_ERROR -> {
					HBCIMsgStatus end = endStatus;
					endStatus = null;
					if (end != null) {
						if (!onlyEnded(end)) set(retData, "no");
					} else if (lastOrder == null || passport instanceof Passport p && p.approvalEnd != null) set(retData, "no");
					else UnreadableAnswer.result(lastOrder, msg);
				}
				case HAVE_INST_MSG -> send(message("notice", "text", Out.withoutSecrets(msg)));
				default -> diagnostic("FinTSHelper: callback " + reason + " not handled");
			}
		}

		@Override
		public void status(HBCIPassport passport, int statusTag, Object[] o) {
			if (statusTag == STATUS_MSG_SEND || statusTag == STATUS_MSG_RAW_RECV_ENCRYPTED) send(message("alive"));
			if (statusTag == STATUS_DIALOG_END_DONE && passport instanceof Passport p) p.open = null;
			// The end of a dialog needs no TAN. A challenge that is left came with an answer that ended the loop over the orders.
			if (statusTag == STATUS_DIALOG_END && passport instanceof Passport p) p.dropChallenge();
			if (statusTag == STATUS_MSG_CREATE) endStatus = null;
			if (statusTag == STATUS_DIALOG_END_DONE && o != null && o.length > 0 && o[0] instanceof HBCIMsgStatus s) endStatus = s;
			if (passport instanceof Passport p) {
				if (statusTag == STATUS_MSG_CREATE) p.answer = null;
				if (statusTag == STATUS_MSG_RECV) p.answer = "";
				if (statusTag == STATUS_MSG_RAW_RECV) p.answer = String.valueOf(o[0]);
			}
			// A new dialog: the messages of the dialogs before it say nothing about its PIN.
			if (statusTag == STATUS_DIALOG_INIT) {
				pinErrors.clear();
				pinError = null;
			}
			if (statusTag != STATUS_SEND_TASK || o == null || o.length == 0) return;
			Integer index = jobs.get(o[0]);
			if (index != null) {
				lastOrder = (HBCIJob) o[0];
				sentOrders.add(lastOrder);
			} else if (o[0] instanceof HBCIJobImpl<?> task) {
				reads(task);
			}
			if (index == null || index <= lastProgress) return;
			withdrawApproval();
			lastProgress = index;
			send(message("progress", "done", index, "of", jobCount));
		}

		/// The answer to the end of a dialog, until the next message.
		private HBCIMsgStatus endStatus;

		/// Whether 9800 is the only error of an answer to the end of a dialog, which ends there anyway. hbci4java would fail the
		/// setup of an access after it.
		private static boolean onlyEnded(HBCIMsgStatus end) {
			return end.getExceptions().length == 0 && errors(end.globStatus, end.segStatus).stream().allMatch(r -> "9800".equals(r.code));
		}

		/// The requests that end the dialog once the user changed the TAN method or canceled the challenge for
		/// older transactions, so that the old dialog asks the user nothing more. A new connection is allowed, because the end of the old dialog
		/// (`Passport.endOpenDialog`) may need one.
		static final Set<Integer> AFTER_SWITCH = Set.of(NEED_PT_PIN, NEED_PT_SECMECH, NEED_PT_TANMEDIA, NEED_PT_TAN, NEED_PT_PHOTOTAN, NEED_PT_QRTAN,
			NEED_PT_DECOUPLED, NEED_PT_DECOUPLED_RETRY);

		/// The PIN rules of the bank parameters, or null when the bank states none.
		static Map<String, Object> rules(HBCIPassport passport) {
			if (!(passport instanceof AbstractPinTanPassport p) || p.getBPD() == null) return null;
			Integer min = p.getPinLengthMin(), max = p.getPinLengthMax();
			return min == null && max == null ? null : message("rules", "minLength", min, "maxLength", max);
		}

		/// A TAN method with what the app needs for its progress text: whether it needs a TAN medium,
		/// and what the bank sends, read from the type and the names of the method.
		static Map<String, Object> method(HBCIPassport passport, String id, String name) {
			Properties info = passport instanceof AbstractPinTanPassport p && p.getTwostepMechanisms() != null ? p.getTwostepMechanisms().get(id) : null;
			if (info == null) return message("method", "id", id, "name", name);
			String names = (info.getProperty("name", "") + " " + info.getProperty("zkamethod_name", "")).toLowerCase();
			HHDVersion.Type type = HHDVersion.find(info).getType();
			String delivery = type == HHDVersion.Type.DECOUPLED || names.contains("push") ? "push"
				: type == HHDVersion.Type.QRCODE || type == HHDVersion.Type.PHOTOTAN ? "qr"
				: names.contains("sms") || names.contains("mobile") ? "sms" : null;
			return message("method", "id", id, "name", name, "medium", "2".equals(info.getProperty("needtanmedia")) ? true : null, "delivery", delivery);
		}

		/// Adds the method of a typed TAN, its name, and the longest TAN that the bank parameters announce for it (HITANS),
		/// from which the app takes the length of the TAN field of some banks (Sources/FinTS/CommerzbankGroup.swift). The app
		/// tells by the name whether OLB offers OLB-Sign (Sources/FinTS/OLBGroup.swift).
		static void tanMethod(HBCIPassport passport, Map<String, Object> request) {
			if (!(passport instanceof AbstractPinTanPassport p)) return;
			String current = p.getCurrentTANMethod(false);
			if (!present(current)) return;
			request.put("current", current);
			Properties info = p.getTwostepMechanisms() == null ? null : p.getTwostepMechanisms().get(current);
			String name = info == null ? null : StringUtil.normalize(info.getProperty("name"));
			if (present(name)) request.put("method", name);
			String length = info == null ? null : StringUtil.normalize(info.getProperty("maxlentan2step"));
			if (length != null && length.matches("\\d{1,3}")) request.put("maxLength", Integer.parseInt(length));
		}

		/// Adds the method of a challenge and the methods that the bank allows the user, also a single one: hbci4java then
		/// takes it without a request (NEED_PT_SECMECH), and the app learns from it that Oberbank offers no app (#236).
		/// The app offers a change of the method only from two methods on.
		static Map<String, Object> choices(HBCIPassport passport, Map<String, Object> request) {
			if (!(passport instanceof AbstractPinTanPassport p) || p.getTwostepMechanisms() == null) return request;
			List<Object> methods = new ArrayList<>();
			for (String id : new TreeSet<>(p.getTwostepMechanisms().keySet())) {
				if (p.getAllowedTwostepMechanisms().contains(id)) methods.add(method(p, id, p.getTwostepMechanisms().get(id).getProperty("name", id)));
			}
			if (methods.isEmpty()) return request;
			request.put("current", p.getCurrentTANMethod(false));
			request.put("methods", methods);
			return request;
		}

		/// hbci4java passes the name of the method, its input hint, and then the challenge of the bank.
		static String challenge(String msg) {
			if (msg == null) return "";
			int split = msg.indexOf("\n\n");
			return Out.withoutSecrets(split < 0 ? msg : msg.substring(split + 2)).trim();
		}

		static String firstLine(String msg) {
			if (msg == null) return null;
			int end = msg.indexOf('\n');
			return text(end < 0 ? msg : msg.substring(0, end));
		}

		static void set(StringBuffer buffer, String value) {
			buffer.replace(0, buffer.length(), value == null ? "" : value);
		}
	}

	/// Leaves the trust in the server of the bank to macOS (add-connection-security "Certificate
	/// validation"): the app evaluates the chain with the SSL policy for the host. The root
	/// certificates of the Java runtime play no part, and nothing turns the check off.
	static final class MacTrust extends X509ExtendedTrustManager {
		final Callback callback;

		MacTrust(Callback callback) {
			this.callback = callback;
		}

		void check(X509Certificate[] chain, String host) throws CertificateException {
			if (!present(host) || chain == null || chain.length == 0) throw new CertificateException("The server sent no certificate for a known host.");
			List<Object> certificates = new ArrayList<>();
			for (X509Certificate c : chain) certificates.add(Base64.getEncoder().encodeToString(c.getEncoded()));
			String verdict = callback.ask(message("trust", "host", host, "chain", certificates));
			if (!"trusted".equals(verdict)) throw new CertificateException(verdict);
		}

		@Override
		public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
			SSLSession session = socket instanceof SSLSocket s ? s.getHandshakeSession() : null;
			check(chain, session == null ? null : session.getPeerHost());
		}

		@Override
		public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
			check(chain, engine == null ? null : engine.getPeerHost());
		}

		@Override
		public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
			check(chain, null);
		}

		@Override
		public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
			throw new CertificateException("The helper accepts no clients.");
		}

		@Override
		public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
			throw new CertificateException("The helper accepts no clients.");
		}

		@Override
		public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
			throw new CertificateException("The helper accepts no clients.");
		}

		@Override
		public X509Certificate[] getAcceptedIssuers() {
			return new X509Certificate[0];
		}
	}

	/// The FinTS address of a bank must be https with a host.
	static URI https(String url) {
		URI uri;
		try {
			uri = url == null ? null : URI.create(url);
		} catch (IllegalArgumentException e) {
			uri = null;
		}
		if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || !present(uri.getHost())) {
			throw new Failure("unsupported", null, "The bank offers no encrypted FinTS address.");
		}
		return uri;
	}

	/// The table of Bankleitzahlen of hbci4java, once `useBankList` filled it with the bank list of the command.
	static Properties bankList;

	/// Replaces the bank directory of hbci4java with the bank list of the command, which the app checked
	/// against the update key (add-software-update, "Bank data files use the same key"). hbci4java reads its
	/// directory once from its jar and offers no way to replace it, and the dialog reads the address of a bank
	/// from it too, so the helper fills the two maps of HBCIUtils. The self-test checks them in the pinned
	/// version. Without a list, or with one that does not read, the directory of the jar stays.
	static void useBankList(String text) {
		if (text == null) return;
		try {
			Properties list = new Properties();
			list.load(new StringReader(text));
			Map<String, BankInfo> infos = new HashMap<>();
			for (String code : list.stringPropertyNames()) {
				BankInfo info = BankInfo.parse(list.getProperty(code));
				info.setBlz(code);
				infos.put(code, info);
			}
			if (infos.isEmpty()) throw new IllegalArgumentException("the bank list is empty");
			Field blzs = HBCIUtils.class.getDeclaredField("blzs");
			Field banks = HBCIUtils.class.getDeclaredField("banks");
			blzs.setAccessible(true);
			banks.setAccessible(true);
			Properties codes = (Properties) blzs.get(null);
			@SuppressWarnings("unchecked")
			Map<String, BankInfo> directory = (Map<String, BankInfo>) banks.get(null);
			codes.clear();
			codes.putAll(list);
			directory.clear();
			directory.putAll(infos);
			bankList = codes;
			diagnostic("FinTSHelper: using the bank list of the app with " + infos.size() + " banks");
		} catch (IOException | ReflectiveOperationException | RuntimeException e) {
			diagnostic("FinTSHelper: the bank list of the app was not used: " + e.getClass().getSimpleName());
		}
	}

	/// The bank directory of hbci4java with every Bankleitzahl, which the app searches by name.
	static Map<String, Object> banks() {
		Properties directory = bankList;
		if (directory == null) {
			directory = new Properties();
			try (InputStream in = HBCIUtils.class.getClassLoader().getResourceAsStream("blz.properties")) {
				if (in == null) throw new IllegalStateException("hbci4java has no bank directory");
				directory.load(new InputStreamReader(in, StandardCharsets.UTF_8));
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		List<Map<String, Object>> banks = new ArrayList<>();
		for (String code : new TreeSet<>(directory.stringPropertyNames())) {
			BankInfo info = HBCIUtils.getBankInfo(code);
			if (info == null || !present(info.getName())) continue;
			Map<String, Object> bank = new LinkedHashMap<>();
			bank.put("code", code);
			bank.put("name", text(info.getName()));
			bank.put("city", text(info.getLocation()));
			bank.put("bic", text(info.getBic()));
			bank.put("url", text(info.getPinTanAddress()));
			banks.add(bank);
		}
		return message("banks", "banks", banks);
	}

	static Map<String, Object> account(Konto k) {
		String owner = String.join(" ", present(k.name) ? k.name.trim() : "", present(k.name2) ? k.name2.trim() : "").trim();
		return message("account", "number", text(k.number), "subnumber", text(k.subnumber), "iban", text(k.iban), "bic", text(k.bic),
			"product", text(k.type), "kind", text(k.acctype), "owner", text(owner), "currency", text(k.curr), "securities", securities(k) ? true : null);
	}

	static final Pattern SEPA_TAG = Pattern.compile("(EREF|KREF|MREF|CRED|DEBT|COAM|OAMT|SVWZ|ABWA|ABWE|IBAN|BIC)\\+");

	/// A purpose line of MT940 that holds only the slash tags of the original amount, the charges, and the exchange rate.
	static final Pattern SLASH_TAGS = Pattern.compile("(/(OCMT|CHGS|EXCH)/[^/]*/*)+");
	static final Pattern ORIGINAL_AMOUNT = Pattern.compile("([A-Za-z]{3})(-?[0-9]+(?:,[0-9]*)?)");

	/// The lines of a purpose: joined without a character for the tags, as every earlier version read them, so that a
	/// reference or a tag that a line end cuts reads as before and the identity of a stored transaction stays, and with the
	/// spaces of the joining rule of add-fints-banking where the purpose shows them. MT940: a line of 27 or 35 characters
	/// is full, so the bank cut the text there, also inside a word, and it joins the next line without a character. A
	/// shorter line, a full line that ends with a lowercase letter before a line that starts with an uppercase letter, and
	/// a line before one that starts with a tag join with a space. CAMT: only a line of 140 characters, the most that a line
	/// holds, joins without a character, and white space folds into one space. Lengths count code points, as
	/// TransactionFileImporter counts Unicode scalars, and it reads the lines of a file by the same rule.
	static final class Purpose {
		final String joined;
		final boolean camt;
		/// The positions in `joined` before which the purpose shows a space.
		final java.util.Set<Integer> spaces = new java.util.HashSet<>();
		/// Where each line starts in `joined`, and the end of the text last.
		final List<Integer> starts = new ArrayList<>();
		/// The lines of white space only, which count for the tags, as before, and not for the purpose.
		final java.util.Set<Integer> hidden = new java.util.HashSet<>();

		Purpose(List<String> lines, boolean camt) {
			this.camt = camt;
			StringBuilder text = new StringBuilder();
			String previous = null;
			for (String line : lines) {
				starts.add(text.length());
				text.append(line);
				if (line.codePoints().allMatch(Purpose::white)) {
					hidden.add(starts.size() - 1);
					continue;
				}
				if (previous != null) {
					boolean space;
					if (camt) {
						String shown = folded(previous);
						space = shown.codePointCount(0, shown.length()) != 140;
					} else {
						int length = previous.codePointCount(0, previous.length());
						boolean full = length == 27 || length == 35;
						int last = previous.codePointBefore(previous.length());
						int first = line.codePointAt(0);
						boolean newWord = Character.isLowerCase(last) && Character.isUpperCase(first);
						boolean tag = SEPA_TAG.matcher(line).lookingAt();
						space = (!full || newWord || tag) && !white(last) && !white(first);
					}
					if (space) spaces.add(starts.get(starts.size() - 1));
				}
				previous = line;
			}
			joined = text.toString();
			starts.add(joined.length());
		}

		/// The text from `start` to `end` with its spaces, without white space at both ends. A CAMT line also loses the white
		/// space at its own ends, and white space in it folds into one space.
		String shown(int start, int end) {
			StringBuilder text = new StringBuilder();
			for (int line = 0; line + 1 < starts.size(); line++) {
				if (hidden.contains(line)) continue;
				int from = Math.max(start, starts.get(line)), to = Math.min(end, starts.get(line + 1));
				if (from >= to) continue;
				String part = joined.substring(from, to);
				if (camt) part = folded(part);
				if (part.isEmpty()) continue;
				if (text.length() > 0 && from == starts.get(line) && spaces.contains(from)) text.append(' ');
				text.append(part);
			}
			return trimmed(text.toString());
		}

		/// White space as Unicode defines it, as Swift's `isWhitespace` reads it. `Character.isWhitespace` leaves out the
		/// space that does not break.
		static boolean white(int c) {
			return Character.isWhitespace(c) || Character.isSpaceChar(c);
		}

		/// The text without white space at both ends, as Swift trims it.
		static String trimmed(String text) {
			return UNICODE_ENDS.matcher(text).replaceAll("");
		}

		/// A CAMT line without white space at both ends, and with each run of white space inside as one space.
		static String folded(String text) {
			return trimmed(UNICODE_SPACES.matcher(text).replaceAll(" "));
		}

		static final Pattern UNICODE_SPACES = Pattern.compile("(?U)\\s+"), UNICODE_ENDS = Pattern.compile("(?U)^\\s+|\\s+$");
	}

	/// The MT940 lines of a purpose as the purpose shows them. Blank lines are left out, as `row` leaves them out.
	static String joinMt940(List<String> lines) {
		Purpose p = new Purpose(lines.stream().filter(FinTSHelper::present).toList(), false);
		return p.shown(0, p.joined.length());
	}

	/// The CAMT lines of a purpose as the purpose shows them.
	static String joinCamt(List<String> lines) {
		Purpose p = new Purpose(lines.stream().filter(FinTSHelper::present).toList(), true);
		return p.shown(0, p.joined.length());
	}

	/// The original amount of a slash tag "/OCMT/USD50,00/" as plain decimal text with every decimal place, and its currency:
	/// three letters and the amount with a decimal comma, up to the next slash or the end. Null when any of it does not read,
	/// because a wrong original amount is worse than none. `Value` of hbci4java keeps two decimals and throws on three, so the
	/// helper keeps the amount as it is.
	static String[] originalAmount(String line) {
		int tag = line.indexOf("/OCMT/");
		if (tag < 0) return null;
		int end = line.indexOf('/', tag + 6);
		Matcher m = ORIGINAL_AMOUNT.matcher(line.substring(tag + 6, end < 0 ? line.length() : end));
		if (!m.matches()) return null;
		String amount = m.group(2).replace(',', '.');
		if (amount.endsWith(".")) amount = amount.substring(0, amount.length() - 1);
		return new String[] { new BigDecimal(amount).toPlainString(), m.group(1).toUpperCase(java.util.Locale.ROOT) };
	}

	/// The keys under which `StatementJob` keeps the raw MT940 and MT942 text of its answers.
	static final String RAW_BOOKED = "moneten.booked", RAW_UNBOOKED = "moneten.notbooked";

	/// The transactions in MT940 that also keep the raw text of each answer, because hbci4java reads the original amount
	/// of `:61:` only when the line has no bank reference after "//", and then also from a token that reads only in part,
	/// such as "USD50.99". `mt940Originals` reads it from the raw text.
	static final class StatementJob extends org.kapott.hbci.GV.GVKUmsAll {
		StatementJob(HBCIHandler handle) {
			super(handle);
		}

		@Override
		protected void extractResults(HBCIMsgStatus status, String header, int index) {
			super.extractResults(status, header, index);
			keep(jobResult, RAW_BOOKED, status.getData().getProperty(header + ".booked"));
			keep(jobResult, RAW_UNBOOKED, status.getData().getProperty(header + ".notbooked"));
		}

		/// Appends one answer to the raw text of `key`, as hbci4java appends it to the statements it parses.
		static void keep(HBCIJobResult result, String key, String raw) {
			if (raw == null) return;
			String before = result.getResultData().getProperty(key, "");
			((org.kapott.hbci.GV_Result.HBCIJobResultImpl) result).storeResult(key, before + org.kapott.hbci.swift.Swift.decodeUmlauts(raw));
		}
	}

	/// The transactions in CAMT. hbci4java makes no row of an entry whose first details (NtryDtls) hold no transaction
	/// (TxDtls), as of a collective booking with its batch (Btch) alone, and does not say so (issue #688). So it reads the
	/// answer without such details, and an entry that has no others gets an empty transaction. Its row then has the text of the
	/// entry as the booking text and no purpose, as the file import reads it, so the same booking from a file is the same row.
	/// An entry without any details stays as it is: hbci4java gives it the text as the purpose too, and the app stored it so.
	/// hbci4java also reads a booking date and a value date only as a day (Dt), and not as a day with a time (DtTm), which CAMT
	/// allows as well (issue #697). So the answer gets the day that the bank wrote, without a change through the time zone.
	static final class CamtJob extends org.kapott.hbci.GV.GVKUmsAllCamt {
		CamtJob(HBCIHandler handle) {
			super(handle);
		}

		@Override
		protected void extractResults(HBCIMsgStatus status, String header, int index) {
			Properties data = status.getData();
			for (String key : data.stringPropertyNames()) {
				if (key.startsWith(header + ".booked.") || key.equals(header + ".notbooked")) data.setProperty(key, prepared(data.getProperty(key)));
			}
			super.extractResults(status, header, index);
		}

		/// An answer without such an entry and without such a day stays as the bank sent it, and a document that does not read too,
		/// so that hbci4java reports it.
		static String prepared(String document) {
			try {
				org.w3c.dom.Document xml = xml(document);
				org.w3c.dom.NodeList entries = xml.getElementsByTagNameNS("*", "Ntry");
				boolean changed = false;
				for (int i = 0; i < entries.getLength(); i++) {
					changed |= withoutTimes((org.w3c.dom.Element) entries.item(i));
					List<org.w3c.dom.Element> details = children((org.w3c.dom.Element) entries.item(i), "NtryDtls");
					List<org.w3c.dom.Element> empty = details.stream().filter(d -> children(d, "TxDtls").isEmpty()).toList();
					if (empty.isEmpty()) continue;
					changed = true;
					if (empty.size() == details.size()) {
						org.w3c.dom.Element first = empty.get(0);
						first.appendChild(xml.createElementNS(first.getNamespaceURI(), first.getPrefix() == null ? "TxDtls" : first.getPrefix() + ":TxDtls"));
					} else {
						for (org.w3c.dom.Element d : empty) d.getParentNode().removeChild(d);
					}
				}
				if (!changed) return document;
				java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
				javax.xml.transform.TransformerFactory.newInstance().newTransformer()
					.transform(new javax.xml.transform.dom.DOMSource(xml), new javax.xml.transform.stream.StreamResult(out));
				return out.toString(Comm.ENCODING);
			} catch (Exception e) {
				return document;
			}
		}

		/// Turns each DtTm of the two dates of an entry into a Dt, and says whether there was one. A text that does not start with
		/// a day of the calendar stays, so that the entry fails as one whose date does not read. A date that has a Dt as well,
		/// which CAMT does not allow, keeps both, because hbci4java reads the last Dt.
		private static boolean withoutTimes(org.w3c.dom.Element entry) {
			boolean changed = false;
			for (String name : List.of("BookgDt", "ValDt")) {
				org.w3c.dom.Element time = path(entry, name, "DtTm");
				if (time == null || path(entry, name, "Dt") != null) continue;
				String text = time.getTextContent().strip(), day = text.substring(0, Math.min(10, text.length()));
				try {
					LocalDate.parse(day);
				} catch (java.time.format.DateTimeParseException e) {
					continue;
				}
				time.setTextContent(day);
				time.getOwnerDocument().renameNode(time, time.getNamespaceURI(), time.getPrefix() == null ? "Dt" : time.getPrefix() + ":Dt");
				changed = true;
			}
			return changed;
		}
	}

	/// A raw CAMT document, which holds the bytes of the answer as hbci4java keeps them, so they become bytes again in its
	/// encoding, as it parses them.
	static org.w3c.dom.Document xml(String document) throws Exception {
		javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
		factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
		factory.setXIncludeAware(false);
		factory.setExpandEntityReferences(false);
		return factory.newDocumentBuilder().parse(new ByteArrayInputStream(document.getBytes(Comm.ENCODING)));
	}

	/// A field `:61:` of raw MT940 text, up to the next field or the end of the statement.
	static final Pattern MT940_ROW = Pattern.compile("(?m)^:61:(.*?)(?=\\r?\\n(?::[0-9]{2}[A-Z]?:|-))", Pattern.DOTALL);

	/// A row of a raw statement: the original amount that it gives, or null, and what pairs it with a row of hbci4java,
	/// its booked amount with its sign, and in MT940 its value date (yyMMdd) and its entry date (MMdd) when it has one.
	/// `undated` is a CAMT entry without any date. A row of MT940 always has its value date.
	record RawRow(String[] original, BigDecimal amount, String value, String entry, boolean undated) {
		/// Whether `l` is the row that hbci4java made from this one.
		boolean pairs(UmsLine l) {
			return amount != null && l.value != null && amount.compareTo(l.value.getBigDecimalValue()) == 0
				&& (value == null || (l.valuta != null && value.equals(new SimpleDateFormat("yyMMdd").format(l.valuta))))
				&& (entry == null || (l.bdate != null && entry.equals(new SimpleDateFormat("MMdd").format(l.bdate))));
		}
	}

	/// The first line of a field `:61:`: the value date, the entry date, the mark of a reversal and of debit or credit, the
	/// last letter of the currency, and the amount up to the code of the booking.
	static final Pattern MT940_LINE = Pattern.compile("([0-9]{6})([0-9]{4})?(R?)([CD])[A-Z]?([0-9]+(?:,[0-9]*)?)N.*");

	/// Each field `:61:` of raw MT940 text, in the order of the text, with the original amount of its supplementary details,
	/// or null for a field without one or with one that does not read in full. A reversal of a credit (RC) books a debit and
	/// a reversal of a debit (RD) a credit, as hbci4java signs them.
	static List<RawRow> mt940Originals(String raw) {
		List<RawRow> rows = new ArrayList<>();
		if (raw == null) return rows;
		Matcher m = MT940_ROW.matcher(raw);
		while (m.find()) {
			String field = m.group(1);
			int lineBreak = field.indexOf('\n');
			String[] original = lineBreak < 0 ? null : originalAmount(field.substring(lineBreak + 1));
			Matcher line = MT940_LINE.matcher((lineBreak < 0 ? field : field.substring(0, lineBreak)).strip());
			if (!line.matches()) {
				rows.add(new RawRow(original, null, null, null, false));
				continue;
			}
			boolean negative = line.group(3).isEmpty() ? line.group(4).equals("D") : line.group(4).equals("C");
			String amount = line.group(5).replace(',', '.');
			if (amount.endsWith(".")) amount = amount.substring(0, amount.length() - 1);
			BigDecimal value = new BigDecimal(amount);
			rows.add(new RawRow(original, negative ? value.negate() : value, line.group(1), line.group(2), false));
		}
		return rows;
	}

	/// The original amount of each entry of the raw CAMT documents that `CamtJob` gave to hbci4java, in the order of its rows.
	/// hbci4java reads the instructed amount only for a return. The amount of the entry wins, or else the sum of its transactions when each has one in the same currency.
	/// Null for an entry without one or with one that does not read in full, and null for the whole list when a document
	/// does not read. An entry whose booked amount or sign hbci4java could not read fails (`readsAmount`, `readsMark`).
	static List<RawRow> camtOriginals(List<String> documents) {
		List<RawRow> originals = new ArrayList<>();
		try {
			for (String document : documents) {
				org.w3c.dom.NodeList entries = xml(document).getElementsByTagNameNS("*", "Ntry");
				for (int i = 0; i < entries.getLength(); i++) {
					org.w3c.dom.Element entry = (org.w3c.dom.Element) entries.item(i);
					String unread = unreadPart(entry);
					if (unread != null) {
						diagnostic("FinTSHelper: " + unread + " of a CAMT row does not read");
						throw new Failure("unreadable", null, "The bank sent a transaction whose amount does not read or has no sign, so nothing of this account was stored.");
					}
					originals.add(new RawRow(instructed(entry, children(entry, "NtryDtls")), bookedAmount(entry), null, null, undated(entry)));
				}
			}
		} catch (Failure e) {
			throw e;
		} catch (Exception e) {
			return null;
		}
		return originals;
	}

	/// Whether the bank sent a CAMT entry with neither a booking date nor a value date. A date that hbci4java does not read is
	/// a date of the bank.
	static boolean undated(org.w3c.dom.Element entry) {
		return java.util.stream.Stream.of("BookgDt", "ValDt").flatMap(name -> children(entry, name).stream()).allMatch(date -> date.getTextContent().isBlank());
	}

	/// What hbci4java did not read in a CAMT entry, for the diagnostic, or null.
	static String unreadPart(org.w3c.dom.Element entry) {
		if (!children(entry, "Amt").stream().allMatch(FinTSHelper::readsAmount)) return "the amount";
		return readsMark(entry) ? null : "the mark of debit or credit";
	}

	/// Whether hbci4java read the amount of a CAMT entry. It takes the text without the white space around it, reads a text
	/// that is no number and an empty one as 0, and does not say so. Only the raw text tells such an amount from a true zero,
	/// which banks send for a notice or for a fee of zero (issue #666).
	private static boolean readsAmount(org.w3c.dom.Element amount) {
		try {
			new BigDecimal(amount.getTextContent().trim());
			return true;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	/// Whether hbci4java gave the amount of a CAMT entry the right sign. It takes the mark only from the entry, and every mark
	/// other than the exact text "DBIT" is a credit for it, also a missing one, which CAMT does not allow (issue #666). So an
	/// entry without a mark of its own is right only when each of its transactions is a credit.
	private static boolean readsMark(org.w3c.dom.Element entry) {
		String mark = mark(entry);
		return switch (mark.strip()) {
			case "DBIT" -> mark.equals("DBIT");
			case "CRDT" -> true;
			default -> {
				List<org.w3c.dom.Element> transactions = children(entry, "NtryDtls").stream().flatMap(d -> children(d, "TxDtls").stream()).toList();
				yield !transactions.isEmpty() && transactions.stream().allMatch(t -> mark(t).strip().equals("CRDT"));
			}
		};
	}

	private static String mark(org.w3c.dom.Element from) {
		org.w3c.dom.Element mark = path(from, "CdtDbtInd");
		return mark == null ? "" : mark.getTextContent();
	}

	/// The amount of a CAMT entry with the sign of its `CdtDbtInd`, as hbci4java signs it, or null when it does not read.
	static BigDecimal bookedAmount(org.w3c.dom.Element entry) {
		org.w3c.dom.Element amount = path(entry, "Amt");
		if (amount == null) return null;
		String value = amount.getTextContent().strip();
		if (!value.matches("[0-9]+(\\.[0-9]+)?")) return null;
		BigDecimal booked = new BigDecimal(value);
		return mark(entry).strip().equals("DBIT") ? booked.negate() : booked;
	}

	static String[] instructed(org.w3c.dom.Element entry, List<org.w3c.dom.Element> details) {
		org.w3c.dom.Element own = path(entry, "AmtDtls", "InstdAmt", "Amt");
		if (own != null) return instructedAmount(own);
		BigDecimal sum = BigDecimal.ZERO;
		String currency = null;
		int count = 0;
		for (org.w3c.dom.Element detail : details) {
			for (org.w3c.dom.Element transaction : children(detail, "TxDtls")) {
				String[] amount = instructedAmount(path(transaction, "AmtDtls", "InstdAmt", "Amt"));
				if (amount == null || (currency != null && !currency.equals(amount[1]))) return null;
				currency = amount[1];
				sum = sum.add(new BigDecimal(amount[0]));
				count++;
			}
		}
		return count == 0 ? null : new String[] { sum.toPlainString(), currency };
	}

	/// An instructed amount `Amt` with its attribute `Ccy`, both read in full, or null.
	static String[] instructedAmount(org.w3c.dom.Element amount) {
		if (amount == null) return null;
		String value = amount.getTextContent().strip(), currency = amount.getAttribute("Ccy").strip().toUpperCase(java.util.Locale.ROOT);
		return value.matches("[0-9]+(\\.[0-9]+)?") && currency.matches("[A-Z]{3}") ? new String[] { new BigDecimal(value).toPlainString(), currency } : null;
	}

	static List<org.w3c.dom.Element> children(org.w3c.dom.Element parent, String name) {
		List<org.w3c.dom.Element> found = new ArrayList<>();
		for (org.w3c.dom.Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
			if (n instanceof org.w3c.dom.Element e && name.equals(e.getLocalName())) found.add(e);
		}
		return found;
	}

	static org.w3c.dom.Element path(org.w3c.dom.Element from, String... names) {
		org.w3c.dom.Element e = from;
		for (String name : names) {
			List<org.w3c.dom.Element> next = children(e, name);
			if (next.size() != 1) return null;
			e = next.get(0);
		}
		return e;
	}

	/// MT940 statements carry the end-to-end reference, the mandate, the creditor ID, the deviating party, and the purpose
	/// as tagged text in the purpose lines, which the bank cuts every 27 characters, also inside words. `Purpose` joins them.
	/// The original amount comes from the raw statement, `mt940Originals` and `camtOriginals`, never from hbci4java.
	static Map<String, Object> row(UmsLine l, boolean pending, String[] fromStatement) {
		List<String> lines = new ArrayList<>();
		String[] original = fromStatement;
		for (String line : l.usage == null ? List.<String>of() : l.usage) {
			if (!present(line)) continue;
			// A line of slash tags holds the original amount, and the one of :61: wins over it. The line stays in the purpose,
			// as an earlier version sent it, so that the identity of a stored transaction does not change.
			if (!l.isCamt && original == null && SLASH_TAGS.matcher(line.strip()).matches()) original = originalAmount(line);
			lines.add(line);
		}
		Purpose text = new Purpose(lines, l.isCamt);
		String joined = text.joined;
		Map<String, String> tags = new LinkedHashMap<>();
		int[] svwz = null;
		Matcher m = SEPA_TAG.matcher(joined);
		int start = -1;
		String tag = null;
		while (true) {
			boolean found = m.find();
			int end = found ? m.start() : joined.length();
			if (tag != null && !tags.containsKey(tag)) {
				tags.put(tag, joined.substring(start, end).trim());
				if (tag.equals("SVWZ")) svwz = new int[] { start, end };
			}
			if (!found) break;
			tag = m.group(1);
			start = m.end();
		}
		String purpose = tags.isEmpty() ? text.shown(0, joined.length()) : svwz == null ? "" : text.shown(svwz[0], svwz[1]);
		String endToEnd = text(present(l.endToEndId) ? l.endToEndId : tags.get("EREF"));
		if ("NOTPROVIDED".equals(endToEnd)) endToEnd = null;
		if (!present(purpose) && endToEnd != null) purpose = endToEnd;
		Konto other = l.other;
		String name = other == null ? null : l.isCamt ? text(other.name) : Utf8Name.read(text(other.name));
		// hbci4java reads no date from a CAMT entry whose date is no day of the calendar.
		if (l.bdate == null && l.valuta == null) throw new Failure("unreadable", null, "The bank sent a transaction without a booking date, so nothing of this account was stored.");
		// The deviating party of the counterparty: hbci4java keeps the ultimate debtor of a CAMT credit or the ultimate creditor
		// of a debit as name2. In MT940 it is ABWE+ for a debit and ABWA+ for a credit.
		boolean debit = l.value.getBigDecimalValue().signum() < 0;
		String deviating = l.isCamt ? (other == null ? null : text(other.name2)) : text(tags.get(debit ? "ABWE" : "ABWA"));
		return message("row",
			"booked", day(PendingDates.booked(l, pending, Callback.server)), "value", day(l.valuta),
			"amount", l.value.getBigDecimalValue().toPlainString(), "currency", text(l.value.getCurr()),
			"name", DeutscheBankGroup.name(Callback.server, pending, name, text(l.text), purpose),
			"iban", other == null ? null : text(other.iban), "bic", other == null ? null : text(other.bic),
			"purpose", purpose, "endToEnd", endToEnd, "mandate", text(present(l.mandateId) ? l.mandateId : tags.get("MREF")),
			"creditor", text(other != null && present(other.creditorid) ? other.creditorid : tags.get("CRED")),
			"bookingText", text(l.text),
			"originalAmount", original == null ? null : original[0], "originalCurrency", original == null ? null : original[1],
			"deviatingParty", deviating, "pending", pending);
	}

	/// The codes with which the bank refuses the access as a whole: a block, and then a wrong PIN. After one of them no order
	/// goes out in the dialog (`SecondDialog.endsDialog`).
	static final List<String> ACCESS_REFUSED = List.of("9930", "9933", "3938", "9931", "9942", "9340");

	/// The codes of a TAN that the bank refused, or that came too late. After an approval in the app they mean that the
	/// approval did not happen.
	static final List<String> TAN_REFUSED = List.of("9941", "9943", "9948", "9951");

	/// The errors that the user must act on, in this order: a blocked access, a wrong PIN, an app that
	/// the bank does not know, no TAN method, and a TAN that the bank refused. They come first, whatever
	/// their place in the answer. HelperError in Sources/FinTS/HelperProtocol.swift names the meaning of each code.
	static final List<String> URGENT = java.util.stream.Stream.of(ACCESS_REFUSED, List.of("9078", "9955"), TAN_REFUSED).flatMap(List::stream).toList();

	/// The warning that blocks the access until the PIN block is lifted, which the helper treats as an error.
	/// 3931 stays a warning, because it also names a TAN generator that needs a synchronization.
	static final Set<String> BLOCKING_WARNINGS = Set.of("3938");

	/// The error of the bank that the app shows: an app that the user blocked at a savings bank, a login of the Deutsche
	/// Bank group that a new login replaced, the first urgent one, or else the first one.
	static HBCIRetVal relevant(List<HBCIRetVal> errors) {
		for (HBCIRetVal r : errors) if (SavingsBanks.appBlocked(Callback.server, r.text)) return r;
		for (HBCIRetVal r : errors) if (DeutscheBankGroup.loginReplaced(Callback.server, r.code, r.text)) return r;
		for (String code : URGENT) {
			// The request of ING for a login on its website comes before a wrong PIN of the same code.
			if (code.equals("9942")) for (HBCIRetVal r : errors) if (Ing.websiteLoginNeeded(Callback.server, r.code, r.text)) return r;
			for (HBCIRetVal r : errors) if (code.equals(r.code)) return r;
		}
		return errors.isEmpty() ? null : errors.get(0);
	}

	/// The errors of the statuses, and the warnings among them that block the access.
	static List<HBCIRetVal> errors(HBCIStatus... statuses) {
		List<HBCIRetVal> all = new ArrayList<>();
		for (HBCIStatus status : statuses) {
			all.addAll(List.of(status.getErrors()));
			for (HBCIRetVal w : status.getWarnings()) if (blocking(w)) all.add(w);
		}
		return all;
	}

	/// Whether the result of a job counts: the bank carried the job out, and its answer reads.
	static boolean reads(HBCIJobResult result) {
		return result.isOK() && !UnreadableAnswer.marked(result);
	}

	/// Whether the dialog ended before the bank sent the last part (3040) of the answer of a job. A part that does not read
	/// is an error of its own.
	static boolean incomplete(HBCIJob job) {
		return !UnreadableAnswer.marked(job.getJobResult()) && ((HBCIJobImpl<?>) job).redo() != null;
	}

	/// The error of rows that hbci4java read and that the helper cannot use, such as one without a date.
	static Map<String, Object> unread(RuntimeException e) {
		StackTraceElement[] at = e.getStackTrace();
		diagnostic("FinTSHelper: an answer does not read: " + e.getClass().getSimpleName() + (at.length == 0 ? "" : " at " + at[0]));
		return message("error", "kind", "unreadable", "text", UnreadableAnswer.TEXT);
	}

	/// The error of a job, or of the message when the job has none. A refusal of the bank comes before what the helper noted,
	/// unless that is a more urgent code of the same answer: a block can name the signature and not the order.
	static Map<String, Object> problem(HBCIJobResult result) {
		HBCIRetVal r = relevant(errors(result.getJobStatus(), result.getGlobStatus()));
		Map<String, Object> marked = UnreadableAnswer.error(result);
		if (r == null) return marked != null ? marked : message("error", "text", "The bank did not answer the request.");
		if (marked != null && marked.get("code") instanceof String code) {
			HBCIRetVal noted = new HBCIRetVal(null, null, null, code, (String) marked.get("text"), null);
			if (relevant(List.of(r, noted)) == noted) return marked;
		}
		return message("error", "kind", kind(r.code, r.text), "code", r.code, "text", Out.withoutSecrets(r.text));
	}

	/// The meaning of an error that only the helper knows: an app that the user blocked in the online banking of a
	/// savings bank, a login of the Deutsche Bank group that a new login replaced, a login that ING refuses until the user
	/// logged in to its website, or a refused TAN after an approval in the app, which means that the approval did not happen.
	static String kind(String code, String text) {
		if (SavingsBanks.appBlocked(Callback.server, text)) return "appBlocked";
		if (DeutscheBankGroup.loginReplaced(Callback.server, code, text)) return "loginReplaced";
		if (Ing.websiteLoginNeeded(Callback.server, code, text)) return "websiteLogin";
		return Callback.approvalAsked && TAN_REFUSED.contains(code) ? "approvalDeclined" : null;
	}

	/// hbci4java reports a failed dialog start, for example a wrong PIN, in the status of execute and
	/// runs no job. The refresh then fails as a whole.
	static void requireLogin(HBCIExecStatus status) {
		for (String customer : status.getCustomerIds()) {
			HBCIDialogStatus dialog = status.getDialogStatus(customer);
			if (dialog != null && dialog.initStatus != null && (!dialog.initStatus.isOK() || blocking(dialog.initStatus) != null)) {
				throw new ProcessException("dialog start failed", dialog.initStatus);
			}
			List<Exception> exceptions = status.getExceptions(customer);
			if (dialog == null && exceptions != null && !exceptions.isEmpty()) throw new HBCI_Exception("dialog failed", exceptions.get(0));
		}
	}

	/// The return value of an answer after which no order succeeds (`blocking(HBCIRetVal)`), or null.
	static HBCIRetVal blocking(HBCIMsgStatus status) {
		if (status == null) return null;
		for (HBCIRetVal r : errors(status.globStatus, status.segStatus)) if (blocking(r)) return r;
		return null;
	}

	/// A return value after which no order succeeds: the warning 3938 "Zugang vorläufig gesperrt", or the answer of the
	/// Deutsche Bank group that a new login replaced the login of the access, the error 9940 or the warning 3960.
	static boolean blocking(HBCIRetVal r) {
		return BLOCKING_WARNINGS.contains(r.code) || DeutscheBankGroup.loginReplaced(Callback.server, r.code, r.text);
	}

	/// The user has no TAN method for the FinTS server: the bank allowed only the one-step method 999
	/// (code 3920), which no bank accepts for a login since PSD2.
	static boolean withoutTanMethod(HBCIPassport passport) {
		if (!(passport instanceof AbstractPinTanPassport p)) return false;
		List<String> allowed = p.getAllowedTwostepMechanisms();
		return allowed != null && !allowed.isEmpty() && allowed.stream().allMatch("999"::equals);
	}

	/// Whether an order goes with HKTAN ("J") or without ("N") on the FinTS server of Consorsbank, whatever its bank
	/// parameters say. The server answers HKSAL and HKKAZ without HKTAN with 9075, although its parameters say that they
	/// need no TAN, and HKWPD with HKTAN with 9160 (hbci4j/hbci4java#155). hbci4java would send an order again with HKTAN
	/// after 9075, but only when the code names the order, which no run at the bank showed, and with one more message.
	static final Map<String, String> CONSORSBANK_TAN_RULES = Map.of("HKSAL", "J", "HKKAZ", "J", "HKCAZ", "J", "HKWPD", "N");

	/// The FinTS server of Consorsbank. DAB BNP Paribas uses it too.
	static final String CONSORSBANK_SERVER = "brokerage-hbci.consorsbank.de";

	/// The rules of the server at `host`, as hbci4java keeps it with its path, or null. Consorsbank and DAB BNP
	/// Paribas share one server, so the server decides and not the Bankleitzahl. Only that server gets the rules,
	/// so the name must match in full: another server of the same domain keeps the parameters of its bank.
	static Map<String, String> tanRules(String host) {
		return CONSORSBANK_SERVER.equals(serverName(host)) ? CONSORSBANK_TAN_RULES : null;
	}

	/// The name of the server at `host` without its path, query, or port, in small letters, or null.
	static String serverName(String host) {
		if (host == null) return null;
		String name = host.trim().toLowerCase(java.util.Locale.ROOT);
		for (char end : new char[] { '/', '?', ':' }) {
			int at = name.indexOf(end);
			if (at >= 0) name = name.substring(0, at);
		}
		return name;
	}

	/// The FinTS servers that a bank test showed to send a bond as units (UNIT) with a value 100 times too large, by
	/// the name that `serverName` gives. None yet. A bank test that adds one also checks the total of a page (HOLP),
	/// which counts as the bank sends it.
	static final Set<String> BONDS_AS_UNITS = Set.of();

	static boolean bondsAsUnits(String host) {
		String name = serverName(host);
		return name != null && BONDS_AS_UNITS.contains(name);
	}

	static void applyTanRules(String host, Properties bpd) {
		Map<String, String> rules = tanRules(host);
		if (rules == null) return;
		for (String key : bpd.stringPropertyNames()) {
			if (!key.contains(".ParPinTan.PinTanGV") || !key.endsWith(".segcode")) continue;
			String needtan = rules.get(bpd.getProperty(key));
			if (needtan != null) bpd.setProperty(key.substring(0, key.length() - "segcode".length()) + "needtan", needtan);
		}
	}

	/// The bank side of one dialog: the accounts of the login, the jobs that the bank allows for an account, and
	/// the run of the orders. `Bank` is hbci4java, and the self-test runs a dialog against a made-up one.
	interface Orders {
		Konto[] accounts();
		List<String> jobs(Konto k);
		/// The jobs for the transactions that the list of the account leaves out and that the refresh asks for (`UnlistedOrders`).
		default List<String> unlisted(Konto k) {
			return List.of();
		}
		HBCIJob newJob(String name, Konto k);
		HBCIExecStatus execute();
		void close();
	}

	/// The orders of a dialog through hbci4java. Its handler starts the dialog with the bank.
	record Bank(HBCIHandler handle, HBCIPassport passport) implements Orders {
		Bank(HBCIPassport passport) {
			this(new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport), passport);
		}

		/// The accounts of the login, without the entries for no account (`Passport.completeEntries`).
		public Konto[] accounts() {
			return passport.getAccounts() == null ? new Konto[0] : java.util.Arrays.stream(passport.getAccounts()).filter(k -> present(k.number)).toArray(Konto[]::new);
		}

		public List<String> jobs(Konto k) {
			List<String> jobs = FinTSHelper.jobs(handle, k, passport instanceof Passport p ? p.statements.get(key(k).toString()) : null);
			return passport instanceof Passport p ? java.util.stream.Stream.concat(jobs.stream(), UnlistedOrders.given(handle, p, k).stream()).toList() : jobs;
		}

		@Override
		public List<String> unlisted(Konto k) {
			return passport instanceof Passport p ? UnlistedOrders.open(handle, p, k) : List.of();
		}

		/// An account without an IBAN or a BIC gets the newest version of the order that names it by its account number.
		public HBCIJob newJob(String name, Konto k) {
			String parameters = name.equals("SaldoReq") ? "HISALS" : name.equals("KUmsAll") ? "HIKAZS" : null;
			if (parameters == null || international(k) || !national(passport.getBPD(), parameters)) return newJob(name);
			String limit = "kernel.gv." + parameters + ".segversion.max";
			HBCIUtils.setParam(limit, String.valueOf(LAST_NATIONAL_VERSION));
			try {
				return newJob(name);
			} finally {
				HBCIUtils.setParam(limit, "0");
			}
		}

		private HBCIJob newJob(String name) {
			// The helper reads the rows and the balance of a card itself (cardRows, cardBalance), so hbci4java must not, and
			// the MT940 statement keeps its raw text for the original amounts (mt940Originals). CamtJob loses no entry.
			return switch (name) {
				case "KreditkartenUmsatzDK" -> new CardJob(handle);
				case "KreditkartenUmsatzHK" -> new CommonCardJob(handle);
				case "KreditkartenSaldoHK" -> new CardBalanceJob(handle);
				case "KUmsAll" -> new StatementJob(handle);
				case "KUmsAllCamt" -> new CamtJob(handle);
				default -> handle.newJob(name);
			};
		}

		public HBCIExecStatus execute() {
			return handle.execute();
		}

		public void close() {
			handle.close();
		}
	}

	static boolean allows(HBCIHandler handle, Konto k, String code, String job) {
		return hasList(k) ? k.allowedGVs.contains(code) : handle.isSupported(job);
	}

	/// Whether the bank sent a list of the allowed orders for the account.
	static boolean hasList(Konto k) {
		return k.allowedGVs != null && !k.allowedGVs.isEmpty();
	}

	/// The last version of the balance (HKSAL) and of the transactions in MT940 (HKKAZ) that names an account by its
	/// number at every bank. The later ones and CAMT (HKCAZ) need the IBAN and the BIC, unless the bank allows the number
	/// alone (HISPAS).
	static final int LAST_NATIONAL_VERSION = 6;

	static boolean international(Konto k) {
		return present(k.iban) && present(k.bic);
	}

	/// Whether the bank offers the order with the parameter segment `parameters` in a version that never needs an IBAN.
	static boolean national(Properties bpd, String parameters) {
		for (String key : bpd.stringPropertyNames()) {
			if (!key.endsWith(".SegHead.code") || !parameters.equals(bpd.getProperty(key))) continue;
			if (Integer.parseInt(bpd.getProperty(key.replaceAll("code$", "version"))) <= LAST_NATIONAL_VERSION) return true;
		}
		return false;
	}

	/// Whether `iban` is a valid IBAN of the country of the account `k` that can belong to it. A German one holds the bank
	/// code and the account number. The app never computes an IBAN from them, because some banks have rules of their own.
	static boolean fits(String iban, Konto k) {
		if (iban == null || !iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}") || !HBCIUtils.checkIBANCRC(iban) || !iban.startsWith(String.valueOf(k.country))) return false;
		return !iban.startsWith("DE") || iban.substring(4).equals(k.blz + tenDigits(k));
	}

	/// The account number as a German IBAN holds it, or the longer number of a card.
	private static String tenDigits(Konto k) {
		String number = String.valueOf(k.number);
		return "0".repeat(Math.max(0, 10 - number.length())) + number;
	}

	/// What tells the accounts of a login apart, with the currency last. A securities account can have the number of the giro
	/// account that belongs to it.
	static List<String> key(Konto k) {
		return List.of(String.valueOf(k.country), String.valueOf(k.blz), String.valueOf(k.number), present(k.subnumber) ? k.subnumber : "", securities(k) ? "securities" : "",
			currency(k.curr));
	}

	/// A currency code, or the euro, which the app takes for an account without one.
	private static String currency(String code) {
		return present(code) ? code.trim().toUpperCase(java.util.Locale.ROOT) : "EUR";
	}

	/// Whether two accounts have one number and one subnumber in two currencies, so that an order by the number names both.
	static boolean differInCurrency(Konto a, Konto b) {
		return !securities(a) && !securities(b) && sameNumber(a, b) && subnumber(a).equals(subnumber(b)) && !currency(a.curr).equals(currency(b.curr));
	}

	/// The number and the subnumber that the answer to an order for the balance names, in the result of the order.
	static final String NUMBER = "content.KTV.number", SUBNUMBER = "content.KTV.subnumber";

	/// Fails an account when the bank answers for another account with its number: when `balance`, the answer to the order for
	/// the balance, names another subaccount, or when an amount is in another currency than the one of the account.
	static Map<String, Object> checkAccount(Map<String, Object> result, HBCIJob balance, Konto k, Konto[] accounts) {
		Properties answer = balance == null ? new Properties() : balance.getJobResult().getResultData();
		if (otherSubaccount(answer.getProperty(SUBNUMBER), split(k, answer.getProperty(NUMBER)))) throw new Failure("sameAccount", null, "The bank sent the data of another subaccount.");
		if (java.util.Arrays.stream(accounts).noneMatch(o -> differInCurrency(o, k))) return result;
		List<Object> amounts = new ArrayList<>();
		amounts.add(result.get("balance"));
		if (result.get("transactions") instanceof Map<?, ?> transactions) amounts.addAll((List<?>) transactions.get("rows"));
		for (Object amount : amounts) {
			if (amount instanceof Map<?, ?> m && present(string(m, "currency")) && !currency(string(m, "currency")).equals(currency(k.curr))) {
				throw new Failure("sameAccount", null, "The bank sent the data of the account in another currency.");
			}
		}
		return result;
	}

	/// The account `k` with the number that an answer names, and with the subnumber that its IBAN holds behind that number. The
	/// number of `k` is both in one when it comes from the IBAN (`Passport.completeEntries`). Any other account stays as it is,
	/// because only the IBAN tells where the subnumber starts, and a subnumber of the account data counts more.
	private static Konto split(Konto k, String number) {
		String iban = electronic(k.iban);
		if (!present(number) || present(k.subnumber) || iban == null || !iban.endsWith(tenDigits(k))) return k;
		Konto split = new Konto(k.country, k.blz, number);
		split.subnumber = subnumber(iban, split);
		return split;
	}

	static boolean sameNumber(Konto a, Konto b) {
		return java.util.Objects.equals(a.country, b.country) && java.util.Objects.equals(a.blz, b.blz) && tenDigits(a).equals(tenDigits(b));
	}

	/// The subnumber without leading zeros, so that "1" is "01" and "0" is "00", or an empty text.
	private static String subnumber(Konto k) {
		return subnumber(k.subnumber);
	}

	private static String subnumber(String subnumber) {
		return present(subnumber) ? subnumber.trim().replaceFirst("^0+(?=[0-9])", "") : "";
	}

	/// Whether two subnumbers without leading zeros name one account. The main account has the subnumber 0 or none.
	private static boolean sameSubnumber(String a, String b) {
		return a.equals(b) || (a + b).equals("0");
	}

	/// Whether the bank names another subaccount than `k` with the subnumber `named`. A subnumber that is no number can be
	/// another way to write it.
	private static boolean otherSubaccount(String named, Konto k) {
		String own = subnumber(k), other = subnumber(named);
		return !other.isEmpty() && !sameSubnumber(own, other) && (own + other).matches("[0-9]+");
	}

	/// The account of an entry of HISPA as `Passport.owners` keeps it.
	private static String owner(Konto e) {
		return tenDigits(e) + "/" + subnumber(e);
	}

	/// Whether the SEPA account data named another account than `k` for the IBAN, and not `k` too.
	private static boolean ownedByOther(String iban, Konto k, Map<String, String> owners) {
		String named = owners.get(electronic(iban));
		if (named == null) return false;
		boolean other = false;
		for (String owner : named.split(" ")) {
			String[] parts = owner.split("/", 2);
			boolean number = parts[0].equals(tenDigits(k));
			if (number && sameSubnumber(parts[1], subnumber(k))) return false;
			other |= !number || otherSubaccount(parts[1], k);
		}
		return other;
	}

	/// The subnumber that a German IBAN holds behind the account number of `k`, or an empty text. Some banks write it there.
	private static String subnumber(String iban, Konto k) {
		if (iban == null || !iban.matches("DE[0-9]{20}") || !iban.startsWith(String.valueOf(k.blz), 4)) return "";
		String number = tenDigits(k).replaceFirst("^0+", ""), account = iban.substring(12).replaceFirst("^0+", "");
		return account.length() == number.length() + 2 && account.startsWith(number) ? account.substring(number.length()).replaceFirst("^0", "") : "";
	}

	/// The entry of the SEPA account data (HISPA) with the IBAN of the account `k` of the account data, or null.
	///
	/// The subnumber names the account. An IBAN without one, or with several, is the one of the subaccount whose subnumber the
	/// IBAN holds, or else of the main account when it holds the account number. Any other IBAN goes to the only account that
	/// no other entry names, and stays out when there are several. A securities account needs no IBAN and leaves no doubt about
	/// the one of another account.
	///
	/// Accounts with one number and subnumber stay apart, because the app knows an account by its IBAN or its number. The only
	/// IBAN goes to the account in euro, because SEPA payments are in euro. Otherwise the first account gets the last IBAN, as
	/// in hbci4java, and `checkAccount` stops a wrong currency. An IBAN that an earlier build listed for a securities account
	/// or for another one of these accounts (`listedFor`) stays there.
	static Konto sepaEntry(Konto k, List<Konto> accounts, List<Konto> sepa, Map<String, String> listedFor, Map<String, String> owners) {
		if (securities(k)) return null;
		List<Konto> same = accounts.stream().filter(o -> !securities(o) && sameNumber(o, k)).toList();
		// An entry without an IBAN says nothing when it can be the one of a securities account or of an account in another currency.
		List<Konto> listed = sepa.stream().filter(e -> sameNumber(e, k) && !ownedByOther(e.iban, k, owners) && (present(e.iban) || accounts.stream().noneMatch(o -> securities(o) && sameNumber(o, k)
			&& subnumber(o).equals(subnumber(e))) && same.stream().filter(o -> sameSubnumber(subnumber(o), subnumber(e))).count() < 2)).toList();
		String own = subnumber(k);
		boolean alone = same.stream().allMatch(o -> subnumber(o).equals(own));
		List<Konto> ownEntries = entries(own, same, listed), found = ownEntries;
		if (alone ? found.size() < same.size() : found.isEmpty() && same.stream().allMatch(o -> subnumber(o).equals(own) || !entries(subnumber(o), same, listed).isEmpty())) {
			// An IBAN of a main account that the account data does not have is one of the others.
			boolean main = same.stream().anyMatch(o -> sameSubnumber(subnumber(o), ""));
			found = listed.stream().filter(e -> ownEntries.contains(e) || named(e, listed) == null || !main && "".equals(named(e, listed))).toList();
			if (!alone && found.stream().map(e -> e.iban).distinct().count() > 1) return null;
		}
		if (found.isEmpty() && listed.size() == 1 && alone
			&& !(own.matches("[0-9]+") && named(listed.get(0), listed).matches("[0-9]+"))) found = listed;
		found = found.stream().filter(e -> present(e.iban)).toList();
		if (found.stream().anyMatch(e -> !namesOther(e.iban, k))) found = found.stream().filter(e -> !namesOther(e.iban, k)).toList();
		if (found.isEmpty()) return null;
		for (Konto e : found) {
			String before = listedFor.get(electronic(e.iban));
			for (Konto o : accounts) {
				if (key(o).toString().equals(before) && (securities(o) || subnumber(o).equals(own))) return o == k ? e : null;
			}
		}
		List<Konto> twins = same.stream().filter(o -> subnumber(o).equals(own)).toList();
		Konto owner = found.size() > 1 ? twins.get(0) : twins.stream().filter(o -> currency(o.curr).equals("EUR")).findFirst().orElse(twins.get(0));
		return owner == k ? found.get(found.size() - 1) : null;
	}

	/// The entries of HISPA for `subnumber`. "0" is no subnumber when no account and no entry tells the two apart.
	private static List<Konto> entries(String subnumber, List<Konto> same, List<Konto> listed) {
		List<Konto> found = listed.stream().filter(e -> subnumber.equals(named(e, listed))).toList();
		String other = subnumber.isEmpty() ? "0" : "";
		if (!found.isEmpty() || !sameSubnumber(subnumber, other) || same.stream().anyMatch(o -> subnumber(o).equals(other))) return found;
		return listed.stream().filter(e -> other.equals(named(e, listed))).toList();
	}

	/// The subnumber that an entry of HISPA names, itself or with its IBAN, or null when nothing tells it.
	private static String named(Konto e, List<Konto> listed) {
		boolean one = !present(e.iban) || listed.stream().filter(o -> e.iban.equals(o.iban)).map(FinTSHelper::subnumber).distinct().count() == 1;
		if (one && !subnumber(e).isEmpty()) return subnumber(e);
		String held = subnumber(e.iban, e);
		return !held.isEmpty() || !present(e.iban) || fits(e.iban, e) ? held : null;
	}

	/// Whether the IBAN holds the subnumber of another subaccount than `k`.
	private static boolean namesOther(String iban, Konto k) {
		String named = subnumber(iban, k);
		return !named.isEmpty() && !sameSubnumber(named, subnumber(k));
	}

	/// An IBAN without spaces and in capitals, as the bank sends it.
	private static String electronic(String iban) {
		return iban == null ? null : iban.replaceAll("\\s", "").toUpperCase(java.util.Locale.ROOT);
	}

	/// How the ID of a request (FinTSAccount.remoteID) names an account of the bank: by the IBAN that the bank sends, by
	/// the number and the subnumber as "number/subnumber" or the number alone, or by an IBAN that the bank no longer sends.
	enum Name { IBAN, NUMBER, LOST_IBAN }

	/// The accounts that `id` names in the way `name`. A lost IBAN is one that no account has. It names the account
	/// without an IBAN that it fits, and none when it fits several subaccounts.
	static List<Konto> named(Konto[] accounts, String id, Name name) {
		String wanted = id.replace(" ", ""), iban = electronic(id);
		int slash = wanted.indexOf('/');
		String number = slash < 0 ? wanted : wanted.substring(0, slash), subnumber = slash < 0 ? null : wanted.substring(slash + 1);
		List<Konto> named = java.util.Arrays.stream(accounts).filter(k -> switch (name) {
			case IBAN -> wanted.equalsIgnoreCase(k.iban);
			case NUMBER -> number.equals(text(k.number)) && java.util.Objects.equals(subnumber, text(k.subnumber));
			case LOST_IBAN -> !present(k.iban) && !securities(k) && iban.startsWith("DE") && fits(iban, k)
				&& java.util.Arrays.stream(accounts).noneMatch(o -> iban.equalsIgnoreCase(o.iban));
		}).toList();
		return name == Name.LOST_IBAN && named.stream().map(k -> key(k).subList(0, 5)).distinct().count() > 1 ? List.of() : named;
	}

	/// The account of each request, or null. It reads the accounts as the bank listed them, before any of them gets an
	/// IBAN of the app, and first gives every request the account that it names most directly, so the order of the requests
	/// and of the accounts changes nothing. No two requests get one account, because the app would store its transactions in
	/// both. `listedFor` holds the account for which an earlier build listed an IBAN, and the IBAN names no other one. After the
	/// setup it names the account that has it when no other request does (`endHealing`). Of
	/// accounts that differ in the currency, a request names the one in the currency of the account in the app.
	static Konto[] resolve(Konto[] accounts, List<?> requested, Map<String, String> listedFor) {
		Konto[] found = new Konto[requested.size()];
		for (Name name : Name.values()) {
			for (int i = 0; i < found.length; i++) {
				if (found[i] != null) continue;
				Map<?, ?> request = (Map<?, ?>) requested.get(i);
				String listed = listedFor.get(electronic(string(request, "id"))), currency = string(request, "currency");
				boolean last = "".equals(listed);
				if (last && name != Name.LOST_IBAN) continue;
				List<Konto> free = named(accounts, string(request, "id"), last ? Name.IBAN : name).stream()
					.filter(k -> java.util.Arrays.stream(found).noneMatch(f -> f == k) && (listed == null || last || listed.equals(key(k).toString()))
						&& (currency == null || currency(currency).equals(currency(k.curr)) || java.util.Arrays.stream(accounts).noneMatch(o -> differInCurrency(o, k)))).toList();
				// The app knows an account by its IBAN when the earlier build listed one, so the number names the other one, such as
				// the securities account of a giro account.
				List<Konto> others = free.stream().filter(k -> !listedFor.containsValue(key(k).toString())).toList();
				if (!others.isEmpty()) free = others;
				found[i] = only(free, electronic(string(request, "iban")));
			}
		}
		return found;
	}

	/// The one of several accounts with the same name: the one with the IBAN that the app knows, or else one without an
	/// IBAN, which the bank then knows by the number alone. Null when their IBANs differ and none is known.
	private static Konto only(List<Konto> named, String known) {
		List<Konto> same = named.stream().filter(k -> known != null && known.equalsIgnoreCase(k.iban)).toList();
		if (same.isEmpty()) same = named.stream().filter(k -> !present(k.iban)).toList();
		if (same.isEmpty()) same = named;
		return same.stream().map(k -> text(k.iban)).distinct().count() == 1 ? same.get(0) : null;
	}

	/// Gives an account without an IBAN the one that the app knows when it fits this account and no other one. Two
	/// entries with one account number, also as subaccounts, leave open which one the IBAN names.
	static void useKnownIBAN(Konto[] accounts, Konto k, String... known) {
		for (String value : known) {
			String iban = electronic(value);
			if (!present(k.iban) && fits(iban, k) && java.util.Arrays.stream(accounts).noneMatch(
				o -> o != k && (iban.equalsIgnoreCase(o.iban) || sameNumber(o, k)))) k.iban = iban;
		}
	}

	/// FinTS account types 30 to 39 are securities accounts and 60 to 69 funds accounts, as in
	/// FinTSAccount.kind(of:) of the app. An account without a type or with another type is a securities
	/// account too when the bank allows the holdings (HKWPD) or the turnover of the holdings (HKWDU) for
	/// it, and neither the balance nor the transactions.
	static boolean securities(Konto k) {
		if (k.acctype != null && k.acctype.trim().matches("[36][0-9]")) return true;
		List<?> allowed = k.allowedGVs == null ? List.of() : k.allowedGVs;
		return (allowed.contains("HKWPD") || allowed.contains("HKWDU"))
			&& !allowed.contains("HKSAL") && !allowed.contains("HKKAZ") && !allowed.contains("HKCAZ");
	}

	/// FinTS account types 50 to 59 are credit cards.
	static boolean card(Konto k) {
		return k.acctype != null && k.acctype.trim().matches("5[0-9]");
	}

	/// The jobs that a refresh sends for an account: the custody account balance of a securities account
	/// that allows it, or else the balance and the transactions, in CAMT when the account allows it, or in MT940 for an
	/// account without an IBAN when the bank offers MT940 by the account number. A credit
	/// card that allows no transaction list but the card statement DKKKU, which DKB and other banks offer for
	/// their cards, gets only the card statement, which brings the balance and the transactions in one answer. A card
	/// without DKKKU gets the card statement HKKKU and the card balance HKKKS of the common FinTS specification. DKKKU comes
	/// first, because the rows of the two have other texts and no ID that both share, so a card that changes from DKKKU to
	/// HKKKU would store its transactions twice. A card without a list of allowed orders gets the card statement that the bank
	/// offers, because a bank refuses the orders of a current account for a card (issue #683). Such a card keeps the order
	/// `brought` that brought its transactions before (`Passport.statements`), for the same reason.
	static List<String> jobs(HBCIHandler handle, Konto k, String brought) {
		if (securities(k) && allows(handle, k, "HKWPD", "WPDepotList")) return List.of("WPDepotList");
		if (card(k) && !hasList(k) && !"HKKAZ".equals(brought) && !"HKCAZ".equals(brought)) {
			boolean common = handle.isSupported("KreditkartenUmsatzHK");
			if (handle.isSupported("KreditkartenUmsatzDK") && !(common && "HKKKU".equals(brought))) return List.of("KreditkartenUmsatzDK");
			if (common) return handle.isSupported("KreditkartenSaldoHK") ? List.of("KreditkartenSaldoHK", "KreditkartenUmsatzHK") : List.of("KreditkartenUmsatzHK");
		}
		boolean camt = allows(handle, k, "HKCAZ", "KUmsAllCamt"), mt940 = allows(handle, k, "HKKAZ", "KUmsAll");
		if (camt && mt940 && !international(k)) camt = !national(handle.getPassport().getBPD(), "HIKAZS");
		String statements = camt ? "KUmsAllCamt" : mt940 ? "KUmsAll" : null;
		if (statements == null && allows(handle, k, "DKKKU", "KreditkartenUmsatzDK")) return List.of("KreditkartenUmsatzDK");
		List<String> jobs = new ArrayList<>();
		if (statements == null && allows(handle, k, "HKKKS", "KreditkartenSaldoHK")) jobs.add("KreditkartenSaldoHK");
		else if (allows(handle, k, "HKSAL", "SaldoReq")) jobs.add("SaldoReq");
		if (statements == null && allows(handle, k, "HKKKU", "KreditkartenUmsatzHK")) statements = "KreditkartenUmsatzHK";
		if (statements != null) jobs.add(statements);
		return jobs;
	}

	/// The first day that the bank offers on the day `today` for the order `job`, by the days in the bank parameters of its
	/// version, or null without a number of days. The specification wants more than 0 days, so 0 sets no limit.
	static String offeredFrom(HBCIJob job, LocalDate today) {
		String days = job instanceof HBCIJobImpl<?> order ? order.getJobRestrictions().getProperty("timerange", "") : "";
		return days.matches("[1-9][0-9]{0,3}") ? today.minusDays(Long.parseLong(days)).toString() : null;
	}

	/// The later one of two days, each of which can be null.
	private static String later(String a, String b) {
		return a == null || b != null && b.compareTo(a) > 0 ? b : a;
	}

	/// Puts the first day that the answer to `job` covers into its transactions: the one that the order asked for, or the
	/// one that the bank offers when that is later, because the login can bring new parameters after the order was built.
	/// For the full history, which has no first day `from`, it is `covers`, so that the app takes the answer as everything
	/// that the bank keeps, and still removes no pending transaction from before that day. hbci4java itself gives CAMT a
	/// first day for the full history when the bank offers a number of days.
	///
	/// A bank can send more than it offers for the full history. The answer then covers the days from its oldest booked row
	/// on. A pending row proves nothing, because a bank can send an old one without the bookings after it.
	@SuppressWarnings("unchecked")
	private static Map<String, Object> covering(Map<String, Object> result, Jobs jobs, HBCIJob job) {
		if (!(result.get("transactions") instanceof Map<?, ?> transactions)) return result;
		String asked = job instanceof HBCIJobImpl<?> order ? text(order.getLowlevelParam(order.getName() + ".startdate")) : jobs.from();
		String covers = later(asked, offeredFrom(job, jobs.today()));
		if (covers != null && jobs.from() == null) {
			for (Object o : (List<?>) transactions.get("rows")) {
				Map<?, ?> row = (Map<?, ?>) o;
				if (!Boolean.TRUE.equals(row.get("pending")) && row.get("booked") instanceof String day && day.compareTo(covers) < 0) covers = day;
			}
		}
		((Map<String, Object>) transactions).put(jobs.from() == null ? "covers" : "from", covers);
		return result;
	}

	/// Sets the parameters of the job `name` for the account `k`: the account, the start day `from` of the
	/// transactions, but no day before the first one that the bank offers, and the card number of an order for a
	/// card, which is the account number of the card. The common orders for a card take the subnumber with it, when the bank lists one. A BIC without an IBAN names no account,
	/// and a bank may refuse it (9160), so an account that the order names by its number has none.
	static void prepare(HBCIJob job, String name, Konto k, String from, LocalDate today) {
		if (!present(k.iban)) k.bic = null;
		job.setParam("my", k);
		if (name.startsWith("Kreditkarten")) job.setParam("cardnumber", k.number);
		if (name.startsWith("Kreditkarten") && name.endsWith("HK") && present(k.subnumber)) job.setParam("cardsubnumber", k.subnumber);
		if (from != null && (name.startsWith("KUmsAll") || name.startsWith("KreditkartenUmsatz"))) job.setParam("startdate", date(later(from, offeredFrom(job, today))));
	}

	/// The card statement DKKKU without the rows that hbci4java reads from its answer. hbci4java 4.1.19 drops the
	/// field "finalized" of each row, and fails the whole dialog on a row that it cannot read, as on an original
	/// amount with three decimals, so `cardRows` reads the rows from the raw data of the job.
	static final class CardJob extends GVKreditkartenUmsatzDK {
		CardJob(HBCIHandler handle) {
			super(handle);
		}

		@Override
		protected void extractResults(HBCIMsgStatus status, String header, int index) {
		}
	}

	/// The common card statement HKKKU, whose rows hbci4java would read with the same limit of two decimals, and with the
	/// wrong sign for an amount that comes with a minus and with the mark D.
	static final class CommonCardJob extends GVKreditkartenUmsatzHK {
		CommonCardJob(HBCIHandler handle) {
			super(handle);
		}

		@Override
		protected void extractResults(HBCIMsgStatus status, String header, int index) {
		}
	}

	/// The common card balance HKKKS, for the same reasons.
	static final class CardBalanceJob extends GVKreditkartenSaldoHK {
		CardBalanceJob(HBCIHandler handle) {
			super(handle);
		}

		@Override
		protected void extractResults(HBCIMsgStatus status, String header, int index) {
		}
	}

	/// The diagnostic of an account that allows none of the jobs: its account type and the jobs that the
	/// bank allows for it, and nothing else of the account.
	static String withoutJobs(Konto k) {
		List<?> codes = k.allowedGVs == null ? List.of() : k.allowedGVs;
		String allowed = codes.isEmpty() ? "none" : String.join(",", codes.stream().map(String::valueOf).toList());
		return "FinTSHelper: account without jobs: type=" + (present(k.acctype) ? k.acctype.trim() : "none") + " allowed=" + allowed;
	}

	/// The failure of an account that allows none of the jobs. The kind "noJobs" lets the app name a DKB card and its card
	/// number in the error (`DKB` in Sources/FinTS); every other account shows the text.
	static Map<String, Object> nothingAllowed(String id, Konto k) {
		if (securities(k)) return message("accountFailed", "account", id, "kind", "unsupported", "text", "Moneten can't read this securities account at this bank yet.");
		return message("accountFailed", "account", id, "kind", "noJobs", "text", "The FinTS server of the bank offers neither the balance nor the transactions of this account.");
	}

	/// The failure of an account without an order: hbci4java could build none, or the bank allows none.
	private static Map<String, Object> nothingSent(Jobs jobs) {
		if (jobs.unbuilt().isEmpty()) {
			diagnostic(withoutJobs(jobs.account()));
			return nothingAllowed(jobs.id(), jobs.account());
		}
		Map<String, Object> failed = jobs.unbuilt().get(0);
		failed.put("type", "accountFailed");
		failed.put("account", jobs.id());
		return failed;
	}

	/// The jobs of one account: the balance and the transactions, the card statement with or without a balance of its own,
	/// or the holdings of a securities account. `unbuilt` holds the error of each order that hbci4java could not
	/// build, which has no job here. The first day that the bank offers counts from `today`, the day of the refresh, both in
	/// the order and in the answer, which can come after midnight.
	record Jobs(String id, Konto account, String from, LocalDate today, HBCIJob balance, HBCIJob statements, HBCIJob card, HBCIJob holdings,
		List<Map<String, Object>> unbuilt) {
		boolean isEmpty() {
			return balance == null && statements == null && card == null && holdings == null;
		}

		String currency() {
			return text(account.curr);
		}
	}

	/// The first day of the transactions of an account, or null for the full history. After the user canceled the
	/// challenge for older transactions, the full history becomes the last 90 days, as a normal refresh asks.
	static String from(String from, boolean narrowed, LocalDate today) {
		return from == null && narrowed ? today.minusDays(90).toString() : from;
	}

	/// The diagnostic of one cause of an order that was not built, without the account number, which can be too short for
	/// the mask of `Out`.
	static String cause(Konto k, Throwable t) {
		String text = t.getClass().getSimpleName() + ": " + t.getMessage();
		for (String value : new String[] {k.number, k.subnumber}) {
			if (present(value)) text = text.replaceAll("(?<![\\p{L}\\p{N}])" + java.util.regex.Pattern.quote(value) + "(?![\\p{L}\\p{N}])", "•••");
		}
		return "FinTSHelper: an order was not built: " + text;
	}

	/// The error of an order of the account `k` that hbci4java could not build, before anything went to the bank. Every
	/// cause goes to the diagnostics, because the outer text names only the order. The app words both kinds
	/// (`SyncFailure` in Sources/Domain/Sync).
	static Map<String, Object> unbuilt(Konto k, RuntimeException e) {
		boolean noIBAN = false;
		for (Throwable t : causes(e)) {
			noIBAN |= !present(k.iban) && String.valueOf(t.getMessage()).matches("(?s).*\\bmy\\.(iban|bic)\\b.*");
			diagnostic(cause(k, t));
		}
		return noIBAN ? message("error", "kind", "noIBAN", "text", "The bank did not send the IBAN of this account, and its FinTS server needs the IBAN for this request.")
			: message("error", "kind", "orderNotBuilt", "text", NOT_BUILT);
	}

	/// Queues the jobs of the account `k` for the next dialog, as the account at `index` of the refresh. An order that
	/// hbci4java cannot build leaves the other orders.
	static Jobs queue(Orders handle, Konto k, String id, String from, Callback callback, int index) {
		LocalDate today = LocalDate.now();
		HBCIJob balance = null, statements = null, card = null, holdings = null;
		List<Map<String, Object>> unbuilt = new ArrayList<>();
		for (String name : handle.jobs(k)) {
			HBCIJob job;
			try {
				job = handle.newJob(name, k);
				prepare(job, name, k, from, today);
				job.addToQueue();
			} catch (RuntimeException e) {
				unbuilt.add(unbuilt(k, e));
				continue;
			}
			switch (name) {
				case "SaldoReq", "KreditkartenSaldoHK" -> balance = job;
				case "WPDepotList" -> holdings = job;
				case "KreditkartenUmsatzDK", "KreditkartenUmsatzHK" -> card = job;
				default -> {
					statements = job;
					if (from == null) callback.fullHistory.add(job);
				}
			}
			callback.jobs.put(job, index);
		}
		return new Jobs(id, k, from, today, balance, statements, card, holdings, unbuilt);
	}

	static void refresh(Orders handle, HBCIPassport passport, Konto[] accounts, List<?> requested, Callback callback) {
		List<Jobs> all = new ArrayList<>();
		Map<String, String> listedFor = passport instanceof Passport p ? p.listedFor : Map.of();
		Map<String, String> owners = passport instanceof Passport p ? p.owners : Map.of();
		Konto[] resolved = resolve(accounts, requested, listedFor);
		for (int i = 0; i < resolved.length; i++) {
			Map<?, ?> request = (Map<?, ?>) requested.get(i);
			String id = string(request, "id"), from = from(string(request, "from"), callback.narrowed, LocalDate.now());
			// An IBAN of the app that the bank named for another account is not the one of an account that only its number fits.
			boolean foreign = resolved[i] != null && !present(resolved[i].iban) && ownedByOther(id, resolved[i], owners);
			Konto k = foreign ? null : resolved[i];
			if (k == null && present(listedFor.get(electronic(id)))) {
				send(message("accountFailed", "account", id, "kind", "ibanNotConfirmed", "text", "The bank does not confirm that this account has this IBAN."));
				continue;
			}
			if (k == null) {
				boolean listed = !foreign && java.util.Arrays.stream(Name.values()).anyMatch(name -> !named(accounts, id, name).isEmpty());
				send(listed ? message("accountFailed", "account", id, "kind", "sameAccount", "text", "Two accounts of this access are the same account at the bank.")
					: message("accountFailed", "account", id, "kind", "unsupported", "text", "The bank does not list this account for the login."));
				continue;
			}
			// The bank sent the IBAN that is an ID, so an order with it gets the right account also when the bank lists the number
			// in two currencies.
			if (!present(k.iban) && fits(electronic(id), k)) k.iban = electronic(id);
			if (!ownedByOther(string(request, "iban"), k, owners)) useKnownIBAN(accounts, k, string(request, "iban"));
			if (passport instanceof Passport p) from = UnlistedOrders.start(p, k, from, from != null || Boolean.TRUE.equals(request.get("refreshed")));
			Jobs jobs = queue(handle, k, id, from, callback, all.size());
			if (!jobs.isEmpty() || !handle.unlisted(k).isEmpty()) all.add(jobs);
			else send(nothingSent(jobs));
		}
		callback.jobCount = all.size();
		if (passport instanceof Passport p) UnlistedOrders.ask(handle, p, all, callback);
		if (callback.jobs.isEmpty()) {
			for (Jobs jobs : all) send(nothingSent(jobs));
			return;
		}
		callback.lastProgress = 0;
		send(message("progress", "done", 0, "of", all.size()));
		HBCIExecStatus status = handle.execute();
		// Also takes a cancel for older transactions that crossed the answer of the bank, before any result counts.
		callback.withdrawApproval();
		callback.checkSwitch();
		requireLogin(status);
		List<UnlistedOrders.Question> questions = List.copyOf(callback.questions);
		callback.questions.clear();
		all = SecondDialog.run(handle, passport, all, callback, status);
		all = UnlistedOrders.settle(all, questions);
		for (Jobs jobs : all) {
			if (jobs.isEmpty()) {
				send(nothingSent(jobs));
				continue;
			}
			HBCIJob statements = jobs.statements(), card = jobs.card(), holdings = jobs.holdings();
			if (card != null) {
				send(alone(jobs.id(), () -> {
					Map<String, Object> result;
					try {
						result = covering(card(jobs.id(), jobs.from(), card.getJobResult(), incomplete(card), jobs.currency()), jobs, card);
					} catch (RuntimeException e) {
						// The balance of an order of its own stays when the rows do not read.
						if (incomplete(card) || jobs.balance() == null || !reads(jobs.balance().getJobResult())) throw e;
						result = message("result", "account", jobs.id(), "errors", List.of(unread(e)));
					}
					if (jobs.balance() != null) addBalance(result, (GVRSaldoReq) jobs.balance().getJobResult());
					addErrors(result, jobs.unbuilt());
					return UnlistedOrders.noted(passport, jobs, checkAccount(result, jobs.balance(), jobs.account(), accounts));
				}));
				continue;
			}
			if (holdings != null) {
				send(alone(jobs.id(), () -> value(jobs.id(), (GVRWPDepotList) holdings.getJobResult(), incomplete(holdings), jobs.currency(),
					bondsAsUnits(passport.getHost()))));
				continue;
			}
			send(alone(jobs.id(), () -> {
				Map<String, Object> result = result(jobs.id(), jobs.from(), jobs.today(), jobs.balance() == null ? null : (GVRSaldoReq) jobs.balance().getJobResult(),
					statements == null ? null : (GVRKUms) statements.getJobResult(), statements != null && incomplete(statements));
				addErrors(result, jobs.unbuilt());
				return UnlistedOrders.noted(passport, jobs, checkAccount(covering(result, jobs, statements), jobs.balance(), jobs.account(), accounts));
			}));
		}
	}

	private static void addErrors(Map<String, Object> result, List<Map<String, Object>> errors) {
		if (!errors.isEmpty()) result.put("errors", java.util.stream.Stream.concat(((List<?>) result.get("errors")).stream(), errors.stream()).toList());
	}

	/// Gives the result of a card statement the balance of its own order, which is newer than the one of the statement. An
	/// answer without a balance leaves the one of the statement and adds its error.
	static void addBalance(Map<String, Object> result, GVRSaldoReq answer) {
		Map<String, Object> balance = balance(answer);
		if (balance != null) result.put("balance", balance);
		else addErrors(result, List.of(problem(answer)));
	}

	/// The balance of an account, or of a card, whose raw data `CardBalanceJob` leaves to `cardBalance`. Null without one.
	static Map<String, Object> balance(GVRSaldoReq answer) {
		if (!reads(answer)) return null;
		if (answer.getEntries().length == 0) {
			Map<String, Object> balance = cardBalance(answer.getResultData(), null);
			if (balance == null && hasCardBalance(answer.getResultData())) UnreadableAnswer.mark(answer, "unreadable", null, UnreadableAnswer.TEXT);
			return balance;
		}
		GVRSaldoReq.Info info = answer.getEntries()[0];
		if (info.ready == null) return null;
		Value v = info.ready.value;
		return message("balance", "amount", v.getBigDecimalValue().toPlainString(), "currency", text(v.getCurr()), "date", day(info.ready.timestamp));
	}

	/// The value of a securities account as its balance, on the day of the statement. hbci4java adds an
	/// entry for each page of the statement, and the total of a page (HOLP) is optional in MT535, so the
	/// value is the sum over the pages of their total, or else of the values of their holdings with their
	/// accrued interest (`counted`). FinTS 4.1 Messages - Finanzdatenformate (20.01.2014), MT 535, page 171, defines
	/// C:19A HOLP "Gesamtwert der Depotbestände der Nachricht" as "Summe der Beträge aus B:19A: (d.h. sowohl
	/// Kurswerte als auch Stückzinsen)", and hbci4java keeps of each holding the first HOLD and ACRU, which
	/// that page puts in the currency of HOLP. A page without holdings and without a total, as of an empty
	/// account, is worth 0 in `currency`, or in euro when the bank names no currency of the account. An answer
	/// without a statement shows the note of the bank, such as 3010, which can also mean that the bank does
	/// not offer the data now, so the earlier value stays.
	/// `incomplete` says that the dialog ended before the bank sent the last part (3040) of the holdings, and
	/// `bondsAsUnits` that the server is one of `BONDS_AS_UNITS`.
	static Map<String, Object> value(String id, GVRWPDepotList list, boolean incomplete, String currency, boolean bondsAsUnits) {
		if (incomplete) throw new Failure(null, "3040", "The bank sent only part of the securities account, so nothing of this account was stored.");
		if (!reads(list)) return message("result", "account", id, "errors", List.of(problem(list)));
		BigDecimalValue zero = new BigDecimalValue(BigDecimal.ZERO, present(currency) ? currency.trim() : "EUR");
		GVRWPDepotList.Entry[] statement = list.getEntries();
		HBCIRetVal[] notes = list.getJobStatus().getWarnings();
		if (statement.length == 0 && notes.length > 0) {
			return message("result", "account", id, "errors", List.of(message("error", "code", notes[0].code, "text", Out.withoutSecrets(notes[0].text))));
		}
		Map<GVRWPDepotList.Entry.Gattung, RawHolding> raw = RawHolding.paired(statement, RawHolding.text(list.getResultData()));
		List<BigDecimalValue> pages = new ArrayList<>();
		List<Object> positions = new ArrayList<>();
		for (GVRWPDepotList.Entry page : statement) {
			if (page.total != null || page.getEntries().length == 0) {
				for (GVRWPDepotList.Entry.Gattung g : page.getEntries()) positions.add(position(g, bondsAsUnits, raw.get(g)));
				pages.add(page.total != null ? page.total : zero);
				continue;
			}
			List<Counted> counted = java.util.Arrays.stream(page.getEntries()).map(g -> counted(g, raw.get(g), zero.getCurr(), bondsAsUnits)).toList();
			if (counted.contains(null)) throw new Failure("unsupported", null, "The bank sent no value for this securities account.");
			for (int i = 0; i < counted.size(); i++) {
				GVRWPDepotList.Entry.Gattung g = page.getEntries()[i];
				positions.add(position(g, bondsAsUnits, counted.get(i).value(), counted.get(i).accrued(), raw.get(g)));
			}
			pages.add(sum(counted.stream().map(Counted::worth).toList()));
		}
		BigDecimalValue total = sum(pages);
		if (total == null) throw new Failure("unsupported", null, "The bank sent no value for this securities account.");
		return message("result", "account", id, "balance", message("balance", "amount", total.getValue().toPlainString(), "currency", text(total.getCurr()),
			"date", statement.length == 0 ? null : day(statement[0].timestamp)), "errors", List.of(), "securities", true, "holdings", positions);
	}

	/// What a holding of a page without a total counts: the value (HOLD) and the accrued interest (ACRU) of the bank that
	/// count, each null when the bank sent none, and `worth`, what the holding adds to the page.
	record Counted(BigDecimalValue value, BigDecimalValue accrued, BigDecimalValue worth) {}

	/// A holding of a page without a total in `currency`, the currency of the account, which a bank can send as a second
	/// HOLD and ACRU next to the ones in the currency of the security. The app never converts a value, so a holding counts
	/// only in the currency of the account, also when every holding of the page has its first value in the same other
	/// currency. The values come from `raw` when it was paired, and else from hbci4java. Without a value of the bank, the
	/// market value is `computed`. `worth` adds the market value and the accrued interest as the app adds them for the row
	/// of the holding: the value and the accrued interest of the bank are amounts rounded to the minor unit of the
	/// currency, and the sum rounds once more for a computed market value, so that the page is worth the sum of its rows.
	/// Null when the holding has no market value in `currency`, or has accrued interest but none in `currency`, so that no
	/// sum leaves out a holding.
	static Counted counted(GVRWPDepotList.Entry.Gattung g, RawHolding raw, String currency, boolean bondsAsUnits) {
		List<BigDecimalValue> held = raw != null ? raw.held() : g.depotwert == null ? List.of() : List.of(g.depotwert);
		List<BigDecimalValue> accrued = raw != null ? raw.accrued() : g.stueckzinsbetrag == null ? List.of() : List.of(g.stueckzinsbetrag);
		if (unitBond(g, bondsAsUnits)) {
			held = held.stream().map(FinTSHelper::hundredth).toList();
			accrued = accrued.stream().map(FinTSHelper::hundredth).toList();
		}
		BigDecimalValue value = pick(held, currency), interest = pick(accrued, currency);
		BigDecimalValue computed = held.isEmpty() ? computed(g, bondsAsUnits) : null;
		BigDecimal market = value != null ? rounded(value.getValue(), currency)
			: computed != null && currency.equals(computed.getCurr()) ? computed.getValue() : null;
		if (market == null || !accrued.isEmpty() && interest == null) return null;
		BigDecimal sum = interest == null ? market : market.add(rounded(interest.getValue(), currency));
		return new Counted(value, interest, new BigDecimalValue(rounded(sum, currency), currency));
	}

	/// The first of `values` in `currency`, or the first of all when `currency` is null.
	static BigDecimalValue pick(List<BigDecimalValue> values, String currency) {
		for (BigDecimalValue v : values) if (currency == null || currency.equals(v.getCurr())) return v;
		return null;
	}

	/// The quantity times the price of a holding, in the currency of the price, or null without either. A nominal
	/// amount at a price in percent counts the price divided by 100, in the currency of the security (70E). Without
	/// that currency it is null, because the currency of the account would be wrong for a foreign bond. Units at a
	/// price in percent are null, because their price gives no amount.
	static BigDecimalValue computed(GVRWPDepotList.Entry.Gattung g, boolean bondsAsUnits) {
		if (g.saldo == null || g.saldo.getValue() == null || g.price == null || g.price.getValue() == null || !present(g.price.getCurr())) return null;
		BigDecimal worth = g.saldo.getValue().multiply(g.price.getValue());
		if (!percent(g.price)) return new BigDecimalValue(worth, g.price.getCurr().trim());
		return nominal(g, bondsAsUnits) && present(g.curr) ? new BigDecimalValue(worth.divide(HUNDRED), g.curr.trim()) : null;
	}

	static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	/// The currencies whose minor unit is not the hundredth, with the number of their decimal places, as the app rounds an amount.
	/// Keep it equal to `Currency.exponent(of:)` in `Sources/Domain/Money.swift`, which has the same list and the crypto codes.
	static final Map<String, Integer> DECIMAL_PLACES = Map.ofEntries(Map.entry("JPY", 0), Map.entry("KRW", 0), Map.entry("ISK", 0), Map.entry("CLP", 0),
		Map.entry("VND", 0), Map.entry("XOF", 0), Map.entry("XAF", 0), Map.entry("BHD", 3), Map.entry("KWD", 3), Map.entry("OMR", 3), Map.entry("JOD", 3),
		Map.entry("TND", 3), Map.entry("USDC", 6), Map.entry("USDT", 6), Map.entry("BTC", 8), Map.entry("ETH", 9));

	/// `amount` rounded to the minor unit of `currency`, half away from zero, as `Money.init(_:currency:)` rounds with `.plain`.
	static BigDecimal rounded(BigDecimal amount, String currency) {
		return amount.setScale(DECIMAL_PLACES.getOrDefault(currency.toUpperCase(java.util.Locale.ROOT), 2), java.math.RoundingMode.HALF_UP);
	}

	static boolean percent(BigDecimalValue price) {
		return price != null && "%".equals(price.getCurr());
	}

	/// Whether the quantity of a holding is a nominal amount: one that the bank marks so (FAMT), or a bond as units of a
	/// server of `BONDS_AS_UNITS`.
	static boolean nominal(GVRWPDepotList.Entry.Gattung g, boolean bondsAsUnits) {
		return g.saldo_type == GVRWPDepotList.Entry.SALDO_TYPE_WERT || unitBond(g, bondsAsUnits);
	}

	/// Whether a holding is a bond that a server of `BONDS_AS_UNITS` sends as units: a quantity of units at a price in percent.
	static boolean unitBond(GVRWPDepotList.Entry.Gattung g, boolean bondsAsUnits) {
		return bondsAsUnits && g.saldo_type == GVRWPDepotList.Entry.SALDO_TYPE_STCK && percent(g.price);
	}

	/// A value or accrued interest of a bond of `BONDS_AS_UNITS`, which the server sends 100 times too large.
	static BigDecimalValue hundredth(BigDecimalValue value) {
		return value == null || value.getValue() == null ? value : new BigDecimalValue(value.getValue().divide(HUNDRED), value.getCurr());
	}

	/// The values (HOLD) and the accrued interest (ACRU) of one holding of raw MT535 text, each in the order of the text,
	/// and its classification code. hbci4java keeps of each holding only its first value and its first accrued interest,
	/// and a bank can send a second one in the currency of the account. It drops the financial instrument attributes, whose
	/// field 12C with the qualifier CLAS holds the CFI code of ISO 10962, six letters A to Z; `cfi` is null without one.
	record RawHolding(List<BigDecimalValue> held, List<BigDecimalValue> accrued, String cfi) {
		/// The raw MT535 text of the answer, or null. hbci4java keeps the data of each answer segment of a job as "content",
		/// "content_2", and so on, and reads one statement across them, as a statement can go on in the next segment (3040).
		static String text(Properties data) {
			StringBuilder raw = new StringBuilder();
			for (String part : parts(data)) raw.append(data.getProperty(part + ".data535", ""));
			return raw.length() == 0 ? null : raw.toString();
		}

		/// One holding (sequence B) of MT535, which hbci4java also reads from ":16R:FIN" to the next ":16S:FIN".
		static final Pattern FIN = Pattern.compile(":16R:FIN\\r?\\n(.*?):16S:FIN", Pattern.DOTALL);
		/// A field 19A with a value or accrued interest, with the mark of a negative amount, the currency, and the amount.
		static final Pattern AMOUNT = Pattern.compile("(?m)^:19A::(HOLD|ACRU)//(N?)([A-Z]{3})([0-9]+(?:,[0-9]*)?)[ \\t]*$");
		/// The CFI code of a holding: field 12C, format `:4!c//6!c`, with the qualifier CLAS. The fields 12A and 12B with
		/// that qualifier carry text or a code of a data source scheme, which no public standard defines, so they are not read.
		static final Pattern CLASSIFICATION = Pattern.compile("(?m)^:12C::CLAS//([A-Z]{6})[ \\t]*$");

		/// Each holding of `statement` with its holding of the raw text `raw`, when the text has as many holdings and each
		/// pair agrees on the first value and the first accrued interest that hbci4java read. Else none, because the value of
		/// another holding is worse than none.
		static Map<GVRWPDepotList.Entry.Gattung, RawHolding> paired(GVRWPDepotList.Entry[] statement, String raw) {
			Map<GVRWPDepotList.Entry.Gattung, RawHolding> pairs = new IdentityHashMap<>();
			if (raw == null) return pairs;
			List<RawHolding> read = new ArrayList<>();
			for (Matcher fin = FIN.matcher(raw); fin.find(); ) read.add(of(fin.group(1)));
			List<GVRWPDepotList.Entry.Gattung> holdings = java.util.Arrays.stream(statement).flatMap(page -> java.util.Arrays.stream(page.getEntries())).toList();
			if (read.size() != holdings.size()) return pairs;
			for (int i = 0; i < holdings.size(); i++) {
				GVRWPDepotList.Entry.Gattung g = holdings.get(i);
				RawHolding r = read.get(i);
				if (!same(pick(r.held(), null), g.depotwert) || !same(pick(r.accrued(), null), g.stueckzinsbetrag)) return new IdentityHashMap<>();
				pairs.put(g, r);
			}
			return pairs;
		}

		static RawHolding of(String fin) {
			List<BigDecimalValue> held = new ArrayList<>(), accrued = new ArrayList<>();
			for (Matcher m = AMOUNT.matcher(fin); m.find(); ) {
				BigDecimal amount = new BigDecimal(m.group(4).replace(',', '.'));
				(m.group(1).equals("HOLD") ? held : accrued).add(new BigDecimalValue(m.group(2).isEmpty() ? amount : amount.negate(), m.group(3)));
			}
			Matcher cfi = CLASSIFICATION.matcher(fin);
			return new RawHolding(held, accrued, cfi.find() ? cfi.group(1) : null);
		}

		static boolean same(BigDecimalValue a, BigDecimalValue b) {
			if (a == null || b == null) return a == b;
			return java.util.Objects.equals(a.getCurr(), b.getCurr()) && a.getValue().compareTo(b.getValue()) == 0;
		}
	}

	/// One position of a custody account balance, with the fields of MT535 that hbci4java keeps and the app
	/// shows: the security, the quantity as units or as a nominal amount (FAMT), the currency of the security
	/// (70E), the quote with its day, a currency or "%" (PRCT), the market value (HOLD), the accrued interest
	/// (ACRU), the purchase price with its currency or "%" and the purchase day (70E), and the exchange rate
	/// (92B), in which one unit of the base costs the rate in the quoted currency. hbci4java keeps the rate as a
	/// double, and `BigDecimal.valueOf` writes its shortest decimal text. A bond of a server of `BONDS_AS_UNITS` is a
	/// nominal amount with its value and its accrued interest divided by 100. A position without a value gets none here,
	/// because the app computes it from the quantity and the price as `computed` does. `cfi` is the CFI code of `raw`, the
	/// raw holding when the answer paired with the holdings of hbci4java, which the app maps to an asset class. The kind of
	/// security in 70E, which hbci4java keeps as `wptype`, has no code list that the app could check, so it is not sent.
	/// Nothing of a position goes to stderr.
	static Map<String, Object> position(GVRWPDepotList.Entry.Gattung g, boolean bondsAsUnits, RawHolding raw) {
		boolean unit = unitBond(g, bondsAsUnits);
		return position(g, bondsAsUnits, unit ? hundredth(g.depotwert) : g.depotwert, unit ? hundredth(g.stueckzinsbetrag) : g.stueckzinsbetrag, raw);
	}

	/// The position with the value and the accrued interest that the page counts, such as a second HOLD in the currency
	/// of the account (`counted`), so that the row shows what the value of the account adds.
	static Map<String, Object> position(GVRWPDepotList.Entry.Gattung g, boolean bondsAsUnits, BigDecimalValue value, BigDecimalValue accrued, RawHolding raw) {
		Map<String, Object> rate = present(g.xchg_cur1) && present(g.xchg_cur2) && g.xchg_kurs > 0
			? message("rate", "base", g.xchg_cur1.trim(), "quoted", g.xchg_cur2.trim(), "rate", BigDecimal.valueOf(g.xchg_kurs).toPlainString()) : null;
		return message("holding", "name", text(g.name), "isin", text(g.isin), "wkn", text(g.wkn),
			"quantity", g.saldo == null ? null : g.saldo.getValue().toPlainString(),
			"nominal", nominal(g, bondsAsUnits) ? true : null, "currency", text(g.curr),
			"price", amount(g.price, g.timestamp_price), "value", amount(value, null), "accrued", amount(accrued, null),
			"purchase", amount(g.einstandspreis, g.kauf), "rate", rate, "cfi", raw == null ? null : raw.cfi());
	}

	static Map<String, Object> amount(BigDecimalValue value, Date day) {
		if (value == null || value.getValue() == null) return null;
		return message("amount", "amount", value.getValue().toPlainString(), "currency", text(value.getCurr()), "day", day(day));
	}


	/// The sum of the values, or null when there are none, or one is missing or has another currency.
	static BigDecimalValue sum(List<BigDecimalValue> values) {
		if (values.isEmpty() || values.get(0) == null) return null;
		String currency = values.get(0).getCurr();
		BigDecimal sum = BigDecimal.ZERO;
		for (BigDecimalValue v : values) {
			if (v == null || !java.util.Objects.equals(currency, v.getCurr())) return null;
			sum = sum.add(v.getValue());
		}
		return new BigDecimalValue(sum, currency);
	}

	/// The message of one account, or accountFailed when it throws, so that one account that does
	/// not read leaves the others.
	static Map<String, Object> alone(String id, java.util.function.Supplier<Map<String, Object>> message) {
		try {
			return message.get();
		} catch (RuntimeException e) {
			// An error of the helper has its own text. The text of any other one can quote the answer.
			Map<String, Object> failed = e instanceof Failure ? failure(e) : unread(e);
			failed.put("type", "accountFailed");
			failed.put("account", id);
			return failed;
		}
	}

	/// `incomplete` says that the dialog ended before the bank sent the last part (3040) of the
	/// transactions. Such an account fails, so that no merge treats a part as the whole.
	/// `today` is the day of the refresh, `Jobs.today`.
	static Map<String, Object> result(String id, String from, LocalDate today, GVRSaldoReq balanceResult, GVRKUms statementsResult, boolean incomplete) {
		if (incomplete) throw new Failure(null, "3040", "The bank sent only part of the transactions, so nothing of this account was stored.");
		List<Object> errors = new ArrayList<>();
		Map<String, Object> balance = null, transactions = null;
		if (balanceResult != null) {
			balance = balance(balanceResult);
			if (balance == null) errors.add(problem(balanceResult));
		}
		if (statementsResult != null) {
			if (reads(statementsResult)) {
				try {
					List<Object> rows = new ArrayList<>();
					addRows(rows, statementsResult.getFlatData(), false, originals(statementsResult, false), today);
					addRows(rows, statementsResult.getFlatDataUnbooked(), true, originals(statementsResult, true), today);
					transactions = message("transactions", "from", from, "rows", rows);
				} catch (RuntimeException e) {
					// A row that does not read leaves the balance.
					if (balance == null) throw e;
					errors.add(unread(e));
				}
			} else {
				errors.add(problem(statementsResult));
			}
		}
		return message("result", "account", id, "balance", balance, "transactions", transactions, "errors", errors);
	}

	/// The original amounts that the raw statements give for the booked or the pending rows: from the CAMT documents of
	/// the answer, or from the MT940 text that `StatementJob` keeps.
	static List<RawRow> originals(GVRKUms result, boolean pending) {
		List<String> camt = pending ? result.camtNotBooked : result.camtBooked;
		if (!camt.isEmpty()) return camtOriginals(camt);
		return mt940Originals(result.getResultData().getProperty(pending ? RAW_UNBOOKED : RAW_BOOKED));
	}

	/// The rows of `lines`, each with its original amount. The raw statement pairs with the rows of hbci4java by their
	/// order, and each pair must agree on the booked amount and, in MT940, on the value date and the entry date. When the
	/// count differs or one pair does not agree, no row gets an original amount from the statement, because a wrong one is
	/// worse than none. A pending row that the bank sent without any date gets `today` as its booking date and is `undated`,
	/// so that the app can tell this day from one of the bank (issue #684). A booked row without a date fails.
	static void addRows(List<Object> rows, List<UmsLine> lines, boolean pending, List<RawRow> originals, LocalDate today) {
		boolean paired = originals != null && originals.size() == lines.size();
		for (int i = 0; paired && i < lines.size(); i++) paired = originals.get(i).pairs(lines.get(i));
		for (int i = 0; i < lines.size(); i++) {
			UmsLine l = lines.get(i);
			boolean undated = pending && paired && originals.get(i).undated();
			if (undated) l.bdate = date(today.toString());
			Map<String, Object> row = row(l, pending, paired ? originals.get(i).original() : null);
			if (undated) row.put("undated", true);
			rows.add(row);
		}
	}

	/// The result of the card statement DKKKU or HKKKU from its answer, which hbci4java keeps as raw data: the
	/// transactions of the card and its balance. A row that does not read fails this card and leaves the other
	/// accounts of the login.
	static Map<String, Object> card(String id, String from, HBCIJobResult statement, boolean incomplete, String currency) {
		if (incomplete) throw new Failure(null, "3040", "The bank sent only part of the transactions, so nothing of this account was stored.");
		if (!reads(statement)) return message("result", "account", id, "errors", List.of(problem(statement)));
		Properties data = statement.getResultData();
		boolean common = statement instanceof GVRKreditkartenUmsatzHK;
		Map<String, Object> result = message("result", "account", id, "balance", cardBalance(data, currency),
			"transactions", message("transactions", "from", from, "rows", cardRows(data, common)), "errors", List.of());
		diagnostic(cardSummary(data));
		return result;
	}

	/// What the bank test of the card statement records, as counts without any data of a row: the values of
	/// "finalized" of DKKKU or of "billed" of HKKKU, and whether the references of the rows are unique, which decides whether
	/// a reference can identify a row.
	static String cardSummary(Properties data) {
		Map<String, Integer> finalized = new java.util.TreeMap<>();
		List<String> references = new ArrayList<>();
		for (String row : cardRowKeys(data)) {
			String value = StringUtil.normalize(data.getProperty(row + ".finalized", data.getProperty(row + ".billed")));
			finalized.merge(value == null ? "none" : value.length() == 1 ? value.toUpperCase(java.util.Locale.ROOT) : "other", 1, Integer::sum);
			String reference = StringUtil.normalize(data.getProperty(row + ".reference"));
			if (reference != null) references.add(reference);
		}
		return "FinTSHelper: card statement finalized " + finalized + " references=" + references.size() + " distinct=" + new java.util.HashSet<>(references).size();
	}

	static final String CARD_ROW_UNREADABLE = "The bank sent a card transaction that does not read, so nothing of this card was stored.";

	/// The parts of the answer of a job in their order. hbci4java keeps the first part as "content" and part n as "content_n".
	static List<String> parts(Properties data) {
		java.util.SortedSet<Integer> parts = new java.util.TreeSet<>();
		for (String key : data.stringPropertyNames()) {
			Matcher m = CONTENT_PART.matcher(key);
			if (m.matches()) parts.add(m.group(1) == null ? 1 : Integer.parseInt(m.group(1)));
		}
		return parts.stream().map(n -> n == 1 ? "content" : "content_" + n).toList();
	}

	static final Pattern CONTENT_PART = Pattern.compile("content(?:_([0-9]+))?\\..*");

	/// The rows of all parts, in the order of the answer, of HKKKU (`common`) or of DKKKU.
	static List<Object> cardRows(Properties data, boolean common) {
		return cardRowKeys(data).stream().map(row -> (Object) (common ? commonCardRow(data, row) : cardRow(data, row))).toList();
	}

	/// The key of each row, such as "content_2.transactions_3", in the order of the answer.
	static List<String> cardRowKeys(Properties data) {
		List<String> rows = new ArrayList<>();
		for (String part : parts(data)) {
			for (int i = 0; data.getProperty(HBCIUtilsInternal.withCounter(part + ".transactions", i) + ".cardnumber") != null; i++) {
				rows.add(HBCIUtilsInternal.withCounter(part + ".transactions", i));
			}
		}
		return rows;
	}

	/// A row of DKKKU. The merchant text of a row is also its name, because the statement has no other field for the other
	/// party, and a pending row pairs with its booked version only by a name or an IBAN. A row that the bank marks with
	/// "finalized" N is not final, such as the reservation of a hotel, so it is pending.
	static Map<String, Object> cardRow(Properties data, String row) {
		return cardRow(data, row, signed(data.getProperty(row + ".value"), data.getProperty(row + ".creditdebit")), data.getProperty(row + ".currency"),
			signed(data.getProperty(row + ".originalvalue"), data.getProperty(row + ".originalcreditdebit")), data.getProperty(row + ".originalcurrency"),
			data.getProperty(row + ".purpose"), StringUtil.joinDescription(data.getProperty(row + ".purpose"), data.getProperty(row + ".location")),
			"N".equalsIgnoreCase(StringUtil.normalize(data.getProperty(row + ".finalized"))));
	}

	/// A row of HKKKU. Its name is the first description, and the merchant only without one, because a bank can put an
	/// invoice number there (hbci4j/hbci4java#165). The purpose holds the merchant and all descriptions. The mark "billed"
	/// says whether a bill of the card holds the row, and not whether the row is booked, so no row is pending.
	static Map<String, Object> commonCardRow(Properties data, String row) {
		String merchant = StringUtil.normalize(data.getProperty(row + ".merchant")), name = null, purpose = merchant;
		for (int i = 0; i < 4; i++) {
			String description = HBCIUtilsInternal.withCounter(row + ".description", i), text = StringUtil.normalize(data.getProperty(description + ".text"));
			if (name == null) name = text;
			purpose = StringUtil.joinDescription(purpose, StringUtil.joinDescription(text, data.getProperty(description + ".additional")));
		}
		return cardRow(data, row, signed(data.getProperty(row + ".booked.value"), data.getProperty(row + ".booked.CreditDebit")), data.getProperty(row + ".booked.curr"),
			signed(data.getProperty(row + ".original.value"), data.getProperty(row + ".original.CreditDebit")), data.getProperty(row + ".original.curr"),
			name != null ? name : merchant, purpose, false);
	}

	/// A row of a card statement. The original amount of a converted row keeps every decimal place, and one that does not
	/// read, or whose currency is no code of three letters, is left out, so it cannot fail the row.
	private static Map<String, Object> cardRow(Properties data, String row, BigDecimal amount, String currency, BigDecimal original, String originalCurrency,
			String name, String purpose, boolean pending) {
		String booked = cardDay(data.getProperty(row + ".bookingdate")), value = cardDay(data.getProperty(row + ".valuedate"));
		if (amount == null || (booked == null && value == null)) throw new Failure("unreadable", null, CARD_ROW_UNREADABLE);
		String code = StringUtil.normalize(originalCurrency);
		if (code != null) code = code.toUpperCase(java.util.Locale.ROOT);
		if (code == null || !code.matches("[A-Z]{3}")) original = null;
		return message("row", "booked", booked != null ? booked : value, "value", value, "amount", amount.toPlainString(),
			"currency", StringUtil.normalize(currency), "name", StringUtil.normalize(name), "purpose", purpose, "bookingText", "Kreditkartenzahlung",
			"originalAmount", original == null ? null : original.toPlainString(), "originalCurrency", original == null ? null : code, "pending", pending);
	}

	/// A day of a row, null when the bank sent none. A day that does not read fails the row.
	static String cardDay(String text) {
		String day = day(text);
		if (day == null && StringUtil.normalize(text) != null) throw new Failure("unreadable", null, CARD_ROW_UNREADABLE);
		return day;
	}

	/// A day of the raw data of hbci4java, which keeps dates as yyyy-mm-dd, or as the bank sent it, yyyymmdd. Null
	/// when it does not read.
	static String day(String text) {
		String day = StringUtil.normalize(text);
		if (day == null) return null;
		if (day.matches("[0-9]{8}")) day = day.substring(0, 4) + "-" + day.substring(4, 6) + "-" + day.substring(6);
		try {
			return java.time.LocalDate.parse(day).toString();
		} catch (java.time.format.DateTimeParseException e) {
			return null;
		}
	}

	/// An amount of the card statement, which may come with a sign and with a decimal comma, with the sign of its
	/// mark C or D. Null when it is missing or does not read. It keeps every decimal place.
	static BigDecimal signed(String value, String creditDebit) {
		String text = StringUtil.normalize(value);
		if (text == null) return null;
		BigDecimal amount;
		try {
			amount = new BigDecimal(StringUtil.normalizeDecimal(text));
		} catch (NumberFormatException e) {
			return null;
		}
		String mark = StringUtil.normalize(creditDebit);
		if ("D".equalsIgnoreCase(mark)) return amount.abs().negate();
		if ("C".equalsIgnoreCase(mark)) return amount.abs();
		return amount;
	}

	private static boolean hasCardBalance(Properties data) {
		return parts(data).stream().anyMatch(part -> data.getProperty(part + ".balance.value") != null);
	}

	/// The balance of the first part of the answer that has one, which is the amount that the user owes on the card
	/// when it is negative.
	static Map<String, Object> cardBalance(Properties data, String currency) {
		for (String part : parts(data)) {
			String prefix = part + ".balance.";
			if (data.getProperty(prefix + "value") == null) continue;
			BigDecimal amount = signed(data.getProperty(prefix + "value"), data.getProperty(prefix + "CreditDebit"));
			if (amount == null) {
				diagnostic("FinTSHelper: the balance of a card statement does not read, keeping its transactions");
				return null;
			}
			String curr = text(data.getProperty(prefix + "curr"));
			return message("balance", "amount", amount.toPlainString(), "currency", curr != null ? curr : present(currency) ? currency.trim() : "EUR",
				"date", day(data.getProperty(prefix + "date")));
		}
		return null;
	}

	static void run(Map<?, ?> command) throws IOException {
		String type = string(command, "type");
		useBankList(string(command, "bankList"));
		Properties props = new Properties();
		props.setProperty("log.loglevel.default", "3");
		if ("banks".equals(type)) {
			HBCIUtils.init(props, new Callback(command));
			try {
				send(banks());
			} finally {
				HBCIUtils.done();
			}
			return;
		}
		if (!"accounts".equals(type) && !"refresh".equals(type)) throw new IllegalArgumentException("unknown command " + type);
		props.setProperty("client.product.name", string(command, "product"));
		props.setProperty("client.product.version", string(command, "version"));
		props.setProperty("client.passport.PinTan.init", "1");
		props.setProperty("client.passport.PinTan.checkcert", "1");
		Callback callback = new Callback(command);
		try {
			SSLContext tls = SSLContext.getInstance("TLS");
			tls.init(null, new TrustManager[] {new MacTrust(callback)}, null);
			HttpsURLConnection.setDefaultSSLSocketFactory(tls.getSocketFactory());
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
		HBCIUtils.init(props, callback);
		try {
			callback.connect();
			String state = string(command, "state");
			Passport.State loaded = state == null ? null : Passport.deserialize(Base64.getDecoder().decode(state));
			Passport.loaded = loaded == null ? null : loaded.data();
			Passport.user = string(command, "user");
			callback.tanMedium = loaded == null ? null : loaded.tanMedium();
			while (!dialog(type, command, callback, Bank::new)) {
				diagnostic("FinTSHelper: starting a new dialog after a change of the TAN method or a canceled challenge for older transactions");
			}
		} finally {
			HBCIUtils.done();
		}
	}

	/// One dialog with the bank. It returns false when the user changed the TAN method during it, or canceled
	/// the challenge for older transactions, also when the bank answered the approval before the cancel came.
	/// The passport then keeps its data, with the new method, for the next dialog, which requests a new
	/// challenge, or asks for the last 90 days in place of the full history. `open` starts the dialog.
	static boolean dialog(String type, Map<?, ?> command, Callback callback, java.util.function.Function<Passport, Orders> open) throws IOException {
		Orders handle = null;
		Passport passport = new Passport();
		if ("accounts".equals(type)) passport.askAgain();
		try {
			passport.setHost(callback.host);
			passport.setPort(callback.port);
			passport.callback = callback;
			// hbci4java asks the callback (HAVE_ERROR) before an answer that does not read ends the dialog.
			HBCIUtils.setParam("client.errors.ignoreJobResultStoreErrors", "callback");
			// And before an error at the end of a dialog of the setup fails it.
			HBCIUtils.setParam("client.errors.ignoreDialogEndErrors", "callback");
			handle = open.apply(passport);
			loggedIn(type, command, callback, handle, passport);
			return true;
		} catch (RuntimeException e) {
			// A cancel for older transactions that crossed a refusal of the bank ends the dialog for one of 90 days.
			callback.takeSkip();
			if (!callback.restarts()) {
				if ("refresh".equals(type)) keepSystemID(command, passport);
				HBCIRetVal refusal = oneStepRefusal(passport, e);
				throw refusal != null ? noTanMethod(refusal, e) : e;
			}
			passport.endOpenDialog();
			Passport.loaded = passport.data();
			if (callback.switchTo != null) Passport.loaded.tanMethod = callback.switchTo;
			callback.restart();
			return false;
		} finally {
			try {
				if (handle != null) handle.close();
			} catch (RuntimeException e) {
				diagnostic("FinTSHelper: closing the dialog failed: " + e.getMessage());
			}
		}
	}

	/// Sends the state of a refresh that failed when the bank gave a new system ID in it, or else the bank sees a new device
	/// with each refresh that fails. hbci4java gets one when the bank no longer knows the old one (9391), and for an access
	/// without a state. Only the system ID changes: the bank parameters, the accounts, and the TAN method can come from a
	/// login that did not finish. "0" stands for a login without a system ID.
	private static void keepSystemID(Map<?, ?> command, Passport passport) throws IOException {
		String id = passport.getSysId(), stored = string(command, "state");
		if (!present(id) || "0".equals(id)) return;
		Passport.State before = stored == null ? null : Passport.deserialize(Base64.getDecoder().decode(stored));
		if (before != null && id.equals(before.data().sysId)) return;
		PassportData data = before == null ? passport.data() : before.data();
		data.sysId = id;
		if (before == null) {
			// hbci4java needs the bank parameters with a system ID. The next login asks for the rest again.
			if (data.bpd == null) return;
			data.upd = null;
			data.tanMethod = null;
			data.twostepMechs = new ArrayList<>();
		}
		send(message("state", "data", Base64.getEncoder().encodeToString(Passport.serialize(data, before == null ? null : before.tanMedium()))));
	}

	/// The rest of a dialog after `HBCIHandler` logged in: the accounts of the setup, or the refresh, and then
	/// the state. It fails at once when a dialog of the login carried the warning 3938, which hbci4java keeps to
	/// itself for the request of the TAN media, so that the setup lists no accounts of a blocked access.
	static void loggedIn(String type, Map<?, ?> command, Callback callback, Orders handle, Passport passport) throws IOException {
		passport.requireUnblocked();
		callback.withdrawApproval();
		callback.checkSwitch();
		passport.keepListedIBANs();
		Konto[] accounts = handle.accounts();
		for (Konto k : accounts) {
			// The access can list an account of a partner bank, whose BIC is another one. The BIC goes out beside the IBAN, so the
			// bank code in the IBAN comes first. The bank list leaves out the old bank code of an account whose bank merged into
			// the one of the access.
			String iban = electronic(k.iban);
			for (String code : new String[] {iban != null && iban.matches("DE[0-9]{20}") ? iban.substring(4, 12) : null, k.blz, passport.getBLZ()}) {
				BankInfo bank = present(code) ? HBCIUtils.getBankInfo(code) : null;
				if (!present(k.bic) && bank != null) k.bic = bank.getBic();
			}
		}
		if ("accounts".equals(type)) {
			List<Object> list = new ArrayList<>();
			for (Konto k : accounts) list.add(account(k));
			send(message("accounts", "accounts", list));
			if (!passport.healing || passport.answered) passport.endHealing(accounts);
		} else {
			refresh(handle, passport, accounts, (List<?>) command.get("accounts"), callback);
		}
		send(message("state", "data", Base64.getEncoder().encodeToString(passport.state(callback.tanMedium))));
	}

	/// The codes with which a bank refuses the one-step method 999 for a login: 9075 "Starke Kundenauthentifizierung
	/// notwendig" and 9955 "Ein-Schritt-TAN-Verfahren nicht zugelassen".
	static final Set<String> ONE_STEP_REFUSED = Set.of("9075", "9955");

	/// The answer with which the bank refused the one-step method for the login of a user whom it allows no other
	/// method, or null. Only such an answer means a missing TAN method: an error of another cause, such as a wrong
	/// PIN, a block, or a server that is not available, keeps its own code and text.
	static HBCIRetVal oneStepRefusal(HBCIPassport passport, Throwable e) {
		if (!withoutTanMethod(passport)) return null;
		Map<String, Object> failed = failure(e);
		String code = string(failed, "code");
		if (failed.get("kind") != null || code == null || URGENT.contains(code) && !"9955".equals(code)) return null;
		for (Throwable t : causes(e)) {
			if (!(t instanceof ProcessException p) || p.getMsgStatus() == null) continue;
			for (HBCIRetVal r : errors(p.getMsgStatus().globStatus, p.getMsgStatus().segStatus)) if (r.code != null && ONE_STEP_REFUSED.contains(r.code)) return r;
		}
		return null;
	}

	/// The failure of a run that the bank refused because the user has no TAN method, with the code and the text of
	/// the refusal, also when another error such as 9800 "Dialog abgebrochen" came first in the answer.
	static Failure noTanMethod(HBCIRetVal refusal, RuntimeException e) {
		Failure f = new Failure("noTANMethod", refusal.code, Out.withoutSecrets(refusal.text));
		f.initCause(e);
		return f;
	}

	/// The failed message for an error of the whole run: the first error code of the bank, a
	/// network error, or the message of the exception.
	static Map<String, Object> failure(Throwable e) {
		List<Throwable> all = causes(e);
		for (Throwable t : all) {
			if (t instanceof Failure f) return message("failed", "kind", f.kind, "code", f.code, "text", f.getMessage());
		}
		for (Throwable t : all) {
			if (!(t instanceof ProcessException p) || p.getMsgStatus() == null) continue;
			HBCIRetVal r = relevant(errors(p.getMsgStatus().globStatus, p.getMsgStatus().segStatus));
			if (r != null) return message("failed", "kind", kind(r.code, r.text), "code", r.code, "text", Out.withoutSecrets(r.text));
		}
		for (Throwable t : all) {
			if (t instanceof CertificateException c) return message("failed", "kind", "certificate", "text", Out.withoutSecrets(String.valueOf(c.getMessage())));
		}
		for (Throwable t : all) {
			if (t instanceof SSLHandshakeException) {
				return message("failed", "kind", "certificate", "text", "The certificate of the bank's server is not valid: " + Out.withoutSecrets(String.valueOf(t.getMessage())));
			}
		}
		for (Throwable t : all) {
			if (t instanceof IOException) return message("failed", "kind", "network", "text", Out.withoutSecrets(String.valueOf(t.getMessage())));
		}
		return message("failed", "text", Out.withoutSecrets(String.valueOf(e.getMessage())));
	}

	/// The exception, its causes, and the exceptions that hbci4java keeps in the status of a message, each one once: an error
	/// at the end of a dialog is in the status that it holds itself.
	static List<Throwable> causes(Throwable e) {
		Set<Throwable> all = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		List<Throwable> ordered = new ArrayList<>();
		addCauses(e, all, ordered);
		return ordered;
	}

	private static void addCauses(Throwable e, Set<Throwable> seen, List<Throwable> all) {
		for (Throwable t = e; t != null && seen.add(t); t = t.getCause()) {
			all.add(t);
			if (t instanceof ProcessException p && p.getMsgStatus() != null) {
				for (Exception x : p.getMsgStatus().getExceptions()) addCauses(x, seen, all);
			}
		}
	}

	static boolean canceled(Throwable e) {
		return Inbox.canceled && causes(e).stream().anyMatch(t -> t instanceof AbortedException);
	}

	public static void main(String[] args) {
		if (args.length > 0 && args[0].equals("--self-test")) {
			SelfTest.run(java.util.Arrays.copyOfRange(args, 1, args.length));
			return;
		}
		Passport.mayConnect = args.length > 0 && args[0].equals("--connect");
		// stdout carries only the protocol. hbci4java prints to System.out when it logs before its init.
		System.setOut(err);
		try {
			BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
			String line = in.readLine();
			if (line == null) return;
			Inbox.start(in);
			run((Map<?, ?>) Json.parse(line));
		} catch (Throwable e) {
			if (!canceled(e)) {
				diagnostic("FinTSHelper: " + e.getClass().getSimpleName() + ": " + e.getMessage());
				send(failure(e));
			}
		}
		out.flush();
		System.exit(0);
	}
}
