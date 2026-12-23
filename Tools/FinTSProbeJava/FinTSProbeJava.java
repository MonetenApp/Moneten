// FinTSProbeJava fetches the accounts, balances, transactions, and depot holdings of one bank access
// through hbci4java and prints what arrived. It is the probe for the bank tests of issue #11, and
// it replaced the Swift probe on HBCI4Swift (ADR 0014). It only reads: it sends no payment.
//
// Build and run it with scripts/fints-probe-java.sh:
//
//   FINTS_PRODUCT_ID=<registered product ID> scripts/fints-probe-java.sh \
//     --bank-code 12345678 --url https://bank.example/fints --user <login name> [--customer <ID>]
//     [--tan-method <code>] [--days 90] [--show-values] [--verbose] [--trace-sca]
//
// --trace-sca prints the debug lines of hbci4java about TAN methods, HKTAN, and strong customer
// authentication, and the codes of the bank, under the rules below.
//
// --anonymous reads the bank parameters without a login. It asks for no PIN and needs only a bank code of the bank
// directory, or an address:
//
//   FINTS_PRODUCT_ID=<registered product ID> scripts/fints-probe-java.sh --anonymous --bank-code 12345678
//     [--url https://bank.example/fints] [--record DIR]
//
// It prints the name of the bank, the version of its parameters, the versions of the orders that Moneten uses, and the
// TAN methods, and it ends with status 1 when the bank gives no parameters.
//
// --record DIR writes the dialog, with a login or without one, as test data into a new file in DIR, which must lie
// outside every git checkout. Anonymizer.java replaces every value that is not known to be safe, and Recorder.java keeps
// no raw message. With a login the probe then sends the orders of a refresh of the app. Read the complete file before you
// share it: docs/research/bank-access.md.
//
// --tan-for-orders marks balance and transactions (HKSAL, HKKAZ, HKCAZ) as "TAN required" in the
// bank parameters before the orders go out, so hbci4java adds HKTAN to them. Consorsbank marks them
// "N" in the synchronization but answers them with 9075 when they come without HKTAN. Holdings
// (HKWPD) work without HKTAN, and with it Consorsbank answers 9160.
//
// The PIN is read from the terminal without echo and is never printed, also not with --show-values.
// Every text that does not come from the probe itself goes through Out: bank messages, callback
// texts, log lines of hbci4java, and exception messages. Without --show-values:
// - return codes of the bank show with a fixed description of the probe, not with the text of the bank,
// - texts of the bank in callbacks (approval, TAN, institute messages) are left out,
// - in every other text, IBANs, runs of six or more digits, and amounts are masked.
// The output then has no amounts and no full account numbers. Names can only come from a text that
// hbci4java writes itself, so read the output once before you share it.
//
// The probe uses the passport of the app (FinTSHelper.Passport), which stays in memory, so the probe writes no file
// without --record.

import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.GV_Result.GVRKUms.UmsLine;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.GV_Result.GVRWPDepotList;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.callback.AbstractHBCICallback;
import org.kapott.hbci.dialog.DialogContext;
import org.kapott.hbci.dialog.HBCIDialogEnd;
import org.kapott.hbci.dialog.HBCIDialogInit;
import org.kapott.hbci.exceptions.ProcessException;
import org.kapott.hbci.manager.BankInfo;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIInstitute;
import org.kapott.hbci.manager.HBCIKernelImpl;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.status.HBCIMsgStatus;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.structures.Konto;

public class FinTSProbeJava {
	static final class Options {
		String bankCode = "", url = "", user = "", customer, tanMethod, record;
		int days = 90;
		boolean showValues, verbose, traceSCA, tanForOrders, anonymous;

		Options(String[] args) {
			for (int i = 0; i < args.length; i++) {
				String a = args[i];
				switch (a) {
					case "--bank-code" -> bankCode = value(args, ++i, a);
					case "--url" -> url = value(args, ++i, a);
					case "--user" -> user = value(args, ++i, a);
					case "--customer" -> customer = value(args, ++i, a);
					case "--tan-method" -> tanMethod = value(args, ++i, a);
					case "--days" -> {
						try { days = Integer.parseInt(value(args, ++i, a)); } catch (NumberFormatException e) { days = 0; }
						if (days <= 0) throw new IllegalArgumentException("--days needs a number above 0");
					}
					case "--show-values" -> showValues = true;
					case "--verbose" -> verbose = true;
					case "--trace-sca" -> traceSCA = true;
					case "--tan-for-orders" -> tanForOrders = true;
					case "--anonymous" -> anonymous = true;
					case "--record" -> record = value(args, ++i, a);
					default -> throw new IllegalArgumentException("unknown argument " + a);
				}
			}
			if (anonymous) {
				if (!user.isEmpty() || customer != null || tanMethod != null || tanForOrders) throw new IllegalArgumentException("--anonymous takes no login and sends no orders");
				completeFromDirectory();
			} else if (bankCode.isEmpty() || url.isEmpty() || user.isEmpty()) {
				throw new IllegalArgumentException("--bank-code, --url, and --user are required");
			}
			if (record != null && tanForOrders) throw new IllegalArgumentException("--record sends the orders of the app, so it takes no --tan-for-orders");
			if (!url.regionMatches(true, 0, "https://", 0, 8) || URI.create(url).getHost() == null) throw new IllegalArgumentException("--url must be an https address with a host");
		}

		/// Takes the address of a bank code, or the bank code of an address, from the bank directory: the one of hbci4java
		/// with the corrections of the project.
		private void completeFromDirectory() {
			if (bankCode.isEmpty() && url.isEmpty()) throw new IllegalArgumentException("--anonymous needs --bank-code or --url");
			if (!bankCode.isEmpty() && !url.isEmpty()) return;
			Map<String, BankInfo> directory = directory();
			if (url.isEmpty()) {
				BankInfo bank = directory.get(bankCode);
				if (bank == null || !present(bank.getPinTanAddress())) throw new IllegalArgumentException("the bank directory has no FinTS address for this bank code: add --url");
				url = bank.getPinTanAddress();
				return;
			}
			bankCode = directory.entrySet().stream().filter(e -> url.equalsIgnoreCase(e.getValue().getPinTanAddress())).map(Map.Entry::getKey).findFirst()
				.orElseThrow(() -> new IllegalArgumentException("the bank directory has no bank with this address: add --bank-code"));
		}

		private static Map<String, BankInfo> directory() {
			Properties list = new Properties();
			try (Reader jar = new InputStreamReader(HBCIUtils.class.getClassLoader().getResourceAsStream("blz.properties"), StandardCharsets.UTF_8);
				Reader corrections = Files.newBufferedReader(Path.of("BankData/corrections.properties"))) {
				list.load(jar);
				list.load(corrections);
			} catch (IOException e) {
				throw new IllegalStateException("the bank directory does not read: run scripts/fints-probe-java.sh, or give --bank-code and --url", e);
			}
			Map<String, BankInfo> directory = new TreeMap<>();
			for (String code : list.stringPropertyNames()) directory.put(code, BankInfo.parse(list.getProperty(code)));
			return directory;
		}

		/// hbci4java takes the host with the path and the query, and the port on its own.
		String hostAndPath() {
			URI uri = URI.create(url);
			String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
			return uri.getHost() + path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
		}

		int port() {
			int port = URI.create(url).getPort();
			return port > 0 ? port : 443;
		}

		static String value(String[] args, int i, String name) {
			if (i >= args.length) throw new IllegalArgumentException(name + " needs a value");
			return args[i];
		}
	}

	/// Answers the questions of hbci4java, through `prompt` when the user has to. It never prints the PIN or a
	/// message segment, because a PIN/TAN message carries the PIN in its signature.
	static final class Callback extends AbstractHBCICallback {
		final Options options;
		final String pin;
		/// Shows a question in the terminal and returns the typed line, or null.
		final UnaryOperator<String> prompt;
		/// The recorder of --record, or null.
		final Recorder recorder;
		/// The first answer of the bank, which carries the bank parameters of an anonymous dialog. It stays in memory.
		String firstAnswer;

		Callback(Options options, String pin, UnaryOperator<String> prompt, Recorder recorder) {
			this.options = options;
			this.pin = pin;
			this.prompt = prompt;
			this.recorder = recorder;
		}

		static final Pattern SCA_LINE = Pattern.compile(
			"(?i)sca|hktan|hitan|3076|3920|3955|0030|9075|tan method|tanmethod|secmech|dialog init|template|decoupled|onestep|two-?step|process|Meldung der Bank");

		@Override
		public void log(String msg, int level, Date date, StackTraceElement trace) {
			if (msg == null) return;
			boolean segments = Out.hasSegments(msg);
			if (options.traceSCA && level >= 3 && level <= 4) {
				if (!segments && SCA_LINE.matcher(msg).find()) System.out.println("[trace] " + Out.bank(msg));
				return;
			}
			// `refusal` says why an anonymous dialog failed.
			if (level > (options.verbose ? 3 : options.anonymous ? 0 : 2)) return;
			System.out.println("[" + (level <= 1 ? "error" : level == 2 ? "warning" : "info") + "] "
				+ (segments ? "(message content left out)" : Out.bank(msg)));
		}

		@Override
		public void callback(HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
			switch (reason) {
				case NEED_PT_PIN -> set(retData, pin);
				case NEED_BLZ -> set(retData, options.bankCode);
				case NEED_USERID -> set(retData, options.anonymous ? ANONYMOUS : options.user);
				case NEED_CUSTOMERID -> set(retData, options.anonymous ? ANONYMOUS : options.customer != null ? options.customer : options.user);
				case NEED_COUNTRY -> set(retData, "DE");
				case NEED_HOST -> set(retData, options.hostAndPath());
				case NEED_PORT -> set(retData, String.valueOf(options.port()));
				case NEED_FILTER -> set(retData, "Base64");
				case NEED_CONNECTION, CLOSE_CONNECTION -> { }
				case NEED_PT_SECMECH -> set(retData, chooseTanMethod(retData.toString()));
				case NEED_PT_TANMEDIA -> {
					String media = retData.toString();
					System.out.println("TAN media of the bank: " + (media.isEmpty() ? "-" : media.split("\\|").length));
					set(retData, media.isEmpty() ? "" : media.split("\\|")[0]);
				}
				case NEED_PT_DECOUPLED -> {
					System.out.println("Bank: " + Out.callbackText(msg, "Confirm the request in your banking app."));
					System.out.println("Waiting for the confirmation in the app …");
				}
				case NEED_PT_DECOUPLED_RETRY -> System.out.println("   still waiting (next check in " + retData + " s)");
				case NEED_PT_TAN -> {
					System.out.println("Bank: " + Out.callbackText(msg, "The bank asks for a TAN."));
					String tan = prompt.apply("TAN: ");
					if (tan == null || tan.isEmpty()) throw new IllegalStateException("no TAN entered");
					Out.secret(tan);
					if (recorder != null) recorder.forbid(tan);
					set(retData, tan);
				}
				case NEED_PT_PHOTOTAN, NEED_PT_QRTAN ->
					throw new IllegalStateException("the bank sent a photoTAN or QR code. This probe cannot show it. Use the app of the bank.");
				case HAVE_INST_MSG -> System.out.println("Bank message: " + Out.callbackText(msg, "received"));
				default -> {
					if (options.verbose) System.out.println("[info] callback " + reason + " not handled: " + Out.callbackText(msg, "-"));
				}
			}
		}

		@Override
		public void status(HBCIPassport passport, int statusTag, Object[] o) {
			if (recorder != null) recorder.status(statusTag, o);
			if (options.anonymous && firstAnswer == null && statusTag == STATUS_MSG_RAW_RECV_ENCRYPTED) firstAnswer = o[0].toString();
		}

		String chooseTanMethod(String offered) {
			System.out.println("TAN methods of the bank:");
			List<String> ids = new ArrayList<>();
			for (String token : offered.split("\\|")) {
				int colon = token.indexOf(':');
				String id = colon < 0 ? token : token.substring(0, colon);
				ids.add(id);
				System.out.println("  " + Out.masked(id) + "  " + (colon < 0 ? "" : Out.masked(token.substring(colon + 1))));
			}
			if (options.tanMethod != null) return options.tanMethod;
			if (ids.size() == 1) return ids.get(0);
			String choice = prompt.apply("TAN method: ");
			if (choice == null || choice.isEmpty()) throw new IllegalStateException("no TAN method chosen");
			return choice.trim();
		}

		static void set(StringBuffer buffer, String value) {
			buffer.replace(0, buffer.length(), value);
		}
	}

	/// "DE89370400440532013000" becomes "DE89…00".
	static String masked(String text) {
		if (text == null) return "-";
		if (text.length() <= 6) return "…";
		return text.substring(0, 4) + "…" + text.substring(text.length() - 2);
	}

	static String day(Date date) {
		return date == null ? "-" : new SimpleDateFormat("yyyy-MM-dd").format(date);
	}

	static boolean present(String s) {
		return s != null && !s.isBlank();
	}

	static void summarize(List<UmsLine> lines, boolean showValues) {
		java.util.function.Function<Predicate<UmsLine>, Long> count = p -> lines.stream().filter(p).count();
		List<Date> dates = lines.stream().map(l -> l.bdate).filter(Objects::nonNull).sorted().toList();
		System.out.println("    transactions: " + lines.size() + ", " + day(dates.isEmpty() ? null : dates.get(0)) + " to "
			+ day(dates.isEmpty() ? null : dates.get(dates.size() - 1)));
		System.out.println("    with name " + count.apply(l -> l.other != null && present(l.other.name))
			+ ", IBAN " + count.apply(l -> l.other != null && present(l.other.iban))
			+ ", BIC " + count.apply(l -> l.other != null && present(l.other.bic))
			+ ", purpose " + count.apply(l -> l.usage != null && l.usage.stream().anyMatch(FinTSProbeJava::present))
			+ ", value date " + count.apply(l -> l.valuta != null));
		System.out.println("    with booking text " + count.apply(l -> present(l.text))
			+ ", end-to-end ID " + count.apply(l -> present(l.endToEndId) && !"NOTPROVIDED".equals(l.endToEndId))
			+ ", mandate " + count.apply(l -> present(l.mandateId))
			+ ", creditor ID " + count.apply(l -> l.other != null && present(l.other.creditorid))
			+ ", cancellations " + count.apply(l -> l.isStorno));
		System.out.println("    currencies: " + lines.stream().map(l -> l.value == null ? null : l.value.getCurr())
			.filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new)));
		if (!showValues) return;
		for (UmsLine l : lines.subList(0, Math.min(5, lines.size()))) {
			System.out.println(Out.masked("      " + day(l.bdate) + "  " + l.value + "  " + (l.other == null ? "" : l.other.name)
				+ "  " + (l.usage == null ? "" : String.join(" ", l.usage))));
		}
	}

	static final List<String> ORDER_CODES = List.of("HKSAL", "HKKAZ", "HKCAZ", "HKWPD");
	static final List<String> FORCED_CODES = List.of("HKSAL", "HKKAZ", "HKCAZ");

	/// The "needtan" flags of the PIN/TAN parameters for the orders of the probe. With `force`, sets
	/// the flags of balance and transactions to "J".
	static String needTan(HBCIPassport passport, boolean force) {
		Properties bpd = passport.getBPD();
		List<String> flags = new ArrayList<>();
		for (String key : bpd.stringPropertyNames()) {
			if (!key.contains(".ParPinTan.PinTanGV") || !key.endsWith(".segcode")) continue;
			String code = bpd.getProperty(key);
			if (!ORDER_CODES.contains(code)) continue;
			String flagKey = key.substring(0, key.length() - "segcode".length()) + "needtan";
			if (force && FORCED_CODES.contains(code)) bpd.setProperty(flagKey, "J");
			flags.add(code + "=" + bpd.getProperty(flagKey));
		}
		flags = new ArrayList<>(new TreeSet<>(flags));
		return flags.isEmpty() ? "none listed" : String.join(", ", flags);
	}

	/// The orders of the probe for an account: every one that the bank allows, with CAMT in place of MT940.
	static List<String> jobs(List<String> allowed) {
		List<String> jobs = new ArrayList<>();
		if (allowed.contains("HKSAL")) jobs.add("SaldoReq");
		if (allowed.contains("HKCAZ")) jobs.add("KUmsAllCamt");
		else if (allowed.contains("HKKAZ")) jobs.add("KUmsAll");
		if (allowed.contains("HKWPD")) jobs.add("WPDepotList");
		return jobs;
	}

	static void printProblem(HBCIJobResult result) {
		List<String> messages = new ArrayList<>();
		for (HBCIRetVal r : result.getJobStatus().getRetVals()) messages.add(Out.showValues ? Out.withoutSecrets(r.code + " " + r.text) : Out.code(r.code));
		for (HBCIRetVal r : result.getGlobStatus().getRetVals()) messages.add(Out.showValues ? Out.withoutSecrets(r.code + " " + r.text) : Out.code(r.code));
		System.out.println("      bank: " + (messages.isEmpty() ? "no message" : String.join("; ", messages)));
	}

	/// The user and customer ID of an anonymous dialog in FinTS.
	static final String ANONYMOUS = "9999999999";

	/// Runs one dialog, and returns whether an anonymous one brought the bank parameters.
	static boolean run(Options options) throws Exception {
		String product = System.getenv("FINTS_PRODUCT_ID");
		if (product == null || product.isEmpty()) {
			throw new IllegalArgumentException("set FINTS_PRODUCT_ID to the product ID from the FinTS registration");
		}
		Out.showValues = options.showValues;
		Path records = options.record == null ? null : Recorder.folder(options.record);
		Recorder recorder = records == null ? null : new Recorder();
		String pin = "";
		UnaryOperator<String> prompt = question -> null;
		if (options.anonymous) {
			// Only a person may start the probe (issue #668). System.console also needs a terminal for the output, which may go to
			// a file here, so this tests the input alone.
			boolean terminal = new ProcessBuilder("/bin/test", "-t", "0").inheritIO().start().waitFor() == 0;
			if (!terminal) throw new IllegalStateException("run the probe in a terminal: only a person may start it, so it opened no connection");
		} else {
			Console console = System.console();
			if (console == null) throw new IllegalStateException("run the probe in a terminal");
			char[] pinChars = console.readPassword("PIN: ");
			if (pinChars == null || pinChars.length == 0) throw new IllegalStateException("no PIN entered");
			pin = new String(pinChars);
			Out.secret(pin);
			prompt = question -> console.readLine("%s", question);
		}
		FinTSHelper.Passport.mayConnect = true;
		try {
			if (options.anonymous) return anonymous(options, product, recorder) != null;
			login(options, product, pin, prompt, recorder);
			return true;
		} finally {
			// Also after a failed dialog, whose answers are the ones to look at.
			if (recorder != null) record(recorder, records, options, product, pin);
		}
	}

	static void record(Recorder recorder, Path folder, Options options, String product, String pin) {
		for (String value : Arrays.asList(product, pin, options.user, options.customer, options.bankCode)) recorder.forbid(value);
		try {
			Path file = recorder.save(folder, options.anonymous ? "anonymous" : "login");
			System.out.println(file == null ? "Nothing to record: no message left the probe."
				: "Recorded " + recorder.messages().size() + " messages in " + file + "\nRead the complete file before you share it.");
		} catch (IOException | IllegalStateException | IllegalArgumentException e) {
			System.out.println("FinTSProbeJava: no recording: " + e.getMessage());
		}
	}

	static Properties settings(Options options, String product) {
		Out.secret(product);
		Properties props = new Properties();
		// Our registration. Without it hbci4java would send its own test number.
		props.setProperty("client.product.name", product);
		props.setProperty("client.product.version", "0.0.1");
		props.setProperty("client.passport.default", "PinTan");
		props.setProperty("client.passport.PinTan.init", "1");
		props.setProperty("log.loglevel.default", options.traceSCA ? "4" : options.verbose ? "3" : "2");
		return props;
	}

	/// The segments of the bank parameters that announce the versions of an order.
	static final Map<String, String> ORDERS = new LinkedHashMap<>();
	static {
		ORDERS.put("HISALS", "balance (HKSAL)");
		ORDERS.put("HIKAZS", "transactions, MT940 (HKKAZ)");
		ORDERS.put("HICAZS", "transactions, CAMT (HKCAZ)");
		ORDERS.put("DIKKUS", "card statement (DKKKU)");
		ORDERS.put("HIKKUS", "card statement (HKKKU)");
		ORDERS.put("HIKKSS", "card balance (HKKKS)");
		ORDERS.put("HIWPDS", "holdings (HKWPD)");
		ORDERS.put("HIEKAS", "account statements (HKEKA)");
		ORDERS.put("HIEKPS", "account statements, PDF (HKEKP)");
		ORDERS.put("HIVPPS", "verification of payee (HKVPP)");
		ORDERS.put("HITANS", "TAN (HKTAN)");
		ORDERS.put("HITABS", "TAN media (HKTAB)");
	}

	/// Reads the bank parameters in an anonymous dialog and prints them. HBCIHandler does the same before each first
	/// login, but it keeps a refusal to itself, so the steps of HBCIInstitute.fetchBPD are here. It returns them, or null
	/// when the bank gave none.
	static Properties anonymous(Options options, String product, Recorder recorder) {
		Callback callback = new Callback(options, "", question -> null, recorder);
		HBCIUtils.init(settings(options, product), callback);
		try {
			FinTSHelper.Passport passport = new FinTSHelper.Passport();
			HBCIKernelImpl kernel = new HBCIKernelImpl(null, HBCIVersion.HBCI_300.getId());
			// Its constructor gives the kernel and the passport the parent that they need without an HBCIHandler.
			new HBCIInstitute(kernel, passport, true);
			DialogContext dialog = DialogContext.create(kernel, passport);
			dialog.setAnonymous(true);
			HBCIMsgStatus status = new HBCIDialogInit().execute(dialog);
			if (!status.isOK()) throw new ProcessException("the anonymous dialog failed", status);
			Properties parameters = new Properties();
			for (String key : status.getData().stringPropertyNames()) {
				if (key.startsWith("BPD.")) parameters.setProperty(key.substring(4), status.getData().getProperty(key));
			}
			try {
				new HBCIDialogEnd(HBCIDialogEnd.Flag.ACCEPT_ERROR).execute(dialog);
			} catch (RuntimeException e) {
				// The parameters are here, and the bank ends an idle dialog itself.
			}
			if (parameters.isEmpty()) {
				System.out.println("The bank took the anonymous dialog but sent no bank parameters.");
				return null;
			}
			passport.setBPD(parameters);
			printParameters(passport, Anonymizer.parse(callback.firstAnswer).flat());
			return parameters;
		} catch (RuntimeException e) {
			System.out.println(refusal(e));
			return null;
		} finally {
			HBCIUtils.done();
		}
	}

	static void printParameters(FinTSHelper.Passport passport, List<List<List<String>>> answer) {
		System.out.println("Bank: " + Out.masked(passport.getInstName()));
		System.out.println("Bank parameters: version " + passport.getBPDVersion());
		System.out.println("Versions of the orders:");
		ORDERS.forEach((code, name) -> {
			// From the answer itself, because hbci4java leaves out a version that it does not know.
			TreeSet<Integer> versions = versions(answer, code);
			System.out.println("  " + name + ": " + (versions.isEmpty() ? "not offered" : versions.stream().map(String::valueOf).collect(Collectors.joining(", "))));
		});
		System.out.println("TAN methods:" + (passport.getTwostepMechanisms().isEmpty() ? " none listed" : ""));
		new TreeMap<>(passport.getTwostepMechanisms()).forEach((id, method) -> System.out.println(Out.masked("  " + id + "  " + method.getProperty("name", "-")
			+ "  (" + method.getProperty("zkamethod_name", method.getProperty("id", "-")) + ", HKTAN " + method.getProperty("segversion") + ")")));
	}

	/// The versions of the parameter segment `code` in the answer. A segment without a number as its version is left out.
	static TreeSet<Integer> versions(List<List<List<String>>> answer, String code) {
		return answer.stream().filter(s -> Anonymizer.Message.code(s).equals(code)).map(Anonymizer.Message::version).filter(v -> v.matches("\\d{1,4}")).map(Integer::valueOf)
			.collect(Collectors.toCollection(TreeSet::new));
	}

	static final Pattern HTTP_STATUS = Pattern.compile("HTTP response code: (\\d{3})");

	/// Why the bank gave no parameters.
	static String refusal(RuntimeException e) {
		List<Throwable> causes = FinTSHelper.causes(e);
		List<String> codes = causes.stream().filter(t -> t instanceof ProcessException p && p.getMsgStatus() != null).map(t -> ((ProcessException) t).getMsgStatus())
			.flatMap(s -> FinTSHelper.errors(s.globStatus, s.segStatus).stream()).map(r -> r.code).distinct().toList();
		if (codes.contains("9078")) return "The bank does not know the product ID (9078). Check FINTS_PRODUCT_ID. A new registration can take days to reach each bank.";
		if (!codes.isEmpty()) return "The bank refuses the anonymous dialog: " + String.join("; ", codes.stream().map(Out::code).toList());
		for (Throwable t : causes) {
			Matcher status = HTTP_STATUS.matcher(String.valueOf(t.getMessage()));
			if (status.find()) return "The server answered with the HTTP status " + status.group(1) + " and not with FinTS. The address may be wrong, or the bank takes no anonymous dialog.";
			// HttpURLConnection reports 404 and 410 this way, with the address as its text.
			if (t instanceof java.io.FileNotFoundException) return "The server has nothing at this address (HTTP status 404 or 410).";
		}
		String kind = String.valueOf(FinTSHelper.failure(e).get("kind")), text = Out.bank(String.valueOf(FinTSHelper.failure(e).get("text")));
		return switch (kind) {
			case "network" -> "Nothing answered at the address of the bank: " + text;
			case "certificate" -> "The certificate of the server is not valid, so nothing was sent: " + text;
			// The error of hbci4java quotes the answer, which can hold the request with the product ID, also in Base64.
			default -> "The answer of the server does not read as FinTS.";
		};
	}

	/// The dialog with a login: accounts, balances, transactions, and holdings.
	static void login(Options options, String product, String pin, UnaryOperator<String> prompt, Recorder recorder) throws Exception {
		HBCIUtils.init(settings(options, product), new Callback(options, pin, prompt, recorder));

		// The passport of the app, which stays in memory. With the one of hbci4java, which writes a file, the login sends other
		// messages, so a replay through the helper would not match.
		FinTSHelper.Passport passport = null;
		HBCIHandler handle = null;
		try {
			System.out.println("1. Opening the dialog (TAN methods, synchronization, account information)");
			passport = new FinTSHelper.Passport();
			// The rules of the app for a bank whose parameters are wrong, so that a replay through the helper sends the same orders.
			passport.appliesTanRules = recorder != null;
			handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport);
			System.out.println("   bank: " + passport.getInstName() + ", BPD " + passport.getBPDVersion() + ", UPD " + passport.getUPDVersion());

			Konto[] accounts = passport.getAccounts();
			System.out.println("2. " + (accounts == null ? 0 : accounts.length) + " accounts");
			if (accounts == null) return;
			String from = LocalDate.now().minusDays(options.days).toString();
			BankInfo bank = HBCIUtils.getBankInfo(options.bankCode);

			if (recorder != null) recorder.forbid(passport.getSysId());
			FinTSHelper.Bank orders = new FinTSHelper.Bank(handle, passport);
			record Jobs(Konto account, HBCIJob balance, HBCIJob statements, boolean camt, HBCIJob depot, HBCIJob card) { }
			List<Jobs> all = new ArrayList<>();
			for (Konto account : accounts) {
				List<String> allowed = account.allowedGVs == null ? List.of() : new ArrayList<String>(account.allowedGVs);
				Collections.sort(allowed);
				System.out.println("  " + masked(account.iban != null ? account.iban : account.number) + "  " + account.curr
					+ "  type " + (account.acctype == null ? "-" : account.acctype) + "  orders " + allowed.size());
				System.out.println("    allowed: " + String.join(", ", allowed));
				boolean bicFromDirectory = account.bic == null && bank != null && present(bank.getBic());
				System.out.println("    IBAN " + (account.iban == null ? "missing" : "yes") + ", BIC "
					+ (account.bic != null ? "yes" : bicFromDirectory ? "missing, taken from the bank directory of hbci4java" : "missing"));
				if (bicFromDirectory) account.bic = bank.getBic();

				if (recorder != null) for (String value : Arrays.asList(account.iban, account.number, account.name, account.name2)) recorder.forbid(value);

				HBCIJob balance = null, statements = null, depot = null, card = null;
				boolean camt = allowed.contains("HKCAZ");
				for (String name : recorder != null ? orders.jobs(account) : jobs(allowed)) {
					HBCIJob job = orders.newJob(name, account);
					FinTSHelper.prepare(job, name, account, from, LocalDate.now());
					job.addToQueue();
					switch (name) {
						case "SaldoReq", "KreditkartenSaldoHK" -> balance = job;
						case "WPDepotList" -> depot = job;
						case "KreditkartenUmsatzDK", "KreditkartenUmsatzHK" -> card = job;
						default -> statements = job;
					}
				}
				all.add(new Jobs(account, balance, statements, camt, depot, card));
			}

			System.out.println("   TAN required per bank parameters: " + needTan(passport, false));
			if (options.tanForOrders) System.out.println("   after --tan-for-orders: " + needTan(passport, true));
			System.out.println("3. Fetching balances, transactions, and holdings");
			HBCIExecStatus status = handle.execute();
			if (!status.isOK()) System.out.println("   the dialog reported problems:\n" + Out.bank(status.getErrorString()));

			for (Jobs jobs : all) {
				Konto account = jobs.account();
				System.out.println("  " + masked(account.iban != null ? account.iban : account.number));
				if (jobs.balance() != null) {
					GVRSaldoReq result = (GVRSaldoReq) jobs.balance().getJobResult();
					Map<String, Object> read = FinTSHelper.balance(result);
					if (read != null) {
						System.out.println("    balance: " + (options.showValues ? read.get("amount") + " " : "") + read.get("currency") + ", " + read.get("date"));
					} else {
						System.out.println("    balance: not available");
						printProblem(result);
					}
				}
				if (jobs.statements() != null) {
					GVRKUms result = (GVRKUms) jobs.statements().getJobResult();
					if (result.isOK()) {
						System.out.println("    format: " + (jobs.camt() ? "CAMT" : "MT940"));
						summarize(result.getFlatData(), options.showValues);
					} else {
						System.out.println("    transactions: not available (" + (jobs.camt() ? "CAMT" : "MT940") + ")");
						printProblem(result);
					}
				}
				if (jobs.depot() != null) {
					GVRWPDepotList result = (GVRWPDepotList) jobs.depot().getJobResult();
					if (result.isOK()) {
						List<GVRWPDepotList.Entry.Gattung> positions = new ArrayList<>();
						for (GVRWPDepotList.Entry e : result.getEntries()) Collections.addAll(positions, e.getEntries());
						System.out.println("    holdings: " + positions.size() + " positions, with ISIN "
							+ positions.stream().filter(p -> present(p.isin)).count() + ", WKN "
							+ positions.stream().filter(p -> present(p.wkn)).count() + ", name "
							+ positions.stream().filter(p -> present(p.name)).count() + ", price "
							+ positions.stream().filter(p -> p.price != null).count() + ", quantity "
							+ positions.stream().filter(p -> p.saldo != null).count() + ", value "
							+ positions.stream().filter(p -> p.depotwert != null).count());
						if (options.showValues) {
							for (GVRWPDepotList.Entry.Gattung p : positions) {
								System.out.println(Out.masked("      " + p.isin + "  " + p.name + "  " + p.saldo + "  " + p.depotwert));
							}
						}
					} else {
						System.out.println("    holdings: not available");
						printProblem(result);
					}
				}
				if (jobs.card() != null) {
					HBCIJobResult result = jobs.card().getJobResult();
					System.out.println("    card statement: " + (result.isOK() ? FinTSHelper.cardRowKeys(result.getResultData()).size() + " transactions" : "not available"));
					if (!result.isOK()) printProblem(result);
				}
				if (jobs.balance() == null && jobs.statements() == null && jobs.depot() == null && jobs.card() == null) {
					System.out.println("    no balance, transaction, or holdings order allowed for this account");
				}
			}
		} finally {
			try {
				if (handle != null) handle.close();
			} catch (RuntimeException e) {
				System.out.println("FinTSProbeJava: closing the dialog failed: " + Out.bank(e.getMessage()));
			} finally {
				HBCIUtils.done();
			}
		}
	}

	public static void main(String[] args) throws Exception {
		if (args.length > 0 && args[0].equals("--self-test")) {
			ProbeSelfTest.run(Path.of(args[1]));
			return;
		}
		try {
			if (!run(new Options(args))) System.exit(1);
		} catch (IllegalArgumentException e) {
			System.out.println("FinTSProbeJava: " + Out.bank(e.getMessage()) + "\nSee the comment at the top of Tools/FinTSProbeJava/FinTSProbeJava.java.");
			System.exit(2);
		} catch (Exception e) {
			Throwable root = e;
			while (root.getCause() != null && root.getCause() != root) root = root.getCause();
			System.out.println("FinTSProbeJava: " + Out.bank(e.getMessage()) + (root != e ? " (" + Out.bank(root.getMessage()) + ")" : ""));
			System.exit(1);
		}
	}
}
