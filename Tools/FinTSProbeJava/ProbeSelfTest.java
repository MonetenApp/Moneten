// The checks of the probe that need no bank: java -cp … FinTSProbeJava --self-test.
// scripts/fints-probe-java.sh --build-only runs them, also in CI. Every bank message here is made up from the
// FinTS specification and no recording of a bank.

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import javax.net.ssl.SSLHandshakeException;

import org.kapott.hbci.callback.HBCICallback;
import org.kapott.hbci.manager.HBCIUtils;

final class ProbeSelfTest {
	static final List<String> failures = new ArrayList<>();
	static int checks;

	static void expect(String name, Object actual, Object expected) {
		checks++;
		if (!String.valueOf(expected).equals(String.valueOf(actual))) failures.add(name + "\n  expected " + expected + "\n  got      " + actual);
	}

	/// `dialogs` is the folder with the recordings and the lines that a replay reads from each.
	static void run(Path dialogs) throws Exception {
		// hbci4java logs to System.out; the report of the checks goes to stdout alone.
		PrintStream report = System.out;
		System.setOut(System.err);
		try {
			checks(dialogs);
		} catch (Throwable e) {
			failures.add("the self-test stopped: " + e);
			e.printStackTrace(report);
		}
		for (String f : failures) report.println("FAILED " + f);
		report.println("FinTSProbeJava self-test: " + (checks - failures.size()) + " of " + checks + " checks passed");
		System.exit(failures.isEmpty() ? 0 : 1);
	}

	static void checks(Path dialogs) throws Exception {
		segments();
		statements();
		holdings();
		camt();
		envelope();
		places();
		amounts();
		recordingFile();
		Replay.install();
		recordedLogin();
		lengthOfSecrets();
		sizeOfAmounts();
		anonymousDialog();
		options();
		accountsWithoutIBAN();
		OrdersSelfTest.run();
		replays(dialogs);
	}

	/// `text` after the anonymizer, which must keep its length.
	static String masked(String text) {
		String masked = new Anonymizer().message(text);
		expect("the length stays", masked.length(), text.length());
		return masked;
	}

	/// `text` after the anonymizer, for a text whose placeholders have a length of their own.
	static String resized(String text) {
		return new Anonymizer().message(text);
	}

	static String binary(String text) {
		return "@" + text.length() + "@" + text;
	}

	static void segments() {
		expect("head of a message: the size, the version, and the number stay, and the dialog ID goes",
			masked("HNHBK:1:3+000000000147+300+LM6022214510758+1+LM6022214510758:1'"), "HNHBK:1:3+000000000147+300+XXXXXXXXXXXXXXX+1+XXXXXXXXXXXXXXX:1'");
		expect("the dialog ID of a first message stays", masked("HNHBK:1:3+000000000147+300+0+1'"), "HNHBK:1:3+000000000147+300+0+1'");
		expect("anonymous login: the constants of the specification stay, and the bank code and the product ID go",
			masked("HKIDN:2:2+280:12030000+9999999999+0+0'HKVVB:3:3+0+0+0+A1B2C3D4E5F60718293A4B5C6+0.0.1'"),
			"HKIDN:2:2+280:11111111+9999999999+0+0'HKVVB:3:3+0+0+0+XXXXXXXXXXXXXXXXXXXXXXXXX+XXXXX'");
		expect("login with a user", masked("HKIDN:3:2+280:12030000+erika?+77+SYS4711+1'"), "HKIDN:3:2+280:11111111+XXXXXXXXX+XXXXXXX+1'");
		expect("return codes stay, and the texts and parameters of the bank go, but not the TAN methods of 3920",
			masked("HIRMS:3:2:4+0020::Hallo Erika Mustermann+3920::Zugelassene Verfahren:921:999:DE02+3040::Weitere Daten:921+9050:5,2:Fehler'"),
			"HIRMS:3:2:4+0020::XXXXXXXXXXXXXXXXXXXXXX+3920::XXXXXXXXXXXXXXXXXXXXX:921:999:XXXX+3040::XXXXXXXXXXXXX:111+9050:5,2:XXXXXX'");
		expect("PIN and TAN of a signature go", resized("HNSHA:5:2+4711815++geheim42:123456'"), "HNSHA:5:2+1111111111++XXXXXXXX:XXXXXXXX'");
		expect("the length of a PIN and a TAN goes, also with escapes, as binary data, and in an unknown version",
			resized("HNSHA:5:2+1++a?+?:b:1'HNSHA:6:2+123456789012++1'HNSHA:7:9+1++@5@a'+:b:@1@2:3+4'"),
			"HNSHA:5:2+1111111111++XXXXXXXX:XXXXXXXX'HNSHA:6:2+1111111111++XXXXXXXX'HNSHA:7:9+1111111111++XXXXXXXX:XXXXXXXX:XXXXXXXX+XXXXXXXX'");
		expect("the size of the message follows", resized("HNHBK:1:3+000000000050+300+0+1'HNSHA:2:2+1++12345'"), "HNHBK:1:3+000000000062+300+0+1'HNSHA:2:2+1111111111++XXXXXXXX'");
		expect("bank parameters: the versions stay, and the name goes", masked("HIBPA:5:3:3+78+280:12030000+Musterbank eG+1+1:2+300:220+400'"),
			"HIBPA:5:3:3+78+280:11111111+XXXXXXXXXXXXX+1+1:2+300:220+400'");
		expect("parameters of the orders stay, and an unknown value goes",
			resized("HIKAZS:20:7:3+1+1+1+360:J:N'HICAZS:21:1:3+1+1+1+450:N:N:urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08'HIXYZS:22:1:3+1+1+1+Erika:12345'"),
			"HIKAZS:20:7:3+1+1+1+360:J:N'HICAZS:21:1:3+1+1+1+450:N:N:urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08'HIXYZS:22:1:3+1+1+1+XXXXXXXX:1'");
		expect("TAN methods keep their technical names and the names of known words",
			masked("HITANS:30:6:4+1+1+1+J:N:0:921:2:HHD1.3.2:Decoupled:1.0:pushTAN 2.0:6:1:TAN-Nummer:3:J:2:N:0:0:N:N:00:0:N:1:922:2:MB:::Erikas Verfahren'"),
			"HITANS:30:6:4+1+1+1+J:N:0:921:2:HHD1.3.2:Decoupled:1.0:pushTAN 2.0:6:1:TAN-Nummer:3:J:2:N:0:0:N:N:00:0:N:1:922:2:XX:::XXXXXXXXXXXXXXXX'");
		expect("the account of a login: the type, the currency, and the orders stay, and each account gets its own number",
			resized("HIUPD:7:6:3+202051::280:12030000+DE02120300000000202051+erika77+1+EUR+Erika Mustermann++Girokonto+T:1000,:EUR+HKSAL:1+HKCAZ:1:T:500,:EUR+Privat'"
				+ "HIUPD:8:6:3+202052::280:12030000++erika77+30+EUR+Mustermann'"),
			"HIUPD:7:6:3+111101::280:11111111+XXXXXXXXXXXXXXXXXXXX02+XXXXXXX+1+EUR+XXXXXXXXXXXXXXXX++XXXXXXXXX+T:1,00:EUR+HKSAL:1+HKCAZ:1:T:1,00:EUR+XXXXXX'"
				+ "HIUPD:8:6:3+111103::280:11111111++XXXXXXX+30+EUR+XXXXXXXXXX'");
		expect("a balance: the mark and the currency stay, and the amount and the day go",
			resized("HISAL:5:5:3+202051::280:12030000+Girokonto Plus+EUR+D:1234,56:EUR:20261103:101500++500,:EUR'"),
			"HISAL:5:5:3+111101::280:11111111+XXXXXXXXXXXXXX+EUR+D:1,00:EUR:20111111:111111++1,00:EUR'");
		expect("a challenge goes, and the marks of an exempt login stay", resized("HITAN:5:6:4+4++noref+nochallenge'HITAN:5:6:4+4++3711-08-1509+Bitte Konto 202051 freigeben+@4@1234++Erikas Handy'"),
			"HITAN:5:6:4+4++noref+nochallenge'HITAN:5:6:4+4++XXXXXXXXXXXX+XXXXXXXXXXXXXXXXXXXXXXXXXXXX+@8@XXXXXXXX++XXXXXXXXXXXX'");
		expect("a segment that the tool does not know keeps only its head", resized("HIABC:9:1:3+J+1+EUR+280'ERIKA:1:1+J'"), "HIABC:9:1:3+XXXXXXXX+1+XXXXXXXX+1'XXXXXXXX:1:1+XXXXXXXX'");
		expect("a text that is no FinTS message goes completely", resized("<html>Erika</html>") + " " + resized("HIRMG:2:2+0010::a+@99@abc'"),
			"XXXXXXXX XXXXXXXX");
		expect("a delimiter in a name or a binary value ends no field", resized("HIUPA:6:4:3+erika?'77+0+0+Erika ?+ Max'HISYN:7:4:3+a?:b+@3@+:''"),
			"HIUPA:6:4:3+XXXXXXXXX+0+0+XXXXXXXXXXXX'HISYN:7:4:3+XXXX+@8@XXXXXXXX'");
	}

	static void statements() {
		String mt940 = String.join("\r\n", "", ":20:STARTUMS", ":21:NONREF", ":25:12030000/0000202051EUR", ":28C:00012/001", ":60F:C261101EUR1000,00",
			":61:2611021102DR46,12NMSCKREF+4711//BANKREF77", "/OCMT/USD50,00//CHGS/EUR1,50/",
			":86:106?00KARTENZAHLUNG?10931?20EREF+RE-2026?21SVWZ+Miete Muster?22mann?30BYLADEM1001?31DE021203", "00000000202051?32Erika Mustermann?34997",
			":61:2611021102RC5,NTRFNONREF", ":86:999Erika Mustermann", ":62F:C261102EUR958,88", "-", "");
		String expected = String.join("\r\n", "", ":20:XXXXXXXX", ":21:NONREF", ":25:11111111/1111111111EUR", ":28C:11111/111", ":60F:C111111EUR1,00",
			":61:1111111111DR1,00NMSCXXXXXXXXX//XXXXXXXXX", "/OCMT/USD1,00//CHGS/EUR1,00/",
			":86:106?00XXXXXXXXXXXXX?10111?20EREF+XXXXXXX?21SVWZ+XXXXXXXXXXXX?22XXXX?30XXXXXXXXXXX?31XXXXXXXX", "11111111111111?32XXXXXXXXXXXXXXXX?34111",
			":61:1111111111RC1,00NTRFNONREF", ":86:999XXXXXXXXXXXXXXXX", ":62F:C111111EUR1,00", "-", "");
		expect("MT940 keeps its fields, marks, currencies, and booking keys", resized("HIKAZ:5:5:3+" + binary(mt940) + "'"), "HIKAZ:5:5:3+" + binary(expected) + "'");
		String mt942 = String.join("\r\n", "", ":20:S", ":25:12030000/202051", ":28C:1/1", ":34F:EURD0,", ":13D:2611141200+0100", ":90D:1EUR10,00", ":99Z:Erika", "-", "");
		expect("MT942, and an unknown field", resized("HIKAZ:5:5:3++" + binary(mt942) + "'"), "HIKAZ:5:5:3++" + binary(String.join("\r\n", "", ":20:X", ":25:11111111/111111",
			":28C:1/1", ":34F:EURD1,00", ":13D:1111111111+1111", ":90D:1EUR1,00", ":11X:XXXXXXXX", "-", "")) + "'");
	}

	static void holdings() {
		String mt535 = String.join("\r\n", "", ":16R:GENL", ":28E:1/ONLY", ":20C::SEME//REF4711", ":23G:NEWM", ":98C::PREP//20261112101500", ":98A::STAT//20261112", ":22F::STTY//CUST",
			":97A::SAFE//12030000/7654321", ":17B::ACTI//Y", ":16S:GENL", ":16R:FIN", ":35B:ISIN DE0001234567", "/DE/123456", "Musterwerke AG", ":90B::MRKT//ACTU/USD60,25",
			":94B::PRIC//LMAR/XETR", ":93B::AGGR//UNIT/N40,125", ":19A::HOLD//EUR2230,10", ":92B::EXCH//EUR/USD/1,0834", ":70E::HOLD//1USD+AKTIE+BANK++20250102", "255,10+EUR", ":12C::CLAS//ESVUFR",
			":16S:FIN", ":16R:ERIKA", "-", "");
		String expected = String.join("\r\n", "", ":16R:GENL", ":28E:1/ONLY", ":20C::SEME//XXXXXXX", ":23G:NEWM", ":98C::PREP//20111111111111", ":98A::STAT//20111111", ":22F::STTY//CUST",
			":97A::SAFE//11111111/1111111", ":17B::ACTI//Y", ":16S:GENL", ":16R:FIN", ":35B:ISIN XXXXXXXXXXXX", "/DE/111111", "XXXXXXXXXXXXXX", ":90B::MRKT//ACTU/USD1,00",
			":94B::PRIC//LMAR/XXXX", ":93B::AGGR//UNIT/N1,00", ":19A::HOLD//EUR1,00", ":92B::EXCH//EUR/USD/1,00", ":70E::HOLD//1USD+XXXXX+XXXX++20111111", "21,00+EUR", ":12C::CLAS//XXXXXX",
			":16S:FIN", ":16R:XXXXX", "-", "");
		expect("MT535 keeps its fields, qualifiers, and currencies", resized("HIWPD:5:6:3+" + binary(mt535) + "'"), "HIWPD:5:6:3+" + binary(expected) + "'");
	}

	static void camt() {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.052.001.08\" owner=\"Erika\"><!-- Erika -->"
			+ "<BkToCstmrAcctRpt><Ntry><Amt Ccy=\"EUR\">46.12</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts><BookgDt><Dt>2026-11-09</Dt></BookgDt>"
			+ "<ValDt><DtTm>2026-11-09T10:15:00+01:00</DtTm></ValDt><Nm>M\u00c3\u00bcller &amp; Erika</Nm><Cd>ERIK</Cd><Erika>x</Erika><Ustrd/></Ntry></BkToCstmrAcctRpt></Document>";
		String expected = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.052.001.08\" XXXXX=\"XXXXXXXX\"><!--XXXXXXXX-->"
			+ "<BkToCstmrAcctRpt><Ntry><Amt Ccy=\"EUR\">1.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts><BookgDt><Dt>2011-11-11</Dt></BookgDt>"
			+ "<ValDt><DtTm>2011-11-11T11:11:11+11:11</DtTm></ValDt><Nm>XXXXXXXXXXXXXXXXXXX</Nm><Cd>XXXX</Cd><XXXXX>XXXXXXXX</XXXXX><Ustrd/></Ntry></BkToCstmrAcctRpt></Document>";
		String head = "HICAZ:5:1:3+DE02120300000000202051:BYLADEM1001:202051::280:12030000+urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08+";
		String maskedHead = "HICAZ:5:1:3+XXXXXXXXXXXXXXXXXXXX01:XXXXXXXXXXX:111102::280:11111111+urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08+";
		expect("CAMT keeps the elements of the schema, its codes, and currencies", resized(head + binary(xml) + ":" + binary("Erika") + "'"),
			maskedHead + binary(expected) + ":" + binary("XXXXXXXX") + "'");
	}

	static void envelope() {
		String inner = "HNSHK:2:4+PIN:2+921+4711815+1+1+1::SYS4711+1+1:20261112:101500+1:999:1+6:10:16+280:12030000:erika77:S:0:0'HKEND:3:1+DLG1'HNSHA:4:2+4711815++geheim42'";
		String maskedInner = "HNSHK:2:4+PIN:2+921+1111111111+1+1+1::XXXXXXX+1+1:20111111:111111+1:999:1+6:10:16+280:11111111:XXXXXXX:S:0:0'HKEND:3:1+XXXX'HNSHA:4:2+1111111111++XXXXXXXX'";
		expect("the content of the envelope HNVSD is read as segments, with its padding", resized("HNVSD:999:1+" + binary(inner + "\0\0\3") + "'"),
			"HNVSD:999:1+" + binary(maskedInner + "\0\0\3") + "'");
		expect("an envelope that does not read as segments goes completely", resized("HNVSD:999:1+@11@verwuerfelt'"), "HNVSD:999:1+@8@XXXXXXXX'");
	}

	/// The message of a recording that Recorder.save wrote of one answer, or "refused" when it wrote nothing because of a
	/// value in `forbidden`.
	static String saved(String answer, String... forbidden) throws Exception {
		Path folder = Files.createTempDirectory("moneten-recorder-");
		try {
			Recorder recorder = new Recorder();
			recorder.status(HBCICallback.STATUS_MSG_RAW_RECV_ENCRYPTED, new Object[] {answer});
			for (String value : forbidden) recorder.forbid(value);
			return Recorder.read(Files.readString(recorder.save(folder, "login"))).get(0).text();
		} catch (IllegalStateException e) {
			return "refused";
		} finally {
			try (Stream<Path> all = Files.walk(folder)) {
				all.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
			}
		}
	}

	/// A value stays because of its place, and never because of its form alone.
	static void places() throws Exception {
		expect("a parameter segment that FinTS does not have keeps only its head", saved("HIXYZS:2:99+321+Smart+J:EUR+1234567'", "321", "Smart"), "HIXYZS:2:99+1+XXXXXXXX+XXXXXXXX:XXXXXXXX+1'");
		expect("so does a known one in an unknown version", saved("HIKAZS:5:99:3+1+321+0+360:J:N'", "321"), "HIKAZS:5:99:3+1+1+1+1:XXXXXXXX:XXXXXXXX'");
		expect("words stay only in the names of the TAN methods", saved("HIKAZS:5:7:3+1+1+0+360:J:N:mit Code+mit Code und Nummer 1-2-3-4+Smart+321'", "321", "Smart"),
			"HIKAZS:5:7:3+1+1+0+360:J:N:XXXXXXXX+XXXXXXXX+XXXXXXXX+1'");
		expect("a parameter stays only in the type and the size of its field", saved("HIKAZS:5:7:3+321+321+9+J:360:N'HISALS:6:8:3+Smart+M+EUR+HKSAL'", "Smart"),
			"HIKAZS:5:7:3+321+111+9+X:111:N'HISALS:6:8:3+XXXXX+X+XXX+XXXXX'");
		expect("the names of the login fields in HIPINS go", saved("HIPINS:7:1:3+1+1+0+5:38:6:1 2 3 4 5 6:mit Code:HKSAL:N:HKKAZ:J:Smart:J'", "1 2 3 4 5 6", "Smart"),
			"HIPINS:7:1:3+1+1+0+5:38:6:XXXXXXXXXXX:XXXXXXXX:HKSAL:N:HKKAZ:J:XXXXX:J'");
		expect("a name of a TAN method has one number at its end", saved("HITANS:8:6:3+1+1+0+J:N:0:921:2:pushTAN:pushTAN:1.0:1 2 3 4 5 6:6:1:TAN-Nummer 2:3:J:2:N:0:0:N:N:00:0:N:1'"),
			"HITANS:8:6:3+1+1+0+J:N:0:921:2:pushTAN:pushTAN:1.0:XXXXXXXXXXX:6:1:TAN-Nummer 2:3:J:2:N:0:0:N:N:00:0:N:1'");
		expect("a format stays only in the list of the formats", saved("HICAZS:9:1:3+1+1+0+450:N:N:urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08:Smart+camt.052.001.08'"),
			"HICAZS:9:1:3+1+1+0+450:N:N:urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08:XXXXX+XXXXXXXX'");
		expect("the parameters of an order that Moneten does not use stay by their types", saved("HICCSS:9:1:3+1+1+0'HIDSES:9:1:3+1+1+0+2:28:2:28'HILSWS:9:1:3+1+1+0+1234,56:Smart'"),
			"HICCSS:9:1:3+1+1+0'HIDSES:9:1:3+1+1+0+2:28:2:28'HILSWS:9:1:3+1+1+0+1,00:XXXXX'");
		expect("an answer in an unknown version keeps only its head", saved("HIUPD:7:9:3+202051::280+J+1+EUR'HISAL:5:99:3+1+EUR'"), "HIUPD:7:9:3+1::1+XXXXXXXX+1+XXXXXXXX'HISAL:5:99:3+1+XXXXXXXX'");
		expect("a field behind the last one of the specification keeps no length", saved("HKTAN:2:7+4+HKSAL++++N+N+123456789'").equals(saved("HKTAN:2:7+4+HKSAL++++N+N+12345'")), true);
		expect("the fields behind the marks of HKTAN", saved("HKTAN:2:7+4+HKSAL++++N+N+123456789+12+Erika:Max+Erikas Handy'"), "HKTAN:2:7+4+HKSAL++++N+N+1+1+XXXXXXXX:XXXXXXXX+XXXXXXXX'");
		expect("a rest that is no segment keeps no length", saved("HIRMG:2:2+0010::a'Erika Mustermann"), "HIRMG:2:2+0010::X'XXXXXXXX");

		expect("only the known qualifiers of :93C: stay", saved("HIWPD:5:6:3+" + binary("\r\n:16R:SUBBAL\r\n:93C::ERIK//UNIT/AVAI/5,\r\n:93C::TAVI//UNIT/AVAI/5,\r\n-") + "'"),
			"HIWPD:5:6:3+" + binary("\r\n:16R:SUBBAL\r\n:93C:XXXXXXXXXXXXXXXXXXXXX\r\n:93C::TAVI//UNIT/AVAI/1,00\r\n-") + "'");
		expect("a tag that no statement has is masked", saved("HIKAZ:5:5:3+" + binary("\r\n:20:S\r\n:47A:Erika\r\n-") + "'"), "HIKAZ:5:5:3+" + binary("\r\n:20:X\r\n:11X:XXXXXXXX\r\n-") + "'");
		String free = "\r\n:86:999Erika?23?24SVWZ+Max\r\n?25EREF+4711\r\n:86:Erika?20SVWZ+Max\r\n-";
		expect("a purpose without subfields goes completely, with its next lines", saved("HIKAZ:5:5:3+" + binary(free) + "'"),
			"HIKAZ:5:5:3+" + binary("\r\n:86:999XXXXXXXXXXXXXXXXXXX\r\nXXXXXXXXXXXX\r\n:86:XXXXXXXXXXXXXXXX\r\n-") + "'");
		expect("a value of two or three characters of the login stops the recording only on its own", saved("HIKAZS:5:7:3+321+1+0+360:J:N'", "321") + " " + saved("HIKAZS:5:7:3+1+1+0+360:J:N'", "36"),
			"refused HIKAZS:5:7:3+1+1+0+360:J:N'");
	}

	/// The recording of `format` with a small and with a large amount in place of each %s must be the same, and hold `shape`.
	static void amount(String name, String format, String shape, String small, String large) throws Exception {
		String one = saved(format.replace("%s", small)), two = saved(format.replace("%s", large));
		expect("no size of an amount: " + name, two, one);
		if (!one.contains(shape)) expect("the shape of an amount: " + name, one, shape);
	}

	/// `lines` as the statement or the holdings in `segment`, whose length the anonymizer must correct.
	static void amount(String name, String segment, String shape, List<String> small, List<String> large) throws Exception {
		expect("no size of an amount: " + name, saved(segment + binary(String.join("\r\n", large)) + "'"), saved(segment + binary(String.join("\r\n", small)) + "'"));
		expect("the shape of an amount: " + name, saved(segment + binary(String.join("\r\n", small)) + "'"), segment + binary(shape) + "'");
	}

	static void amounts() throws Exception {
		String account = "202051::280:12030000", iban = "DE02120300000000202051:BYLADEM1001:202051::280:12030000";
		for (String large : List.of("4512,00", "98765,4", "1000000,", "0,", "1234567")) {
			amount("HISAL 5, " + large, "HISAL:5:5:3+" + account + "+Konto+EUR+D:%s:EUR:20261103:101500+C:%s:EUR:20261103+%s:EUR+%s:EUR+%s:EUR'", "+D:1,00:EUR:20111111:111111+C:1,00:EUR:20111111+1,00:EUR+1,00:EUR+1,00:EUR'", "5,5", large);
			for (String version : List.of("6", "7", "8")) amount("HISAL " + version + ", " + large, "HISAL:5:" + version + ":3+" + (version.equals("6") ? account : iban)
				+ "+Konto+EUR+D:%s:EUR:20261103++%s:EUR+%s:EUR+%s:EUR+%s:EUR'", "+EUR+D:1,00:EUR:20111111++1,00:EUR+1,00:EUR+1,00:EUR+1,00:EUR'", "5,5", large);
			amount("HIUPD, " + large, "HIUPD:7:6:3+" + account + "+DE02120300000000202051+erika+1+EUR+Erika++Konto+T:%s:EUR+HKSAL:1+HKCAZ:1:T:%s:EUR'", "+T:1,00:EUR+HKSAL:1+HKCAZ:1:T:1,00:EUR'", "5,5", large);
			amount("DIKKU, " + large, "DIKKU:5:2:3+4711+R1+D:%s:EUR:20261103+++4711:20261103:20261102:R1:%s:USD:D:%s:%s:EUR:D:Shop'", "+D:1,00:EUR:20111111+++XX01:20111111:20111111:XX:1,00:USD:D:1,00:1,00:EUR:D:XXXX'".replace("XX01", "1101"), "5,5", large);
			amount("HIKKU, " + large, "HIKKU:5:1:3+4711++D:%s:EUR:20261103+++4711:20261103:20261103::20261102:%s:USD:D:%s:%s:EUR:D:Shop::::::::DE:Max::J:R1+4711:20261103:20261103::::%s:%s:EUR:C:Shop'",
				"+D:1,00:EUR:20111111+++1101:20111111:20111111::20111111:1,00:USD:D:1,00:1,00:EUR:D:XXXX::::::::XX:XXX::J:XX+1101:20111111:20111111::::1,00:1,00:EUR:C:XXXX'", "5,5", large);
			amount("HIKKS, " + large, "HIKKS:5:1:3+4711++D:%s:EUR:20261103+%s:EUR:C+%s:EUR+%s:EUR+20261130'", "+D:1,00:EUR:20111111+1,00:EUR:C+1,00:EUR+1,00:EUR+20111111'", "5,5", large);
		}
		amount("an unknown segment and an unknown field", "HIXYZ:5:5:3+%s:EUR'HISAL:5:99:3+%s'HKTAN:2:6+4+++++N+N+%s'", "+1,00:XXXXXXXX'HISAL:5:99:3+1,00'HKTAN:2:6+4+++++N+N+1,00'", "5,5", "98765,43");
		amount("a text", "HITAN:5:6:4+4++4711+Bitte %s EUR freigeben'", "+XXXXXXXXXXXXXXXXXXXXXXXX'", "5,50", "1.234.567,89");

		amount("MT940", "HIKAZ:5:5:3+", "\r\n:60F:C111111EUR1,00\r\n:61:1111111111DR1,00NMSCNONREF\r\n/OCMT/USD1,00//CHGS/EUR1,00/\r\n:86:106?20COAM+1,00?21OAMT+1,00?22SVWZ+XXXXXXXX\r\n:62F:D111111EUR1,00\r\n:64:C111111EUR1,00\r\n-",
			mt940("5,5"), mt940("98765,43"));
		amount("MT942", "HIKAZ:5:5:3++", "\r\n:34F:EURD1,00\r\n:90D:1EUR1,00\r\n:90C:1EUR1,00\r\n:61:1111111111EC1,00NTRFXXXX\r\n-",
			List.of("", ":34F:EURD5,5", ":90D:1EUR5,5", ":90C:1EUR5,5", ":61:2611021102EC5,5NTRFKREF", "-"), List.of("", ":34F:EURD98765,43", ":90D:1EUR98765,43", ":90C:1EUR98765", ":61:2611021102EC98765,43NTRFKREF", "-"));
		amount("a balance that does not read", "HIKAZ:5:5:3+", "\r\n:60F:XXXXXXXX\r\n:61:XXXXXXXX\r\n-", List.of("", ":60F:EUR 5,5", ":61:EUR 5,5", "-"), List.of("", ":60F:EUR 98765,43", ":61:EUR 98765,43", "-"));
		amount("MT535", "HIWPD:5:6:3+", "\r\n:90B::MRKT//ACTU/USD1,00\r\n:90A::MRKT//PRCT/1,00\r\n:93B::AGGR//UNIT/N1,00\r\n:93C::TAVI//UNIT/AVAI/1,00\r\n:19A::HOLD//EUR1,00\r\n:92B::EXCH//EUR/USD/1,00\r\n:99A::DAAC//111"
			+ "\r\n:70E::HOLD//1STK+XXXXX\r\n21,00+EUR\r\n31,00+EUR\r\n-", mt535("5,5", "7"), mt535("98765,43", "365"));

		amount("fields that no rule reads", "HIWPD:5:6:3+", "XXXXXXXX\r\n:36B:XXXXXXXX\r\n:11X:XXXXXXXX\r\n-", List.of("Erika", ":36B::SETT//UNIT/5,", ":99Z:5,5 EUR", "-"), List.of("Erika Mustermann", ":36B::SETT//UNIT/98765,", ":99Z:98765,4 EUR", "-"));
		amount("the data of a flicker code", "HITAN:5:6:4+4++noref+nochallenge+%s'", "+@8@XXXXXXXX'", "@4@5,50", "@9@987654,50");

		for (String large : List.of("4512.00", "98765.4", "1000000", "-3.5", "0")) {
			String xml = "<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.052.001.08\"><Ntry><Amt Ccy=\"EUR\">%s</Amt><CdtDbtInd>CRDT</CdtDbtInd><BkTxCd><Domn><Fmly><SubFmlyCd>SALA</SubFmlyCd></Fmly></Domn></BkTxCd>"
				+ "<Sum>%s</Sum><TtlChrgsAndTaxAmt Ccy=\"EUR\"> %s </TtlChrgsAndTaxAmt><XchgRate>%s</XchgRate><Amt><![CDATA[%s]]></Amt><Erika value=\"%s\">%s</Erika><!--%s--></Ntry></Document>";
			String head = "HICAZ:5:1:3+" + iban + "++";
			String one = saved(head + binary(xml.replace("%s", "5.5")) + "'");
			expect("no size of an amount: CAMT, " + large, saved(head + binary(xml.replace("%s", large)) + "'"), one);
			expect("the shape of an amount: CAMT", one, "HICAZ:5:1:3+XXXXXXXXXXXXXXXXXXXX01:XXXXXXXXXXX:111102::280:11111111++" + binary(xml.replace("<Erika value=\"%s\">%s</Erika><!--%s-->", "<XXXXX XXXXX=\"XXXXXXXX\">XXXXXXXX</XXXXX><!--XXXXXXXX-->")
				.replace("%s", "1.00")) + "'");
		}
	}

	static List<String> mt940(String amount) {
		return List.of("", ":60F:C261101EUR" + amount, ":61:2611021102DR" + amount + "NMSCNONREF", "/OCMT/USD" + amount + "//CHGS/EUR" + amount + "/", ":86:106?20COAM+" + amount + "?21OAMT+" + amount + "?22SVWZ+Rechnung",
			":62F:D261102EUR" + amount, ":64:C261102EUR" + amount, "-");
	}

	static List<String> mt535(String amount, String days) {
		return List.of("", ":90B::MRKT//ACTU/USD" + amount, ":90A::MRKT//PRCT/" + amount, ":93B::AGGR//UNIT/N" + amount, ":93C::TAVI//UNIT/AVAI/" + amount, ":19A::HOLD//EUR" + amount, ":92B::EXCH//EUR/USD/" + amount,
			":99A::DAAC//" + days, ":70E::HOLD//1STK+AKTIE", "2" + amount + "+EUR", "3" + amount + "+EUR", "-");
	}

	/// What `run` prints to System.out.
	static String printed(Callable<?> run) throws Exception {
		PrintStream before = System.out;
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
		try {
			run.call();
		} finally {
			System.setOut(before);
		}
		return bytes.toString(StandardCharsets.UTF_8).strip();
	}

	static void recordingFile() throws Exception {
		List<Recorder.Message> messages = List.of(new Recorder.Message(true, "HNHBK:1:3+1'A:2:1+@6@\\\r\n\0\u00e9'"), new Recorder.Message(false, "HIKAZ:5:5+@14@\r\n:20:X\r\n-\r\n'\0\3"),
			new Recorder.Message(true, ""));
		String file = Recorder.write(Recorder.NOTE, messages);
		expect("a recording reads back as it was", Recorder.read(file), messages);
		expect("a recording is plain ASCII", file.matches("[ -~\n]*"), true);

		String base64 = java.util.Base64.getEncoder().encodeToString("x+ge?+heim".getBytes(StandardCharsets.ISO_8859_1));
		expect("the check finds a value as it is, escaped, in Base64, and in UTF-8", List.of(Recorder.holds("a:Erika:b", "Erika"), Recorder.holds("a:ge?+heim:b", "ge+heim"),
			Recorder.holds(base64, "heim"), Recorder.holds(base64, "ge?+heim"), Recorder.holds("M\u00c3\u00bcller", "M\u00fcller"), Recorder.holds("XXXX1111", "Erika")),
			"[true, true, true, true, true, false]");

		Path folder = Files.createTempDirectory("moneten-recorder-"), inside = folder.resolve("a/b"), checkout = folder.resolve("checkout");
		try {
			Recorder recorder = new Recorder();
			expect("no file without a message", recorder.save(inside, "login") + " " + Files.exists(inside), "null false");
			recorder.messages().add(new Recorder.Message(true, "HNHBK:1:3+000000012345+300+0+1'"));
			recorder.forbid("12345");
			Path first = recorder.save(inside, "login"), second = recorder.save(inside, "login");
			expect("the size of a message is no PIN, and a second recording gets its own file", first.equals(second), false);
			expect("only the user reads the file and the folder", PosixFilePermissions.toString(Files.getPosixFilePermissions(first)) + " "
				+ PosixFilePermissions.toString(Files.getPosixFilePermissions(inside)), "rw------- rwx------");
			recorder.messages().add(new Recorder.Message(false, "HIRMG:2:2+0010::12345'"));
			expect("a value of the login stops the recording", SelfTest.thrown(() -> {
				try {
					recorder.save(inside.resolve("c"), "login");
				} catch (IOException e) {
					throw new java.io.UncheckedIOException(e);
				}
			}) instanceof IllegalStateException && !Files.exists(inside.resolve("c")), true);

			Files.createDirectories(checkout.resolve("sub"));
			// A worktree has a file ".git", and a clone a folder.
			Files.createFile(checkout.resolve(".git"));
			Files.createSymbolicLink(folder.resolve("link"), checkout.resolve("sub"));
			for (String name : List.of("checkout", "checkout/sub", "checkout/new/folder", "link/new")) {
				expect("no recording in a git checkout: " + name, printedError(() -> Recorder.folder(folder.resolve(name).toString())), "--record needs a folder outside every git checkout");
			}
			Path open = Recorder.folder(folder.resolve("before/pin").toString());
			expect("the folder is there before the PIN, and only the user reads it", Files.isDirectory(open) ? PosixFilePermissions.toString(Files.getPosixFilePermissions(open)) : "missing", "rwx------");
			Files.createSymbolicLink(folder.resolve("dangling"), folder.resolve("nowhere"));
			expect("a link that leads nowhere is no folder", printedError(() -> Recorder.folder(folder.resolve("dangling").toString())), "--record needs a folder that you can write to");
			Path locked = Files.createDirectory(folder.resolve("locked"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("r-x------")));
			expect("a folder that the user cannot write to", printedError(() -> Recorder.folder(locked.toString())) + ", " + printedError(() -> Recorder.folder(locked.resolve("new").toString())),
				"--record needs a folder that you can write to, --record needs a folder that you can write to");
			// The folder becomes part of a checkout between the start and the end of the run.
			Path later = Recorder.folder(folder.resolve("later/sub").toString());
			Files.createFile(folder.resolve("later/.git"));
			recorder.messages().remove(1);
			expect("no recording in a folder that became a git checkout during the run", printedError(() -> recorder.save(later, "login")) + " " + later.toFile().list().length,
				"--record needs a folder outside every git checkout 0");
			// The PIN prompt fails without a terminal, so the script starts no dialog.
			Path caller = Files.createDirectory(folder.resolve("caller"));
			ProcessBuilder script = new ProcessBuilder(Path.of("scripts/fints-probe-java.sh").toAbsolutePath().toString(), "--bank-code", MadeUpBank.CODE, "--url", "https://bank.invalid/fints", "--user", "erika",
				"--record", "my recordings").directory(caller.toFile()).redirectErrorStream(true).redirectInput(new File("/dev/null"));
			script.environment().put("FINTS_PRODUCT_ID", MadeUpBank.PRODUCT);
			Process process = script.start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			expect("a relative folder belongs to the folder of the caller", process.waitFor() + " " + Files.isDirectory(caller.resolve("my recordings")) + " " + output.contains("Recorded"), "1 true false");
			expect("a file is no folder", printedError(() -> Recorder.folder(first.toString())), "--record needs a folder and not a file");
			expect("a folder outside a checkout", Recorder.folder(folder.resolve("new").toString()), folder.resolve("new"));
		} finally {
			try (Stream<Path> all = Files.walk(folder)) {
				all.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
			}
		}
	}

	static String printedError(Callable<?> run) throws Exception {
		try {
			return "accepted: " + run.call();
		} catch (IllegalArgumentException e) {
			return e.getMessage();
		}
	}

	static FinTSProbeJava.Options login() {
		return new FinTSProbeJava.Options(new String[] {"--bank-code", MadeUpBank.CODE, "--url", "https://bank.invalid/fints", "--user", MadeUpBank.USER, "--record", "unused", "--verbose"});
	}

	/// Runs the probe with a login against the made-up bank.
	static List<Recorder.Message> recordLogin(List<String> raw, StringBuilder printed) throws Exception {
		return recordLogin(raw, printed, MadeUpBank.PIN, MadeUpBank.TAN);
	}

	static List<Recorder.Message> recordLogin(List<String> raw, StringBuilder printed, String pin, String tan) throws Exception {
		return recordLogin(new MadeUpBank(MadeUpBank.Mode.ANSWERS), raw, printed, pin, tan);
	}

	static List<Recorder.Message> recordLogin(MadeUpBank bank, List<String> raw, StringBuilder printed, String pin, String tan) throws Exception {
		Replay.bank = request -> {
			String answer = bank.answer(request);
			raw.add(request);
			raw.add(answer);
			return answer;
		};
		Recorder recorder = new Recorder();
		printed.append(printed(() -> {
			FinTSProbeJava.login(login(), MadeUpBank.PRODUCT, pin, question -> tan, recorder);
			return null;
		}));
		return recorder.messages();
	}

	/// Nothing of a recording tells the length of the PIN or the TAN: not a placeholder, not the length of an envelope, not
	/// the size of a message, and not the output of the probe.
	static void lengthOfSecrets() throws Exception {
		StringBuilder shortOutput = new StringBuilder(), longOutput = new StringBuilder();
		List<String> shortRaw = new ArrayList<>(), longRaw = new ArrayList<>();
		String shortLogin = Recorder.write(Recorder.NOTE, recordLogin(shortRaw, shortOutput, "7?+a2", "8362")),
			longLogin = Recorder.write(Recorder.NOTE, recordLogin(longRaw, longOutput, "a long made-up PIN: 'with' @ and + and ?", "8362548362"));
		expect("the two dialogs differ in their size", String.join("", shortRaw).length() < String.join("", longRaw).length() - 500, true);
		expect("a longer PIN and TAN give the same recording", longLogin.equals(shortLogin), true);
		expect("a longer PIN and TAN give the same output", clients(longOutput), clients(shortOutput));
	}

	/// Nothing of a recording tells how large a salary, a balance, or a position is.
	static void sizeOfAmounts() throws Exception {
		StringBuilder smallOutput = new StringBuilder(), largeOutput = new StringBuilder();
		List<String> smallRaw = new ArrayList<>(), largeRaw = new ArrayList<>();
		// Every amount, quantity, and price of the made-up bank, and the same with more digits.
		UnaryOperator<String> larger = text -> text.replaceAll("(?<![\\d.:-])(1234|46|77|815|2230|255|500|60|37|4)([.,])(?=\\d{0,3}(?!\\d))", "98765$1$2")
			// The first digit of a line in :70E: is its number.
			.replace("\n98765255,", "\n29876555,");
		String small = Recorder.write(Recorder.NOTE, recordLogin(new MadeUpBank(MadeUpBank.Mode.ANSWERS), smallRaw, smallOutput, MadeUpBank.PIN, MadeUpBank.TAN)),
			large = Recorder.write(Recorder.NOTE, recordLogin(new MadeUpBank(MadeUpBank.Mode.ANSWERS, larger), largeRaw, largeOutput, MadeUpBank.PIN, MadeUpBank.TAN));
		String all = String.join("", largeRaw);
		expect("the second dialog holds the larger amounts", Stream.of("987651234,56", "987651234.56", "9876546,12", "98765815,99", "9876577.77", "987652230,1", "29876555,1", "98765500,", "9876560,27",
			"9876537,", "987654,125").filter(a -> !all.contains(a)).toList(), "[]");
		String[] smallLines = small.split("\n"), largeLines = large.split("\n");
		List<String> different = new ArrayList<>();
		for (int i = 0; i < Math.min(smallLines.length, largeLines.length); i++) if (!smallLines[i].equals(largeLines[i])) different.add(smallLines[i] + " and " + largeLines[i]);
		expect("two logins that differ only in their amounts give the same recording", large.equals(small) + " " + different, "true []");
		expect("two logins that differ only in their amounts give the same output", clients(largeOutput), clients(smallOutput));
	}

	/// The output without the number that hbci4java counts its clients with.
	static String clients(StringBuilder output) {
		return output.toString().replaceAll("client-id: \\d+", "client-id");
	}

	static String sizes(String message) {
		String size = Anonymizer.parse(message).segments().get(0).get(1).get(0);
		return Integer.parseInt(size) == message.length() ? "valid" : size + " for " + message.length();
	}

	static void recordedLogin() throws Exception {
		List<String> raw = new ArrayList<>();
		StringBuilder printed = new StringBuilder();
		List<Recorder.Message> messages = recordLogin(raw, printed);
		String output = printed.toString();
		expect("the probe reads the made-up bank", output.contains("3 accounts") && output.contains("format: CAMT") && output.contains("format: MT940") && output.contains("holdings: 2 positions"), true);
		expect("no personal value in the output, also not with --verbose", Stream.of(MadeUpBank.CODE, MadeUpBank.IBAN, MadeUpBank.USER, MadeUpBank.PIN, MadeUpBank.TAN, MadeUpBank.PRODUCT,
			"202051", "4711223344", "7654321987", "Mustermann", "Bitte Auftrag", "M\u00fcller", "Lindenweg", "1234,56", "1234.56").filter(output::contains).toList(), "[]");
		expect("every message of the dialog is in the recording", messages.size(), raw.size());
		String all = String.join("\n", raw);
		for (String value : MadeUpBank.VALUES) {
			expect("the made-up dialog holds " + value, Recorder.holds(all, value), true);
			for (int i = 0; i < messages.size(); i++) {
				if (Recorder.holds(messages.get(i).text(), value)) failures.add("message " + (i + 1) + " of the recording still holds " + value);
			}
		}
		for (int i = 0; i < messages.size(); i++) {
			expect("the size of message " + (i + 1), sizes(messages.get(i).text()), "valid");
			// Reading the message to its end also proves the length of every binary value.
			expect("the segments of message " + (i + 1), Replay.codes(messages.get(i).text()), Replay.codes(raw.get(i)));
		}
		List<String> before = Replay.lines(asMessages(raw)), after = Replay.lines(messages);
		expect("the helper reads the same lines from the raw dialog and from the recording, apart from their values", shapes(after), shapes(before));
		expect("the lines hold both parts of the MT940 transactions, the CAMT transactions, and the holdings",
			after.stream().filter(l -> l.startsWith("{\"type\":\"result\"")).map(l -> count(l, "\"booked\":") + "/" + count(l, "\"pending\":true")).toList(), "[3/1, 2/0, 0/0]");
		expect("the holdings", count(String.join("\n", after), "\"quantity\":"), 2);

		List<Recorder.Message> other = new ArrayList<>(messages);
		other.set(0, new Recorder.Message(true, "HNHBK:1:3+000000000031+300+0+1'"));
		expect("a replay names a request that the recording does not have", Replay.lines(other).stream().anyMatch(l -> l.startsWith("message 1: the helper sent")), true);
	}

	static List<Recorder.Message> asMessages(List<String> raw) {
		List<Recorder.Message> messages = new ArrayList<>();
		for (String text : raw) messages.add(new Recorder.Message(messages.size() % 2 == 0, text));
		return messages;
	}

	static int count(String text, String part) {
		return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
	}

	/// The lines with the names of their values only.
	static List<String> shapes(List<String> lines) {
		return lines.stream().map(l -> l.replaceAll("(?<=[:\\[,])\"(?:[^\"\\\\]|\\\\.)*\"(?!:)", "_")).toList();
	}

	static FinTSProbeJava.Options anonymous() {
		return new FinTSProbeJava.Options(new String[] {"--anonymous", "--bank-code", MadeUpBank.CODE, "--url", "https://bank.invalid/fints"});
	}

	static String anonymousOutput(Replay.Bank bank, Recorder recorder) throws Exception {
		Replay.bank = bank;
		boolean[] read = {false};
		String text = printed(() -> read[0] = FinTSProbeJava.anonymous(anonymous(), MadeUpBank.PRODUCT, recorder));
		return read[0] + ": " + text;
	}

	static void anonymousDialog() throws Exception {
		List<String> raw = new ArrayList<>();
		MadeUpBank bank = new MadeUpBank(MadeUpBank.Mode.ANSWERS);
		Recorder recorder = new Recorder();
		String output = anonymousOutput(request -> {
			raw.add(request);
			return bank.answer(request);
		}, recorder);
		expect("the anonymous mode prints the bank parameters", output, """
			true: Bank: Musterbank eG
			Bank parameters: version 78
			Versions of the orders:
			  balance (HKSAL): 5, 6
			  transactions, MT940 (HKKAZ): 5
			  transactions, CAMT (HKCAZ): 1
			  card statement (DKKKU): not offered
			  card statement (HKKKU): not offered
			  card balance (HKKKS): not offered
			  holdings (HKWPD): 5
			  account statements (HKEKA): not offered
			  account statements, PDF (HKEKP): not offered
			  verification of payee (HKVPP): not offered
			  TAN (HKTAN): 6
			  TAN media (HKTAB): 4
			TAN methods:
			  921  smsTAN  (mobileTAN, HKTAN 6)""");
		expect("the anonymous login has no signature, and the customer of the specification", raw.get(0).contains("HNSHK") + " " + raw.get(0).contains("+9999999999+0+0'"), "false true");
		String recorded = String.join("\n", recorder.messages().stream().map(Recorder.Message::text).toList());
		expect("no made-up value in an anonymous recording", MadeUpBank.VALUES.stream().filter(v -> Recorder.holds(recorded, v)).toList(), "[]");
		Replay.Bank replay = Replay.recorded(recorder.messages(), new ArrayList<>());
		expect("an anonymous recording gives the same versions", anonymousOutput(replay, null).replaceAll("Bank: X+", "Bank: Musterbank eG"), output);

		MadeUpBank once = new MadeUpBank(MadeUpBank.Mode.ANSWERS);
		int[] asked = {0};
		expect("the parameters stay when the end of the dialog fails", anonymousOutput(request -> {
			if (asked[0]++ > 0) throw new ConnectException("Connection refused");
			return once.answer(request);
		}, null), output);
		expect("a refusal", anonymousOutput(new MadeUpBank(MadeUpBank.Mode.REFUSES)::answer, null),
			"false: The bank refuses the anonymous dialog: 9800 dialog aborted; 9210 (text of the bank left out)");
		expect("an unknown product ID", anonymousOutput(new MadeUpBank(MadeUpBank.Mode.UNKNOWN_PRODUCT)::answer, null),
			"false: The bank does not know the product ID (9078). Check FINTS_PRODUCT_ID. A new registration can take days to reach each bank.");
		expect("no server", anonymousOutput(failing(new ConnectException("Connection refused")), null), "false: Nothing answered at the address of the bank: Connection refused");
		expect("a silent server", anonymousOutput(failing(new SocketTimeoutException("Read timed out")), null), "false: Nothing answered at the address of the bank: Read timed out");
		expect("an HTTP error", anonymousOutput(failing(new IOException("Server returned HTTP response code: 500 for URL: https://bank.invalid/fints")), null),
			"false: The server answered with the HTTP status 500 and not with FinTS. The address may be wrong, or the bank takes no anonymous dialog.");
		expect("a wrong path", anonymousOutput(failing(new FileNotFoundException("https://bank.invalid/fints")), null), "false: The server has nothing at this address (HTTP status 404 or 410).");
		expect("a certificate", anonymousOutput(failing(new SSLHandshakeException("PKIX path building failed")), null).startsWith("false: The certificate of the server is not valid"), true);
		String unreadable = anonymousOutput(request -> "HNHBK:1:3+000000000113+300+0+1+0:1'HIUPD:2:6:3+202051::280:12030000++erika77+1+EUR+Erika Mustermann'HNHBS:3:1+1'", null);
		expect("the text of an answer that hbci4java cannot read stays out of the output", 
			unreadable.startsWith("false: The answer of the server does not read as FinTS") && !unreadable.contains("Erika") && !unreadable.contains("202051"), true);
		expect("a parameter segment without a number as its version is left out",
			FinTSProbeJava.versions(Anonymizer.parse("HISALS:4:5:3+1+1'HISALS:5+1+1'HISALS:6::3+1'HISALS:7:X:3+1'HISALS:8:99999999999:3+1'HISALS:9:7:3+1+1+0'").flat(), "HISALS"), "[5, 7]");
		expect("an answer that is no FinTS message", anonymousOutput(request -> "<html>Wartung</html>", null).startsWith("false: The answer of the server does not read as FinTS"), true);
	}

	static Replay.Bank failing(IOException e) {
		return request -> {
			throw e;
		};
	}

	static String options(String... args) throws Exception {
		return printedError(() -> {
			FinTSProbeJava.Options o = new FinTSProbeJava.Options(args);
			return o.bankCode + " " + o.url;
		});
	}

	static void options() throws Exception {
		expect("the anonymous mode takes the address from the bank directory, with the corrections of the project", options("--anonymous", "--bank-code", "30330800"),
			"accepted: 30330800 https://banking.flatexdegiro.com/hbci");
		expect("the anonymous mode finds the bank code of an address", options("--anonymous", "--url", "https://banking.flatexdegiro.com/hbci"),
			"accepted: 10130800 https://banking.flatexdegiro.com/hbci");
		expect("an address that the directory does not have", options("--anonymous", "--url", "https://bank.invalid/fints"), "the bank directory has no bank with this address: add --bank-code");
		expect("a bank code without an address", options("--anonymous", "--bank-code", "99999999"), "the bank directory has no FinTS address for this bank code: add --url");
		expect("an anonymous dialog without a bank", options("--anonymous"), "--anonymous needs --bank-code or --url");
		expect("an anonymous dialog takes no login", options("--anonymous", "--bank-code", "30330800", "--user", "erika"), "--anonymous takes no login and sends no orders");
		expect("a login needs its address", options("--bank-code", "30330800", "--user", "erika"), "--bank-code, --url, and --user are required");
		expect("an address without encryption", options("--anonymous", "--bank-code", "30330800", "--url", "http://bank.invalid/"), "--url must be an https address with a host");
	}

	static final String IBAN = MadeUpBank.IBAN;

	/// An account of the command "refresh" for the last days, with the IBAN that the app knows or null.
	static Map<String, Object> requested(String id, String iban) {
		return FinTSHelper.message("account", "id", id, "iban", iban, "from", "2026-10-01");
	}

	/// Refreshes `accounts` at `bank` `runs` times in a row, each time with the state that the run before stored, as the app
	/// does. Each run gives the orders that the bank got, and for each account what the app gets.
	static List<String> refreshes(MadeUpBank bank, int runs, Object... accounts) throws Exception {
		return dialogs(bank, runs, false, accounts);
	}

	/// The lines of the last run for the app, the requests to the user of all runs with the purpose of each TAN
	/// (`challenges`), and the state that it stored
	/// (`lastState`). The first run starts from the state `stored`, when a check sets it before.
	static List<String> lines = List.of(), asked = new ArrayList<>(), challenges = new ArrayList<>();
	static String stored, lastState;

	/// With `named`, each order also shows the account as the bank gets it.
	static List<String> dialogs(MadeUpBank bank, int runs, boolean named, Object... accounts) throws Exception {
		Map<String, Object> command = FinTSHelper.message("refresh", "bankCode", MadeUpBank.CODE, "user", MadeUpBank.USER, "accounts", List.of(accounts));
		String state = stored;
		stored = null;
		asked.clear();
		challenges.clear();
		List<String> all = new ArrayList<>();
		for (int run = 0; run < runs; run++) {
			List<String> read = new ArrayList<>();
			Replay.bank = request -> {
				for (List<List<String>> s : Anonymizer.parse(request).flat()) {
					if (List.of("HKSAL", "HKCAZ", "HKKAZ").contains(Anonymizer.Message.code(s)) && s.size() < 7) read.add(Anonymizer.Message.code(s) + ":" + s.get(0).get(2)
						+ (named ? " " + String.join(":", s.get(1)) : ""));
				}
				return bank.answer(request);
			};
			FinTSHelper.Callback callback = new FinTSHelper.Callback(command) {
				@Override
				String ask(Map<String, Object> request) {
					request.put("id", ++lastID);
					asked.add(FinTSHelper.string(request, "kind"));
					if ("tan".equals(request.get("kind"))) challenges.add(request.get("purpose") + (Boolean.TRUE.equals(request.get("history")) ? " older transactions" : ""));
					return switch (FinTSHelper.string(request, "kind")) {
						case "tanMethod" -> "921";
						case "tanMedium" -> "Erikas Handy";
						case "pin" -> MadeUpBank.PIN;
						default -> MadeUpBank.TAN;
					};
				}
			};
			Replay.start(callback);
			callback.host = FinTSHelper.Callback.server = bank.host;
			FinTSHelper.Passport.loaded = state == null ? null : FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state)).data();
			FinTSHelper.Passport.user = MadeUpBank.USER;
			try {
				lines = SelfTest.sent(() -> {
					try {
						FinTSHelper.dialog("refresh", command, callback, FinTSHelper.Bank::new);
					} catch (IOException | RuntimeException e) {
						FinTSHelper.send(FinTSHelper.failure(e));
					}
				});
				for (String line : lines) {
					Map<?, ?> m = (Map<?, ?>) FinTSHelper.Json.parse(line);
					switch (FinTSHelper.string(m, "type")) {
						case "state" -> state = FinTSHelper.string(m, "data");
						case "failed" -> read.add("failed: " + m.get("text"));
						case "accountFailed" -> read.add(m.get("account") + " fails: " + m.get("kind"));
						case "result" -> read.add(m.get("account") + " " + (m.get("balance") instanceof Map<?, ?> b ? b.get("amount") : "no balance") + " "
							+ (m.get("transactions") instanceof Map<?, ?> t ? ((List<?>) t.get("rows")).size() + " rows" : "no rows")
							+ ((List<?>) m.get("errors")).stream().map(e -> " " + (((Map<?, ?>) e).get("kind") instanceof String kind ? kind : ((Map<?, ?>) e).get("code"))).reduce("", String::concat));
						default -> { }
					}
				}
			} finally {
				FinTSHelper.Passport.loaded = null;
				FinTSHelper.Passport.user = null;
				FinTSHelper.Callback.server = null;
				HBCIUtils.done();
			}
			all.add(String.join(", ", read));
		}
		lastState = state;
		return all;
	}

	static MadeUpBank bankOf(java.util.function.Consumer<MadeUpBank> rules) {
		MadeUpBank bank = new MadeUpBank(MadeUpBank.Mode.ANSWERS);
		rules.accept(bank);
		return bank;
	}

	/// The refresh of an account whose IBAN the bank does not send, or sends once (issue #654).
	static void accountsWithoutIBAN() throws Exception {
		String read = " 1234.56 3 rows", camt = "HKSAL:8, HKCAZ:1, ";
		List<Integer> withIBAN = List.of(5, 6, 8), onlyWithIBAN = List.of(8);
		expect("a bank that sends the IBAN", refreshes(bankOf(b -> b.balanceVersions = withIBAN), 3, requested(IBAN, IBAN)),
			Collections.nCopies(3, camt + IBAN + read));
		MadeUpBank silent = bankOf(b -> {
			b.sendsIBAN = false;
			b.offersSepaAccounts = false;
			b.balanceVersions = withIBAN;
		});
		expect("a bank that never sends the IBAN, and an app that knows it", refreshes(silent, 3, requested("202051", IBAN)), Collections.nCopies(3, camt + "202051" + read));
		expect("a bank that never sends the IBAN, and an account that the app knows by it", refreshes(silent, 1, requested(IBAN, null)), List.of(camt + IBAN + read));
		expect("a bank that sends the IBAN only with the SEPA account data, and no BIC", refreshes(bankOf(b -> {
			b.sendsIBAN = false;
			b.sendsBIC = false;
			b.balanceVersions = withIBAN;
		}), 3, requested(IBAN, null)), Collections.nCopies(3, camt + IBAN + read));
		expect("the same for an account that the app knows by its number", refreshes(bankOf(b -> {
			b.sendsIBAN = false;
			b.sendsBIC = false;
			b.balanceVersions = withIBAN;
		}), 3, requested("202051", null)), Collections.nCopies(3, camt + "202051" + read));
		expect("a bank that sends the IBAN with the account data only once", refreshes(bankOf(b -> {
			b.sendsIBANOnce = true;
			b.offersSepaAccounts = false;
			b.balanceVersions = withIBAN;
		}), 3, requested("202051", null)), Collections.nCopies(3, camt + "202051" + read));

		// The balance goes with the account number in version 6, and only CAMT needs the IBAN.
		for (String unfit : new String[] {null, "", "DE03120300000000202051"}) {
			expect("without a valid IBAN, the balance goes by the account number and CAMT fails alone: " + unfit, refreshes(silent, 1, requested("202051", unfit)),
				List.of("HKSAL:6, 202051 1234.56 no rows noIBAN"));
		}
		expect("the IBAN of another account does not name this one", refreshes(silent, 1, requested("4711223344", IBAN)), List.of("HKSAL:6, HKKAZ:5, 4711223344 -46.12 2 rows"));
		expect("without an IBAN, the transactions go in MT940 by the account number", refreshes(bankOf(b -> {
			b.sendsIBAN = false;
			b.offersSepaAccounts = false;
			b.allowsMT940 = true;
			b.balanceVersions = withIBAN;
		}), 1, requested("202051", null)), List.of("HKSAL:6, HKKAZ:5, 202051 1234.56 2 rows"));
		expect("an account whose orders all need its IBAN fails, and the other account goes on", refreshes(bankOf(b -> {
			b.sendsIBAN = false;
			b.offersSepaAccounts = false;
			b.balanceVersions = onlyWithIBAN;
		}), 1, requested("202051", null), requested("4711223344", null)), List.of("HKKAZ:5, 202051 fails: noIBAN, 4711223344 no balance 2 rows noIBAN"));
		MadeUpBank refusing = bankOf(b -> {
			b.sendsIBAN = false;
			b.offersSepaAccounts = false;
			b.balanceVersions = withIBAN;
			b.refusesBalance = true;
		});
		expect("the error of the bank comes before the one of an order that was not built", refreshes(refusing, 1, requested("202051", null)),
			List.of("HKSAL:6, 202051 no balance no rows 9010 noIBAN"));
		expect("an account that the app knows by an IBAN with spaces and small letters", refreshes(silent, 1, requested("de02 1203 0000 0000 2020 51", null)),
			List.of(camt + "de02 1203 0000 0000 2020 51" + read));
		entriesWithOneNumber();
	}

	/// The refresh of accounts that share an account number. The IBAN of one must never name another, or the app stores the
	/// transactions of one account in the other.
	static void entriesWithOneNumber() throws Exception {
		String national = ":280:" + MadeUpBank.CODE, byIBAN = "HKSAL:8 " + IBAN + ":BYLADEM1001, HKCAZ:1 " + IBAN + ":BYLADEM1001";
		for (boolean listedFirst : new boolean[] {true, false}) {
			for (boolean askedFirst : new boolean[] {true, false}) {
				String order = ", the one with the IBAN " + (listedFirst ? "listed first" : "listed last") + " and " + (askedFirst ? "asked first" : "asked last");
				String dollar = "HKSAL:6 202051:" + national;
				String ofEuro = IBAN + " 1234.56 3 rows", ofDollar = "202051 1234.56 no rows noIBAN";
				expect("two entries with one KTV" + order, dialogs(numbered(listedFirst, new MadeUpBank.Entry("", IBAN, "EUR"), new MadeUpBank.Entry("", "", "USD")), 3, true,
					either(askedFirst, requested(IBAN, IBAN), requested("202051", null))), Collections.nCopies(3, both(askedFirst, byIBAN, dollar) + ", " + both(askedFirst, ofEuro, ofDollar)));
				String first = "HKSAL:6 202051:00" + national;
				expect("two subaccounts and the IBAN of the app for the wrong one" + order,
					dialogs(numbered(listedFirst, new MadeUpBank.Entry("01", IBAN, "EUR"), new MadeUpBank.Entry("00", "", "EUR")), 3, true,
						either(askedFirst, requested(IBAN, IBAN), requested("202051/00", IBAN))),
					Collections.nCopies(3, both(askedFirst, byIBAN, first) + ", " + both(askedFirst, ofEuro, "202051/00 1234.56 no rows noIBAN")));
			}
		}
		for (String subnumber : new String[] {"", "01"}) {
			expect("the IBAN of the app fits two entries, the other one with the subnumber: " + subnumber,
				dialogs(numbered(true, new MadeUpBank.Entry("00", "", "EUR"), new MadeUpBank.Entry(subnumber, "", "EUR")), 1, true, requested("202051/00", IBAN)),
				List.of("HKSAL:6 202051:00" + national + ", 202051/00 1234.56 no rows noIBAN"));
		}
		expect("an account that the app holds twice, by its IBAN and by its number", dialogs(numbered(true, new MadeUpBank.Entry("", IBAN, "EUR")), 1, true,
			requested("202051", null), requested(IBAN, null)), List.of(byIBAN + ", 202051 fails: sameAccount, " + IBAN + " 1234.56 3 rows"));
		// hbci4java gives the IBAN of the SEPA account data to the first entry with the number, and copies it with its BIC to
		// the other entries at the next login.
		for (boolean askedFirst : new boolean[] {true, false}) {
			MadeUpBank copied = numbered(true, new MadeUpBank.Entry("", "", "EUR"), new MadeUpBank.Entry("", "", "USD"));
			copied.offersSepaAccounts = true;
			String dollar = "HKSAL:6 202051:" + national;
			expect("an IBAN that hbci4java copies to the second entry never goes out for it, the one with the IBAN " + (askedFirst ? "asked first" : "asked last"),
				dialogs(copied, 3, true, either(askedFirst, requested(IBAN, IBAN), requested("202051", null))), Collections.nCopies(3,
					both(askedFirst, byIBAN, dollar) + ", " + both(askedFirst, IBAN + " 1234.56 3 rows", "202051 1234.56 no rows noIBAN")));
		}
	}

	/// A made-up bank that sends the IBAN only with the account data, which lists `entries` in this order or in reverse.
	static MadeUpBank numbered(boolean inOrder, MadeUpBank.Entry... entries) {
		List<MadeUpBank.Entry> listed = new ArrayList<>(List.of(entries));
		if (!inOrder) Collections.reverse(listed);
		return bankOf(b -> {
			b.entries = listed;
			b.offersSepaAccounts = false;
			b.balanceVersions = List.of(5, 6, 8);
		});
	}

	static Object[] either(boolean inOrder, Object a, Object b) {
		return inOrder ? new Object[] {a, b} : new Object[] {b, a};
	}

	static String both(boolean inOrder, String a, String b) {
		return inOrder ? a + ", " + b : b + ", " + a;
	}

	/// Replays every dialog of `folder`, one with a login through the helper and an anonymous one through the probe, and
	/// compares the lines with the file "<name>.lines" next to it. A difference writes the new lines there and fails, so that
	/// the change shows in git.
	static void replays(Path folder) throws Exception {
		String note = """
			# A made-up dialog and no recording of a bank: Tools/FinTSProbeJava/MadeUpBank.java, anonymized as a recording.
			# Delete this file and run scripts/fints-probe-java.sh --build-only to write it again.
			""";
		Path login = folder.resolve("made-up.txt"), anonymous = folder.resolve("made-up-anonymous.txt");
		if (!Files.exists(login)) Files.writeString(login, Recorder.write(note, recordLogin(new ArrayList<>(), new StringBuilder())));
		if (!Files.exists(anonymous)) {
			Recorder recorder = new Recorder();
			anonymousOutput(new MadeUpBank(MadeUpBank.Mode.ANSWERS)::answer, recorder);
			Files.writeString(anonymous, Recorder.write(note, recorder.messages()));
		}
		try (Stream<Path> files = Files.list(folder)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".txt")).sorted().toList()) {
				Path expected = Path.of(file.toString().replaceAll("\\.txt$", ".lines"));
				List<Recorder.Message> messages = Recorder.read(Files.readString(file));
				List<String> read = new ArrayList<>();
				if (messages.stream().anyMatch(m -> m.text().contains("HNVSD"))) read = Replay.lines(messages);
				else read.add(0, anonymousOutput(Replay.recorded(messages, read), null));
				String lines = String.join("\n", read) + "\n";
				checks++;
				if (Files.exists(expected) && Files.readString(expected).equals(lines)) continue;
				Files.writeString(expected, lines);
				failures.add("other lines come from " + file + ", see git diff " + expected);
			}
		}
	}
}
