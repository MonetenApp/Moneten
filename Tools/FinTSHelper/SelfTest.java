// The checks of FinTSHelper that need no bank: java -cp … FinTSHelper --self-test. CI runs them.

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TimeZone;

import javax.net.ssl.SSLHandshakeException;

import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.parsers.ISEPAParser;
import org.kapott.hbci.GV.parsers.SEPAParserFactory;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.GV_Result.GVRWPDepotList;
import org.kapott.hbci.GV_Result.GVRKUms.UmsLine;
import org.kapott.hbci.GV_Result.GVRKreditkartenUmsatzDK;
import org.kapott.hbci.dialog.DialogContext;
import org.kapott.hbci.dialog.DialogEvent;
import org.kapott.hbci.exceptions.HBCI_Exception;
import org.kapott.hbci.exceptions.ProcessException;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.passport.storage.PassportData;
import org.kapott.hbci.sepa.SepaVersion;
import org.kapott.hbci.status.HBCIDialogStatus;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.status.HBCIMsgStatus;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.structures.BigDecimalValue;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Saldo;
import org.kapott.hbci.structures.Value;

final class SelfTest {
	static final List<String> failures = new ArrayList<>();
	static int checks;

	static void expect(String name, Object actual, Object expected) {
		checks++;
		if (!String.valueOf(expected).equals(String.valueOf(actual))) failures.add(name + "\n  expected " + expected + "\n  got      " + actual);
	}

	static UmsLine line(String booked, String value, String amount, String... usage) {
		UmsLine l = new UmsLine();
		l.bdate = FinTSHelper.date(booked);
		l.valuta = FinTSHelper.date(value);
		l.value = new Value(new BigDecimal(amount), "EUR");
		l.usage = new ArrayList<>(List.of(usage));
		l.other = new Konto();
		return l;
	}

	/// The purpose lines, the original amount, and the deviating party of a row (tasks 1.16 and 1.18), with made-up data.
	static void purposeLines() {
		List<String> joined = new ArrayList<>();
		for (List<String> lines : List.of(List.of("Abschlagszahlung Strom Kund", "ennummer 4711"), List.of("Abschlagszahlung Strom Kundennummer", "4711"),
			List.of("Miete November", "Wohnung 3"), List.of("Abschlagszahlung Strom Kundenn", "ummer 4711"), List.of("Rechnung vom Elektromeister", "Musterstadt Nr 17"),
			List.of("Miete November ", "", "Wohnung 3"), List.of("Miete November", "\u00A0 ", "Wohnung 3"), List.of("Miete\u00A0November\u00A0", "Wohnung 3"))) {
			joined.add(FinTSHelper.joinMt940(lines));
		}
		expect("MT940 purpose lines: a full line of 27 or 35 characters joins without a space, other lines and a new word with one",
			String.join(" | ", joined), "Abschlagszahlung Strom Kundennummer 4711 | Abschlagszahlung Strom Kundennummer4711 | Miete November Wohnung 3"
				+ " | Abschlagszahlung Strom Kundenn ummer 4711 | Rechnung vom Elektromeister Musterstadt Nr 17 | Miete November Wohnung 3"
				+ " | Miete November Wohnung 3 | Miete\u00A0November\u00A0Wohnung 3");
		List<String> tagged = new ArrayList<>();
		for (List<String> lines : List.of(List.of("EREF+RE-2026-1001", "SVWZ+Abschlag Strom Kundenn", "ummer 4711"), List.of("EREF+RE-2026-10", "01", "SVWZ+Abschlag", "November"),
			List.of("SVWZ", "+Miete November"))) {
			Map<String, Object> row = FinTSHelper.row(line("2026-11-03", "2026-11-03", "-80", lines.toArray(new String[0])), false, null);
			tagged.add(row.get("endToEnd") + " / " + row.get("purpose"));
		}
		expect("MT940 tags read from the lines without a character, and the purpose with its spaces: a reference and a tag that a line end cuts read whole",
			String.join(" | ", tagged), "RE-2026-1001 / Abschlag Strom Kundennummer 4711 | RE-2026-1001 / Abschlag November | null / Miete November");
		earlierReading();
		String full = "x".repeat(133) + "Kundenn";
		expect("CAMT purpose lines: outer and repeated spaces go, and only a line of 140 characters joins without a space",
			FinTSHelper.joinCamt(List.of(" Miete  November ", "", "Wohnung 3")) + " | " + FinTSHelper.joinCamt(List.of(full, "ummer 4711"))
				+ " | " + FinTSHelper.joinCamt(List.of("Abschlag Strom Kund", "ennummer 4711")) + " | " + FinTSHelper.joinCamt(List.of(" " + full + " ", " ummer 4711 "))
				+ " | " + FinTSHelper.joinCamt(List.of("Miete\u00A0\u00A0November\u00A0", "Wohnung 3")),
			"Miete November Wohnung 3 | " + "x".repeat(133) + "Kundennummer 4711 | Abschlag Strom Kund ennummer 4711 | " + "x".repeat(133) + "Kundennummer 4711"
				+ " | Miete November Wohnung 3");

		UmsLine abroad = line("2026-11-09", "2026-11-09", "-46.12", "Coffee Shop New York", "/OCMT/USD50,00/");
		UmsLine both = line("2026-11-09", "2026-11-09", "-46.12", "Coffee Shop New York", "/OCMT/USD50,00//CHGS/EUR1,50/");
		UmsLine kuwait = line("2026-11-09", "2026-11-09", "-3.69", "Laden Kuwait", "/OCMT/KWD1,234/");
		UmsLine extra = line("2026-11-09", "2026-11-09", "-46.00", "Laden", "/OCMT/USD50,00/ extra");
		List<String> originals = new ArrayList<>();
		for (UmsLine l : List.of(abroad, both, kuwait, extra)) {
			// The original amount of :61: in its raw supplementary details wins over the one of the purpose.
			Map<String, Object> row = FinTSHelper.row(l, false, l == both ? new String[] { "51", "USD" } : null);
			originals.add(row.get("originalAmount") + " " + row.get("originalCurrency") + " " + row.get("purpose"));
		}
		List<String> unreadable = new ArrayList<>();
		for (String tag : List.of("/OCMT/USD50.99/", "/OCMT/US150,00/", "/OCMT/USD50,00x/", "/OCMT/USD/", "/OCMT/usd50,00")) {
			Map<String, Object> row = FinTSHelper.row(line("2026-11-09", "2026-11-09", "-46.12", "Laden", tag), false, null);
			unreadable.add(row.get("originalAmount") + " " + row.get("originalCurrency"));
		}
		expect("original amount of a slash tag that does not read in full, or whose currency is no code, is left out", String.join(" | ", unreadable),
			"null null | null null | null null | null null | 50.00 USD");
		expect("original amount of a line of slash tags, which stays in the purpose, of :61:, which wins, with three decimals, and in a line with more text",
			String.join(" | ", originals), "50.00 USD Coffee Shop New York /OCMT/USD50,00/ | 51 USD Coffee Shop New York /OCMT/USD50,00//CHGS/EUR1,50/"
				+ " | 1.234 KWD Laden Kuwait /OCMT/KWD1,234/ | null null Laden /OCMT/USD50,00/ extra");

		statementOriginals();

		UmsLine debit = line("2026-11-03", "2026-11-03", "-19.90", "SVWZ+Buch 4711", "ABWA+Max Beispiel", "ABWE+Buchhandlung Beisp", "iel");
		UmsLine credit = line("2026-11-03", "2026-11-03", "25.00", "SVWZ+Geschenk", "ABWA+Erika Mustermann", "ABWE+Max Beispiel");
		UmsLine camtCredit = line("2026-11-03", "2026-11-03", "25.00", "Geschenk");
		camtCredit.isCamt = true;
		camtCredit.other.name = "Zahlungsdienst Muster GmbH";
		camtCredit.other.name2 = "Erika Mustermann";
		List<String> parties = new ArrayList<>();
		for (UmsLine l : List.of(debit, credit, camtCredit, line("2026-11-03", "2026-11-03", "-1", "Kiosk"))) {
			Map<String, Object> row = FinTSHelper.row(l, false, null);
			parties.add(row.get("deviatingParty") + " / " + row.get("purpose"));
		}
		expect("deviating party: ABWE+ of a debit, ABWA+ of a credit, the ultimate party of CAMT, and none", String.join(" | ", parties),
			"Buchhandlung Beispiel / Buch 4711 | Erika Mustermann / Geschenk | Erika Mustermann / Geschenk | null / Kiosk");
	}

	/// The original amounts of the raw statements, through the real jobs: the supplementary details of :61: in MT940, also
	/// after a bank reference, and the instructed amounts of CAMT, which hbci4java reads only for a return.
	static void statementOriginals() {
		GVRKUms mt940 = statements(String.join("\r\n",
			":20:STARTUMS", ":25:12030000/0000202051", ":28C:00000/001", ":60F:C261101EUR1000,00",
			":61:2611021102D46,12NMSCNONREF//BANKREF", "/OCMT/USD50,00/", ":86:106?00KARTENZAHLUNG?20Coffee Shop New York?32Coffee Shop",
			":61:2611021102D46,12NMSCNONREF", "/OCMT/USD50.99/", ":86:106?00KARTENZAHLUNG?20Laden?32Laden",
			":61:2611021102D46,12NMSCNONREF", ":86:106?00KARTENZAHLUNG?20Laden?21/OCMT/USD49,00/?32Laden",
			":61:2611021102D46,12NMSCNONREF", "/OCMT/USD51,00/", ":86:106?00KARTENZAHLUNG?20Laden?21/OCMT/USD49,00/?32Laden",
			":61:2611021102D3,69NMSCNONREF", ":86:106?00KARTENZAHLUNG?20Laden Kuwait?21/OCMT/KWD1,234/?32Laden",
			":62F:C261102EUR800,00", "-") + "\r\n");
		expect("original amount of :61: from the raw text through the real MT940 job: after a bank reference, not from a token that reads in part, "
			+ "of the purpose without one, of :61: before the purpose, and with three decimals in the purpose, which hbci4java does not parse", originals(mt940), "50.00 USD | null | 49.00 USD | 51.00 USD | 1.234 KWD");

		// Only an LF ends this :61:, so hbci4java and the raw text may find other rows. The rows of hbci4java must get
		// their own original amount or none: -10 EUR 11 USD, -30 EUR 33 USD, never 22 USD.
		GVRKUms mixed = statements(":20:STARTUMS\r\n:25:12030000/0000202051\r\n:28C:00000/001\r\n:60F:C261101EUR1000,00"
			+ "\r\n:61:2611021102D10,00NMSCNONREF\r\n/OCMT/USD11,00/\r\n:86:106?00KARTENZAHLUNG?20Laden?32Laden"
			+ "\n:61:2611021102D20,00NMSCNONREF\n/OCMT/USD22,00/\n:86:106?00KARTENZAHLUNG?20Laden?32Laden"
			+ "\r\n-:61:2611021102D30,00NMSCNONREF\r\n/OCMT/USD33,00/\r\n:86:106?00KARTENZAHLUNG?20Laden?32Laden"
			+ "\r\n:62F:C261102EUR940,00\r\n-\r\n");
		List<String> wrong = new ArrayList<>();
		for (Object o : (List<?>) ((Map<?, ?>) FinTSHelper.result("1", null, TODAY, null, mixed, false).get("transactions")).get("rows")) {
			Map<?, ?> row = (Map<?, ?>) o;
			Object original = row.get("originalAmount");
			String expected = Map.of("-10", "11.00", "-20", "22.00", "-30", "33.00").get(String.valueOf(row.get("amount")));
			if (original != null && !original.equals(expected)) wrong.add(row.get("amount") + " " + original);
		}
		expect("statement whose :61: ends with LF only: each row of hbci4java gets its own original amount or none", wrong, "[]");

		String two = String.join("\r\n", ":20:STARTUMS", ":25:12030000/0000202051", ":28C:00000/001", ":60F:C261101EUR1000,00",
			":61:2611021102D10,00NMSCNONREF", "/OCMT/USD11,00/", ":86:106?00KARTENZAHLUNG?20Laden?32Laden",
			":61:2611021102RC30,00NMSCNONREF", "/OCMT/USD33,00/", ":86:106?00KARTENZAHLUNG?20Laden?32Laden", ":62F:C261102EUR960,00", "-") + "\r\n";
		expect("raw text and rows of hbci4java that agree pair, also on a reversal of a credit", originals(statements(two)), "11.00 USD | 33.00 USD");
		GVRKUms otherAmounts = statements(two);
		otherAmounts.storeResult(FinTSHelper.RAW_BOOKED, two.replace("RC30,00", "RC31,00"));
		GVRKUms otherDay = statements(two);
		otherDay.storeResult(FinTSHelper.RAW_BOOKED, two.replace(":61:2611021102D10", ":61:2611031103D10"));
		GVRKUms extra = statements(two);
		extra.storeResult(FinTSHelper.RAW_BOOKED, two.replace(":62F:", ":61:2611021102D5,00NMSCNONREF\r\n/OCMT/USD6,00/\r\n:62F:"));
		expect("raw text with the same count but another amount, with another day, and with one more :61: pairs no original amount on any row",
			originals(otherAmounts) + " / " + originals(otherDay) + " / " + originals(extra), "null | null / null | null / null | null");

		GVRKUms pending = statements(String.join("\r\n", ":20:STARTUMS", ":25:12030000/0000202051", ":28C:00000/001", ":60F:C261101EUR1000,00",
			":62F:C261101EUR1000,00", "-") + "\r\n", "\r\n:20:STARTUMS\r\n:25:12030000/0000202051\r\n:28C:1/1\r\n:34F:EURD0,\r\n:13D:2611141200+0100"
			+ "\r\n:61:2611141114D10,00NMSCNONREF\r\n/OCMT/USD11,00/\r\n:86:106?00KARTENZAHLUNG?20Laden?32Laden\r\n:90D:1EUR10,00\r\n:90C:0EUR0,\r\n-\r\n");
		Map<?, ?> pendingRow = (Map<?, ?>) ((List<?>) ((Map<?, ?>) FinTSHelper.result("1", null, TODAY, null, pending, false).get("transactions")).get("rows")).get(0);
		expect("pending MT942 row through the real MT940 job gets the original amount of its :61:",
			pendingRow.get("pending") + " " + pendingRow.get("originalAmount") + " " + pendingRow.get("originalCurrency"), "true 11.00 USD");

		String usd50 = "<AmtDtls><InstdAmt><Amt Ccy=\"USD\">50.00</Amt></InstdAmt></AmtDtls>";
		GVRKUms camt = camtStatements(List.of(camtReport(
			camtEntry("70.00", "<AmtDtls><InstdAmt><Amt Ccy=\"USD\">77.00</Amt></InstdAmt></AmtDtls>", "<TxDtls>" + usd50 + "</TxDtls>"),
			camtEntry("46.12", "", "<TxDtls>" + usd50 + "</TxDtls>"),
			camtEntry("92.24", "", "<TxDtls>" + usd50 + "</TxDtls><TxDtls>" + usd50 + "</TxDtls>"),
			camtEntry("10.00", "", ""),
			camtEntry("46.12", "", "<TxDtls><AmtDtls><InstdAmt><Amt Ccy=\"USD\">50.00oops</Amt></InstdAmt></AmtDtls></TxDtls>"),
			camtEntry("92.24", "", "<TxDtls>" + usd50 + "</TxDtls><TxDtls><AmtDtls><InstdAmt><Amt Ccy=\"CHF\">50.00</Amt></InstdAmt></AmtDtls></TxDtls>"),
			camtEntry("46.12", "", "<TxDtls><AmtDtls><InstdAmt><Amt Ccy=\"US1\">50.00</Amt></InstdAmt></AmtDtls></TxDtls>"),
			camtEntry("46.12", "", "<TxDtls>" + usd50 + "</TxDtls><TxDtls></TxDtls>"))), null);
		expect("original amount of CAMT through the real job: of the entry, of one detail, the sum of two, none of an entry without transactions, "
			+ "not one that reads in part, not one of two currencies, not a currency that is no code, not when a detail lacks one",
			originals(camt), "77.00 USD | 50.00 USD | 100.00 USD | null | null | null | null | null");
		expect("a CAMT document that does not read gives no original amounts", FinTSHelper.camtOriginals(List.of("<Document")) == null, true);
	}

	static String camtReport(String... entries) {
		return """
			<?xml version="1.0" encoding="UTF-8"?>
			<Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.052.001.08">
			<BkToCstmrAcctRpt>
			<GrpHdr><MsgId>M1</MsgId><CreDtTm>2026-11-09T10:00:00</CreDtTm></GrpHdr>
			<Rpt>
			<Id>R1</Id>
			<Acct><Id><IBAN>DE02120300000000202051</IBAN></Id><Ccy>EUR</Ccy></Acct>
			<Bal><Tp><CdOrPrtry><Cd>PRCD</Cd></CdOrPrtry></Tp><Amt Ccy="EUR">500.00</Amt><CdtDbtInd>CRDT</CdtDbtInd><Dt><Dt>2026-11-08</Dt></Dt></Bal>
			%s
			</Rpt>
			</BkToCstmrAcctRpt>
			</Document>
			""".formatted(String.join("\n", entries));
	}

	/// A debit of `amount` euros with an `AmtDtls` of the entry and the transactions `details`, or with no details at all.
	static String camtEntry(String amount, String own, String details) {
		return "<Ntry><Amt Ccy=\"EUR\">" + amount + "</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts><BookgDt><Dt>2026-11-09</Dt></BookgDt>"
			+ "<ValDt><Dt>2026-11-09</Dt></ValDt>" + own + "<NtryDtls>" + details + "</NtryDtls></Ntry>";
	}

	/// The original amounts of the rows of `result`, as the helper sends them.
	static String originals(GVRKUms result) {
		List<String> all = new ArrayList<>();
		for (Object o : (List<?>) ((Map<?, ?>) FinTSHelper.result("1", null, TODAY, null, result, false).get("transactions")).get("rows")) {
			Map<?, ?> row = (Map<?, ?>) o;
			all.add(row.get("originalAmount") == null ? "null" : row.get("originalAmount") + " " + row.get("originalCurrency"));
		}
		return String.join(" | ", all);
	}

	/// How the helper before the joining rule read the purpose lines: the tags from the lines joined without a character, the
	/// first value of a tag winning, and a purpose without tags as the trimmed lines joined with a space. A copy of that
	/// code, as the reference for the identity of stored rows.
	static String[] earlier(List<String> usage) {
		List<String> lines = usage.stream().filter(FinTSHelper::present).toList();
		String joined = String.join("", lines);
		Map<String, String> tags = new java.util.LinkedHashMap<>();
		java.util.regex.Matcher m = FinTSHelper.SEPA_TAG.matcher(joined);
		int start = -1;
		String tag = null;
		while (m.find()) {
			if (tag != null) tags.putIfAbsent(tag, joined.substring(start, m.start()).trim());
			tag = m.group(1);
			start = m.end();
		}
		if (tag != null) tags.putIfAbsent(tag, joined.substring(start).trim());
		String purpose = tags.isEmpty() ? String.join(" ", lines.stream().map(String::trim).toList()) : tags.getOrDefault("SVWZ", "");
		String endToEnd = FinTSHelper.text(tags.get("EREF"));
		if ("NOTPROVIDED".equals(endToEnd)) endToEnd = null;
		if (!FinTSHelper.present(purpose) && endToEnd != null) purpose = endToEnd;
		return new String[] { purpose.replaceAll("\\s", ""), endToEnd, FinTSHelper.text(tags.get("MREF")), FinTSHelper.text(tags.get("CRED")) };
	}

	/// Every cut of made-up purposes into lines, as MT940 and as CAMT, reads the references as the helper before did, and
	/// the same purpose apart from white space, which the identity of a transaction leaves out.
	static void earlierReading() {
		List<String> samples = List.of("EREF+RE-2026-1001 MREF+M-4711 CRED+DE98ZZZ09999999999 SVWZ+Abschlagszahlung Strom Kundennummer 4711",
			"SVWZ+Miete November Wohnung 3 ABWE+Hausverwaltung Beispiel", "Abschlagszahlung Strom Kundennummer 4711 Zählernummer 12345",
			"EREF+NOTPROVIDED KREF+K-77 SVWZ+Rechnung 1001 vom 12.11.2026 IBAN+DE02120300000000202051 BIC+BYLADEM1001",
			"Coffee Shop New York/OCMT/USD50,00/", "EREF+A B C SVWZ+Kunde  Nr  7 EREF+ZWEI", "EREF+INV-2026-0042");
		int cuts = 0;
		List<String> differences = new ArrayList<>();
		for (String sample : samples) {
			for (int width = 3; width <= 40; width++) {
				List<String> lines = new ArrayList<>();
				for (int i = 0; i < sample.length(); i += width) lines.add(sample.substring(i, Math.min(sample.length(), i + width)));
				for (boolean camt : new boolean[] { false, true }) {
					UmsLine l = line("2026-11-03", "2026-11-03", "-80", lines.toArray(new String[0]));
					l.isCamt = camt;
					Map<String, Object> row = FinTSHelper.row(l, false, null);
					String[] now = { String.valueOf(row.get("purpose")).replaceAll("\\s", ""), (String) row.get("endToEnd"), (String) row.get("mandate"), (String) row.get("creditor") };
					if (!java.util.Arrays.equals(now, earlier(lines))) differences.add((camt ? "CAMT " : "MT940 ") + lines + " " + java.util.Arrays.toString(now));
					cuts++;
				}
			}
		}
		expect("every cut of " + cuts + " reads the references and the purpose apart from spaces as the helper before", differences, "[]");
	}

	/// The day of a refresh in the checks, which is not the one of the clock.
	static final java.time.LocalDate TODAY = java.time.LocalDate.of(2026, 11, 15);

	/// The lines that Tests/FinTSTests/helper-lines.jsonl holds, which FinTSConnectorTests decodes.
	static final List<String> fixture = new ArrayList<>();

	/// `args` holds the path of the fixture. A difference writes the new lines there and fails, so
	/// that the change shows in git and the Swift tests read what the helper sends today.
	/// hbci4java reads its version from the manifest of its jar, and the state of an access notes it, so that an update reads
	/// the bank parameters again. A jar without its manifest would give every version the same name.
	static void pinnedVersion() {
		String pinned;
		try (java.util.stream.Stream<String> lock = java.nio.file.Files.lines(java.nio.file.Path.of("Tools/FinTSProbeJava/dependencies.lock"))) {
			pinned = lock.filter(l -> l.contains(":hbci4j-core:")).map(l -> l.split("[: ]")[2]).findFirst().orElse("no version");
		} catch (IOException e) {
			pinned = e.toString();
		}
		expect("hbci4java names the version of the lock file", org.kapott.hbci.manager.HBCIUtils.version(), pinned);
	}

	static void run(String... args) {
		// hbci4java logs to System.out; the report of the checks goes to stdout alone.
		PrintStream report = System.out;
		System.setOut(System.err);
		expect("JSON round trip",
			FinTSHelper.Json.write(FinTSHelper.Json.parse("{\"a\":\"x\\\"y\\\\\\n\\u00fc\",\"b\":[1,true,null,-2.5],\"c\":{}}")),
			"{\"a\":\"x\\\"y\\\\\\nü\",\"b\":[1,true,null,-2.5],\"c\":{}}");
		pinnedVersion();

		// The bank cuts the tagged text every 27 characters, also inside a value.
		UmsLine mt940 = line("2026-11-02", "2026-10-30", "-23.80", "EREF+RE-2026-1001 MREF+M-47", "11 CRED+DE98ZZZ09999999999 ", "SVWZ+Rechnung 1001");
		mt940.other.name = "Stadtwerke Musterstadt";
		mt940.other.iban = "DE02120300000000202051";
		mt940.other.bic = "BYLADEM1001";
		mt940.text = "FOLGELASTSCHRIFT";
		expect("MT940 row with tagged purpose", FinTSHelper.Json.write(FinTSHelper.row(mt940, false, null)),
			"{\"type\":\"row\",\"booked\":\"2026-11-02\",\"value\":\"2026-10-30\",\"amount\":\"-23.8\",\"currency\":\"EUR\","
				+ "\"name\":\"Stadtwerke Musterstadt\",\"iban\":\"DE02120300000000202051\",\"bic\":\"BYLADEM1001\",\"purpose\":\"Rechnung 1001\","
				+ "\"endToEnd\":\"RE-2026-1001\",\"mandate\":\"M-4711\",\"creditor\":\"DE98ZZZ09999999999\",\"bookingText\":\"FOLGELASTSCHRIFT\",\"pending\":false}");

		UmsLine camt = line("2026-11-09", "2026-11-09", "-46.12", "Kartenzahlung", "New York");
		camt.isCamt = true;
		camt.endToEndId = "SW-778899";
		camt.mandateId = "M-1";
		camt.other.name = "Coffee Shop";
		camt.other.creditorid = "DE98ZZZ09999999998";
		expect("CAMT row, pending", FinTSHelper.Json.write(FinTSHelper.row(camt, true, null)),
			"{\"type\":\"row\",\"booked\":\"2026-11-09\",\"value\":\"2026-11-09\",\"amount\":\"-46.12\",\"currency\":\"EUR\",\"name\":\"Coffee Shop\","
				+ "\"purpose\":\"Kartenzahlung New York\",\"endToEnd\":\"SW-778899\",\"mandate\":\"M-1\",\"creditor\":\"DE98ZZZ09999999998\",\"pending\":true}");

		purposeLines();

		UmsLine referenceOnly = line("2026-11-03", "2026-11-03", "120", "EREF+INV-2026-0042");
		expect("end-to-end reference as purpose", FinTSHelper.row(referenceOnly, false, null).get("purpose"), "INV-2026-0042");
		UmsLine placeholder = line("2026-11-03", "2026-11-03", "120");
		placeholder.endToEndId = "NOTPROVIDED";
		expect("placeholder reference", FinTSHelper.row(placeholder, false, null).get("purpose") + "|" + FinTSHelper.row(placeholder, false, null).get("endToEnd"), "|null");

		Konto plain = new Konto(), sub = new Konto(), withIBAN = new Konto();
		plain.number = "9";
		sub.number = "9";
		sub.subnumber = "01";
		withIBAN.number = "202051";
		withIBAN.iban = "DE02120300000000202051";
		Konto[] accounts = {withIBAN, sub, plain};
		expect("account by number", found(accounts, "9") == plain, true);
		expect("account by number and subnumber", found(accounts, "9/01") == sub, true);
		expect("account by IBAN", found(accounts, "DE02 1203 0000 0000 2020 51") == withIBAN, true);
		expect("unknown subnumber", found(accounts, "9/02"), null);
		accountsByIBAN();

		TimeZone zone = TimeZone.getDefault();
		for (String id : new String[] {"Pacific/Kiritimati", "Pacific/Pago_Pago", "Europe/Berlin"}) {
			TimeZone.setDefault(TimeZone.getTimeZone(id));
			expect("day in " + id, FinTSHelper.day(FinTSHelper.date("2026-11-09")), "2026-11-09");
		}
		TimeZone.setDefault(zone);

		expect("plain HTTP refused", refusal(() -> FinTSHelper.https("http://bank.example/fints")), "unsupported: The bank offers no encrypted FinTS address.");
		expect("address without host refused", refusal(() -> FinTSHelper.https("https:///fints")), "unsupported: The bank offers no encrypted FinTS address.");
		expect("HTTPS accepted", FinTSHelper.https("https://bank.example/fints").getHost(), "bank.example");

		SavingsBanksSelfTest.run();
		IngSelfTest.run();
		CommerzbankGroupSelfTest.run();
		DeutscheBankGroupSelfTest.run();
		PendingDatesSelfTest.run();

		Out.secret("geheim42");
		expect("PIN masked", Out.bank("PIN geheim42 sent"), "PIN ••• sent");
		expect("the rest of an answer that hbci4java cannot read is left out", Out.bank("HIUPD:7:6:3+202051::280:12030000++erika77+1+EUR+Erika Mustermann'HNHBS:3:1+1'"), "(message content left out)");
		expect("a segment without account data is left out too", Out.bank("Rest: HNHBS:3:1+1'"), "(message content left out)");
		expect("the code of an order is no segment", Out.bank("FinTSHelper: account without jobs: type=1 allowed=HKUEB"), "FinTSHelper: account without jobs: type=1 allowed=HKUEB");
		expect("text of the bank left out", Out.bank("Fehler 9942:PIN falsch, Konto DE02120300000000202051"), "Fehler 9942 PIN wrong");

		PassportData data = new PassportData();
		data.blz = "12030000";
		data.sysId = "SYS-1";
		data.bpd = new Properties();
		data.bpd.setProperty("BPD.Params.KInfo", "x");
		data.twostepMechs = new ArrayList<>(List.of("921"));
		try {
			FinTSHelper.Passport.State back = FinTSHelper.Passport.deserialize(FinTSHelper.Passport.serialize(data, "Karte 1"));
			expect("passport round trip", back.data().blz + " " + back.data().sysId + " " + back.data().bpd + " " + back.data().twostepMechs + " " + back.tanMedium(),
				"12030000 SYS-1 {BPD.Params.KInfo=x} [921] Karte 1");
			ByteArrayOutputStream earlier = new ByteArrayOutputStream();
			try (ObjectOutputStream o = new ObjectOutputStream(earlier)) {
				o.writeObject(data);
			}
			FinTSHelper.Passport.State withoutMedium = FinTSHelper.Passport.deserialize(earlier.toByteArray());
			expect("state without a TAN medium", withoutMedium.data().sysId + " " + withoutMedium.tanMedium(), "SYS-1 null");
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ObjectOutputStream o = new ObjectOutputStream(bytes)) {
				o.writeObject(new java.util.Date(0));
			}
			expect("foreign class in the state refused", FinTSHelper.Passport.deserialize(bytes.toByteArray()), null);

			// More parameters than a bank sends, under the limits of the filter.
			PassportData large = new PassportData();
			large.bpd = new Properties();
			large.upd = new Properties();
			for (int i = 0; i < 20_000; i++) large.bpd.setProperty("Params_" + i + ".SegHead.code", "HIKAZS" + i);
			for (int i = 0; i < 5_000; i++) large.upd.setProperty("KInfo_" + i + ".KTV.number", String.valueOf(1_000_000 + i));
			FinTSHelper.Passport.State largeBack = FinTSHelper.Passport.deserialize(FinTSHelper.Passport.serialize(large, null));
			expect("large state read", largeBack == null ? null : largeBack.data().bpd.size() + " " + largeBack.data().upd.size(), "20000 5000");
			List<Object> deep = new ArrayList<>();
			for (int i = 0; i < 30; i++) deep = new ArrayList<>(List.of(deep));
			@SuppressWarnings("unchecked")
			List<String> deepMechs = (List<String>) (Object) deep;
			data.twostepMechs = deepMechs;
			expect("state nested too deep refused", FinTSHelper.Passport.deserialize(FinTSHelper.Passport.serialize(data, null)), null);
			data.twostepMechs = new ArrayList<>(Collections.nCopies(200_000, "921"));
			expect("state with a too long list refused", FinTSHelper.Passport.deserialize(FinTSHelper.Passport.serialize(data, null)), null);
		} catch (Exception e) {
			failures.add("passport: " + e);
		}

		expect("TAN medium asked once in a run", medium(null, "Handy|Karte 1", "Handy|Karte 1"), "Karte 1 Karte 1, asked 1");
		expect("TAN medium of the last refresh", medium("Handy", "Handy|Karte 1"), "Handy, asked 0");
		expect("TAN medium that the bank no longer offers", medium("Alte Karte", "Handy|Karte 1"), "Karte 1, asked 1");
		expect("login name of the command replaces the stored one", restoredLogin("vrk12345678", "vrk12345678", "VRK12345678"), "VRK12345678 VRK12345678");
		expect("customer ID of its own stays", restoredLogin("vrk12345678", "4711", "VRK12345678"), "VRK12345678 4711");
		expect("stored login name without one in the command", restoredLogin("erika77", "erika77", null), "erika77 erika77");
		expect("customer ID that differs from the user ID only in case stays", restoredLogin("erika77", "ERIKA77", "erika77"), "erika77 ERIKA77");
		expect("customer ID that is the same VR-Kennung on a server of Atruvia follows",
			restoredLogin("fints2.atruvia.de/cgi-bin/hbciservlet", "vrk12345678", "VRK 12345678", "VRK12345678"), "VRK12345678 VRK12345678");
		expect("customer ID that is the same VR-Kennung of apoBank follows",
			restoredLogin("fints.apobank.de/FinTs30PinTanHttpGate", "vrk12345678", "Vrk12345678", "VRK12345678"), "VRK12345678 VRK12345678");
		expect("customer ID with a no-break space and an em space is the same VR-Kennung",
			restoredLogin("fints2.atruvia.de/cgi-bin/hbciservlet", "vrk12345678", "VRK\u00A0123\u20034\u00A05678", "VRK12345678"), "VRK12345678 VRK12345678");
		expect("customer ID in another case on another server stays", restoredLogin("VRK12345678", "vrk12345678", "VRK12345678"), "VRK12345678 vrk12345678");
		expect("alias in another case on a server of Atruvia stays",
			restoredLogin("fints2.atruvia.de/cgi-bin/hbciservlet", "vrkonto1", "VRKONTO1", "vrkonto1"), "vrkonto1 VRKONTO1");
		expect("login name of 17 digits of a savings bank goes as 16 digits, and the customer ID that was the user ID follows",
			restoredLogin("banking-hs6.s-fints-pt-hs.de/fints30", "12345678901234567", "12345678901234567", "1234567890123456"), "1234567890123456 1234567890123456");
		expect("customer ID of its own at a savings bank stays",
			restoredLogin("banking-hs6.s-fints-pt-hs.de/fints30", "12345678901234567", "4711", "1234567890123456"), "1234567890123456 4711");
		expect("TAN medium without a list asked once in a run", medium(null, "", ""), "Karte 1 Karte 1, asked 1");
		expect("TAN medium without a list from the last refresh", medium("Karte 1", ""), "Karte 1, asked 0");
		expect("empty TAN medium without a list from the last refresh", medium("", ""), ", asked 0");

		try {
			X509Certificate selfSigned = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(
				"MIIBbjCCARSgAwIBAgIUZLBNL2oHyVE4uWYcY2AsrJoRs1wwCgYIKoZIzj0EAwIwHDEaMBgGA1UEAwwRZmludHMuZXhhbXBsZS5jb20wIBcNMjYxMTEyMDkwNzA2WhgPMjEyNjEwMTkwOTA3MDZaMBwxGjAYBgNVBAMMEWZpbnRzLmV4YW1wbGUuY29tMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAECfzMwKS0EZ30jfANBH637mHSfMao4flhFhxcprnVgHJkuHJBfW/6Q5nvVInTBjBMBtn5u2i4nhB+T3q+kd6NbqMyMDAwHQYDVR0OBBYEFLqzKE6BcWLapiQh64hKhdTm+St0MA8GA1UdEwEB/wQFMAMBAf8wCgYIKoZIzj0EAwIDSAAwRQIga6Dk0TBJmqVRQeTtLDsObTgchRXljI06HpI4NcEQBtYCIQDXlOpNDsxpw0I/cMyiVP2D7QH5XZDWiEzLCC/FhVMICQ==")));
			expect("certificate trusted by macOS", trust(selfSigned, "trusted"), "accepted; trust fints.example.com 1");
			expect("certificate refused by macOS", trust(selfSigned, "The certificate of the bank's server fints.example.com is not valid: expired"),
				"The certificate of the bank's server fints.example.com is not valid: expired; trust fints.example.com 1");
			SSLHandshakeException handshake = new SSLHandshakeException("PKIX path validation failed");
			handshake.initCause(new CertificateException("The certificate of the bank's server fints.example.com is not valid: expired"));
			expect("certificate failure", FinTSHelper.Json.write(FinTSHelper.failure(new HBCI_Exception("can not connect", handshake))),
				"{\"type\":\"failed\",\"kind\":\"certificate\",\"text\":\"The certificate of the bank's server fints.example.com is not valid: expired\"}");
			expect("handshake failure", FinTSHelper.Json.write(FinTSHelper.failure(new HBCI_Exception("can not connect", new SSLHandshakeException("no cipher suites in common")))),
				"{\"type\":\"failed\",\"kind\":\"certificate\",\"text\":\"The certificate of the bank's server is not valid: no cipher suites in common\"}");
		} catch (Exception e) {
			failures.add("certificate: " + e);
		}

		HBCIUtils.init(new Properties(), new FinTSHelper.Callback(Map.of()));
		try {
			fixture.add(FinTSHelper.Json.write(FinTSHelper.result("DE02120300000000202051", "2026-10-01", TODAY, balance("1096.20", "2026-11-03"), mt940(), false)));
			fixture.add(FinTSHelper.Json.write(FinTSHelper.result("1234567890", null, TODAY, null, camt(), false)));
			undatedCamt();
			batchCamt();
			taggedCamt();
			withoutPurpose();
			GVRKUms undated = new GVRKUms();
			undated.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "0020", "ok", null));
			GVRKUms.BTag day = new GVRKUms.BTag();
			UmsLine pending = line("2026-11-09", "2026-11-09", "-1");
			pending.bdate = null;
			pending.valuta = null;
			day.addLine(pending);
			undated.getDataPerDay().add(day);
			String undatedLine = FinTSHelper.Json.write(FinTSHelper.alone("4711", () -> FinTSHelper.result("4711", null, TODAY, null, undated, false)));
			fixture.add(undatedLine);
			expect("account without booking date fails alone", undatedLine,
				"{\"type\":\"accountFailed\",\"kind\":\"unreadable\",\"text\":\"The bank sent a transaction without a booking date, so nothing of this account was stored.\",\"account\":\"4711\"}");

			HBCIMsgStatus rejected = new HBCIMsgStatus();
			rejected.globStatus.addRetVal(new HBCIRetVal(null, null, null, "9050", "Teilweise fehlerhaft", null));
			rejected.segStatus.addRetVal(new HBCIRetVal(null, null, null, "9800", "Dialog abgebrochen", null));
			rejected.segStatus.addRetVal(new HBCIRetVal(null, null, null, "9942", "PIN falsch", null));
			expect("the error that needs action", FinTSHelper.Json.write(FinTSHelper.failure(new ProcessException("init", rejected))),
				"{\"type\":\"failed\",\"code\":\"9942\",\"text\":\"PIN falsch\"}");

			// hbci4java puts the error at the end of a dialog into the status that the error holds.
			HBCIMsgStatus ended = new HBCIMsgStatus();
			ProcessException circle = new ProcessException("end", ended);
			ended.addException(new HBCI_Exception("outer", new IOException("inside")));
			ended.addException(circle);
			expect("the causes of an error that its own status holds, each one once",
				String.join(", ", FinTSHelper.causes(new HBCI_Exception("run", circle)).stream().map(Throwable::getMessage).toList()), "run, end, outer, inside");

			errorsOfTheBank();

			HBCIExecStatus loginFailed = new HBCIExecStatus();
			HBCIDialogStatus dialog = new HBCIDialogStatus();
			dialog.setInitStatus(rejected);
			loginFailed.addDialogStatus("erika77", dialog);
			expect("login error before any job", FinTSHelper.Json.write(FinTSHelper.failure(thrown(() -> FinTSHelper.requireLogin(loginFailed)))),
				"{\"type\":\"failed\",\"code\":\"9942\",\"text\":\"PIN falsch\"}");
			HBCIExecStatus noDialog = new HBCIExecStatus();
			noDialog.addException("erika77", new HBCI_Exception("can not create dialog", new java.net.SocketTimeoutException("Read timed out")));
			expect("dialog that did not start", FinTSHelper.Json.write(FinTSHelper.failure(thrown(() -> FinTSHelper.requireLogin(noDialog)))),
				"{\"type\":\"failed\",\"kind\":\"network\",\"text\":\"Read timed out\"}");
			HBCIMsgStatus fine = new HBCIMsgStatus();
			fine.globStatus.addRetVal(new HBCIRetVal(null, null, null, "0010", "ok", null));
			HBCIDialogStatus started = new HBCIDialogStatus();
			started.setInitStatus(fine);
			HBCIExecStatus loggedIn = new HBCIExecStatus();
			loggedIn.addDialogStatus("erika77", started);
			expect("dialog that started", thrown(() -> FinTSHelper.requireLogin(loggedIn)), null);

			GVRKUms partial = new GVRKUms();
			partial.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "3040", "Weitere Daten folgen", new String[] {"4711"}));
			expect("transactions in part fail the account", FinTSHelper.Json.write(FinTSHelper.alone("DE02120300000000202051",
				() -> FinTSHelper.result("DE02120300000000202051", null, TODAY, null, partial, true))),
				"{\"type\":\"accountFailed\",\"code\":\"3040\",\"text\":\"The bank sent only part of the transactions, so nothing of this account was stored.\",\"account\":\"DE02120300000000202051\"}");

			securities();
			cards();

			expect("network error", FinTSHelper.Json.write(FinTSHelper.failure(new HBCI_Exception("can not create HBCI handle", new java.net.ConnectException("Connection refused")))),
				"{\"type\":\"failed\",\"kind\":\"network\",\"text\":\"Connection refused\"}");
			expect("other error", FinTSHelper.Json.write(FinTSHelper.failure(new HBCI_Exception("can not create HBCI handle"))),
				"{\"type\":\"failed\",\"text\":\"can not create HBCI handle\"}");
			List<?> directory = (List<?>) FinTSHelper.banks().get("banks");
			expect("bank directory with every bank", directory.size() > 4000, true);
			expect("bank in the directory", directory.stream().map(FinTSHelper.Json::write).filter(b -> b.contains("\"76030080\"")).toList(),
				List.of("{\"code\":\"76030080\",\"name\":\"Bnp Paribas S.A. Niederlassung Deutschland - Consorsbank\",\"city\":\"Nürnberg, Mittelfr\",\"bic\":\"CSDBDE71XXX\",\"url\":\"https://brokerage-hbci.consorsbank.de/hbci\"}"));
			expect("bank without a FinTS address", directory.stream().map(FinTSHelper.Json::write).filter(b -> b.contains("\"10010424\"")).toList(),
				List.of("{\"code\":\"10010424\",\"name\":\"Aareal Bank\",\"city\":\"Berlin\",\"bic\":\"AARBDE5W100\"}"));
			FinTSHelper.Callback moved = new FinTSHelper.Callback(Map.of("bankCode", "76030080", "url", "https://hbci.old.example/hbci"));
			moved.connect();
			expect("address of the directory replaces the stored one", moved.host + " " + moved.port, "brokerage-hbci.consorsbank.de/hbci 443");
			expect("bank without a FinTS address in the directory refused", refusal(() -> new FinTSHelper.Callback(
				Map.of("bankCode", "10010424", "url", "https://fints.musterbank.example/fints")).connect()), "unsupported: The bank offers no FinTS address.");
			pinTan();
			historyDialog();
			bankListOfTheApp();
		} finally {
			HBCIUtils.done();
		}
		refusedConnections();

		if (args.length > 0) compare(Path.of(args[0]));
		for (String f : failures) report.println("FAILED " + f);
		report.println("FinTSHelper self-test: " + (checks - failures.size()) + " of " + checks + " checks passed");
		System.exit(failures.isEmpty() ? 0 : 1);
	}

	static void compare(Path file) {
		String lines = String.join("\n", fixture) + "\n";
		try {
			String before = Files.exists(file) ? Files.readString(file) : "";
			if (lines.equals(before)) return;
			Files.writeString(file, lines);
			failures.add("the lines of the helper changed, see git diff " + file);
		} catch (IOException e) {
			failures.add("fixture: " + e);
		}
	}

	/// A bank list of the app replaces the directory of hbci4java for the search, the address of a dialog,
	/// and the BIC. An empty list keeps the directory of the jar. It runs last, because it changes the directory.
	static void bankListOfTheApp() {
		FinTSHelper.useBankList("");
		expect("empty bank list of the app ignored", ((List<?>) FinTSHelper.banks().get("banks")).size() > 4000, true);
		FinTSHelper.useBankList("# made-up banks\r\n76030080=Beispielbank|Nürnberg|CSDBDE71XXX|00||https://fints.beispielbank.example/fints|300|300|\r\n"
			+ "12030000=Musterbank|Berlin|BYLADEM1001|00||https://fints.musterbank.example/fints|300|300|\r\n");
		expect("bank list of the app in the search", ((List<?>) FinTSHelper.banks().get("banks")).stream().map(FinTSHelper.Json::write).toList(), List.of(
			"{\"code\":\"12030000\",\"name\":\"Musterbank\",\"city\":\"Berlin\",\"bic\":\"BYLADEM1001\",\"url\":\"https://fints.musterbank.example/fints\"}",
			"{\"code\":\"76030080\",\"name\":\"Beispielbank\",\"city\":\"Nürnberg\",\"bic\":\"CSDBDE71XXX\",\"url\":\"https://fints.beispielbank.example/fints\"}"));
		FinTSHelper.Callback moved = new FinTSHelper.Callback(Map.of("bankCode", "76030080", "url", "https://brokerage-hbci.consorsbank.de/hbci"));
		moved.connect();
		expect("address of the bank list of the app", moved.host + " " + moved.port, "fints.beispielbank.example/fints 443");
		expect("BIC of the bank list of the app", HBCIUtils.getBICForBLZ("12030000"), "BYLADEM1001");
		expect("bank that the list of the app leaves out", HBCIUtils.getBankInfo("10010424"), null);
	}

	static final String NOT_ALLOWED = "The FinTS helper may not open a connection, because it was started without --connect. Nothing was sent to the bank.";

	/// Without --connect no command opens a connection (issue #668), so a self-test that forgets the made-up bank never
	/// reaches a real one. The host does not exist, and `attempts` keeps the check harmless without the guard too.
	static void refusedConnections() {
		for (String type : List.of("accounts", "refresh")) {
			Map<String, Object> command = FinTSHelper.message(type, "bankCode", "12030000", "user", "erika77", "product", "TEST", "version", "0.0.0", "accounts", List.of(),
				"bankList", "12030000=Musterbank|Berlin|BYLADEM1001|00||https://bank.invalid/fints|300|300|");
			List<String> lines = new ArrayList<>();
			// hbci4java asks for the PIN before its first connection.
			FinTSHelper.Inbox.queue.addAll(List.of(Map.of("id", "1", "value", "12345"), FinTSHelper.Inbox.CANCEL));
			List<String> attempts = attempts(() -> lines.addAll(sent(() -> {
				try {
					FinTSHelper.run(command);
				} catch (Throwable e) {
					FinTSHelper.send(FinTSHelper.failure(e));
				}
			})));
			FinTSHelper.Inbox.queue.clear();
			FinTSHelper.Passport.user = null;
			FinTSHelper.Callback.server = null;
			expect("connections of the command " + type + " without --connect", attempts, List.of());
			expect("the lines of the command " + type + " without --connect", lines, List.of("{\"type\":\"ask\",\"kind\":\"pin\",\"id\":1}",
				"{\"type\":\"failed\",\"kind\":\"unsupported\",\"text\":\"" + NOT_ALLOWED + "\"}"));
		}
	}

	/// The addresses that `run` begins to connect to. Java asks for the proxy of an address before it looks up its name, and
	/// gets a closed port of this Mac.
	static List<String> attempts(Runnable run) {
		List<String> attempts = new ArrayList<>();
		ProxySelector before = ProxySelector.getDefault();
		ProxySelector.setDefault(new ProxySelector() {
			@Override
			public List<Proxy> select(URI uri) {
				attempts.add(uri.toString());
				return List.of(new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 9)));
			}

			@Override
			public void connectFailed(URI uri, SocketAddress address, IOException e) {
			}
		});
		try {
			run.run();
		} finally {
			ProxySelector.setDefault(before);
		}
		return attempts;
	}

	static GVRSaldoReq balance(String amount, String day) {
		GVRSaldoReq result = new GVRSaldoReq();
		GVRSaldoReq.Info info = new GVRSaldoReq.Info();
		info.ready = new Saldo();
		info.ready.value = new Value(new BigDecimal(amount), "EUR");
		info.ready.timestamp = FinTSHelper.date(day);
		result.store(info);
		result.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "0020", "ok", null));
		return result;
	}

	/// A statement of two days with made-up data, as hbci4java parses it from MT940.
	static GVRKUms mt940() {
		return statements(String.join("\r\n",
			":20:STARTUMS",
			":25:12030000/0000202051",
			":28C:00000/001",
			":60F:C261101EUR1000,00",
			":61:2611021102D23,80NDDTNONREF",
			":86:105?00FOLGELASTSCHRIFT?20EREF+RE-2026-1001?21MREF+M-4711?22CRED+DE98ZZZ09999999999?23SVWZ+Rechnung 1001?30BYLADEM1001?31DE0212030000000020",
			"2051?32Stadtwerke Musterstadt",
			":62F:C261102EUR976,20",
			"-",
			":20:STARTUMS",
			":25:12030000/0000202051",
			":28C:00000/002",
			":60F:C261102EUR976,20",
			":61:2611031103C120,00NTRFNONREF",
			":86:166?00GUTSCHRIFT?20Miete November?32Erika Mustermann",
			":62F:C261103EUR1096,20",
			"-",
			":20:STARTUMS",
			":25:12030000/0000202051",
			":28C:00000/003",
			":60F:C261103EUR1096,20",
			":61:2611041104D10,00NMSCNONREF",
			"/OCMT/USD11,00/",
			":86:106?00KARTENZAHLUNG?20EREF+K-1?21SVWZ+Buchladen New York Kin?22dle?23ABWE+Buchhandlung Beispiel?32Zahlungsdienst Muster GmbH",
			":62F:C261104EUR1086,20",
			"-") + "\r\n");
	}

	/// The result of a real MT940 job of the helper, `StatementJob`, that hbci4java fills from an answer with `raw` as
	/// its booked transactions, as in a dialog.
	static GVRKUms statements(String raw) {
		return statements(raw, null);
	}

	/// The same with `notBooked` as its pending transactions in MT942.
	static GVRKUms statements(String raw, String notBooked) {
		FinTSHelper.Passport passport = passport();
		passport.getBPD().setProperty("Params_3.KUmsZeitPar7.SegHead.code", "HKKAZ");
		org.kapott.hbci.manager.HBCIHandler handle = new org.kapott.hbci.manager.HBCIHandler("300", passport, true);
		FinTSHelper.StatementJob job = new FinTSHelper.StatementJob(handle);
		job.setIdx(3);
		HBCIMsgStatus answer = answer(3);
		answer.getData().setProperty("GVRes_1.KUmsZeitRes7.SegHead.ref", "3");
		answer.getData().setProperty("GVRes_1.KUmsZeitRes7.booked", raw);
		if (notBooked != null) answer.getData().setProperty("GVRes_1.KUmsZeitRes7.notbooked", notBooked);
		job.fillJobResult(answer, 0);
		return (GVRKUms) job.getJobResult();
	}

	/// The result of a real CAMT job of the helper, `CamtJob`, filled from an answer with the camt.052 documents `booked`, as in a dialog.
	static GVRKUms camtStatements(List<String> booked, String notBooked) {
		FinTSHelper.Passport passport = passport();
		passport.getBPD().setProperty("Params_3.KUmsZeitCamtPar1.SegHead.code", "HKCAZ");
		passport.getBPD().setProperty("Params_3.KUmsZeitCamtPar1.ParKUmsZeitCamt.SupportedFormats.format", "urn:iso:std:iso:20022:tech:xsd:camt.052.001.08");
		org.kapott.hbci.manager.HBCIHandler handle = new org.kapott.hbci.manager.HBCIHandler("300", passport, true);
		FinTSHelper.CamtJob job = new FinTSHelper.CamtJob(handle);
		job.setIdx(3);
		HBCIMsgStatus answer = answer(3);
		Properties data = answer.getData();
		data.setProperty("GVRes_1.KUmsZeitCamtRes1.SegHead.ref", "3");
		data.setProperty("GVRes_1.KUmsZeitCamtRes1.format", "urn:iso:std:iso:20022:tech:xsd:camt.052.001.08");
		// The answer holds the bytes of each document as characters of the encoding of hbci4java, as a dialog reads them.
		for (int i = 0; i < booked.size(); i++) data.setProperty("GVRes_1.KUmsZeitCamtRes1.booked." + org.kapott.hbci.manager.HBCIUtilsInternal.withCounter("message", i), wire(booked.get(i)));
		if (notBooked != null) data.setProperty("GVRes_1.KUmsZeitCamtRes1.notbooked", wire(notBooked));
		job.fillJobResult(answer, 0);
		return (GVRKUms) job.getJobResult();
	}

	static String wire(String xml) {
		return new String(xml.getBytes(StandardCharsets.UTF_8), java.nio.charset.Charset.forName(org.kapott.hbci.comm.Comm.ENCODING));
	}

	/// An answer in which the bank executed the job of the segment `ref`.
	static HBCIMsgStatus answer(int ref) {
		HBCIMsgStatus answer = new HBCIMsgStatus();
		answer.globStatus.addRetVal(new HBCIRetVal(null, null, null, "0010", "Nachricht entgegengenommen", null));
		answer.segStatus.addRetVal(new HBCIRetVal(String.valueOf(ref), null, null, "0020", "Auftrag ausgeführt", null));
		return answer;
	}

	/// A camt.052 report with one booked and one pending entry and made-up data, as hbci4java
	/// parses it.
	/// The day of a pending CAMT entry without a date is the one of the orders, whatever the clock says when the answer comes.
	static void undatedCamt() {
		GVRKUms answer = camtStatements(List.of(), report("PDNG", "2026-11-10", "8.50", "DBIT", "Bäckerei Muster", "NOTPROVIDED", "Kartenzahlung Bäckerei")
			.replaceAll("<BookgDt>.*</ValDt>", ""));
		String line = FinTSHelper.Json.write(FinTSHelper.result("1234567899", null, TODAY, null, answer, false));
		fixture.add(line);
		expect("day of a pending CAMT entry without a date", line,
			"{\"type\":\"result\",\"account\":\"1234567899\",\"transactions\":{\"type\":\"transactions\",\"rows\":[{\"type\":\"row\",\"booked\":\"2026-11-15\",\"amount\":\"-8.5\",\"currency\":\"EUR\",\"name\":\"Bäckerei Muster\",\"iban\":\"DE02120300000000202051\",\"purpose\":\"Kartenzahlung Bäckerei\",\"mandate\":\"M-1\",\"pending\":true,\"undated\":true}]},\"errors\":[]}");
	}

	/// A collective booking of which the bank sends only the batch. FinTSConnectorTests compares it with the row of a file.
	static void batchCamt() {
		String batch = report("BOOK", "2026-11-04", "300.00", "DBIT", "", "NOTPROVIDED", "").replaceAll("(?s)<NtryDtls>.*</NtryDtls>", "<NtryDtls><Btch><NbOfTxs>3</NbOfTxs></Btch></NtryDtls><AddtlNtryInf>Sammelauftrag</AddtlNtryInf>");
		String line = FinTSHelper.Json.write(FinTSHelper.result("1234567898", null, TODAY, null, camtStatements(List.of(batch), null), false));
		fixture.add(line);
		expect("CAMT entry with a batch alone", line,
			"{\"type\":\"result\",\"account\":\"1234567898\",\"transactions\":{\"type\":\"transactions\",\"rows\":[{\"type\":\"row\",\"booked\":\"2026-11-04\",\"value\":\"2026-11-04\",\"amount\":\"-300\",\"currency\":\"EUR\",\"purpose\":\"\",\"bookingText\":\"Sammelauftrag\",\"pending\":false}]},\"errors\":[]}");
	}

	/// Entries without details whose text has SEPA tags (issue #702). FinTSConnectorTests writes the same texts into a file and
	/// compares its rows with these, so that `Identity.Reading` in Domain reads the tags by the rule of `row`.
	static void taggedCamt() {
		List<String> texts = List.of("EREF+RE-2026-7 MREF+M-1 SVWZ+Miete November", "SVWZ+Abschlag  Strom EREF+NOTPROVIDED", "EREF+RE-2026-8",
			"KREF+K-7 SVWZ+Rechnung 1001 IBAN+DE02120300000000202051 BIC+BYLADEM1001", "EREF+A SVWZ+Kunde 7 EREF+B SVWZ+Kunde 8",
			"Gutschrift SVWZ+Müller\n Posten 3", "SVWZ+1+1 gratis", "EREF+RE 9 SVWZ+", "MREF+M-2",
			"EREF+\u00a0NOTPROVIDED SVWZ+Strom", "EREF+\u00a0 SVWZ+Wasser", "EREF+R&D-1 SVWZ+Müller & Sohn");
		List<String> entries = new ArrayList<>();
		for (String text : texts) entries.add(camtEntry((entries.size() + 1) + ".00", "", "").replaceAll("(?s)<NtryDtls>.*</NtryDtls>", "<AddtlNtryInf>" + text.replace("&", "&amp;") + "</AddtlNtryInf>"));
		Map<String, Object> result = FinTSHelper.result("1234567897", null, TODAY, null, camtStatements(List.of(camtReport(entries.toArray(String[]::new))), null), false);
		fixture.add(FinTSHelper.Json.write(result));
		List<String> read = new ArrayList<>();
		for (Object row : (List<?>) ((Map<?, ?>) result.get("transactions")).get("rows"))
			read.add(((Map<?, ?>) row).get("purpose") + "|" + ((Map<?, ?>) row).get("endToEnd") + "|" + ((Map<?, ?>) row).get("name") + "|" + ((Map<?, ?>) row).get("iban"));
		expect("the purpose and the reference of an entry whose text has SEPA tags", read, "[Miete November|RE-2026-7|null|null, Abschlag Strom|null|null|null, RE-2026-8|RE-2026-8|null|null, "
			+ "Rechnung 1001|null|null|null, Kunde 7|A|null|null, Müller Posten 3|null|null|null, 1+1 gratis|null|null|null, RE 9|RE 9|null|null, |null|null|null, "
			+ "Strom|\u00a0NOTPROVIDED|null|null, Wasser|\u00a0|null|null, Müller & Sohn|R&D-1|null|null]");
	}

	/// Bookings with a reference and without a purpose, in CAMT and in MT940 (issue #705). The helper gives such a row its reference
	/// as the purpose, and a file does not. FinTSConnectorTests writes the same bookings into files and compares the rows.
	static void withoutPurpose() {
		String party = "<RltdPties><Cdtr><Pty><Nm>Stadtwerke Musterstadt</Nm></Pty></Cdtr><CdtrAcct><Id><IBAN>DE02120300000000202051</IBAN></Id></CdtrAcct></RltdPties>";
		List<String> details = List.of("<TxDtls><Refs><EndToEndId>RE-2026-7</EndToEndId></Refs>" + party + "</TxDtls>",
			"<TxDtls><Refs><EndToEndId> RE 2026 8 </EndToEndId></Refs></TxDtls>", "<TxDtls><Refs><EndToEndId>NOTPROVIDED</EndToEndId></Refs>" + party + "</TxDtls>",
			"<TxDtls><Refs><EndToEndId>  </EndToEndId></Refs>" + party + "</TxDtls>",
			"<TxDtls><Refs><EndToEndId>RE-2026-9</EndToEndId></Refs>" + party + "</TxDtls><TxDtls><Refs><EndToEndId>RE-2026-9</EndToEndId></Refs>" + party + "</TxDtls>");
		List<String> entries = new ArrayList<>();
		for (String detail : details) entries.add(camtEntry((entries.size() + 1) + ".00", "", detail));
		withoutPurpose("1234567896", camtStatements(List.of(camtReport(entries.toArray(String[]::new))), null),
			"[RE-2026-7|RE-2026-7|Stadtwerke Musterstadt|DE02120300000000202051, RE 2026 8|RE 2026 8|null|null, |null|Stadtwerke Musterstadt|DE02120300000000202051, "
				+ "|null|Stadtwerke Musterstadt|DE02120300000000202051, RE-2026-9|RE-2026-9|Stadtwerke Musterstadt|DE02120300000000202051]");
		List<String> fields = List.of("105?00FOLGELASTSCHRIFT?20EREF+RE-2026-7?21MREF+M-1?22CRED+DE98ZZZ09999999999?30BYLADEM1001?31DE02120300000000202051?32Stadtwerke Musterstadt",
			"105?00FOLGELASTSCHRIFT?20EREF+RE-2026-1001-ABCDEFGHI?21JKL?22KREF+K-7?32Stadtwerke Musterstadt Verso?33rgung GmbH",
			"105?00FOLGELASTSCHRIFT?20Abschlag EREF+RE-2026-9?32Stadtwerke Musterstadt", "105?00FOLGELASTSCHRIFT?20EREF+RE-2026-10?21SVWZ+?32Stadtwerke Musterstadt");
		List<String> lines = new ArrayList<>(List.of(":20:STARTUMS", ":25:12030000/0000202051", ":28C:00000/001", ":60F:C261101EUR1000,00"));
		int amount = 0;
		for (String field : fields) lines.addAll(List.of(":61:2611091109D" + ++amount + ",00NDDTNONREF", ":86:" + field));
		lines.addAll(List.of(":62F:C261109EUR990,00", "-"));
		withoutPurpose("1234567895", statements(String.join("\r\n", lines) + "\r\n"),
			"[RE-2026-7|RE-2026-7|Stadtwerke Musterstadt|DE02120300000000202051, RE-2026-1001-ABCDEFGHIJKL|RE-2026-1001-ABCDEFGHIJKL|Stadtwerke Musterstadt Verso|null, "
				+ "RE-2026-9|RE-2026-9|Stadtwerke Musterstadt|null, RE-2026-10|RE-2026-10|Stadtwerke Musterstadt|null]");
	}

	private static void withoutPurpose(String account, GVRKUms statements, String expected) {
		Map<String, Object> result = FinTSHelper.result(account, null, TODAY, null, statements, false);
		fixture.add(FinTSHelper.Json.write(result));
		List<String> read = new ArrayList<>();
		for (Object row : (List<?>) ((Map<?, ?>) result.get("transactions")).get("rows"))
			read.add(((Map<?, ?>) row).get("purpose") + "|" + ((Map<?, ?>) row).get("endToEnd") + "|" + ((Map<?, ?>) row).get("name") + "|" + ((Map<?, ?>) row).get("iban"));
		expect("the purpose and the reference of a booking without a purpose, account " + account, read, expected);
	}

	static GVRKUms camt() {
		return camtStatements(List.of(report("BOOK", "2026-11-09", "46.12", "DBIT", "Coffee Shop", "SW-778899", "Kartenzahlung")),
			report("PDNG", "2026-11-10", "8.50", "DBIT", "Bäckerei Muster", "NOTPROVIDED", "Kartenzahlung Bäckerei"));
	}

	@SuppressWarnings("unchecked")
	static void parseCamt(String xml, List<GVRKUms.BTag> days) {
		ISEPAParser<List<GVRKUms.BTag>> parser = SEPAParserFactory.get(SepaVersion.CAMT_052_001_08);
		parser.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), days);
	}

	static String report(String status, String day, String amount, String direction, String name, String endToEnd, String purpose) {
		return """
			<?xml version="1.0" encoding="UTF-8"?>
			<Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.052.001.08">
			<BkToCstmrAcctRpt>
			<GrpHdr><MsgId>M1</MsgId><CreDtTm>%2$sT10:00:00</CreDtTm></GrpHdr>
			<Rpt>
			<Id>R1</Id>
			<Acct><Id><IBAN>DE02120300000000202051</IBAN></Id><Ccy>EUR</Ccy></Acct>
			<Bal><Tp><CdOrPrtry><Cd>PRCD</Cd></CdOrPrtry></Tp><Amt Ccy="EUR">500.00</Amt><CdtDbtInd>CRDT</CdtDbtInd><Dt><Dt>2026-11-08</Dt></Dt></Bal>
			<Ntry>
			<Amt Ccy="EUR">%3$s</Amt><CdtDbtInd>%4$s</CdtDbtInd><Sts><Cd>%1$s</Cd></Sts>
			<BookgDt><Dt>%2$s</Dt></BookgDt><ValDt><Dt>%2$s</Dt></ValDt>
			<NtryDtls><TxDtls>
			<Refs><EndToEndId>%6$s</EndToEndId><MndtId>M-1</MndtId></Refs>
			<RltdPties><Cdtr><Pty><Nm>%5$s</Nm></Pty></Cdtr><CdtrAcct><Id><IBAN>DE02120300000000202051</IBAN></Id></CdtrAcct></RltdPties>
			<RmtInf><Ustrd>%7$s</Ustrd></RmtInf>
			</TxDtls></NtryDtls>
			</Ntry>
			</Rpt>
			</BkToCstmrAcctRpt>
			</Document>
			""".formatted(status, day, amount, direction, name, endToEnd, purpose);
	}

	/// The value of a securities account from the custody account balance (HKWPD), and what fails it.
	static void securities() {
		Konto depot = new Konto(), fund = new Konto(), giro = new Konto(), untyped = new Konto();
		depot.acctype = "30";
		fund.acctype = "69";
		giro.acctype = "1";
		expect("securities accounts by their type", FinTSHelper.securities(depot) + " " + FinTSHelper.securities(fund) + " "
			+ FinTSHelper.securities(giro) + " " + FinTSHelper.securities(untyped), "true true false false");
		expect("securities accounts by their jobs", FinTSHelper.securities(allowing(null, "HKWPD", "HKWDU")) + " " + FinTSHelper.securities(allowing("", "HKWDU"))
			+ " " + FinTSHelper.securities(allowing(null, "HKWPD", "HKSAL")) + " " + FinTSHelper.securities(allowing("1", "HKWPD", "HKKAZ"))
			+ " " + FinTSHelper.securities(allowing(null, "HKWPD", "HKCAZ")), "true true false false false");
		// The jobs decide also for an account with another type: an account that allows only depot jobs is a depot.
		expect("accounts of another type with depot jobs only are securities accounts", FinTSHelper.securities(allowing("1", "HKWPD")) + " "
			+ FinTSHelper.securities(allowing("50", "HKWDU")), "true true");
		Konto untypedDepot = allowing(null, "HKWPD", "HKWDU");
		untypedDepot.number = "7654326";
		untypedDepot.curr = "EUR";
		expect("depot without a type is listed as a securities account", FinTSHelper.Json.write(FinTSHelper.account(untypedDepot)),
			"{\"type\":\"account\",\"number\":\"7654326\",\"currency\":\"EUR\",\"securities\":true}");
		Konto listedGiro = allowing("1", "HKWPD", "HKSAL", "HKKAZ");
		listedGiro.number = "202051";
		listedGiro.curr = "EUR";
		expect("giro account is listed with its type only", FinTSHelper.Json.write(FinTSHelper.account(listedGiro)),
			"{\"type\":\"account\",\"number\":\"202051\",\"kind\":\"1\",\"currency\":\"EUR\"}");

		String valued = FinTSHelper.Json.write(FinTSHelper.alone("7654321", () -> FinTSHelper.value("7654321",
			holdings("2026-11-12", new BigDecimalValue(new BigDecimal("24518.37"), "EUR"), holding("10000.00", "EUR")), false, "EUR", false)));
		fixture.add(valued);
		expect("securities account with the total of the bank", valued,
			"{\"type\":\"result\",\"account\":\"7654321\",\"balance\":{\"type\":\"balance\",\"amount\":\"24518.37\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"10000.00\",\"currency\":\"EUR\"}}]}");
		expect("securities account without a total is the sum of its holdings", FinTSHelper.Json.write(FinTSHelper.value("7654321",
			holdings("2026-11-12", null, holding("10000.00", "EUR"), holding("4518.37", "EUR")), false, "EUR", false)),
			"{\"type\":\"result\",\"account\":\"7654321\",\"balance\":{\"type\":\"balance\",\"amount\":\"14518.37\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"10000.00\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"4518.37\",\"currency\":\"EUR\"}}]}");

		// Every field of a position that hbci4java parses from MT535 and the app shows, with made-up values.
		GVRWPDepotList.Entry.Gattung share = holding("1000.00", "EUR");
		share.name = "Musterwerke AG";
		share.wkn = "123456";
		share.saldo = new BigDecimalValue(new BigDecimal("40.12345"), "");
		share.price = new BigDecimalValue(new BigDecimal("27.123456"), "USD");
		share.timestamp_price = FinTSHelper.date("2026-11-11");
		share.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("0.10"), "EUR");
		share.einstandspreis = new BigDecimalValue(new BigDecimal("20.5"), "USD");
		share.kauf = FinTSHelper.date("2024-03-01");
		share.curr = "USD";
		share.xchg_cur1 = "EUR";
		share.xchg_cur2 = "USD";
		share.xchg_kurs = 1.0845;
		GVRWPDepotList.Entry.Gattung nominal = holding("4925.00", "EUR");
		nominal.isin = null;
		nominal.name = "Anleihe Musterland";
		nominal.saldo_type = GVRWPDepotList.Entry.SALDO_TYPE_WERT;
		nominal.saldo = new BigDecimalValue(new BigDecimal("5000"), "");
		nominal.price = new BigDecimalValue(new BigDecimal("98.5"), "%");
		nominal.einstandspreis = new BigDecimalValue(new BigDecimal("97"), "%");
		String positions = FinTSHelper.Json.write(FinTSHelper.alone("7654326", () -> FinTSHelper.value("7654326",
			holdings("2026-11-12", new BigDecimalValue(new BigDecimal("5925.10"), "EUR"), share, nominal), false, "EUR", false)));
		fixture.add(positions);
		expect("securities account with its positions", positions,
			"{\"type\":\"result\",\"account\":\"7654326\",\"balance\":{\"type\":\"balance\",\"amount\":\"5925.10\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},"
				+ "\"errors\":[],\"securities\":true,\"holdings\":[{\"type\":\"holding\",\"name\":\"Musterwerke AG\",\"isin\":\"DE0001234567\",\"wkn\":\"123456\","
				+ "\"quantity\":\"40.12345\",\"currency\":\"USD\",\"price\":{\"type\":\"amount\",\"amount\":\"27.123456\",\"currency\":\"USD\",\"day\":\"2026-11-11\"},"
				+ "\"value\":{\"type\":\"amount\",\"amount\":\"1000.00\",\"currency\":\"EUR\"},\"accrued\":{\"type\":\"amount\",\"amount\":\"0.10\",\"currency\":\"EUR\"},"
				+ "\"purchase\":{\"type\":\"amount\",\"amount\":\"20.5\",\"currency\":\"USD\",\"day\":\"2024-03-01\"},"
				+ "\"rate\":{\"type\":\"rate\",\"base\":\"EUR\",\"quoted\":\"USD\",\"rate\":\"1.0845\"}},"
				+ "{\"type\":\"holding\",\"name\":\"Anleihe Musterland\",\"quantity\":\"5000\",\"nominal\":true,\"price\":{\"type\":\"amount\",\"amount\":\"98.5\",\"currency\":\"%\"},"
				+ "\"value\":{\"type\":\"amount\",\"amount\":\"4925.00\",\"currency\":\"EUR\"},\"purchase\":{\"type\":\"amount\",\"amount\":\"97\",\"currency\":\"%\"}}]}");
		GVRWPDepotList.Entry.Gattung unnamed = holding("10.00", "EUR");
		unnamed.price = new BigDecimalValue(new BigDecimal("10"), "EUR");
		unnamed.xchg_kurs = 1.1;
		expect("a position without a name, a price day, and a pair of currencies sends no rate", FinTSHelper.Json.write(FinTSHelper.position(unnamed, false, null)),
			"{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"price\":{\"type\":\"amount\",\"amount\":\"10\",\"currency\":\"EUR\"},"
				+ "\"value\":{\"type\":\"amount\",\"amount\":\"10.00\",\"currency\":\"EUR\"}}");

		GVRWPDepotList pages = holdings("2026-11-12", new BigDecimalValue(new BigDecimal("10000.00"), "EUR"), holding("10000.00", "EUR"));
		pages.addEntry(holdings("2026-11-12", null, holding("15000.50", "EUR")).getEntries()[0]);
		expect("securities account in two pages is the sum of both", FinTSHelper.value("7654321", pages, false, "EUR", false).get("balance").toString(),
			"{type=balance, amount=25000.50, currency=EUR, date=2026-11-12}");

		String noValue = FinTSHelper.Json.write(FinTSHelper.alone("7654322", () -> FinTSHelper.value("7654322",
			holdings("2026-11-12", null, holding("10000.00", "EUR"), holding("4518.37", "USD")), false, "EUR", false)));
		fixture.add(noValue);
		expect("securities account without a value fails", noValue,
			"{\"type\":\"accountFailed\",\"kind\":\"unsupported\",\"text\":\"The bank sent no value for this securities account.\",\"account\":\"7654322\"}");
		GVRWPDepotList.Entry.Gattung unvalued = holding("1.00", "EUR");
		unvalued.depotwert = null;
		expect("securities account with a holding without a value fails", FinTSHelper.alone("7654322", () -> FinTSHelper.value("7654322",
			holdings("2026-11-12", null, holding("10000.00", "EUR"), unvalued), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		String empty = FinTSHelper.Json.write(FinTSHelper.alone("7654325", () -> FinTSHelper.value("7654325", holdings("2026-11-13", null), false, "EUR", false)));
		fixture.add(empty);
		expect("empty securities account is worth 0", empty,
			"{\"type\":\"result\",\"account\":\"7654325\",\"balance\":{\"type\":\"balance\",\"amount\":\"0\",\"currency\":\"EUR\",\"date\":\"2026-11-13\"},\"errors\":[],\"securities\":true,\"holdings\":[]}");
		expect("empty securities account without a currency counts in euro", String.valueOf(FinTSHelper.alone("7654325", () -> FinTSHelper.value("7654325", holdings("2026-11-13", null), false, null, false))
			.get("balance")), "{type=balance, amount=0, currency=EUR, date=2026-11-13}");

		// The MT535 example of FinTS 4.1 Messages - Finanzdatenformate (20.01.2014), pages 172 to 174: the
		// first HOLD and ACRU of each holding, in the currency of HOLP, add up to its HOLP of EUR 17026,37.
		GVRWPDepotList.Entry.Gattung bond = holding("6294.65", "EUR");
		bond.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("1.72"), "EUR");
		expect("a holding counts with its accrued interest", String.valueOf(FinTSHelper.alone("7654321", () -> FinTSHelper.value("7654321",
			holdings("2026-11-12", null, holding("5270", "EUR"), holding("5460", "EUR"), bond), false, "EUR", false)).get("balance")),
			"{type=balance, amount=17026.37, currency=EUR, date=2026-11-12}");
		valuesFromQuantities();
		GVRWPDepotList noted =holdings("2026-11-12", new BigDecimalValue(new BigDecimal("24518.37"), "EUR"), holding("24518.37", "EUR"));
		noted.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "3010", "Keine Einträge vorhanden", null));
		expect("a statement with a note keeps its value", String.valueOf(FinTSHelper.alone("7654321", () -> FinTSHelper.value("7654321", noted, false, "EUR", false))
			.get("balance")), "{type=balance, amount=24518.37, currency=EUR, date=2026-11-12}");
		GVRWPDepotList noEntries = new GVRWPDepotList();
		noEntries.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "3010", "Keine Einträge vorhanden", null));
		expect("an answer with a note and without a statement shows the note", FinTSHelper.Json.write(FinTSHelper.alone("7654325", () -> FinTSHelper.value("7654325",
			noEntries, false, "EUR", false))), "{\"type\":\"result\",\"account\":\"7654325\",\"errors\":[{\"type\":\"error\",\"code\":\"3010\",\"text\":\"Keine Einträge vorhanden\"}]}");
		GVRWPDepotList unexplained = new GVRWPDepotList();
		unexplained.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "0020", "Auftrag ausgeführt", null));
		expect("an answer without entries and without 3010 fails", FinTSHelper.alone("7654325", () -> FinTSHelper.value("7654325", unexplained, false, "EUR", false))
			.get("text"), "The bank sent no value for this securities account.");

		GVRWPDepotList refused = new GVRWPDepotList();
		refused.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "9160", "Erforderliche Auftragsreferenz fehlt", null));
		String refusedLine = FinTSHelper.Json.write(FinTSHelper.alone("7654323", () -> FinTSHelper.value("7654323", refused, false, "EUR", false)));
		fixture.add(refusedLine);
		expect("securities account that the bank refuses", refusedLine,
			"{\"type\":\"result\",\"account\":\"7654323\",\"errors\":[{\"type\":\"error\",\"code\":\"9160\",\"text\":\"Erforderliche Auftragsreferenz fehlt\"}]}");

		expect("securities account in part fails", FinTSHelper.alone("7654321", () -> FinTSHelper.value("7654321",
			holdings("2026-11-12", null, holding("10000.00", "EUR")), true, "EUR", false)).get("code"), "3040");

		// With allowedGVs set, the choice never asks the handler.
		expect("jobs of a securities account with HKWPD", FinTSHelper.jobs(null, allowing("30", "HKWPD", "HKSAL"), null), "[WPDepotList]");
		expect("jobs of a securities account with the balance only", FinTSHelper.jobs(null, allowing("30", "HKSAL"), null), "[SaldoReq]");
		expect("jobs of a securities account with neither", FinTSHelper.jobs(null, allowing("30", "HKUEB"), null), "[]");
		expect("jobs of a giro account that lists HKWPD", FinTSHelper.jobs(null, allowing("1", "HKWPD", "HKSAL", "HKKAZ"), null), "[SaldoReq, KUmsAll]");
		Konto withCamt = allowing("1", "HKSAL", "HKCAZ", "HKKAZ");
		withCamt.iban = "DE02120300000000202051";
		withCamt.bic = "BYLADEM1001";
		expect("jobs of a giro account with CAMT", FinTSHelper.jobs(null, withCamt, null), "[SaldoReq, KUmsAllCamt]");
		expect("jobs of a depot without a type", FinTSHelper.jobs(null, allowing(null, "HKWPD", "HKWDU"), null), "[WPDepotList]");
		expect("jobs of an account without a type that has the balance", FinTSHelper.jobs(null, allowing(null, "HKWPD", "HKSAL"), null), "[SaldoReq]");
		String unreadable = FinTSHelper.Json.write(FinTSHelper.nothingAllowed("7654324", allowing("30", "HKUEB")));
		fixture.add(unreadable);
		expect("securities account without HKWPD, HKSAL, and HKKAZ", unreadable,
			"{\"type\":\"accountFailed\",\"account\":\"7654324\",\"kind\":\"unsupported\",\"text\":\"Moneten can't read this securities account at this bank yet.\"}");
		expect("giro account without HKSAL and HKKAZ", FinTSHelper.nothingAllowed("1234567890", allowing("1", "HKUEB")).get("text"),
			"The FinTS server of the bank offers neither the balance nor the transactions of this account.");
		expect("credit card without the card statement, HKSAL, and HKKAZ: the kind of an account without jobs, which the app names for a DKB card",
			FinTSHelper.Json.write(FinTSHelper.nothingAllowed("1234567890123456", allowing("50", "HKUEB"))),
			"{\"type\":\"accountFailed\",\"account\":\"1234567890123456\",\"kind\":\"noJobs\","
				+ "\"text\":\"The FinTS server of the bank offers neither the balance nor the transactions of this account.\"}");
		expect("depot without a type and without HKWPD", FinTSHelper.nothingAllowed("7654327", allowing(null, "HKWDU")).get("text"),
			"Moneten can't read this securities account at this bank yet.");
		Konto unreadableDepot = allowing(null, "HKWDU", "HKUEB");
		unreadableDepot.number = "7654327";
		unreadableDepot.iban = "DE02120300000000202051";
		unreadableDepot.name = "Erika Mustermann";
		expect("diagnostic of a depot without jobs holds only its type and its allowed jobs", Out.bank(FinTSHelper.withoutJobs(unreadableDepot)),
			"FinTSHelper: account without jobs: type=none allowed=HKWDU,HKUEB");
		expect("diagnostic of a giro account without jobs", Out.bank(FinTSHelper.withoutJobs(allowing(" 1 ", "HKUEB"))),
			"FinTSHelper: account without jobs: type=1 allowed=HKUEB");
		expect("diagnostic of an account whose bank lists no jobs", Out.bank(FinTSHelper.withoutJobs(new Konto())),
			"FinTSHelper: account without jobs: type=none allowed=none");

		Properties bpd = new Properties();
		String[] orders = {"HKSAL", "HKKAZ", "HKCAZ", "HKWPD", "HKTAN"};
		for (int i = 0; i < orders.length; i++) {
			bpd.setProperty("Params_" + (i + 1) + ".PinTanPar1.ParPinTan.PinTanGV_" + (i + 1) + ".segcode", orders[i]);
			bpd.setProperty("Params_" + (i + 1) + ".PinTanPar1.ParPinTan.PinTanGV_" + (i + 1) + ".needtan", orders[i].equals("HKWPD") ? "J" : "N");
		}
		Properties other = (Properties) bpd.clone(), dab = (Properties) bpd.clone();
		FinTSHelper.applyTanRules("brokerage-hbci.consorsbank.de/hbci", bpd);
		FinTSHelper.applyTanRules("fints.musterbank.example/fints", other);
		// DAB BNP Paribas (70120400) shares the server of Consorsbank. hbci4java keeps the host with its path.
		FinTSHelper.applyTanRules("Brokerage-HBCI.consorsbank.de/hbci?x=1", dab);
		expect("Consorsbank: HKSAL and HKKAZ with HKTAN, HKWPD without", needtan(bpd, orders), "HKSAL=J HKKAZ=J HKCAZ=J HKWPD=N HKTAN=N");
		expect("DAB BNP Paribas on the server of Consorsbank: the same rules", needtan(dab, orders), "HKSAL=J HKKAZ=J HKCAZ=J HKWPD=N HKTAN=N");
		List<String> others = new ArrayList<>(List.of(needtan(other, orders)));
		for (String host : new String[] { "brokerage-hbci.consorsbank.de.example/hbci", "brokerage-hbci-other.consorsbank.de/hbci", "brokerage-hbci.other.consorsbank.de/hbci" }) {
			Properties lookalike = (Properties) other.clone();
			FinTSHelper.applyTanRules(host, lookalike);
			others.add(needtan(lookalike, orders));
		}
		FinTSHelper.Passport probe = passport();
		probe.setHost("brokerage-hbci.consorsbank.de/hbci");
		probe.appliesTanRules = false;
		Properties said = (Properties) other.clone();
		probe.setBPD(said);
		expect("the probe follows what the parameters of Consorsbank say", needtan(said, orders), "HKSAL=N HKKAZ=N HKCAZ=N HKWPD=J HKTAN=N");
		expect("other banks and other servers of the domain: HKTAN as their parameters say", String.join(" | ", others),
			String.join(" | ", java.util.Collections.nCopies(4, "HKSAL=N HKKAZ=N HKCAZ=N HKWPD=J HKTAN=N")));
	}

	/// A page without a total whose holdings lack a value, send a bond as units, or have values in two currencies (#241).
	static void valuesFromQuantities() {
		GVRWPDepotList.Entry.Gattung shares = unvalued("4", "12.50", "EUR"), bond = unvalued("1000", "98", "%");
		bond.saldo_type = GVRWPDepotList.Entry.SALDO_TYPE_WERT;
		bond.curr = "EUR";
		String computed = FinTSHelper.Json.write(FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, holding("1200.00", "EUR"), shares, bond), false, "EUR", false)));
		fixture.add(computed);
		expect("holdings without a value count with their quantity times their price", computed,
			"{\"type\":\"result\",\"account\":\"7654328\",\"balance\":{\"type\":\"balance\",\"amount\":\"2230.00\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"1200.00\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"4\",\"price\":{\"type\":\"amount\",\"amount\":\"12.50\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1000\",\"nominal\":true,\"currency\":\"EUR\",\"price\":{\"type\":\"amount\",\"amount\":\"98\",\"currency\":\"%\"}}]}");
		// 3 times 0,3345 € is 1,0035 €. The app rounds the accrued interest of 0,0015 € to 0,00 € when it reads the row,
		// so each row shows 1,00 €, and the account is worth the 2,00 € of its rows, not the 2,02 € of 1,005 € rounded twice.
		GVRWPDepotList.Entry.Gattung fractions = unvalued("3", "0.3345", "EUR");
		fractions.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("0.0015"), "EUR");
		String fractionLine = FinTSHelper.Json.write(FinTSHelper.alone("7654330", () -> FinTSHelper.value("7654330", holdings("2026-11-12", null, fractions, fractions),
			false, "EUR", false)));
		fixture.add(fractionLine);
		expect("a computed value rounds with its accrued interest rounded first, as the row of the holding shows it", fractionLine,
			"{\"type\":\"result\",\"account\":\"7654330\",\"balance\":{\"type\":\"balance\",\"amount\":\"2.00\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"3\",\"price\":{\"type\":\"amount\",\"amount\":\"0.3345\",\"currency\":\"EUR\"},"
				+ "\"accrued\":{\"type\":\"amount\",\"amount\":\"0.0015\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"3\",\"price\":{\"type\":\"amount\",\"amount\":\"0.3345\",\"currency\":\"EUR\"},"
				+ "\"accrued\":{\"type\":\"amount\",\"amount\":\"0.0015\",\"currency\":\"EUR\"}}]}");
		// 0,005 € and 0,0049 € of the bank are 0,01 € and 0,00 € in the rows of the app.
		GVRWPDepotList.Entry.Gattung halfCent = holding("0.005", "EUR");
		halfCent.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("0.0049"), "EUR");
		expect("a value of the bank rounds as the row of the holding shows it", balance(holdings("2026-11-12", null, halfCent, halfCent), false),
			"{type=balance, amount=0.02, currency=EUR, date=2026-11-12}");
		// The app reads -0,005 € as -0,01 € and adds the 0,01 € of accrued interest: 0,00 €, not the 0,01 € of 0,005 €.
		GVRWPDepotList.Entry.Gattung negativeHalfCent = holding("-0.005", "EUR");
		negativeHalfCent.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("0.01"), "EUR");
		expect("a negative value of the bank rounds as the row of the holding shows it", balance(holdings("2026-11-12", null, negativeHalfCent), false),
			"{type=balance, amount=0.00, currency=EUR, date=2026-11-12}");
		GVRWPDepotList.Entry.Gattung yen = unvalued("3", "0.5", "JPY");
		expect("a computed value rounds to the minor unit of its currency", balance(holdings("2026-11-12", null, yen), "JPY", false),
			"{type=balance, amount=2, currency=JPY, date=2026-11-12}");
		// Point P1 of the review: no value in euro, so no value of the euro account.
		expect("holdings computed only in another currency fail the account", FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, unvalued("10", "110", "USD")), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		expect("holdings valued only in another currency fail the account", FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, holding("1000.00", "USD"), holding("500.00", "USD")), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");

		GVRWPDepotList.Entry.Gattung unpriced = unvalued("10", null, null);
		expect("a holding without a value and without a price fails the account", FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, holding("10000.00", "EUR"), unpriced), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		GVRWPDepotList.Entry.Gattung unquantified = unvalued("1", "12.50", "EUR");
		unquantified.saldo = null;
		expect("a holding without a value and without a quantity fails the account", String.valueOf(FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, unquantified), false, "EUR", false)).get("text")), "The bank sent no value for this securities account.");
		GVRWPDepotList.Entry.Gattung foreignBond = unvalued("1000", "98", "%");
		foreignBond.saldo_type = GVRWPDepotList.Entry.SALDO_TYPE_WERT;
		expect("a bond without a value and without the currency of the security fails the account", FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, foreignBond), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		GVRWPDepotList.Entry.Gattung unitsAtPercent = unvalued("1000", "98", "%");
		unitsAtPercent.curr = "EUR";
		expect("units at a price in percent without a value fail the account", FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328",
			holdings("2026-11-12", null, unitsAtPercent), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		expect("a page with a total keeps the total, also when a holding lacks a value", balance(holdings("2026-11-12",
			new BigDecimalValue(new BigDecimal("24518.37"), "EUR"), holding("10000.00", "EUR"), unpriced), false), "{type=balance, amount=24518.37, currency=EUR, date=2026-11-12}");

		// A bond of 1.000 units at 98 % that a bank sends with the value 98.000,00 €.
		GVRWPDepotList.Entry.Gattung unitBond = holding("98000.00", "EUR");
		unitBond.saldo = new BigDecimalValue(new BigDecimal("1000"), "");
		unitBond.price = new BigDecimalValue(new BigDecimal("98"), "%");
		unitBond.curr = "EUR";
		String divided = FinTSHelper.Json.write(FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328", holdings("2026-11-12", null, unitBond), false, "EUR", true)));
		expect("a server that sends bonds as units: the bond counts its value divided by 100 as a nominal amount", divided,
			"{\"type\":\"result\",\"account\":\"7654328\",\"balance\":{\"type\":\"balance\",\"amount\":\"980.00\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1000\",\"nominal\":true,\"currency\":\"EUR\",\"price\":{\"type\":\"amount\",\"amount\":\"98\",\"currency\":\"%\"},"
				+ "\"value\":{\"type\":\"amount\",\"amount\":\"980.00\",\"currency\":\"EUR\"}}]}");
		expect("any other server: the bond keeps the value of the bank", balance(holdings("2026-11-12", null, unitBond), false),
			"{type=balance, amount=98000.00, currency=EUR, date=2026-11-12}");
		GVRWPDepotList.Entry.Gattung unitBondUnvalued = unvalued("1000", "98", "%");
		unitBondUnvalued.curr = "EUR";
		expect("a server that sends bonds as units: a bond without a value counts as a nominal amount", balance(holdings("2026-11-12", null, unitBondUnvalued), true),
			"{type=balance, amount=980.00, currency=EUR, date=2026-11-12}");
		// 10 shares at 120 € are 1.200,00 €, and the bank sends 1.199,99 €, so a computed value would show.
		GVRWPDepotList.Entry.Gattung unitShare = holding("1199.99", "EUR");
		unitShare.saldo = new BigDecimalValue(new BigDecimal("10"), "");
		unitShare.price = new BigDecimalValue(new BigDecimal("120"), "EUR");
		expect("a server that sends bonds as units: a share with a price in euro keeps its value", balance(holdings("2026-11-12", null, unitShare), true),
			"{type=balance, amount=1199.99, currency=EUR, date=2026-11-12}");
		GVRWPDepotList.Entry.Gattung unitBondInterest = holding("98000.00", "EUR");
		unitBondInterest.saldo = new BigDecimalValue(new BigDecimal("1000"), "");
		unitBondInterest.price = new BigDecimalValue(new BigDecimal("98"), "%");
		unitBondInterest.curr = "EUR";
		unitBondInterest.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("1500.00"), "EUR");
		expect("a server that sends bonds as units: the accrued interest of the bond counts divided by 100", balance(holdings("2026-11-12", null, unitBondInterest), true),
			"{type=balance, amount=995.00, currency=EUR, date=2026-11-12}");
		expect("a server that sends bonds as units: the row of the bond shows its accrued interest divided by 100", FinTSHelper.Json.write(
			FinTSHelper.position(unitBondInterest, true, null).get("accrued")), "{\"type\":\"amount\",\"amount\":\"15.00\",\"currency\":\"EUR\"}");
		expect("no server sends bonds as units until a bank test shows one", FinTSHelper.bondsAsUnits("brokerage-hbci.consorsbank.de/hbci") + " "
			+ FinTSHelper.bondsAsUnits("fints.musterbank.example/fints") + " " + FinTSHelper.bondsAsUnits(null), "false false false");

		// The holdings of a page in two currencies, as the raw MT535 of the answer gives them.
		String twoValues = mt535(fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00"), fin("DE0001234567", ":19A::HOLD//EUR500,"));
		GVRWPDepotList dollars = rawHoldings(twoValues, holding("1000.00", "USD"), holding("500.00", "EUR"));
		String converted = FinTSHelper.Json.write(FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329", dollars, false, "EUR", false)));
		fixture.add(converted);
		expect("holdings in two currencies count with the values in the currency of the account", converted,
			"{\"type\":\"result\",\"account\":\"7654329\",\"balance\":{\"type\":\"balance\",\"amount\":\"1420.00\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"920.00\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"500\",\"currency\":\"EUR\"}}]}");
		GVRWPDepotList.Entry.Gattung withInterest = holding("1000.00", "USD");
		withInterest.stueckzinsbetrag = new BigDecimalValue(new BigDecimal("10.00"), "USD");
		String interestLine = FinTSHelper.Json.write(FinTSHelper.alone("7654331", () -> FinTSHelper.value("7654331", rawHoldings(mt535(fin("US0001234567",
			":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00", ":19A::ACRU//USD10,00", ":19A::ACRU//EUR9,20"), fin("DE0001234567", ":19A::HOLD//EUR500,00")),
			withInterest, holding("500.00", "EUR")), false, "EUR", false)));
		fixture.add(interestLine);
		expect("accrued interest in the currency of the account counts with it, and the row shows both", interestLine,
			"{\"type\":\"result\",\"account\":\"7654331\",\"balance\":{\"type\":\"balance\",\"amount\":\"1429.20\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"920.00\",\"currency\":\"EUR\"},"
				+ "\"accrued\":{\"type\":\"amount\",\"amount\":\"9.20\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"500.00\",\"currency\":\"EUR\"}}]}");
		// Point P2 of the review: each first value in dollars, each second value in euro.
		expect("holdings whose first values are all in another currency count with the values in the currency of the account", balance(rawHoldings(mt535(
			fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00"), fin("US0001234568", ":19A::HOLD//USD500,00", ":19A::HOLD//EUR460,00")),
			holding("1000.00", "USD"), holding("500.00", "USD")), false), "{type=balance, amount=1380.00, currency=EUR, date=2026-11-12}");
		expect("accrued interest only in the other currency fails the account", FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329",
			rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00", ":19A::ACRU//USD10,00"), fin("DE0001234567", ":19A::HOLD//EUR500,00")),
				withInterest, holding("500.00", "EUR")), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		expect("a value in the currency of the account and a computed one count together", balance(rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00",
			":19A::HOLD//EUR920,00"), fin("DE0001234567")), holding("1000.00", "USD"), shares), false), "{type=balance, amount=970.00, currency=EUR, date=2026-11-12}");
		expect("a holding without a value in the currency of the account fails the account", FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329",
			rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00"), fin("DE0001234567", ":19A::HOLD//EUR500,00")), holding("1000.00", "USD"), holding("500.00", "EUR")),
			false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		expect("a raw answer with another count of holdings is not used", FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329",
			rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00")), holding("1000.00", "USD"), holding("500.00", "EUR")),
			false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		expect("a raw answer with more holdings than hbci4java read is not used", FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329",
			rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00"), fin("DE0001234567", ":19A::HOLD//EUR500,00"),
				fin("DE0001234568", ":19A::HOLD//EUR300,00")), holding("1000.00", "USD"), holding("500.00", "EUR")), false, "EUR", false)).get("text"),
			"The bank sent no value for this securities account.");
		expect("a raw answer whose first accrued interest differs from the one of hbci4java is not used", FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329",
			rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//EUR920,00", ":19A::ACRU//USD11,00", ":19A::ACRU//EUR9,20"),
				fin("DE0001234567", ":19A::HOLD//EUR500,00")), withInterest, holding("500.00", "EUR")), false, "EUR", false)).get("text"),
			"The bank sent no value for this securities account.");
		expect("a raw answer whose first value differs from the one of hbci4java is not used", FinTSHelper.alone("7654329", () -> FinTSHelper.value("7654329",
			rawHoldings(twoValues, holding("1001.00", "USD"), holding("500.00", "EUR")), false, "EUR", false)).get("text"), "The bank sent no value for this securities account.");
		expect("a negative value in the raw answer", balance(rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD1000,00", ":19A::HOLD//NEUR20,00"),
			fin("DE0001234567", ":19A::HOLD//EUR500,00")), holding("1000.00", "USD"), holding("500.00", "EUR")), false), "{type=balance, amount=480.00, currency=EUR, date=2026-11-12}");
		expect("a server that sends bonds as units divides each value of the bond", balance(rawHoldings(mt535(fin("US0001234567", ":19A::HOLD//USD100000,00",
			":19A::HOLD//EUR92000,00"), fin("DE0001234567", ":19A::HOLD//EUR500,00")), percent(holding("100000.00", "USD")), holding("500.00", "EUR")), true),
			"{type=balance, amount=1420.00, currency=EUR, date=2026-11-12}");

		// The classification code (CFI, ISO 10962) of a holding, which the financial instrument attributes of MT535 carry in
		// field 12C with the qualifier CLAS. hbci4java drops it, so it comes from the raw holding, and the app maps it to an
		// asset class. A holding without the field, or with 12A, whose text has no standard, sends none.
		String classified = FinTSHelper.Json.write(FinTSHelper.alone("7654332", () -> FinTSHelper.value("7654332", rawHoldings(mt535(
			fin("DE0001234567", ":19A::HOLD//EUR1000,00", ":16R:FIA", ":12C::CLAS//ESVUFR", ":16S:FIA"),
			fin("DE0001234567", ":19A::HOLD//EUR500,00", ":16R:FIA", ":12A::CLAS/ISIT/Investmentfonds", ":16S:FIA"),
			fin("DE0001234567", ":19A::HOLD//EUR250,00")), holding("1000.00", "EUR"), holding("500.00", "EUR"), holding("250.00", "EUR")), false, "EUR", false)));
		fixture.add(classified);
		expect("each holding sends the CFI code of its raw holding", classified,
			"{\"type\":\"result\",\"account\":\"7654332\",\"balance\":{\"type\":\"balance\",\"amount\":\"1750.00\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},\"errors\":[],\"securities\":true,"
				+ "\"holdings\":[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"1000.00\",\"currency\":\"EUR\"},\"cfi\":\"ESVUFR\"},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"500.00\",\"currency\":\"EUR\"}},"
				+ "{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"250.00\",\"currency\":\"EUR\"}}]}");
		GVRWPDepotList totalled = holdings("2026-11-12", new BigDecimalValue(new BigDecimal("1000.00"), "EUR"), holding("1000.00", "EUR"));
		totalled.storeResult("content.data535", mt535(fin("DE0001234567", ":19A::HOLD//EUR1000,00", ":16R:FIA", ":12C::CLAS//CEOGLS", ":16S:FIA")));
		expect("a page with a total sends the CFI code too", FinTSHelper.Json.write(FinTSHelper.value("7654332", totalled, false, "EUR", false).get("holdings")),
			"[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"1000.00\",\"currency\":\"EUR\"},\"cfi\":\"CEOGLS\"}]");
		expect("a CFI code in lower case, of another length, or with a digit is not sent", String.join(" ", java.util.stream.Stream.of(
			":12C::CLAS//esvufr", ":12C::CLAS//ESVUF", ":12C::CLAS//ESVUFRX", ":12C::CLAS//ESVUF1").map(field -> String.valueOf(FinTSHelper.Json.write(FinTSHelper.value("7654332",
				rawHoldings(mt535(fin("DE0001234567", ":19A::HOLD//EUR1000,00", ":16R:FIA", field, ":16S:FIA")), holding("1000.00", "EUR")), false, "EUR", false)
				.get("holdings")).contains("cfi"))).toList()), "false false false false");
		expect("a raw answer that does not pair sends no CFI code", FinTSHelper.Json.write(FinTSHelper.value("7654332", rawHoldings(mt535(
			fin("DE0001234567", ":19A::HOLD//EUR999,00", ":16R:FIA", ":12C::CLAS//ESVUFR", ":16S:FIA")), holding("1000.00", "EUR")), false, "EUR", false).get("holdings")),
			"[{\"type\":\"holding\",\"isin\":\"DE0001234567\",\"quantity\":\"1\",\"value\":{\"type\":\"amount\",\"amount\":\"1000.00\",\"currency\":\"EUR\"}}]");
	}

	/// The balance that `value` gives for `list` of a euro account.
	static String balance(GVRWPDepotList list, boolean bondsAsUnits) {
		return balance(list, "EUR", bondsAsUnits);
	}

	/// The balance that `value` gives for `list` of an account in `currency`.
	static String balance(GVRWPDepotList list, String currency, boolean bondsAsUnits) {
		return String.valueOf(FinTSHelper.alone("7654328", () -> FinTSHelper.value("7654328", list, false, currency, bondsAsUnits)).get("balance"));
	}

	/// A holding of `quantity` units at `price` in `currency` without a value, or without a price when `price` is null.
	static GVRWPDepotList.Entry.Gattung unvalued(String quantity, String price, String currency) {
		GVRWPDepotList.Entry.Gattung g = holding("0", "EUR");
		g.depotwert = null;
		g.saldo = new BigDecimalValue(new BigDecimal(quantity), "");
		if (price != null) g.price = new BigDecimalValue(new BigDecimal(price), currency);
		return g;
	}

	static GVRWPDepotList.Entry.Gattung percent(GVRWPDepotList.Entry.Gattung g) {
		g.price = new BigDecimalValue(new BigDecimal("92"), "%");
		return g;
	}

	/// One page of `holdings` without a total, with `raw` as the MT535 text of the answer, split in two segments as
	/// hbci4java keeps it.
	static GVRWPDepotList rawHoldings(String raw, GVRWPDepotList.Entry.Gattung... holdings) {
		GVRWPDepotList list = holdings("2026-11-12", null, holdings);
		int half = raw.length() / 2;
		list.storeResult("content.data535", raw.substring(0, half));
		list.storeResult("content_2.data535", raw.substring(half));
		return list;
	}

	/// A made-up MT535 statement of the account 7654329 with the holdings `fins`.
	static String mt535(String... fins) {
		return "\r\n:16R:GENL\r\n:28E:1/ONLY\r\n:13A::STAT//535\r\n:20C::SEME//NONREF\r\n:23G:NEWM\r\n:98A::STAT//20261112\r\n:22F::STTY//CUST\r\n"
			+ ":97A::SAFE//12030000/7654329\r\n:17B::ACTI//Y\r\n:16S:GENL\r\n" + String.join("", fins) + ":16R:ADDINFO\r\n:16S:ADDINFO\r\n-\r\n";
	}

	/// One holding of an MT535 statement with the fields `amounts`.
	static String fin(String isin, String... amounts) {
		return ":16R:FIN\r\n:35B:ISIN " + isin + "\r\nMusterwerte\r\n:93B::AGGR//UNIT/1,\r\n" + String.join("", java.util.Arrays.stream(amounts).map(a -> a + "\r\n").toList())
			+ ":16S:FIN\r\n";
	}

	/// The card statement DKKKU of a credit card, with made-up data as hbci4java keeps it from DIKKU (task 1.19).
	static void cards() {
		expect("jobs of a credit card with only the card statement", FinTSHelper.jobs(null, allowing("50", "DKKKU", "HKTAN"), null), "[KreditkartenUmsatzDK]");
		expect("jobs of a credit card with the balance and the card statement", FinTSHelper.jobs(null, allowing("50", "HKSAL", "DKKKU"), null), "[KreditkartenUmsatzDK]");
		expect("jobs of a credit card with the balance and the transactions", FinTSHelper.jobs(null, allowing("50", "HKSAL", "HKKAZ", "DKKKU"), null), "[SaldoReq, KUmsAll]");
		expect("jobs of a credit card with the common card orders", FinTSHelper.jobs(null, allowing("50", "HKKKU", "HKKKS"), null) + " " + FinTSHelper.jobs(null, allowing("50", "HKKKS"), null)
			+ " " + FinTSHelper.jobs(null, allowing("50", "HKSAL", "HKKKU"), null), "[KreditkartenSaldoHK, KreditkartenUmsatzHK] [KreditkartenSaldoHK] [SaldoReq, KreditkartenUmsatzHK]");
		expect("jobs of a credit card with both card statements, or with a transaction list", FinTSHelper.jobs(null, allowing("50", "DKKKU", "HKKKU", "HKKKS"), null) + " "
			+ FinTSHelper.jobs(null, allowing("50", "HKSAL", "HKKKS", "HKCAZ", "HKKKU"), null), "[KreditkartenUmsatzDK] [SaldoReq, KUmsAllCamt]");
		Konto visa = allowing("50", "DKKKU");
		visa.number = "1234567890123456";
		expect("parameters of the card statement", params("KreditkartenUmsatzDK", visa, "2026-10-01") + " | " + params("KreditkartenUmsatzDK", visa, null),
			"my=1234567890123456 cardnumber=1234567890123456 startdate=2026-10-01 | my=1234567890123456 cardnumber=1234567890123456");
		expect("parameters of the transactions and the balance", params("KUmsAllCamt", visa, "2026-10-01") + " | " + params("KUmsAll", visa, "2026-10-01")
			+ " | " + params("SaldoReq", visa, "2026-10-01"),
			"my=1234567890123456 startdate=2026-10-01 | my=1234567890123456 startdate=2026-10-01 | my=1234567890123456");

		String id = "1234567890123456";
		GVRKreditkartenUmsatzDK statement = cardStatement();
		statement.storeResult("content.balance.CreditDebit", "D");
		statement.storeResult("content.balance.value", "1.234,56");
		statement.storeResult("content.balance.curr", "EUR");
		statement.storeResult("content.balance.date", "2026-11-12");
		statement.storeResult("content.transactions.finalized", "J");
		cardRow(statement, "content.transactions_2", "Hotel Beispiel", "150,00", "D");
		statement.storeResult("content.transactions_2.finalized", "N");
		String line = FinTSHelper.Json.write(FinTSHelper.alone(id, () -> FinTSHelper.card(id, "2026-10-01", statement, false, "EUR")));
		fixture.add(line);
		expect("card statement with its balance and transactions, and a row that is not final as pending", line,
			"{\"type\":\"result\",\"account\":\"1234567890123456\",\"balance\":{\"type\":\"balance\",\"amount\":\"-1234.56\",\"currency\":\"EUR\",\"date\":\"2026-11-12\"},"
				+ "\"transactions\":{\"type\":\"transactions\",\"from\":\"2026-10-01\",\"rows\":[{\"type\":\"row\",\"booked\":\"2026-11-09\",\"value\":\"2026-11-08\","
				+ "\"amount\":\"-19.90\",\"currency\":\"EUR\",\"name\":\"Streaming Beispiel\",\"purpose\":\"Streaming Beispiel / Musterstadt\",\"bookingText\":\"Kreditkartenzahlung\",\"pending\":false},"
				+ "{\"type\":\"row\",\"booked\":\"2026-11-10\",\"value\":\"2026-11-10\",\"amount\":\"-150.00\",\"currency\":\"EUR\",\"name\":\"Hotel Beispiel\",\"purpose\":\"Hotel Beispiel / Musterstadt\","
				+ "\"bookingText\":\"Kreditkartenzahlung\",\"pending\":true}]},\"errors\":[]}");

		statement.storeResult("content.transactions.reference", "R-1");
		statement.storeResult("content.transactions_2.reference", "R-1");
		expect("summary of the card statement for the bank test, without data of a row", Out.bank(FinTSHelper.cardSummary(statement.getResultData())),
			"FinTSHelper: card statement finalized {J=1, N=1} references=2 distinct=1");

		GVRKreditkartenUmsatzDK parts = cardStatement();
		cardRow(parts, "content_10.transactions", "Kino Beispiel", "12,00", "D");
		cardRow(parts, "content_2.transactions", "Erstattung Beispiel", "25,00", "C");
		cardRow(parts, "content_2.transactions_2", "Gebühr Beispiel", "-1,50", null);
		expect("summary of a card statement without finalized and references", FinTSHelper.cardSummary(parts.getResultData()),
			"FinTSHelper: card statement finalized {none=4} references=0 distinct=0");
		expect("card statement in parts: the rows in the order of the parts, with the sign of C or D, or of the amount",
			rows(FinTSHelper.card(id, null, parts, false, "EUR")), "-19.90 Streaming Beispiel / Musterstadt | 25.00 Erstattung Beispiel / Musterstadt"
				+ " | -1.50 Gebühr Beispiel / Musterstadt | -12.00 Kino Beispiel / Musterstadt");

		// 3,69 EUR for 1,234 Kuwaiti dinar. hbci4java 4.1.19 reads the original amount into a Value of two decimals and
		// throws, which fails the whole dialog, so CardJob leaves the rows to the helper.
		GVRKreditkartenUmsatzDK abroad = cardStatement();
		abroad.storeResult("content.transactions.value", "3,69");
		abroad.storeResult("content.transactions.originalvalue", "1,234");
		abroad.storeResult("content.transactions.originalcurrency", "KW1");
		expect("card row with an original currency that is no code keeps its row without the original amount",
			((Map<?, ?>) ((List<?>) ((Map<?, ?>) FinTSHelper.card(id, null, abroad, false, "EUR").get("transactions")).get("rows")).get(0)).get("originalAmount"), null);
		abroad.storeResult("content.transactions.originalcurrency", "KWD");
		abroad.storeResult("content.transactions.originalcurrency", "KWD");
		abroad.storeResult("content.transactions.originalcreditdebit", "D");
		expect("card row with an original amount of three decimals", rows(FinTSHelper.card(id, null, abroad, false, "EUR")), "-3.69 Streaming Beispiel / Musterstadt");
		Map<?, ?> abroadRow = (Map<?, ?>) ((List<?>) ((Map<?, ?>) FinTSHelper.card(id, null, abroad, false, "EUR").get("transactions")).get("rows")).get(0);
		expect("card row keeps its original amount with every decimal place and the sign of C or D", abroadRow.get("originalAmount") + " " + abroadRow.get("originalCurrency"), "-1.234 KWD");
		abroad.storeResult("content.transactions.originalvalue", "1x");
		expect("card row with an original amount that does not read keeps its row without it", rows(FinTSHelper.card(id, null, abroad, false, "EUR")) + " "
			+ ((Map<?, ?>) ((List<?>) ((Map<?, ?>) FinTSHelper.card(id, null, abroad, false, "EUR").get("transactions")).get("rows")).get(0)).get("originalAmount"),
			"-3.69 Streaming Beispiel / Musterstadt null");
		abroad.storeResult("content.transactions.originalvalue", "1,234");
		abroad.storeResult("content.transactions.originalcurrency", "KW1");
		expect("card row with an original currency that is no code keeps its row without the original amount",
			((Map<?, ?>) ((List<?>) ((Map<?, ?>) FinTSHelper.card(id, null, abroad, false, "EUR").get("transactions")).get("rows")).get(0)).get("originalAmount"), null);
		abroad.storeResult("content.transactions.originalcurrency", "KWD");
		String thrown;
		try {
			new GVRKreditkartenUmsatzDK().addTransaction(abroad.getResultData(), "content.transactions");
			thrown = "nothing";
		} catch (RuntimeException e) {
			thrown = e.getClass().getSimpleName();
		}
		expect("hbci4java fails on that row", thrown, "ArithmeticException");
		expect("one message with that row for the card and the balance of another account: the card job fills its raw data, and the dialog goes on",
			cardAndBalance(abroad), "exceptions [] | card -3.69 Streaming Beispiel / Musterstadt | other account 2500.25 EUR");

		for (String[] broken : new String[][] { { "value", null }, { "value", "1x" }, { "bookingdate", "2026-13-45" } }) {
			GVRKreditkartenUmsatzDK unreadable = cardStatement();
			if (broken[1] == null) unreadable.getResultData().remove("content.transactions." + broken[0]);
			else unreadable.storeResult("content.transactions." + broken[0], broken[1]);
			expect("card row with " + broken[0] + " " + broken[1] + " fails only the card", FinTSHelper.Json.write(FinTSHelper.alone(id, () -> FinTSHelper.card(id, null, unreadable, false, "EUR"))),
				"{\"type\":\"accountFailed\",\"kind\":\"unreadable\",\"text\":\"" + FinTSHelper.CARD_ROW_UNREADABLE + "\",\"account\":\"1234567890123456\"}");
		}

		GVRKreditkartenUmsatzDK withoutBalance = cardStatement();
		withoutBalance.storeResult("content.balance.value", "x");
		Map<String, Object> kept = FinTSHelper.card(id, null, withoutBalance, false, "EUR");
		expect("card statement without a balance that reads keeps its transactions", kept.get("balance") + " " + rows(kept), "null -19.90 Streaming Beispiel / Musterstadt");
		GVRKreditkartenUmsatzDK signed = cardStatement();
		signed.storeResult("content_2.balance.value", "-80.10");
		signed.storeResult("content_2.balance.date", "2026-13-45");
		expect("card statement with a signed balance in its second part, without currency and with a date that does not read",
			String.valueOf(FinTSHelper.card(id, null, signed, false, "USD").get("balance")), "{type=balance, amount=-80.10, currency=USD, date=null}");
		GVRKreditkartenUmsatzDK first = cardStatement();
		first.storeResult("content_10.balance.value", "-95.00");
		first.storeResult("content_2.balance.value", "80,10");
		first.storeResult("content_2.balance.CreditDebit", "D");
		first.storeResult("content_2.balance.date", "20261112");
		expect("card statement with a balance in two parts: the first part wins", String.valueOf(FinTSHelper.card(id, null, first, false, "EUR").get("balance")),
			"{type=balance, amount=-80.10, currency=EUR, date=2026-11-12}");
		first.storeResult("content.balance.value", "70,00");
		expect("card statement with a balance in its first part", ((Map<?, ?>) FinTSHelper.card(id, null, first, false, "EUR").get("balance")).get("amount"), "70.00");

		GVRKreditkartenUmsatzDK partial = cardStatement();
		expect("card statement in part fails", FinTSHelper.alone(id, () -> FinTSHelper.card(id, null, partial, true, "EUR")).get("code"), "3040");
		GVRKreditkartenUmsatzDK refused = new GVRKreditkartenUmsatzDK();
		refused.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "9010", "Verarbeitung nicht möglich", null));
		expect("card statement that the bank refuses", FinTSHelper.Json.write(FinTSHelper.card(id, null, refused, false, "EUR")),
			"{\"type\":\"result\",\"account\":\"1234567890123456\",\"errors\":[{\"type\":\"error\",\"code\":\"9010\",\"text\":\"Verarbeitung nicht möglich\"}]}");
	}

	/// A card statement with one debit of 19,90 EUR, in the raw data that hbci4java keeps of the answer DIKKU.
	static GVRKreditkartenUmsatzDK cardStatement() {
		GVRKreditkartenUmsatzDK statement = new GVRKreditkartenUmsatzDK();
		statement.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "0020", "ok", null));
		statement.storeResult("content.cardnumber", "1234567890123456");
		cardRow(statement, "content.transactions", "Streaming Beispiel", "19,90", "D");
		statement.storeResult("content.transactions.bookingdate", "2026-11-09");
		statement.storeResult("content.transactions.valuedate", "20261108");
		return statement;
	}

	static void cardRow(GVRKreditkartenUmsatzDK statement, String row, String purpose, String value, String creditDebit) {
		statement.storeResult(row + ".cardnumber", "1234567890123456");
		statement.storeResult(row + ".bookingdate", "2026-11-10");
		statement.storeResult(row + ".valuedate", "2026-11-10");
		statement.storeResult(row + ".value", value);
		statement.storeResult(row + ".currency", "EUR");
		statement.storeResult(row + ".creditdebit", creditDebit);
		statement.storeResult(row + ".purpose", purpose);
		statement.storeResult(row + ".location", "Musterstadt");
	}

	/// The amount and the purpose of each row of a result.
	static String rows(Map<String, Object> result) {
		List<String> all = new ArrayList<>();
		for (Object o : (List<?>) ((Map<?, ?>) result.get("transactions")).get("rows")) all.add(((Map<?, ?>) o).get("amount") + " " + ((Map<?, ?>) o).get("purpose"));
		return String.join(" | ", all);
	}

	/// One message with the card statement of a card and the balance of a giro account of the same login, with the
	/// rows of `card` as the answer DIKKU. hbci4java fills the result of each job of the message from the answer, keeps
	/// what a job throws, and then ends the dialog when a job threw, so the other accounts of the login get nothing.
	/// This check fills the jobs as HBCIDialog does, through `fillJobResult` of the real jobs.
	static String cardAndBalance(GVRKreditkartenUmsatzDK card) {
		FinTSHelper.Passport passport = passport();
		passport.getBPD().setProperty("Params_3.KreditkartenUmsatzDKPar2.SegHead.code", "DKKKU");
		passport.getBPD().setProperty("Params_4.SaldoPar7.SegHead.code", "HKSAL");
		org.kapott.hbci.manager.HBCIHandler handle = new org.kapott.hbci.manager.HBCIHandler("300", passport, true);
		org.kapott.hbci.GV.HBCIJobImpl<?> cardJob = new FinTSHelper.CardJob(handle), balanceJob = (org.kapott.hbci.GV.HBCIJobImpl<?>) handle.newJob("SaldoReq");
		cardJob.setIdx(3);
		balanceJob.setIdx(4);
		HBCIMsgStatus answer = new HBCIMsgStatus();
		answer.globStatus.addRetVal(new HBCIRetVal(null, null, null, "0010", "Nachricht entgegengenommen", null));
		answer.segStatus.addRetVal(new HBCIRetVal("3", null, null, "0020", "Auftrag ausgeführt", null));
		answer.segStatus.addRetVal(new HBCIRetVal("4", null, null, "0020", "Auftrag ausgeführt", null));
		Properties data = answer.getData();
		data.setProperty("GVRes_1.KreditkartenUmsatzDKRes2.SegHead.ref", "3");
		card.getResultData().forEach((key, value) -> {
			if (key.toString().startsWith("content.")) data.setProperty("GVRes_1.KreditkartenUmsatzDKRes2." + key.toString().substring(8), value.toString());
		});
		String saldo = "GVRes_2.SaldoRes7.";
		data.setProperty(saldo + "SegHead.ref", "4");
		data.setProperty(saldo + "KTV.number", "0000202051");
		data.setProperty(saldo + "KTV.KIK.country", "DE");
		data.setProperty(saldo + "KTV.KIK.blz", "12030000");
		data.setProperty(saldo + "kontobez", "Girokonto");
		data.setProperty(saldo + "curr", "EUR");
		data.setProperty(saldo + "booked.CreditDebit", "C");
		data.setProperty(saldo + "booked.BTG.value", "2500.25");
		data.setProperty(saldo + "booked.BTG.curr", "EUR");
		data.setProperty(saldo + "booked.date", "2026-11-12");
		List<String> exceptions = new ArrayList<>();
		for (org.kapott.hbci.GV.HBCIJobImpl<?> job : List.of(cardJob, balanceJob)) {
			try {
				job.fillJobResult(answer, 0);
			} catch (RuntimeException e) {
				exceptions.add(e.getClass().getSimpleName());
			}
		}
		String id = "1234567890123456", other = "DE02120300000000202051";
		Map<String, Object> cardResult = FinTSHelper.alone(id, () -> FinTSHelper.card(id, null, (GVRKreditkartenUmsatzDK) cardJob.getJobResult(), false, "EUR"));
		Map<?, ?> balance = (Map<?, ?>) FinTSHelper.result(other, null, TODAY, (GVRSaldoReq) balanceJob.getJobResult(), null, false).get("balance");
		return "exceptions " + exceptions + " | card " + (cardResult.containsKey("transactions") ? rows(cardResult) : FinTSHelper.Json.write(cardResult))
			+ " | other account " + (balance == null ? "nothing" : balance.get("amount") + " " + balance.get("currency"));
	}

	/// The parameters that the helper sets on the job `name`, with an account as its number and a date as its day.
	static String params(String name, Konto k, String from) {
		List<String> set = new ArrayList<>();
		HBCIJob<?> job = (HBCIJob<?>) java.lang.reflect.Proxy.newProxyInstance(HBCIJob.class.getClassLoader(), new Class<?>[] { HBCIJob.class }, (proxy, method, args) -> {
			if (method.getName().equals("setParam")) set.add(args[0] + "=" + (args[1] instanceof Konto a ? a.number : args[1] instanceof java.util.Date d ? FinTSHelper.day(d) : args[1]));
			return null;
		});
		FinTSHelper.prepare(job, name, k, from, java.time.LocalDate.now());
		return String.join(" ", set);
	}

	/// The errors that decide what the user must do (tasks 1.22 and 1.24 of add-fints-banking, and 1.7, 1.14, and 1.22
	/// of add-tan-handling), with the codes of the FinTS return codes and made-up texts.
	static void errorsOfTheBank() {
		expect("a blocked access comes before a wrong PIN and the end of the dialog", failed(status("9800", "Dialog abgebrochen", "9942", "PIN falsch",
			"9933", "Ihr Zugang ist gesperrt - Bitte informieren Sie Ihren Berater.")),
			"{\"type\":\"failed\",\"code\":\"9933\",\"text\":\"Ihr Zugang ist gesperrt - Bitte informieren Sie Ihren Berater.\"}");
		HBCIMsgStatus warned = status("0020", "Dialoginitialisierung erfolgreich");
		warned.globStatus.addRetVal(new HBCIRetVal(null, null, null, "3938", "Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben.", null));
		HBCIDialogStatus dialog = new HBCIDialogStatus();
		dialog.setInitStatus(warned);
		HBCIExecStatus login = new HBCIExecStatus();
		login.addDialogStatus("erika77", dialog);
		expect("a login with the warning of a PIN block fails the run", FinTSHelper.Json.write(FinTSHelper.failure(thrown(() -> FinTSHelper.requireLogin(login)))),
			"{\"type\":\"failed\",\"code\":\"3938\",\"text\":\"Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben.\"}");
		HBCIMsgStatus noted = status("0020", "Dialoginitialisierung erfolgreich");
		noted.globStatus.addRetVal(new HBCIRetVal(null, null, null, "3076", "Starke Kundenauthentifizierung nicht notwendig", null));
		HBCIDialogStatus fine = new HBCIDialogStatus();
		fine.setInitStatus(noted);
		HBCIExecStatus loggedIn = new HBCIExecStatus();
		loggedIn.addDialogStatus("erika77", fine);
		expect("a login with another warning goes on", thrown(() -> FinTSHelper.requireLogin(loggedIn)), null);

		FinTSHelper.Callback.approvalAsked = false;
		expect("a wrong TAN", failed(status("9050", "Teilweise fehlerhaft", "9941", "TAN ungültig")),
			"{\"type\":\"failed\",\"code\":\"9941\",\"text\":\"TAN ungültig\"}");
		FinTSHelper.Callback.approvalAsked = true;
		expect("a refused TAN after an approval in the app is an approval that did not happen", failed(status("9941", "Freigabe abgelehnt")),
			"{\"type\":\"failed\",\"kind\":\"approvalDeclined\",\"code\":\"9941\",\"text\":\"Freigabe abgelehnt\"}");
		expect("a refused TAN of one order after an approval", FinTSHelper.Json.write(FinTSHelper.problem(refusedJob("9951", "Zeitüberschreitung im Zwei-Schritt-Verfahren"))),
			"{\"type\":\"error\",\"kind\":\"approvalDeclined\",\"code\":\"9951\",\"text\":\"Zeitüberschreitung im Zwei-Schritt-Verfahren\"}");
		expect("another error after an approval keeps its code alone", failed(status("9010", "Verarbeitung nicht möglich")),
			"{\"type\":\"failed\",\"code\":\"9010\",\"text\":\"Verarbeitung nicht möglich\"}");
		FinTSHelper.Callback.approvalAsked = false;
		expect("a refused TAN of one order", FinTSHelper.Json.write(FinTSHelper.problem(refusedJob("9943", "TAN bereits verbraucht"))),
			"{\"type\":\"error\",\"code\":\"9943\",\"text\":\"TAN bereits verbraucht\"}");

		FinTSHelper.Passport passport = passport();
		passport.setAllowedTwostepMechanisms(new ArrayList<>(List.of("999")));
		expect("a user with only the one-step method has no TAN method", FinTSHelper.withoutTanMethod(passport), true);
		expect("the one-step method refused for the login of such a user", refused(passport, status("9075", "Starke Kundenauthentifizierung notwendig")) + " "
			+ refused(passport, status("9800", "Dialog abgebrochen", "9075", "Starke Kundenauthentifizierung notwendig")) + " "
			+ refused(passport, status("9955", "Ein-Schritt-TAN-Verfahren nicht zugelassen")), "true true true");
		expect("an error of another cause while only the one-step method is allowed", refused(passport, status("9010", "Verarbeitungssystem nicht verfügbar")) + " "
			+ refused(passport, status("9942", "PIN falsch", "9075", "Starke Kundenauthentifizierung notwendig")) + " "
			+ refused(passport, status("9933", "Zugang gesperrt", "9955", "Ein-Schritt-TAN-Verfahren nicht zugelassen")), "false false false");
		expect("a failure without a code while only the one-step method is allowed", FinTSHelper.oneStepRefusal(passport,
			new HBCI_Exception("canceled")) + " " + FinTSHelper.oneStepRefusal(passport, new HBCI_Exception("can not connect",
			new java.net.ConnectException("Connection refused"))), "null null");
		expect("the failure of a login without a TAN method keeps the code and the text of the bank", noTanMethod(passport,
			status("9955", "Ein-Schritt-TAN-Verfahren nicht zugelassen")) + " " + noTanMethod(passport, status("9800", "Dialog abgebrochen",
			"9075", "Starke Kundenauthentifizierung notwendig")), "{\"type\":\"failed\",\"kind\":\"noTANMethod\",\"code\":\"9955\","
			+ "\"text\":\"Ein-Schritt-TAN-Verfahren nicht zugelassen\"} {\"type\":\"failed\",\"kind\":\"noTANMethod\",\"code\":\"9075\","
			+ "\"text\":\"Starke Kundenauthentifizierung notwendig\"}");
		expect("a dialog whose login the bank refuses for the one-step method fails with no TAN method", oneStepDialog(), "noTANMethod 9955");
		passport.setAllowedTwostepMechanisms(new ArrayList<>(List.of("999", "922")));
		expect("a user with pushTAN has a TAN method", FinTSHelper.withoutTanMethod(passport) + " " + refused(passport, status("9955", "Ein-Schritt-TAN-Verfahren nicht zugelassen")),
			"false false");
		passport.setAllowedTwostepMechanisms(new ArrayList<>());
		expect("a bank that names no methods of the user", FinTSHelper.withoutTanMethod(passport), false);

		FinTSHelper.Callback.approvalAsked = true;
		new FinTSHelper.Callback(Map.of()).restart();
		expect("a new dialog after a change of the method starts without the approval", FinTSHelper.Callback.approvalAsked, false);

		blockedLogin();
	}

	/// The kind and the code of the failure of a dialog whose login the bank refuses with 9955 for a user whom it
	/// allows only the one-step method, as `dialog` maps it in its catch path.
	static String oneStepDialog() {
		FinTSHelper.Callback callback = new FinTSHelper.Callback(Map.of());
		// As connect() sets them, so that hbci4java asks nothing on the console.
		callback.host = "fints.example.com/fints";
		callback.port = 443;
		PassportData data = passportData();
		data.twostepMechs = new ArrayList<>(List.of("999"));
		FinTSHelper.Passport.loaded = data;
		try {
			FinTSHelper.dialog("refresh", Map.of("accounts", List.of()), callback, p -> {
				throw new ProcessException("init", status("9955", "Ein-Schritt-TAN-Verfahren nicht zugelassen"));
			});
			return "no failure";
		} catch (FinTSHelper.Failure f) {
			return f.kind + " " + f.code;
		} catch (IOException | RuntimeException e) {
			return e.getClass().getSimpleName();
		} finally {
			FinTSHelper.Passport.loaded = null;
		}
	}

	static boolean refused(FinTSHelper.Passport passport, HBCIMsgStatus status) {
		return FinTSHelper.oneStepRefusal(passport, new ProcessException("init", status)) != null;
	}

	static String noTanMethod(FinTSHelper.Passport passport, HBCIMsgStatus status) {
		ProcessException e = new ProcessException("init", status);
		return FinTSHelper.Json.write(FinTSHelper.failure(FinTSHelper.noTanMethod(FinTSHelper.oneStepRefusal(passport, e), e)));
	}

	/// The warning 3938 in the answer to a dialog initialization, which hbci4java counts as a successful login.
	static void blockedLogin() {
		Properties upd = new Properties();
		upd.setProperty("KInfo.KTV.number", "0000202051");
		upd.setProperty("KInfo.KTV.KIK.country", "DE");
		upd.setProperty("KInfo.KTV.KIK.blz", "12030000");
		upd.setProperty("KInfo.iban", "DE02120300000000202051");
		upd.setProperty("KInfo.customerid", "erika77");
		upd.setProperty("KInfo.cur", "EUR");
		upd.setProperty("KInfo.konto", "Girokonto");
		FinTSHelper.Passport passport = passport(upd);
		HBCIMsgStatus answer = status();
		answer.globStatus.addRetVal(new HBCIRetVal(null, null, null, "0020", "Dialoginitialisierung erfolgreich", null));
		answer.segStatus.addRetVal(new HBCIRetVal(null, null, null, "3938", "Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben.", null));
		answer.getData().setProperty("MsgHead.dialogid", "D-3938");
		DialogContext login = DialogContext.create(null, passport);
		try {
			Method update = DialogContext.class.getDeclaredMethod("update", HBCIMsgStatus.class);
			update.setAccessible(true);
			update.invoke(login, answer);
		} catch (ReflectiveOperationException e) {
			failures.add("dialog context: " + e);
		}
		String blocked = "{\"type\":\"failed\",\"code\":\"3938\",\"text\":\"Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben.\"}";
		expect("the warning of a PIN block fails the dialog initialization", json(thrown(() -> passport.onDialogEvent(DialogEvent.MSG_SENT, login))), blocked);
		expect("no order after the warning of a PIN block", json(thrown(() -> passport.onDialogEvent(DialogEvent.JOBS_CREATED, login))), blocked);
		expect("no further message after the warning of a PIN block", json(thrown(() -> passport.onDialogEvent(DialogEvent.MSG_CREATE, login))), blocked);
		expect("the setup login after the warning of a PIN block", json(thrown(passport::requireUnblocked)), blocked);
		expect("a passport without the warning lets the setup go on", thrown(passport()::requireUnblocked), null);

		// hbci4java keeps the failed request of the TAN media to itself, so HBCIHandler returns, and the setup goes on.
		expect("the setup after a login whose request of the TAN media got the warning of a PIN block fails and lists no accounts",
			loggedIn("accounts", passport), blocked + " sent nothing");
		expect("the setup after a login without the warning lists the accounts", loggedIn("accounts", passport(upd)).replaceAll("\"data\":\"[^\"]*\"", "\"data\":…"),
			"nothing thrown sent {\"type\":\"accounts\",\"accounts\":[{\"type\":\"account\",\"number\":\"0000202051\",\"iban\":\"DE02120300000000202051\","
				+ "\"bic\":\"BYLADEM1001\",\"product\":\"Girokonto\",\"currency\":\"EUR\"}]}\n{\"type\":\"state\",\"data\":…}");
	}

	/// The failure of the rest of a dialog after the login, and the lines that it sent to the app.
	static String loggedIn(String type, FinTSHelper.Passport passport) {
		PrintStream pipe = FinTSHelper.out;
		ByteArrayOutputStream lines = new ByteArrayOutputStream();
		FinTSHelper.out = new PrintStream(lines, true, StandardCharsets.UTF_8);
		try {
			Throwable failure = thrown(() -> {
				try {
					FinTSHelper.loggedIn(type, Map.of(), new FinTSHelper.Callback(Map.of()), new FinTSHelper.Bank(null, passport), passport);
				} catch (IOException e) {
					throw new java.io.UncheckedIOException(e);
				}
			});
			String sent = lines.toString(StandardCharsets.UTF_8).trim();
			return json(failure) + " sent " + (sent.isEmpty() ? "nothing" : sent);
		} finally {
			FinTSHelper.out = pipe;
		}
	}

	static String json(Throwable e) {
		return e == null ? "nothing thrown" : FinTSHelper.Json.write(FinTSHelper.failure(e));
	}

	/// A message status with the errors of the codes and texts.
	static HBCIMsgStatus status(String... codesAndTexts) {
		HBCIMsgStatus status = new HBCIMsgStatus();
		for (int i = 0; i < codesAndTexts.length; i += 2) status.segStatus.addRetVal(new HBCIRetVal(null, null, null, codesAndTexts[i], codesAndTexts[i + 1], null));
		return status;
	}

	static String failed(HBCIMsgStatus status) {
		return FinTSHelper.Json.write(FinTSHelper.failure(new ProcessException("execute", status)));
	}

	static GVRSaldoReq refusedJob(String code, String text) {
		GVRSaldoReq result = new GVRSaldoReq();
		result.jobStatus.addRetVal(new HBCIRetVal(null, null, null, code, text, null));
		return result;
	}

	static String needtan(Properties bpd, String[] orders) {
		List<String> all = new ArrayList<>();
		for (int i = 0; i < orders.length; i++) all.add(orders[i] + "=" + bpd.getProperty("Params_" + (i + 1) + ".PinTanPar1.ParPinTan.PinTanGV_" + (i + 1) + ".needtan"));
		return String.join(" ", all);
	}

	/// A custody account balance as hbci4java parses it from MT535: the statement of one day, the total
	/// of the bank when it sends one, and the holdings with their values.
	static GVRWPDepotList holdings(String day, BigDecimalValue total, GVRWPDepotList.Entry.Gattung... positions) {
		GVRWPDepotList result = new GVRWPDepotList();
		result.jobStatus.addRetVal(new HBCIRetVal(null, null, null, "0020", "ok", null));
		GVRWPDepotList.Entry entry = new GVRWPDepotList.Entry();
		entry.timestamp = FinTSHelper.date(day);
		entry.total = total;
		for (GVRWPDepotList.Entry.Gattung g : positions) entry.addEntry(g);
		result.addEntry(entry);
		return result;
	}

	/// The account that a refresh of `id` alone reads.
	static Konto found(Konto[] accounts, String id) {
		return FinTSHelper.resolve(accounts, List.of(Map.of("id", id)), Map.of())[0];
	}

	/// The accounts of a refresh by their names, in the order of `ids`. An ID can hold the IBAN of the app after "=".
	static String resolved(Map<String, Konto> accounts, String... ids) {
		List<Map<String, Object>> requested = new ArrayList<>();
		for (String id : ids) requested.add(FinTSHelper.message("account", "id", id.split("=")[0], "iban", id.contains("=") ? id.split("=")[1] : null));
		List<String> names = new ArrayList<>();
		for (Konto k : FinTSHelper.resolve(accounts.values().toArray(new Konto[0]), requested, Map.of())) {
			names.add(accounts.entrySet().stream().filter(e -> e.getValue() == k).map(Map.Entry::getKey).findFirst().orElse("none"));
		}
		return String.join(" ", names);
	}

	/// How a refresh finds its accounts, and which IBAN of the app it takes (issue #654).
	static void accountsByIBAN() {
		String iban = "DE02120300000000202051", austrian = "AT611904300234573201";
		Konto giro = listed("202051", null, null);
		expect("an account whose IBAN the bank no longer sends, by the IBAN", found(new Konto[] {listed("9", null, null), giro}, iban) == giro, true);
		expect("two accounts with the number of an IBAN", found(new Konto[] {listed("202051", "00", null), listed("202051", "01", null)}, iban), null);

		// No order of the requests or of the accounts may change the accounts, and no two requests may get one.
		for (boolean reversed : new boolean[] {false, true}) {
			String order = reversed ? ", listed in reverse" : "";
			Map<String, Konto> currencies = inOrder(reversed, "euro", listed("202051", null, iban), "dollar", listed("202051", null, null));
			expect("the IBAN and the number of two accounts with one number" + order, resolved(currencies, iban, "202051"), "euro dollar");
			expect("the number and the IBAN of two accounts with one number" + order, resolved(currencies, "202051", iban), "dollar euro");
			expect("the number alone names the account without an IBAN" + order, resolved(currencies, "202051"), "dollar");
			expect("the number names the account with the IBAN that the app knows" + order, resolved(currencies, "202051=" + iban), "euro");
			Map<String, Konto> subaccounts = inOrder(reversed, "A", listed("202051", "00", null), "B", listed("202051", "01", iban));
			expect("a subaccount with the IBAN of another one" + order, resolved(subaccounts, "202051/00=" + iban, iban), "A B");
			expect("a subaccount after the other one with the IBAN" + order, resolved(subaccounts, iban, "202051/00=" + iban), "B A");
			Map<String, Konto> lost = inOrder(reversed, "A", listed("202051", "00", null), "other", listed("9", null, null));
			expect("a lost IBAN names no account that another request names" + order, resolved(lost, iban, "202051/00"), "none A");
			expect("a lost IBAN after the request that names its account" + order, resolved(lost, "202051/00", iban), "A none");
			Map<String, Konto> copied = inOrder(reversed, "A", listed("202051", "00", iban), "B", listed("202051", "01", iban));
			expect("two subaccounts with one IBAN, by their numbers" + order, resolved(copied, "202051/00", "202051/01"), "A B");
		}
		expect("a number of two accounts with different IBANs", resolved(inOrder(false, "A", listed("202051", null, iban), "B", listed("202051", null, "DE75512108001245126199")), "202051"), "none");

		expect("a valid IBAN with the bank code and the number of the account", FinTSHelper.fits(iban, giro), true);
		expect("the number of the account with leading zeros", FinTSHelper.fits(iban, listed("0000202051", null, null)), true);
		Konto otherBank = listed("202051", null, null);
		otherBank.blz = "12030001";
		expect("an IBAN of another bank", FinTSHelper.fits(iban, otherBank), false);
		expect("an IBAN of another account", FinTSHelper.fits(iban, listed("202052", null, null)), false);
		expect("an IBAN for a card number", FinTSHelper.fits(iban, listed("1234567890123456", null, null)), false);
		expect("an account without a number or a bank code", FinTSHelper.fits(iban, new Konto()), false);
		expect("an IBAN with wrong check digits", FinTSHelper.fits("DE03120300000000202051", giro), false);
		expect("a valid IBAN of another country for a German account", FinTSHelper.fits(austrian, giro), false);
		Konto abroad = listed("234573201", null, null);
		abroad.country = "AT";
		expect("a valid IBAN of the country of the account", FinTSHelper.fits(austrian, abroad), true);
		expect("a German IBAN for an account abroad", FinTSHelper.fits(iban, abroad), false);

		expect("an account takes the known IBAN that fits", known(giro, new Konto[] {giro}, null, "202051", iban), iban);
		expect("an account takes the IBAN of its ID with spaces and small letters", known(listed("202051", null, null), new Konto[0], null, "de02 1203 0000 0000 2020 51"), iban);
		expect("an IBAN of the bank wins", known(listed("202051", null, "DE00BANK"), new Konto[0], iban), "DE00BANK");
		expect("an IBAN that the bank sent for another entry", known(listed("202051", null, null), new Konto[] {listed("9", null, iban)}, iban), null);
		expect("an IBAN that fits another entry with the same number", known(listed("202051", null, null), new Konto[] {listed("202051", null, null)}, iban), null);
		expect("an IBAN that fits a subaccount too", known(listed("202051", "00", null), new Konto[] {listed("0000202051", "01", null)}, iban), null);
		expect("an IBAN beside an account with another number", known(listed("202051", null, null), new Konto[] {listed("202052", null, null)}, iban), iban);

		expect("keeps the IBAN of the only entry with a number", kept(new String[][] {{"202051", "", iban}}, new String[][] {{"202051", "", ""}}), "[" + iban + "]");
		expect("keeps the IBAN for the first of two entries with one KTV", kept(new String[][] {{"202051", "", iban}, {"202051", "", ""}}, new String[][] {{"202051", "", ""}, {"202051", "", ""}}), "[" + iban + ", null]");
		expect("keeps no IBAN of the second of two entries with one KTV", kept(new String[][] {{"202051", "", ""}, {"202051", "", iban}}, new String[][] {{"202051", "", ""}, {"202051", "", ""}}), "[null, null]");
		expect("keeps the IBAN for the first entry when its KTV comes twice later", kept(new String[][] {{"202051", "", iban}}, new String[][] {{"202051", "", ""}, {"202051", "", ""}}), "[" + iban + ", null]");
		expect("keeps the IBAN of a subaccount for this subaccount, listed in another order", kept(new String[][] {{"202051", "00", ""}, {"202051", "01", iban}},
			new String[][] {{"202051", "01", ""}, {"202051", "00", ""}}), "[" + iban + ", null]");
		expect("keeps no IBAN that two subaccounts have", kept(new String[][] {{"202051", "00", iban}, {"202051", "01", iban}}, new String[][] {{"202051", "00", ""}, {"202051", "01", ""}}), "[null, null]");
		expect("puts no IBAN back that the bank now sends for another entry", kept(new String[][] {{"202051", "00", iban}}, new String[][] {{"202051", "00", ""}, {"202051", "01", iban}}),
			"[null, " + iban + "]");

		Konto shortNumber = listed("4711", "00", null);
		HBCI_Exception inner = new HBCI_Exception("element my.number has an invalid value: 4711/00, after 10000 ms with code 3000");
		expect("the diagnostic of an order that was not built names the cause without the account number, and masks whole numbers only", FinTSHelper.cause(shortNumber, inner),
			"FinTSHelper: an order was not built: HBCI_Exception: element my.number has an invalid value: •••/•••, after 10000 ms with code 3000");
		Map<?, ?> unbuilt = FinTSHelper.unbuilt(shortNumber, new HBCI_Exception("error while adding task Saldo8 to current dialog", inner));
		expect("an order that was not built for another reason", unbuilt.get("kind") + ": " + unbuilt.get("text"),
			"orderNotBuilt: Moneten could not build the request for this account from the data that the bank sent.");
	}

	/// The IBANs of the account data `later`, after a passport noted those of `first`. An entry is its number, its
	/// subnumber, and its IBAN.
	private static List<String> kept(String[][] first, String[][] later) {
		FinTSHelper.Passport passport = passport();
		for (String[][] entries : new String[][][] {first, later}) {
			Properties upd = new Properties();
			for (int i = 0; i < entries.length; i++) {
				String account = "KInfo" + (i == 0 ? "" : "_" + (i + 1)) + ".KTV.";
				upd.setProperty(account + "KIK.country", "DE");
				upd.setProperty(account + "KIK.blz", "12030000");
				upd.setProperty(account + "number", entries[i][0]);
				if (!entries[i][1].isEmpty()) upd.setProperty(account + "subnumber", entries[i][1]);
				if (!entries[i][2].isEmpty()) upd.setProperty(account + "iban", entries[i][2]);
			}
			passport.setUPD(upd);
			passport.keepIBANs();
		}
		return java.util.Arrays.stream(passport.getAccounts()).map(k -> k.iban).toList();
	}

	private static String known(Konto k, Konto[] others, String... ibans) {
		Konto[] accounts = java.util.stream.Stream.concat(java.util.Arrays.stream(others), java.util.stream.Stream.of(k)).toArray(Konto[]::new);
		FinTSHelper.useKnownIBAN(accounts, k, ibans);
		return k.iban;
	}

	private static Map<String, Konto> inOrder(boolean reversed, String a, Konto first, String b, Konto second) {
		Map<String, Konto> accounts = new java.util.LinkedHashMap<>();
		if (reversed) accounts.put(b, second);
		accounts.put(a, first);
		accounts.put(b, second);
		return accounts;
	}

	/// A German account of the account data with these values.
	static Konto listed(String number, String subnumber, String iban) {
		Konto k = new Konto();
		k.country = "DE";
		k.blz = "12030000";
		k.number = number;
		k.subnumber = subnumber;
		k.iban = iban;
		return k;
	}

	/// An account of the FinTS type `type` that the bank parameters allow `orders` for.
	static Konto allowing(String type, String... orders) {
		Konto k = new Konto();
		k.acctype = type;
		k.allowedGVs = new ArrayList<>(List.of(orders));
		return k;
	}

	static GVRWPDepotList.Entry.Gattung holding(String value, String currency) {
		GVRWPDepotList.Entry.Gattung g = new GVRWPDepotList.Entry.Gattung();
		g.isin = "DE0001234567";
		g.saldo_type = GVRWPDepotList.Entry.SALDO_TYPE_STCK;
		g.saldo = new BigDecimalValue(BigDecimal.ONE, "");
		g.depotwert = new BigDecimalValue(new BigDecimal(value), currency);
		return g;
	}

	/// A passport with made-up bank parameters: a PIN of 5 to 10 characters, and the methods pushTAN 2.0
	/// (an approval in the app), chipTAN QR, and mobileTAN with a TAN medium, all three allowed for the user.
	static FinTSHelper.Passport passport() {
		return passport(null);
	}

	/// A passport with the parameters of a made-up bank, and with the accounts of `upd` when it is not null.
	static FinTSHelper.Passport passport(Properties upd) {
		PassportData d = passportData();
		d.upd = upd;
		FinTSHelper.Passport.loaded = d;
		FinTSHelper.Passport passport = new FinTSHelper.Passport();
		FinTSHelper.Passport.loaded = null;
		return passport;
	}

	/// The user ID and the customer ID of a passport from a state with `userId` and `customerId`, for a
	/// command with the login name `user`.
	static String restoredLogin(String userId, String customerId, String user) {
		return restoredLogin(null, userId, customerId, user);
	}

	/// The same at the FinTS address `host`, or at the made-up bank when it is null.
	static String restoredLogin(String host, String userId, String customerId, String user) {
		PassportData d = passportData();
		if (host != null) d.host = host;
		d.userId = userId;
		d.customerId = customerId;
		FinTSHelper.Passport.loaded = d;
		FinTSHelper.Passport.user = user;
		FinTSHelper.Passport passport = new FinTSHelper.Passport();
		FinTSHelper.Passport.loaded = null;
		FinTSHelper.Passport.user = null;
		return passport.getUserId() + " " + passport.getCustomerId();
	}

	/// The data of the passport of a made-up bank.
	static PassportData passportData() {
		Properties bpd = new Properties();
		bpd.setProperty("Params_1.PinTanPar1.ParPinTan.pinlen_min", "5");
		bpd.setProperty("Params_1.PinTanPar1.ParPinTan.pinlen_max", "10");
		String[][] methods = {{"922", "pushTAN 2.0", "Decoupled", "Decoupled", ""}, {"913", "chipTAN QR", "", "Q1S", ""}, {"901", "mobileTAN", "mobileTAN", "mTAN", "2"}};
		for (int i = 0; i < methods.length; i++) {
			String header = "Params_2.TAN2StepPar6.ParTAN2Step.TAN2StepParams" + (i + 1) + ".";
			bpd.setProperty(header + "secfunc", methods[i][0]);
			bpd.setProperty(header + "name", methods[i][1]);
			bpd.setProperty(header + "zkamethod_name", methods[i][2]);
			bpd.setProperty(header + "id", methods[i][3]);
			bpd.setProperty(header + "needtanmedia", methods[i][4]);
		}
		PassportData d = new PassportData();
		d.country = "DE";
		d.blz = "12030000";
		d.host = "fints.example.com/fints";
		d.port = 443;
		d.userId = "erika77";
		d.customerId = "erika77";
		d.filter = "Base64";
		d.hbciVersion = "300";
		d.bpd = bpd;
		d.twostepMechs = new ArrayList<>(List.of("901", "913", "922"));
		d.tanMethod = "922";
		return d;
	}

	/// The requests of the callbacks for the PIN and the TAN, with made-up answers.
	static void pinTan() {
		FinTSHelper.Passport passport = passport();
		List<String> asked = new ArrayList<>();
		List<String> answers = new ArrayList<>(List.of("48151", "16234"));
		FinTSHelper.Callback callback = new FinTSHelper.Callback(Map.of()) {
			@Override
			String ask(Map<String, Object> request) {
				asked.add(FinTSHelper.Json.write(request));
				return answers.isEmpty() ? "" : answers.remove(0);
			}
		};
		StringBuffer data = new StringBuffer();
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_PIN, "", 0, data);
		expect("PIN request with the rules of the bank", String.join(" ", asked) + " -> " + data,
			"{\"type\":\"ask\",\"kind\":\"pin\",\"rules\":{\"type\":\"rules\",\"minLength\":5,\"maxLength\":10}} -> 48151");
		expect("PIN of the request masked in diagnostics", Out.bank("Anmeldung mit 48151 fehlgeschlagen"), "Anmeldung mit ••• fehlgeschlagen");
		data = new StringBuffer();
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_PIN, "", 0, data);
		expect("the next dialog of the run uses the PIN again", asked.size() + " -> " + data, "1 -> 48151");
		callback.callback(passport, FinTSHelper.Callback.WRONG_PIN, "", 0, new StringBuffer());
		data = new StringBuffer();
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_PIN, "", 0, data);
		expect("a rejected PIN is asked for again", asked.get(asked.size() - 1) + " -> " + data,
			"{\"type\":\"ask\",\"kind\":\"pin\",\"rejected\":{\"type\":\"rejected\",\"text\":\"The bank did not accept the PIN.\"},"
				+ "\"rules\":{\"type\":\"rules\",\"minLength\":5,\"maxLength\":10}} -> 16234");

		asked.clear();
		answers.add("901");
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_SECMECH, "", 0, new StringBuffer("901:mobileTAN|913:chipTAN QR|922:pushTAN 2.0"));
		String methods = "[{\"type\":\"method\",\"id\":\"901\",\"name\":\"mobileTAN\",\"medium\":true,\"delivery\":\"sms\"},"
			+ "{\"type\":\"method\",\"id\":\"913\",\"name\":\"chipTAN QR\",\"delivery\":\"qr\"},"
			+ "{\"type\":\"method\",\"id\":\"922\",\"name\":\"pushTAN 2.0\",\"delivery\":\"push\"}]";
		expect("TAN methods with their medium and what the bank sends", asked.get(0),
			"{\"type\":\"ask\",\"kind\":\"tanMethod\",\"purpose\":\"login\",\"methods\":" + methods + "}");

		asked.clear();
		answers.add("482915");
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "pushTAN 2.0\nHinweis\n\nBitte TAN eingeben", 0, new StringBuffer());
		expect("a TAN request offers the methods to change to", asked.get(0),
			"{\"type\":\"ask\",\"kind\":\"tan\",\"purpose\":\"login\",\"prompt\":\"Bitte TAN eingeben\",\"current\":\"922\",\"method\":\"pushTAN 2.0\",\"methods\":" + methods + "}");

		// hbci4java asks for no method when the bank allows a single one, as Oberbank with only xTAN by SMS (#236), so the
		// TAN request names that method, from which the app knows that the bank offers no app.
		PassportData single = passportData();
		single.twostepMechs = new ArrayList<>(List.of("901"));
		single.tanMethod = "901";
		FinTSHelper.Passport.loaded = single;
		FinTSHelper.Passport onlySMS = new FinTSHelper.Passport();
		FinTSHelper.Passport.loaded = null;
		asked.clear();
		answers.add("482915");
		callback.callback(onlySMS, FinTSHelper.Callback.NEED_PT_TAN, "mobileTAN\n\nBitte geben Sie die xTAN aus der SMS ein.", 0, new StringBuffer());
		expect("a TAN request of the single method that the bank allows names it", asked.get(0),
			"{\"type\":\"ask\",\"kind\":\"tan\",\"purpose\":\"login\",\"prompt\":\"Bitte geben Sie die xTAN aus der SMS ein.\",\"current\":\"901\","
				+ "\"method\":\"mobileTAN\",\"methods\":[{\"type\":\"method\",\"id\":\"901\",\"name\":\"mobileTAN\",\"medium\":true,\"delivery\":\"sms\"}]}");

		history(passport, callback, asked, answers);

		passport.setPersistentData(FinTSHelper.Passport.KEY_PD_HHDUC, "0388A01239230520422");
		passport.setPersistentData(FinTSHelper.Passport.KEY_PD_HHDUC, null);
		expect("challenge data without a flicker code", FinTSHelper.Json.write(FinTSHelper.failure(thrown(() ->
			callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "chipTAN optisch\n\n\nBitte TAN erzeugen", 0, new StringBuffer())))),
			"{\"type\":\"failed\",\"kind\":\"invalidChallenge\",\"text\":\"The bank responded with an invalid challenge.\"}");

		FinTSHelper.Inbox.queue.add(new java.util.HashMap<>(Map.of("type", "answer", "id", "7", "method", "913")));
		Throwable changed = thrown(() -> FinTSHelper.Inbox.answer(7));
		expect("an answer with a method changes the method", changed instanceof FinTSHelper.SwitchMethod s ? s.method : changed, "913");
		FinTSHelper.Inbox.queue.add(new java.util.HashMap<>(Map.of("type", "answer", "id", "8", "method", "901")));
		expect("a method chosen while the approval waits", FinTSHelper.Inbox.switchFor(8) + " " + FinTSHelper.Inbox.switchFor(8) + " " + FinTSHelper.Inbox.queue.size(),
			"901 null 0");
		callback.switchTo = "913";
		expect("no request after a change of the method",
			thrown(() -> callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "", 0, new StringBuffer())) instanceof FinTSHelper.SwitchMethod, true);
		expect("a connection after a change of the method, for the end of the old dialog",
			thrown(() -> callback.callback(passport, FinTSHelper.Callback.NEED_CONNECTION, "", 0, new StringBuffer())), null);

		HBCIMsgStatus answer = new HBCIMsgStatus();
		answer.globStatus.addRetVal(new HBCIRetVal(null, null, null, "3955", "Sicherheitsfreigabe erfolgt über anderen Kanal", null));
		answer.getData().setProperty("MsgHead.dialogid", "D-4711");
		try {
			DialogContext login = DialogContext.create(null, passport);
			Method update = DialogContext.class.getDeclaredMethod("update", HBCIMsgStatus.class);
			update.setAccessible(true);
			update.invoke(login, answer);
			thrown(() -> passport.onDialogEvent(DialogEvent.MSG_SENT, login));
		} catch (ReflectiveOperationException e) {
			failures.add("dialog context: " + e);
		}
		expect("the dialog that the bank keeps open after a change of the method", passport.open == null ? null : passport.open.getDialogId(), "D-4711");
		callback.status(passport, FinTSHelper.Callback.STATUS_DIALOG_END_DONE, new Object[] {answer});
		expect("a dialog that hbci4java ended", passport.open, null);
	}

	/// The purpose of a challenge, the mark of a challenge that may be for older transactions, and the 90 days
	/// after the user canceled it (task 1.9 of add-fints-banking).
	static void history(FinTSHelper.Passport passport, FinTSHelper.Callback callback, List<String> asked, List<String> answers) {
		FinTSHelper.Passport sending = passport();
		try {
			DialogContext dialog = DialogContext.create(null, sending);
			thrown(() -> sending.onDialogEvent(DialogEvent.JOBS_CREATED, dialog));
		} catch (RuntimeException e) {
			failures.add("dialog context: " + e);
		}
		expect("hbci4java sent the orders, so a challenge from then on is for the download", sending.jobsSent + " " + FinTSHelper.Callback.purpose(sending),
			"true download");
		org.kapott.hbci.GV.HBCIJob transactions = job(new ArrayList<>()), balance = job(new ArrayList<>());
		callback.fullHistory.add(transactions);
		callback.jobs.put(transactions, 0);
		callback.jobs.put(balance, 0);
		callback.lastProgress = 0;
		callback.status(passport, FinTSHelper.Callback.STATUS_SEND_TASK, new Object[] {transactions});
		asked.clear();
		answers.add("482915");
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "pushTAN 2.0\n\nBitte TAN eingeben", 0, new StringBuffer());
		expect("a challenge before the orders is for the login, also in a refresh of the full history", asked.get(0).contains("\"purpose\":\"login\"")
			+ " " + asked.get(0).contains("history"), "true false");
		passport.jobsSent = true;
		asked.clear();
		answers.add("482915");
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "pushTAN 2.0\n\nBitte TAN eingeben", 0, new StringBuffer());
		expect("a challenge after the orders of a refresh of the full history may be for older transactions",
			asked.get(0).contains("\"purpose\":\"download\"") + " " + asked.get(0).contains("\"history\":true"), "true true");
		callback.status(passport, FinTSHelper.Callback.STATUS_SEND_TASK, new Object[] {balance});
		asked.clear();
		answers.add("482915");
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "pushTAN 2.0\n\nBitte TAN eingeben", 0, new StringBuffer());
		expect("a challenge of the balance in the same refresh is not for older transactions", asked.get(0).contains("history"), false);
		callback.status(passport, FinTSHelper.Callback.STATUS_SEND_TASK, new Object[] {transactions});
		callback.fullHistory.clear();
		callback.jobs.clear();
		callback.lastProgress = -1;
		asked.clear();
		answers.add("482915");
		callback.callback(passport, FinTSHelper.Callback.NEED_PT_TAN, "pushTAN 2.0\n\nBitte TAN eingeben", 0, new StringBuffer());
		expect("a challenge of a refresh of 90 days is not for older transactions", asked.get(0).contains("history"), false);
		passport.jobsSent = false;

		FinTSHelper.Inbox.queue.add(new java.util.HashMap<>(Map.of("type", "answer", "id", "9", "skip", true)));
		expect("a skipped challenge ends the dialog", thrown(() -> FinTSHelper.Inbox.answer(9)) instanceof FinTSHelper.SkipHistory, true);
		FinTSHelper.Inbox.queue.add(new java.util.HashMap<>(Map.of("type", "answer", "id", "10", "skip", true)));
		expect("an approval for older transactions that the user canceled", FinTSHelper.Inbox.skipped(10) + " " + FinTSHelper.Inbox.skipped(10)
			+ " " + FinTSHelper.Inbox.queue.size(), "true false 0");
		java.time.LocalDate today = java.time.LocalDate.of(2026, 11, 15);
		expect("after a canceled challenge for older transactions the full history becomes 90 days, and a first day stays",
			FinTSHelper.from(null, true, today) + " " + FinTSHelper.from("2026-11-01", true, today)
				+ " " + FinTSHelper.from(null, false, today), "2026-08-17 2026-11-01 null");
		FinTSHelper.Callback restarting = new FinTSHelper.Callback(Map.of());
		restarting.skipHistory = true;
		restarting.fullHistory.add(transactions);
		expect("the next dialog after a canceled challenge for older transactions", restarting.restarts() + " "
			+ (thrown(restarting::checkSwitch) instanceof FinTSHelper.SkipHistory), "true true");
		restarting.restart();
		expect("asks for 90 days and asks the user nothing more for the old dialog", restarting.narrowed + " " + restarting.restarts() + " "
			+ restarting.fullHistory, "true false []");
	}

	/// The TAN media that hbci4java gets for each list of media it offers, starting from the medium
	/// of the state. The user would choose "Karte 1".
	static String medium(String saved, String... offers) {
		int[] asked = {0};
		FinTSHelper.Callback callback = new FinTSHelper.Callback(Map.of()) {
			@Override
			String ask(Map<String, Object> request) {
				asked[0]++;
				return "Karte 1";
			}
		};
		callback.tanMedium = saved;
		List<String> chosen = new ArrayList<>();
		for (String offer : offers) {
			StringBuffer data = new StringBuffer(offer);
			callback.callback(null, FinTSHelper.Callback.NEED_PT_TANMEDIA, "", 0, data);
			chosen.add(data.toString());
		}
		return String.join(" ", chosen) + ", asked " + asked[0];
	}

	/// What MacTrust makes of the verdict of the app for a server fints.example.com, and the request
	/// it sent.
	static String trust(X509Certificate certificate, String verdict) {
		List<String> sent = new ArrayList<>();
		FinTSHelper.Callback callback = new FinTSHelper.Callback(Map.of()) {
			@Override
			String ask(Map<String, Object> request) {
				sent.add(request.get("type") + " " + request.get("host") + " " + ((List<?>) request.get("chain")).size());
				return verdict;
			}
		};
		String outcome;
		try {
			new FinTSHelper.MacTrust(callback).check(new X509Certificate[] {certificate}, "fints.example.com");
			outcome = "accepted";
		} catch (CertificateException e) {
			outcome = e.getMessage();
		}
		return outcome + "; " + String.join(", ", sent);
	}

	static Throwable thrown(Runnable run) {
		try {
			run.run();
			return null;
		} catch (RuntimeException e) {
			return e;
		}
	}

	static String refusal(Runnable run) {
		try {
			run.run();
			return "accepted";
		} catch (FinTSHelper.Failure f) {
			return f.kind + ": " + f.getMessage();
		}
	}

	/// The lines that the helper sends to the app while `run` runs.
	static List<String> sent(Runnable run) {
		java.io.PrintStream app = FinTSHelper.out;
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		FinTSHelper.out = new java.io.PrintStream(bytes, true, StandardCharsets.UTF_8);
		try {
			run.run();
		} finally {
			FinTSHelper.out = app;
		}
		String text = bytes.toString(StandardCharsets.UTF_8);
		return text.isEmpty() ? List.of() : List.of(text.split("\n"));
	}

	/// An order that records the first day it asks for.
	static org.kapott.hbci.GV.HBCIJob job(List<String> startdates) {
		return (org.kapott.hbci.GV.HBCIJob) java.lang.reflect.Proxy.newProxyInstance(SelfTest.class.getClassLoader(),
			new Class<?>[] {org.kapott.hbci.GV.HBCIJob.class}, (proxy, method, args) -> {
				if (method.getName().equals("setParam") && "startdate".equals(args[0])) startdates.add(FinTSHelper.day((java.util.Date) args[1]));
				return null;
			});
	}

	/// A made-up bank with the account "Girokonto" for a dialog without a network. `during` runs while the bank
	/// answers the orders.
	record MadeUpBank(FinTSHelper.Callback callback, List<String> startdates, List<Boolean> fullHistory, Runnable during) implements FinTSHelper.Orders {
		public Konto[] accounts() {
			Konto giro = new Konto();
			giro.iban = "DE02120300000000202051";
			giro.curr = "EUR";
			return new Konto[] {giro};
		}

		public List<String> jobs(Konto k) {
			return List.of("SaldoReq", "KUmsAll");
		}

		public org.kapott.hbci.GV.HBCIJob newJob(String name, Konto k) {
			return job(startdates);
		}

		public HBCIExecStatus execute() {
			fullHistory.add(!callback.fullHistory.isEmpty());
			during.run();
			return new HBCIExecStatus();
		}

		public void close() {
		}
	}

	/// A refresh of the full history in a dialog with a made-up bank: what it asks for, and how a cancel of the
	/// challenge for older transactions ends the dialog for one of 90 days (task 1.9 of add-fints-banking).
	static void historyDialog() {
		String ninety = java.time.LocalDate.now().minusDays(90).toString();
		List<Map<String, Object>> requested = List.of(Map.of("id", "DE02120300000000202051"));
		FinTSHelper.Passport passport = passport();

		FinTSHelper.Callback full = new FinTSHelper.Callback(Map.of());
		MadeUpBank bank = new MadeUpBank(full, new ArrayList<>(), new ArrayList<>(), () -> { });
		List<String> lines = sent(() -> FinTSHelper.refresh(bank, passport, bank.accounts(), requested, full));
		expect("a refresh of the full history marks its challenges, and asks from no first day", bank.fullHistory() + " " + bank.startdates(), "[true] []");
		expect("a refresh without a cancel ends with the result of the account", lines.get(lines.size() - 1).contains("\"account\":\"DE02120300000000202051\""), true);

		FinTSHelper.Callback narrowed = new FinTSHelper.Callback(Map.of());
		narrowed.narrowed = true;
		MadeUpBank ninetyDays = new MadeUpBank(narrowed, new ArrayList<>(), new ArrayList<>(), () -> { });
		sent(() -> FinTSHelper.refresh(ninetyDays, passport, ninetyDays.accounts(), requested, narrowed));
		expect("after a canceled challenge for older transactions the refresh asks for 90 days", ninetyDays.fullHistory() + " " + ninetyDays.startdates(),
			"[false] [" + ninety + "]");

		// The bank asks for an approval of older transactions. The user rejects it in the banking app and cancels it
		// in Moneten, and the answer of the bank arrives before hbci4java checks the approval again.
		for (boolean crossed : new boolean[] {false, true}) {
			FinTSHelper.Callback racing = new FinTSHelper.Callback(Map.of());
			MadeUpBank refused = new MadeUpBank(racing, new ArrayList<>(), new ArrayList<>(), () -> {
				passport.jobsSent = true;
				racing.callback(passport, FinTSHelper.Callback.NEED_PT_DECOUPLED, "pushTAN 2.0\n\nBitte bestätigen Sie den Abruf.", 0, new StringBuffer());
				// hbci4java went on and withdrew the approval before the cancel reached the helper.
				if (crossed) racing.withdrawApproval();
				FinTSHelper.Inbox.queue.add(new java.util.HashMap<>(Map.of("type", "answer", "id", String.valueOf(racing.lastApproval), "skip", true)));
			});
			Throwable[] ended = new Throwable[1];
			List<String> racingLines = sent(() -> ended[0] = thrown(() -> FinTSHelper.refresh(refused, passport, refused.accounts(), requested, racing)));
			passport.jobsSent = false;
			FinTSHelper.Inbox.queue.clear();
			expect("a cancel for older transactions that " + (crossed ? "crossed the withdrawal" : "came before the answer of the bank")
				+ " ends the dialog before any result", (ended[0] instanceof FinTSHelper.SkipHistory) + " " + racingLines.stream().anyMatch(l -> l.contains("\"account\"")),
				"true false");
		}
		FinTSHelper.Callback unasked = new FinTSHelper.Callback(Map.of());
		MadeUpBank refusal = new MadeUpBank(unasked, new ArrayList<>(), new ArrayList<>(), () -> {
			passport.jobsSent = true;
			unasked.callback(passport, FinTSHelper.Callback.NEED_PT_DECOUPLED, "pushTAN 2.0\n\nBitte bestätigen Sie den Abruf.", 0, new StringBuffer());
		});
		Throwable[] refusedAlone = new Throwable[1];
		sent(() -> refusedAlone[0] = thrown(() -> FinTSHelper.refresh(refusal, passport, refusal.accounts(), requested, unasked)));
		passport.jobsSent = false;
		expect("a refusal of the bank without a cancel goes on to the results as before", refusedAlone[0] + " " + unasked.restarts(), "null false");

		Map<String, Object> command = Map.of("accounts", requested);
		FinTSHelper.Callback dialogs = new FinTSHelper.Callback(Map.of());
		// As connect() sets them, so that hbci4java asks nothing on the console.
		dialogs.host = "fints.example.com/fints";
		dialogs.port = 443;
		List<Boolean> ended = new ArrayList<>();
		List<String> startdates = new ArrayList<>();
		java.util.function.Function<FinTSHelper.Passport, FinTSHelper.Orders> open = p -> new MadeUpBank(dialogs, startdates, new ArrayList<>(), () -> {
			if (dialogs.narrowed) return;
			p.jobsSent = true;
			dialogs.callback(p, FinTSHelper.Callback.NEED_PT_DECOUPLED, "pushTAN 2.0\n\nBitte bestätigen Sie den Abruf.", 0, new StringBuffer());
			FinTSHelper.Inbox.queue.add(new java.util.HashMap<>(Map.of("type", "answer", "id", String.valueOf(dialogs.lastApproval), "skip", true)));
			// hbci4java fails on the refusal of the bank, which the user caused with the cancel.
			throw new HBCI_Exception("the approval was refused");
		});
		FinTSHelper.Passport.loaded = passportData();
		List<String> dialogLines = sent(() -> {
			try {
				ended.add(FinTSHelper.dialog("refresh", command, dialogs, open));
				ended.add(FinTSHelper.dialog("refresh", command, dialogs, open));
			} catch (IOException | RuntimeException e) {
				failures.add("a dialog after a canceled approval for older transactions failed: " + e);
			}
		});
		FinTSHelper.Passport.loaded = null;
		expect("a dialog whose approval for older transactions the user canceled and the bank refused ends, and the next one asks for 90 days",
			ended + " " + startdates + " " + dialogLines.get(dialogLines.size() - 1).startsWith("{\"type\":\"state\""), "[false, true] [" + ninety + "] true");
	}
}
