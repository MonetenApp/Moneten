// Reports what in the bank parameters of a recording can go wrong in a refresh (issue #661). It lets the helper build
// its orders for made-up accounts with these parameters, so a change of the helper changes the report. No order leaves:
// the handler of hbci4java opens no dialog.
//
// A report is information. The self-test fails only when it differs from the lines beside the recording. The parameters
// without a login can differ from the ones with a login, and a recording does not tell the server, so the report
// leaves out the rules of the helper for one server (`tanRules`).

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.structures.Konto;

final class Risks {
	/// The days of transactions that a normal refresh asks for.
	static final int DAYS = 90;

	/// The orders of a refresh for a balance or for transactions, with the names of their jobs in hbci4java.
	private static final Map<String, String> ORDERS = new LinkedHashMap<>();
	static {
		ORDERS.put("HKSAL", "SaldoReq");
		ORDERS.put("HKKAZ", "KUmsAll");
		ORDERS.put("HKCAZ", "KUmsAllCamt");
		ORDERS.put("DKKKU", "KreditkartenUmsatzDK");
		ORDERS.put("HKKKU", "KreditkartenUmsatzHK");
		ORDERS.put("HKKKS", "KreditkartenSaldoHK");
	}
	private static final Set<String> CARD_ORDERS = Set.of("DKKKU", "HKKKU", "HKKKS");
	private static final Pattern CAMT = Pattern.compile("camt\\.\\d{3}\\.\\d{3}\\.\\d{2}");

	private final FinTSHelper.Callback callback;
	private final FinTSHelper.Passport passport;
	private final FinTSHelper.Bank bank;
	/// The orders of ORDERS that the bank offers in a version that hbci4java knows.
	private final List<String> offered;

	private Risks(FinTSHelper.Callback callback, Properties parameters) {
		this.callback = callback;
		FinTSHelper.Passport.loaded = null;
		passport = new FinTSHelper.Passport();
		passport.setBPD(parameters);
		HBCIHandler handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport, true);
		bank = new FinTSHelper.Bank(handle, passport);
		offered = ORDERS.keySet().stream().filter(code -> handle.isSupported(ORDERS.get(code))).toList();
	}

	/// The report about the bank parameters `parameters`, as the lines beside a recording hold it.
	static List<String> lines(Properties parameters) {
		if (parameters.isEmpty()) return List.of("risks: unknown, because the dialog ended before its bank parameters");
		FinTSHelper.Callback callback = new FinTSHelper.Callback(FinTSHelper.message("refresh", "bankCode", "11111111", "user", "replay"));
		Replay.start(callback);
		try {
			List<String> found = new Risks(callback, parameters).found();
			return found.isEmpty() ? List.of("risks: none") : found.stream().map(risk -> "risk: " + risk).toList();
		} finally {
			HBCIUtils.done();
		}
	}

	private List<String> found() {
		List<String> found = new ArrayList<>();
		needsIBAN(found, "balance", "HKSAL");
		needsIBAN(found, "transactions", "HKKAZ", "HKCAZ");
		Map<String, List<String>> ranges = new TreeMap<>();
		// The helper takes another version of an order for an account without an IBAN, which can have another range.
		for (String code : offered) for (boolean withIBAN : new boolean[] {true, false}) {
			FinTSHelper.Jobs jobs = queued(withIBAN, code);
			HBCIJob job = jobs.card() != null ? jobs.card() : jobs.statements();
			if (job == null) continue;
			String first = FinTSHelper.offeredFrom(job, jobs.today());
			long days = first == null ? DAYS : ChronoUnit.DAYS.between(LocalDate.parse(first), jobs.today());
			if (days >= DAYS) continue;
			// An account that allows both orders can get its transactions through CAMT, with a range of its own.
			boolean camtFirst = code.equals("HKKAZ") && offered.contains("HKCAZ") && !bank.jobs(account(withIBAN, "HKKAZ", "HKCAZ")).contains(ORDERS.get(code));
			ranges.computeIfAbsent("only " + days + " days of transactions: " + code + " " + ((HBCIJobImpl<?>) job).getSegVersion(), text -> new ArrayList<>())
				.add(", for accounts " + (withIBAN ? "with" : "without") + " an IBAN" + (camtFirst ? " but without HKCAZ" : ""));
		}
		ranges.forEach((text, accounts) -> found.add(accounts.size() == 2 && !accounts.get(0).endsWith("HKCAZ") ? text : text + String.join("", accounts)));
		List<String> withTAN = offered.stream().filter(code -> passport.getPinTanInfo(code).equals("J")).toList();
		if (!withTAN.isEmpty()) found.add("a TAN for the balance or the transactions: " + String.join(", ", withTAN));
		String[] ofCards = offered.stream().filter(CARD_ORDERS::contains).toArray(String[]::new);
		if (ofCards.length > 0 && bank.jobs(account(false, ofCards)).contains(ORDERS.get("HKKKU"))) found.add("cards only through HKKKU");
		if (offered.contains("HKCAZ")) unreadableCAMT(found);
		new TreeMap<>(passport.getTwostepMechanisms()).keySet().forEach(method -> {
			passport.setCurrentTANMethod(method);
			Integer most = passport.getDecoupledMaxRefreshes();
			if (most != null) found.add("TAN method " + method + " allows " + most + " status requests for an approval, the first after "
				+ seconds(passport.getMinimumTimeBeforeFirstDecoupledRefresh()) + " and the next after " + seconds(passport.getMinimumTimeBeforeNextDecoupledRefresh()));
		});
		return found;
	}

	/// Adds the risk that an account without an IBAN gets no `data`, which the helper asks for with one of `orders`. The
	/// first of them has versions that take the national account number.
	private void needsIBAN(List<String> found, String data, String... orders) {
		String[] here = Arrays.stream(orders).filter(offered::contains).toArray(String[]::new);
		if (here.length == 0 || queued(false, here).unbuilt().isEmpty()) return;
		found.add("no " + data + " for an account without an IBAN: the bank offers no version of " + orders[0] + " up to " + FinTSHelper.LAST_NATIONAL_VERSION + " and forbids the national account number");
	}

	/// The order for CAMT asks for the newest version that hbci4java reads, or for its oldest one when the bank offers none.
	private void unreadableCAMT(List<String> found) {
		HBCIJobImpl<?> job = (HBCIJobImpl<?>) queued(true, "HKCAZ").statements();
		Properties allowed = job.getJobRestrictions();
		Set<String> formats = allowed.stringPropertyNames().stream().filter(name -> name.startsWith("suppformats")).map(allowed::getProperty).map(Risks::version)
			.collect(Collectors.toCollection(TreeSet::new));
		if (!formats.contains(version(job.getLowlevelParam(job.getName() + ".formats.suppformat")))) {
			found.add("the app reads no CAMT version that the bank offers: " + (formats.isEmpty() ? "none named" : String.join(", ", formats)));
		}
	}

	private static String version(String format) {
		Matcher version = CAMT.matcher(String.valueOf(format));
		return version.find() ? version.group() : String.valueOf(format);
	}

	private static String seconds(Integer seconds) {
		return seconds == null ? "an unknown time" : seconds + " s";
	}

	/// The jobs of the helper for the full history of an account that allows `orders`.
	private FinTSHelper.Jobs queued(boolean withIBAN, String... orders) {
		return FinTSHelper.queue(bank, account(withIBAN, orders), "replay", null, callback, 0);
	}

	private static Konto account(boolean withIBAN, String... orders) {
		Konto account = new Konto("DE", "12030000", "202051");
		account.curr = "EUR";
		account.allowedGVs = List.of(orders);
		if (withIBAN) {
			account.iban = MadeUpBank.IBAN;
			account.bic = "BYLADEM1001";
		}
		return account;
	}
}
