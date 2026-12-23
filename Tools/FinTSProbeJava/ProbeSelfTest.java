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
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BinaryOperator;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import javax.net.ssl.SSLHandshakeException;

import org.kapott.hbci.callback.HBCICallback;
import org.kapott.hbci.manager.HBCIUtils;

final class ProbeSelfTest {
	static final List<String> failures = new ArrayList<>();
	static int checks;
	/// The risks of each recording (`Risks`), for the output of CI. They are information and no failure.
	static final List<String> reports = new ArrayList<>();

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
		for (String r : reports) report.println(r);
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
		refusedConnections();
		withoutTerminal();
		Replay.install();
		recordedLogin();
		lengthOfSecrets();
		sizeOfAmounts();
		anonymousDialog();
		textsOfAnAnonymousDialog();
		risks();
		options();
		accountsWithoutIBAN();
		OrdersSelfTest.run();
		RefreshMatrix.run();
		UnlistedOrdersSelfTest.run();
		SmallFailuresSelfTest.run();
		AmountsSelfTest.run();
		CamtRowsSelfTest.run();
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
		return anonymousOutput(bank, recorder, new Properties());
	}

	/// The same, with the bank parameters added to `parameters`.
	static String anonymousOutput(Replay.Bank bank, Recorder recorder, Properties parameters) throws Exception {
		Replay.bank = bank;
		Properties[] read = {null};
		String text = printed(() -> read[0] = FinTSProbeJava.anonymous(anonymous(), MadeUpBank.PRODUCT, recorder));
		if (read[0] != null) parameters.putAll(read[0]);
		return (read[0] != null) + ": " + text;
	}

	/// Before `Replay.install` neither dialog of the probe opens a connection (issue #668). Only `run` allows one.
	static void refusedConnections() {
		Map<String, Callable<?>> dialogs = Map.of("an anonymous dialog", () -> anonymousOutput(null, null), "a login", () -> {
			FinTSProbeJava.login(login(), MadeUpBank.PRODUCT, MadeUpBank.PIN, question -> null, null);
			return null;
		});
		dialogs.forEach((name, dialog) -> {
			Object[] error = {null};
			List<String> attempts = SelfTest.attempts(() -> {
				try {
					printed(dialog);
				} catch (Throwable e) {
					error[0] = FinTSHelper.failure(e).get("text");
				}
			});
			expect("connections of " + name + " without the made-up bank", attempts, List.of());
			expect("the error of " + name + " without the made-up bank", error[0], SelfTest.NOT_ALLOWED);
		});
	}

	/// An agent or a script that starts the probe has no terminal, and reaches no bank (issue #668). The probe runs as a
	/// process of its own, because `main` ends it. The host does not exist, and the proxy is a closed port of this Mac.
	static void withoutTerminal() throws Exception {
		ProcessBuilder probe = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=9",
			"-cp", System.getProperty("java.class.path"), "FinTSProbeJava", "--anonymous", "--bank-code", MadeUpBank.CODE, "--url", "https://bank.invalid/fints");
		probe.environment().put("FINTS_PRODUCT_ID", MadeUpBank.PRODUCT);
		Process process = probe.redirectInput(new File("/dev/null")).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
		expect("the anonymous mode without a terminal", process.waitFor() + " " + output,
			"1 FinTSProbeJava: run the probe in a terminal: only a person may start it, so it opened no connection");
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
		// A proxy or a wrong server can send the request back, also in Base64, and it holds the product ID.
		Map<String, Replay.Bank> unreadable = Map.of(
			"a segment that hbci4java cannot read", request -> "HNHBK:1:3+000000000113+300+0+1+0:1'HIUPD:2:6:3+202051::280:12030000++erika77+1+EUR+Erika Mustermann'HNHBS:3:1+1'",
			"a page", request -> "<html>Wartung</html>",
			"the request", request -> request,
			"the request in Base64", request -> Base64.getEncoder().encodeToString(request.getBytes(StandardCharsets.ISO_8859_1)),
			"a binary value without its end", request -> "HNHBK:1:3+@999@" + MadeUpBank.PRODUCT);
		for (Map.Entry<String, Replay.Bank> answer : unreadable.entrySet()) {
			expect("no text of the bank for an answer that does not read: " + answer.getKey(), anonymousOutput(answer.getValue(), new Recorder()), "false: The answer of the server does not read as FinTS.");
		}
		expect("a parameter segment without a number as its version is left out",
			FinTSProbeJava.versions(Anonymizer.parse("HISALS:4:5:3+1+1'HISALS:5+1+1'HISALS:6::3+1'HISALS:7:X:3+1'HISALS:8:99999999999:3+1'HISALS:9:7:3+1+1+0'").flat(), "HISALS"), "[5, 7]");
	}

	/// No text of the bank and no identifier stays in an anonymous recording, wherever the bank puts it, and `save` finds
	/// nothing to refuse.
	static void textsOfAnAnonymousDialog() throws Exception {
		String values = MadeUpBank.PRODUCT + " SYS?:4711815 Guten Tag Erika Mustermann 202051";
		MadeUpBank bank = bankOf(b -> b.sends = (code, fields) -> switch (code) {
			case "HIRMG" -> "0010::" + values + ":" + MadeUpBank.PRODUCT + ":SYS?:4711815";
			case "HIRMS" -> "0020::" + values + ":" + MadeUpBank.PRODUCT + "+9078:3,4:" + values;
			case "HIBPA" -> "78+280:" + MadeUpBank.CODE + "+" + values + "+3+1+300+9999'HIKIM:98:2:3+" + values + "+" + values + "'HIKOM:97:4:3+280:" + MadeUpBank.CODE + "+1+3:Musterbank eG:"
				+ values + "'HISYN:96:4:3+SYS?:4711815'HIXYZS:95:1:3+1+1+1+" + values;
			case "HITANS" -> fields.replace("mobileTAN:mobileTAN", MadeUpBank.PRODUCT + ":" + values).replace("smsTAN", values).replace("TAN-Nummer", values);
			case "HIPINS" -> fields.replace("Benutzername:Kundennummer", values + ":" + values);
			default -> fields;
		});
		Recorder recorder = new Recorder();
		String raw = String.join("", recordRaw(bank, recorder));
		List<String> sent = List.of(MadeUpBank.PRODUCT, "SYS:4711815", "Guten Tag Erika", "Mustermann", "202051", MadeUpBank.CODE, "Musterbank eG");
		expect("the bank sends each value in an anonymous dialog", sent.stream().filter(v -> !Recorder.holds(raw, v)).toList(), "[]");
		String recorded = String.join("\n", recorder.messages().stream().map(Recorder.Message::text).toList());
		expect("no text of the bank and no identifier in an anonymous recording", sent.stream().filter(v -> Recorder.holds(recorded, v)).toList(), "[]");
		Recorder refused = new Recorder();
		recordRaw(new MadeUpBank(MadeUpBank.Mode.UNKNOWN_PRODUCT), refused);
		expect("no product ID in the recording of a refusal", Recorder.holds(String.join("\n", refused.messages().stream().map(Recorder.Message::text).toList()), MadeUpBank.PRODUCT), false);
	}

	/// Records an anonymous dialog with `bank`, and returns its messages as they were sent.
	static List<String> recordRaw(MadeUpBank bank, Recorder recorder) throws Exception {
		List<String> raw = new ArrayList<>();
		anonymousOutput(request -> {
			raw.add(request);
			raw.add(bank.answer(request));
			return raw.get(raw.size() - 1);
		}, recorder);
		return raw;
	}

	/// The risks in an anonymous recording of `bank`, written and read back as a file.
	static List<String> risks(java.util.function.Consumer<MadeUpBank> rules) throws Exception {
		Recorder recorder = new Recorder();
		recordRaw(bankOf(rules), recorder);
		return replayed(Recorder.read(Recorder.write(Recorder.NOTE, recorder.messages()))).stream().filter(l -> l.startsWith("risk")).toList();
	}

	/// The parameters `code` of the bank hold `after` in place of `before`.
	static BinaryOperator<String> with(String code, String before, String after) {
		return (c, fields) -> c.equals(code) ? fields.replace(before, after) : fields;
	}

	static void risks() throws Exception {
		List<String> none = List.of("risks: none");
		expect("a bank without a risk", risks(b -> { }), none);

		expect("a balance that always needs the IBAN", risks(b -> b.balanceVersions = List.of(7, 8)),
			"[risk: no balance for an account without an IBAN: the bank offers no version of HKSAL up to 6 and forbids the national account number]");
		expect("the same at a bank that allows the account number", risks(b -> {
			b.balanceVersions = List.of(7, 8);
			b.allowsNationalNumber = true;
		}), none);
		expect("an older version of the balance beside the new ones", risks(b -> b.balanceVersions = List.of(6, 7, 8)), none);

		String noTransactions = "[risk: no transactions for an account without an IBAN: the bank offers no version of HKKAZ up to 6 and forbids the national account number]";
		expect("transactions that always need the IBAN", risks(b -> b.kazVersions = List.of(7)), noTransactions);
		expect("transactions only in CAMT", risks(b -> b.kazVersions = List.of()), noTransactions);
		expect("transactions with the IBAN at a bank that allows the account number", risks(b -> {
			b.kazVersions = List.of(7);
			b.allowsNationalNumber = true;
		}), none);
		expect("an older version of the transactions beside the new one", risks(b -> b.kazVersions = List.of(5, 7)), none);

		expect("a short range in MT940", risks(b -> b.sends = with("HIKAZS", "360", "89")),
			"[risk: only 89 days of transactions: HKKAZ 5, for accounts with an IBAN but without HKCAZ, for accounts without an IBAN]");
		expect("a short range in CAMT", risks(b -> b.sends = with("HICAZS", "360", "30")), "[risk: only 30 days of transactions: HKCAZ 1, for accounts with an IBAN]");
		expect("0 days set no limit, as in the orders of the helper", risks(b -> b.days = "0"), none);
		expect("a range of 90 days", risks(b -> b.sends = with("HIKAZS", "360", "90")), none);
		expect("a short range only in the version for an account without an IBAN", risks(b -> b.sends = with("HIKAZS", "1+1+360:J:N", "1+1+60:J:N'HIKAZS:99:7:3+1+1+1+360:J:N")),
			"[risk: only 60 days of transactions: HKKAZ 5, for accounts without an IBAN]");
		expect("a short range of a card", risks(b -> {
			b.cardOrders = List.of("DKKKU");
			b.sends = with("DIKKUS", "360", "60");
		}), "[risk: only 60 days of transactions: DKKKU 2]");

		expect("a TAN for the balance", risks(b -> b.saysTAN = Set.of("HKSAL")), "[risk: a TAN for the balance or the transactions: HKSAL]");
		expect("a TAN for the transactions", risks(b -> b.saysTAN = Set.of("HKKAZ", "HKCAZ")), "[risk: a TAN for the balance or the transactions: HKKAZ, HKCAZ]");
		expect("a TAN for the holdings alone", risks(b -> b.saysTAN = Set.of("HKWPD")), none);

		expect("cards only through HKKKU", risks(b -> b.cardOrders = List.of("HKKKU", "HKKKS")), "[risk: cards only through HKKKU]");
		expect("cards through DKKKU and HKKKU", risks(b -> b.cardOrders = List.of("DKKKU", "HKKKU", "HKKKS")), none);

		expect("only a CAMT version that the app cannot read", risks(b -> b.sends = with("HICAZS", "camt.052.001.08", "camt.052.001.99")),
			"[risk: the app reads no CAMT version that the bank offers: camt.052.001.99]");
		expect("a CAMT version that the app reads beside one that it cannot read", risks(b -> b.sends = with("HICAZS", "camt.052.001.08", "camt.052.001.99:" + MadeUpBank.CAMT_FORMAT)), none);

		expect("a limit for status requests", risks(b -> {
			b.approvalRequests = 40;
			b.sends = with("HITANS", ":40:0:0:", ":40:5:2:");
		}), "[risk: TAN method 922 allows 40 status requests for an approval, the first after 5 s and the next after 2 s]");
		expect("no limit for status requests", risks(b -> b.approvalRequests = 0), none);

		expect("a login without bank parameters is not free of risks", Risks.lines(new Properties()), "[risks: unknown, because the dialog ended before its bank parameters]");
		expect("a recording of a refusal does not read", SelfTest.thrown(() -> {
			try {
				Recorder recorder = new Recorder();
				recordRaw(new MadeUpBank(MadeUpBank.Mode.REFUSES), recorder);
				replayed(recorder.messages());
			} catch (RuntimeException e) {
				throw e;
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}) instanceof IllegalArgumentException, true);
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

	/// The first day of a normal refresh. It is inside the days that the made-up bank offers.
	static final String SINCE = java.time.LocalDate.now().minusDays(80).toString();

	/// An account of the command "refresh" for the last days, with the IBAN that the app knows or null.
	static Map<String, Object> requested(String id, String iban) {
		return FinTSHelper.message("account", "id", id, "iban", iban, "from", SINCE);
	}

	/// One account of a refresh request for an account of the app in `currency`.
	static Map<String, Object> inCurrency(String currency, String id, String iban) {
		Map<String, Object> request = requested(id, iban);
		request.put("currency", currency);
		return request;
	}

	/// Refreshes `accounts` at `bank` `runs` times in a row, each time with the state that the run before stored, as the app
	/// does. Each run gives the orders that the bank got, and for each account what the app gets.
	static List<String> refreshes(MadeUpBank bank, int runs, Object... accounts) throws Exception {
		return dialogs(bank, runs, false, accounts);
	}

	/// The lines of the last run for the app, the requests to the user of all runs with the purpose of each TAN
	/// (`challenges`), and the state that it stored (`lastState`). The first run starts from the state `stored`, when a check sets it before.
	static List<String> lines = List.of(), asked = new ArrayList<>(), challenges = new ArrayList<>();
	static String stored, lastState;
	/// The user cancels the refresh at the next TAN.
	static boolean cancels;
	/// The user cancels the next challenge for older transactions.
	static boolean skips;
	/// The user changes to the first of these TAN methods at the next TAN or approval, and so on.
	static final List<String> switches = new ArrayList<>();
	/// The next message with this order fails before it goes to the bank.
	static String unsendable = "";
	/// The user started the refresh.
	static boolean attended = true;

	/// With `named`, each order also shows the account as the bank gets it.
	static List<String> dialogs(MadeUpBank bank, int runs, boolean named, Object... accounts) throws Exception {
		state = stored;
		stored = null;
		asked.clear();
		challenges.clear();
		return goOn(bank, runs, named, accounts);
	}

	/// The state that the last run stored.
	private static String state;

	/// Goes on with the stored state. Without `accounts` each run lists the accounts of the login.
	static List<String> goOn(MadeUpBank bank, int runs, boolean named, Object... accounts) throws Exception {
		String type = accounts.length == 0 ? "accounts" : "refresh";
		Map<String, Object> command = FinTSHelper.message(type, "bankCode", MadeUpBank.CODE, "user", MadeUpBank.USER, "accounts", List.of(accounts), "attended", attended ? true : null);
		List<String> all = new ArrayList<>();
		for (int run = 0; run < runs; run++) {
			List<String> read = new ArrayList<>();
			Replay.bank = request -> {
				for (List<List<String>> s : Anonymizer.parse(request).flat()) {
					if (List.of("HKSAL", "HKCAZ", "HKKAZ", "HKWPD").contains(Anonymizer.Message.code(s)) && s.size() < 7) read.add(Anonymizer.Message.code(s) + ":" + s.get(0).get(2)
						+ (named ? " " + String.join(":", s.get(1)) : ""));
				}
				return bank.answer(request);
			};
			FinTSHelper.Callback callback = new FinTSHelper.Callback(command) {
				@Override
				String ask(Map<String, Object> request) {
					request.put("id", ++lastID);
					asked.add(FinTSHelper.string(request, "kind"));
					if (cancels && "tan".equals(request.get("kind"))) throw new org.kapott.hbci.exceptions.AbortedException("canceled");
					if ("tan".equals(request.get("kind"))) challenges.add(request.get("purpose") + (Boolean.TRUE.equals(request.get("history")) ? " older transactions" : ""));
					if (!switches.isEmpty() && "tan".equals(request.get("kind"))) {
						switchTo = switches.remove(0);
						throw new FinTSHelper.SwitchMethod(switchTo);
					}
					if (skips && Boolean.TRUE.equals(request.get("history"))) {
						skips = false;
						skipHistory = true;
						throw new FinTSHelper.SkipHistory();
					}
					return switch (FinTSHelper.string(request, "kind")) {
						case "tanMethod" -> FinTSHelper.string((Map<?, ?>) ((List<?>) request.get("methods")).get(0), "id");
						case "tanMedium" -> "Erikas Handy";
						case "pin" -> MadeUpBank.PIN;
						default -> MadeUpBank.TAN;
					};
				}

				@Override
				public void callback(org.kapott.hbci.passport.HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
					if (reason == NEED_PT_DECOUPLED_RETRY && !switches.isEmpty()) FinTSHelper.Inbox.queue.add(Map.of("id", approval.toString(), "method", switches.remove(0)));
					super.callback(passport, reason, msg, datatype, retData);
				}

				@Override
				public void status(org.kapott.hbci.passport.HBCIPassport passport, int statusTag, Object[] o) {
					super.status(passport, statusTag, o);
					if (statusTag != STATUS_MSG_SIGN || !(lastOrder instanceof org.kapott.hbci.GV.HBCIJobImpl<?> job) || !job.getHBCICode().equals(unsendable)) return;
					unsendable = "";
					throw new org.kapott.hbci.exceptions.HBCI_Exception("a made-up error of a message");
				}
			};
			Replay.start(callback);
			callback.host = FinTSHelper.Callback.server = bank.host;
			command.put("state", state);
			FinTSHelper.Passport.State loaded = state == null ? null : FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state));
			FinTSHelper.Passport.loaded = loaded == null ? null : loaded.data();
			callback.tanMedium = loaded == null ? null : loaded.tanMedium();
			FinTSHelper.Passport.user = MadeUpBank.USER;
			try {
				lines = SelfTest.sent(() -> {
					try {
						// A change of the TAN method can start the run anew, as in FinTSHelper.run.
						while (!FinTSHelper.dialog(type, command, callback, FinTSHelper.Bank::new)) { }
					} catch (IOException | RuntimeException e) {
						FinTSHelper.send(FinTSHelper.failure(e));
					}
				});
				for (String line : lines) {
					Map<?, ?> m = (Map<?, ?>) FinTSHelper.Json.parse(line);
					switch (FinTSHelper.string(m, "type")) {
						case "state" -> state = FinTSHelper.string(m, "data");
						case "accounts" -> ((List<?>) m.get("accounts")).stream().map(a -> (Map<?, ?>) a).filter(a -> a.get("number").equals("202051"))
							.forEach(a -> read.add((a.get("subnumber") == null ? "202051" : "202051/" + a.get("subnumber")) + " " + a.get("iban")));
						case "failed" -> read.add("failed: " + m.get("text"));
						case "accountFailed" -> read.add(m.get("account") + " fails: " + m.get("kind"));
						case "result" -> read.add(m.get("account") + " " + (m.get("balance") instanceof Map<?, ?> b ? b.get("amount") : "no balance") + " "
							+ (m.get("transactions") instanceof Map<?, ?> t ? rows((List<?>) t.get("rows")) : "no rows")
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

	/// The count of the transactions, and whose they are when all have one amount and one currency (`MadeUpBank.balances`).
	private static String rows(List<?> rows) {
		List<String> amounts = rows.stream().map(r -> (Map<?, ?>) r).map(r -> FinTSHelper.string(r, "amount").replace("-", "") + " " + r.get("currency")).distinct().toList();
		return rows.size() + " rows" + (rows.size() > 1 && amounts.size() == 1 ? " of " + amounts.get(0) : "");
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
		subaccountsBySepaData();
		accountsInTwoCurrencies();
		statesWithMisplacedIBANs();
		updateAndMisplacedIBANs();
		ibansWithoutASubnumber();
	}

	/// The refresh of accounts that share an account number. The IBAN of one must never name another, or the app stores the
	/// transactions of one account in the other.
	static void entriesWithOneNumber() throws Exception {
		String national = ":280:" + MadeUpBank.CODE, byIBAN = "HKSAL:8 " + IBAN + ":BYLADEM1001, HKCAZ:1 " + IBAN + ":BYLADEM1001";
		for (boolean listedFirst : new boolean[] {true, false}) {
			for (boolean askedFirst : new boolean[] {true, false}) {
				String order = ", the one with the IBAN " + (listedFirst ? "listed first" : "listed last") + " and " + (askedFirst ? "asked first" : "asked last");
				String dollar = "HKSAL:6 202051:" + national;
				String ofEuro = IBAN + " 1234.56 3 rows", ofDollar = "202051 300.03 no rows noIBAN";
				expect("two entries with one KTV" + order, dialogs(inDollars(numbered(listedFirst, new MadeUpBank.Entry("", IBAN, "EUR"), new MadeUpBank.Entry("", "", "USD"))), 3, true,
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
			MadeUpBank copied = inDollars(numbered(true, new MadeUpBank.Entry("", "", "EUR"), new MadeUpBank.Entry("", "", "USD")));
			copied.offersSepaAccounts = true;
			String dollar = "HKSAL:6 202051:" + national;
			expect("an IBAN that hbci4java copies to the second entry never goes out for it, the one with the IBAN " + (askedFirst ? "asked first" : "asked last"),
				dialogs(copied, 3, true, either(askedFirst, requested(IBAN, IBAN), requested("202051", null))), Collections.nCopies(3,
					both(askedFirst, byIBAN, dollar) + ", " + both(askedFirst, IBAN + " 1234.56 3 rows", "202051 300.03 no rows noIBAN")));
		}
	}

	/// Lets the bank answer an order by the number with the balance of the account in USD.
	static MadeUpBank inDollars(MadeUpBank bank) {
		Map<String, String> balances = new java.util.HashMap<>(bank.balances);
		for (String number : new String[] {"202051", "202051/00"}) balances.put(number, "C:300,03:USD");
		bank.balances = balances;
		return bank;
	}

	/// The IBANs of the subaccounts 00 and 01, and the BIC that the bank sends with them. SECOND is a made-up IBAN of a
	/// subaccount: its account number is 202051 followed by the subnumber 01. DOLLARS is a made-up IBAN too, with another
	/// account number, for a second account with the number and the subnumber of the first one.
	static final String FIRST = IBAN, SECOND = "DE72120300000020205101", DOLLARS = "DE64120300000000202099", BIC = ":BYLADEM1001";

	/// A made-up bank that lists `entries`, and `sepa` with the SEPA account data. Each subaccount has its own balance.
	static MadeUpBank listing(List<MadeUpBank.Entry> entries, String... sepa) {
		return bankOf(b -> {
			b.entries = entries;
			b.sepaAccounts = List.of(sepa);
			b.balanceVersions = List.of(5, 6, 8);
			b.balances = Map.of(FIRST, "C:100,01", "202051/00", "C:100,01", "202051/0", "C:100,01", SECOND, "C:200,02", "202051/01", "C:200,02", "202051/1", "C:200,02");
			b.answering = Map.of(FIRST, "00", SECOND, "01", "202051/00", "00", "202051/01", "01");
		});
	}

	static MadeUpBank.Entry entry(String subnumber) {
		return new MadeUpBank.Entry(subnumber, "", "EUR");
	}

	static List<MadeUpBank.Entry> entries(String... subnumbers) {
		return Stream.of(subnumbers).map(ProbeSelfTest::entry).toList();
	}

	/// The orders and the result of a refresh of one account: with `iban`, or by the number and the subnumber.
	static String byIBAN(String iban, String id, String balance) {
		return "HKSAL:8 " + iban + BIC + ", HKCAZ:1 " + iban + BIC + ", " + id + " " + balance + " 3 rows of " + balance + " EUR";
	}

	static String byNumber(String subnumber, String id, String balance) {
		return "HKSAL:6 202051:" + subnumber + ":280:" + MadeUpBank.CODE + ", " + id + " " + balance + " no rows noIBAN";
	}

	/// The IBANs that the bank sends only with the SEPA account data reach the right subaccount, or none (issue #656).
	static void subaccountsBySepaData() throws Exception {
		String national = ":280:" + MadeUpBank.CODE, a = MadeUpBank.sepa("00", FIRST), b = MadeUpBank.sepa("01", SECOND);
		String orders = "HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC, second = "HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC;
		for (int order = 0; order < 8; order++) {
			boolean sepa = (order & 1) == 0, listed = (order & 2) == 0, asked = (order & 4) == 0;
			String name = ", in the SEPA account data " + (sepa ? "00 first" : "01 first") + ", in the account data " + (listed ? "00 first" : "01 first") + ", asked " + (asked ? "00 first" : "01 first");
			for (String[] ids : new String[][] {{FIRST, SECOND}, {"202051/00", "202051/01"}}) {
				expect("two subaccounts by " + ids[1] + name, dialogs(listing(listed ? entries("00", "01") : entries("01", "00"), sepa ? a : b, sepa ? b : a), 3, true,
					either(asked, requested(ids[0], null), requested(ids[1], null))), Collections.nCopies(3,
						both(asked, orders, second) + ", " + both(asked, ids[0] + " 100.01 3 rows of 100.01 EUR", ids[1] + " 200.02 3 rows of 200.02 EUR")));
			}
		}
		expect("the setup lists each subaccount with its IBAN", dialogs(listing(entries("01", "00"), a, b), 1, true), List.of("202051/01 " + SECOND + ", 202051/00 " + FIRST));

		// An IBAN that the subnumber does not name goes to the main account, which has the subnumber 00 or none.
		String both = "HKSAL:6 202051:00" + national + ", HKSAL:6 202051:01" + national + ", 202051/00 100.01 no rows noIBAN, 202051/01 200.02 no rows noIBAN";
		Object[] numbers = {requested("202051/00", null), requested("202051/01", null)};
		String main = orders + ", HKSAL:6 202051:01" + national + ", 202051/00 100.01 3 rows of 100.01 EUR, 202051/01 200.02 no rows noIBAN";
		for (List<MadeUpBank.Entry> listed : List.of(entries("00", "01"), entries("01", "00"))) {
			expect("an IBAN without a subnumber", dialogs(listing(listed, MadeUpBank.sepa("", FIRST)), 3, true, numbers), Collections.nCopies(3, main));
			expect("one IBAN for two subaccounts", dialogs(listing(listed, a, MadeUpBank.sepa("01", FIRST)), 3, true, numbers), Collections.nCopies(3, main));
			expect("two IBANs for one subaccount", dialogs(listing(listed, a, MadeUpBank.sepa("00", SECOND)), 3, true, numbers), Collections.nCopies(3, main));
			expect("two IBANs without a subnumber, one of a subaccount", dialogs(listing(listed, MadeUpBank.sepa("", FIRST), MadeUpBank.sepa("", SECOND)), 3, true, numbers),
				Collections.nCopies(3, orders + ", " + second + ", 202051/00 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR"));
			expect("an IBAN without a subnumber that is the one of another subaccount", dialogs(listing(listed, MadeUpBank.sepa("", "DE45120300000020205102")), 3, true, numbers), Collections.nCopies(3, both));
		}
		expect("an IBAN without a subnumber for two subaccounts of which none is the main account", dialogs(listing(entries("01", "02"), MadeUpBank.sepa("", FIRST)), 1, true),
			List.of("202051/01 null, 202051/02 null"));
		for (String zero : new String[] {"00", "0"}) {
			String mixed = orders + ", " + second + ", 202051 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR";
			expect("the account data without a subnumber and the SEPA account data with " + zero, dialogs(listing(entries("", "01"), MadeUpBank.sepa(zero, FIRST), b), 3, true,
				requested("202051", null), requested("202051/01", null)), Collections.nCopies(3, mixed));
			expect("the SEPA account data without a subnumber and the account data with " + zero, dialogs(listing(entries(zero, "01"), MadeUpBank.sepa("", FIRST), b), 3, true,
				requested("202051/" + zero, null)), Collections.nCopies(3, byIBAN(FIRST, "202051/" + zero, "100.01")));
		}
		expect("a subaccount that is not SEPA", dialogs(listing(entries("00", "01"), MadeUpBank.sepa("00", ""), b), 3, true, numbers),
			Collections.nCopies(3, "HKSAL:6 202051:00" + national + ", " + second + ", 202051/00 100.01 no rows noIBAN, 202051/01 200.02 3 rows of 200.02 EUR"));
		expect("the only listed subaccount is not SEPA", dialogs(listing(entries("00"), MadeUpBank.sepa("00", ""), b), 3, true, numbers[0]),
			Collections.nCopies(3, byNumber("00", "202051/00", "100.01")));
		expect("the only listed subaccount, and an IBAN for another one", dialogs(listing(entries("00"), b), 3, true, numbers[0]), Collections.nCopies(3, byNumber("00", "202051/00", "100.01")));
		expect("one entry without a subnumber, and the IBANs of two subaccounts", dialogs(listing(entries(""), a, b), 3, true, requested("202051", null)),
			Collections.nCopies(3, byIBAN(FIRST, "202051", "100.01")));
		List<MadeUpBank.Entry> currencies = List.of(entry("00"), new MadeUpBank.Entry("00", "", "USD"));
		expect("an account in one of two currencies that the app knows by its IBAN", dialogs(listing(currencies, a), 3, true, requested(FIRST, FIRST)),
			Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));

		// The subnumber can tell, also when the two lists write it differently.
		expect("subnumbers with and without a leading zero", dialogs(listing(entries("0", "1"), a, b), 3, true, requested("202051/0", null), requested("202051/1", null)),
			Collections.nCopies(3, orders + ", " + second + ", 202051/0 100.01 3 rows of 100.01 EUR, 202051/1 200.02 3 rows of 200.02 EUR"));
		expect("both lists name the main account without a subnumber and the other one with it", dialogs(listing(entries("", "01"), MadeUpBank.sepa("", FIRST), b), 3, true,
			requested("202051", null), requested("202051/01", null)), Collections.nCopies(3, orders + ", " + second + ", 202051 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR"));
		expect("only the main account without a subnumber in the SEPA account data", dialogs(listing(entries("", "01"), MadeUpBank.sepa("", FIRST)), 3, true, requested("202051", null)),
			Collections.nCopies(3, byIBAN(FIRST, "202051", "100.01")));
		for (String[] pair : new String[][] {{"", "00"}, {"00", ""}, {"0", "00"}, {"EUR", "00"}, {"00", "00"}}) {
			String id = pair[0].isEmpty() ? "202051" : "202051/" + pair[0];
			expect("the only entry keeps its IBAN, with the subnumbers " + List.of(pair), dialogs(listing(entries(pair[0]), MadeUpBank.sepa(pair[1], FIRST)), 3, true, requested(id, null)),
				Collections.nCopies(3, byIBAN(FIRST, id, "100.01")));
		}
		expect("the only listed one of two subaccounts", dialogs(listing(entries("00"), a, b), 3, true, numbers[0]), Collections.nCopies(3, byIBAN(FIRST, "202051/00", "100.01")));

		expect("one subaccount listed twice with one IBAN", dialogs(listing(entries("00", "01"), a, a), 3, true, numbers[0]), Collections.nCopies(3, byIBAN(FIRST, "202051/00", "100.01")));

		// A securities account has no IBAN, so the IBAN belongs to the other account.
		MadeUpBank.Entry depot = new MadeUpBank.Entry("", "", "EUR", "30");
		for (boolean listed : new boolean[] {true, false}) {
			for (String[] sepa : new String[][] {{MadeUpBank.sepa("", FIRST)}, {MadeUpBank.sepa("", FIRST), MadeUpBank.sepa("", "")}}) {
				expect("a giro and a securities account with one number, " + (listed ? "the giro account first, " : "the securities account first, ") + sepa.length,
					dialogs(listing(listed ? List.of(entry(""), depot) : List.of(depot, entry("")), sepa), 3, true, requested(FIRST, FIRST), requested("202051", null)),
					Collections.nCopies(3, orders + ", HKWPD:5 202051:" + national + ", " + FIRST + " 100.01 3 rows of 100.01 EUR, 202051 1234.56 no rows"));
			}
		}

		// The IBANs of the account data stay, whatever the SEPA account data says.
		for (String[] sepa : new String[][] {{a, b}, {b, a}, {MadeUpBank.sepa("00", SECOND), MadeUpBank.sepa("01", FIRST)}, {MadeUpBank.sepa("", FIRST), MadeUpBank.sepa("", SECOND)}}) {
			expect("the IBANs of the account data stay beside " + List.of(sepa), dialogs(listing(List.of(new MadeUpBank.Entry("00", FIRST, "EUR"), new MadeUpBank.Entry("01", SECOND, "EUR")), sepa),
				3, true, requested(FIRST, FIRST), requested(SECOND, SECOND)), Collections.nCopies(3, orders + ", " + second + ", " + FIRST + " 100.01 3 rows of 100.01 EUR, " + SECOND + " 200.02 3 rows of 200.02 EUR"));
			expect("the same by the numbers beside " + List.of(sepa), dialogs(listing(List.of(new MadeUpBank.Entry("00", FIRST, "EUR"), new MadeUpBank.Entry("01", SECOND, "EUR")), sepa),
				3, true, numbers), Collections.nCopies(3, orders + ", " + second + ", 202051/00 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR"));
		}
	}

	/// Accounts in two currencies with one number and subnumber, whose only IBAN comes with the SEPA account data. The bank
	/// decides which account it means with an order by the number, so the currency of its answer must be right.
	static void accountsInTwoCurrencies() throws Exception {
		String sepa00 = MadeUpBank.sepa("00", FIRST), sepa01 = MadeUpBank.sepa("01", SECOND);
		expect("the only account with a number keeps its IBAN and its data, whatever currency the bank and the app give it",
			dialogs(listing(List.of(new MadeUpBank.Entry("00", "", "USD")), sepa00), 3, true, inCurrency("CHF", "202051/00", null)), Collections.nCopies(3, byIBAN(FIRST, "202051/00", "100.01")));
		expect("subaccounts in two currencies are no accounts with one number and subnumber", dialogs(listing(List.of(entry("00"), new MadeUpBank.Entry("01", "", "USD")), sepa00, sepa01), 3, true,
			inCurrency("USD", "202051/01", null)), Collections.nCopies(3, byIBAN(SECOND, "202051/01", "200.02")));
		expect("an IBAN that the bank no longer sends still names the account in euro", dialogs(listing(List.of(new MadeUpBank.Entry("00", "", "USD"), entry("00"))), 3, true,
			inCurrency("EUR", FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
		for (String subnumber : new String[] {"", "00"}) {
			String id = subnumber.isEmpty() ? "202051" : "202051/00", number = "HKSAL:6 202051:" + subnumber + ":280:" + MadeUpBank.CODE;
			String byIBAN = "HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC, ofEuro = FIRST + " 100.01 3 rows of 100.01 EUR", ofDollar = id + " 300.03 no rows noIBAN";
			MadeUpBank.Entry euro = entry(subnumber), dollar = new MadeUpBank.Entry(subnumber, "", "USD"), franc = new MadeUpBank.Entry(subnumber, "", "CHF");
			for (boolean listed : new boolean[] {true, false}) {
				List<MadeUpBank.Entry> two = listed ? List.of(euro, dollar) : List.of(dollar, euro);
				String name = " " + id + ", " + (listed ? "EUR" : "USD") + " listed first";
				for (String[] sepa : new String[][] {{MadeUpBank.sepa(subnumber, FIRST)}, {MadeUpBank.sepa(subnumber, FIRST), MadeUpBank.sepa(subnumber, "")}}) {
					MadeUpBank bank = inDollars(listing(two, sepa));
					expect("the setup gives the IBAN to the account in euro," + name + ", " + sepa.length, dialogs(bank, 1, true),
						List.of(both(listed, id + " " + FIRST, id + " null")));
					for (boolean asked : new boolean[] {true, false}) {
						expect("both accounts refresh after the setup," + name + ", asked " + asked, goOn(bank, 3, true,
							either(asked, inCurrency("EUR", FIRST, FIRST), inCurrency("USD", id, null))), Collections.nCopies(3, both(asked, byIBAN, number) + ", " + both(asked, ofEuro, ofDollar)));
					}
				}
				String sepa = MadeUpBank.sepa(subnumber, FIRST);
				expect("an account in euro that the app knows by its number gets its own data," + name, dialogs(inDollars(listing(two, sepa)), 3, true, inCurrency("EUR", id, null)),
					Collections.nCopies(3, byIBAN + ", " + id + " 100.01 3 rows of 100.01 EUR"));
				expect("an account in dollars that the app holds with the IBAN never gets the data in euro," + name,
					dialogs(inDollars(listing(two, sepa)), 1, true, inCurrency("USD", FIRST, FIRST)), List.of(FIRST + " fails: sameAccount"));
				expect("a balance in euro never reaches the account in dollars," + name, dialogs(listing(two, sepa), 3, true, inCurrency("EUR", FIRST, FIRST), inCurrency("USD", id, null)),
					Collections.nCopies(3, byIBAN + ", " + number + ", " + ofEuro + ", " + id + " fails: sameAccount"));
				MadeUpBank statements = inDollars(listing(two, sepa));
				statements.allowsMT940 = true;
				statements.statementCurrency = "EUR";
				expect("transactions in euro never reach the account in dollars," + name, dialogs(statements, 1, true, inCurrency("USD", id, null)).get(0).replaceAll(".*, ", ""), id + " fails: sameAccount");

				// Two IBANs leave open which one is in euro. The first account gets the last one, as in hbci4java, so the
				// accounts have different IDs, and the currency of the answer stops a wrong pair.
				String first = listed ? "EUR" : "USD", other = listed ? "USD" : "EUR", ownIBAN = listed ? FIRST : DOLLARS, otherIBAN = listed ? DOLLARS : FIRST;
				for (boolean fits : new boolean[] {true, false}) {
					String last = fits ? ownIBAN : otherIBAN;
					MadeUpBank bank = listing(two, MadeUpBank.sepa(subnumber, fits ? otherIBAN : ownIBAN), MadeUpBank.sepa(subnumber, last));
					Map<String, String> own = new java.util.HashMap<>(Map.of(FIRST, "C:100,01", DOLLARS, "C:300,03:USD"));
					own.put(id, other.equals("USD") ? "C:300,03:USD" : "C:100,01");
					bank.balances = own;
					expect("two IBANs for two currencies: the setup tells the accounts apart, " + fits + name, dialogs(bank, 1, true), List.of(id + " " + last + ", " + id + " null"));
					String amount = first.equals("USD") ? "300.03" : "100.01", otherAmount = other.equals("USD") ? "300.03" : "100.01";
					expect("two IBANs for two currencies: a wrong pair fails and gets no data, " + fits + name, goOn(bank, 3, true, inCurrency(first, last, last), inCurrency(other, id, null)),
						Collections.nCopies(3, "HKSAL:8 " + last + BIC + ", HKCAZ:1 " + last + BIC + ", " + number + ", " + last
							+ (fits ? " " + amount + " 3 rows of " + amount + " " + first : " fails: sameAccount") + ", " + id + " " + otherAmount + " no rows noIBAN"));
				}
			}
			MadeUpBank foreign = listing(List.of(dollar, franc), MadeUpBank.sepa(subnumber, DOLLARS));
			foreign.balances = Map.of(DOLLARS, "C:300,03:USD", id, "C:400,04:CHF");
			expect("two accounts of which none is in euro, " + id, dialogs(foreign, 1, true), List.of(id + " " + DOLLARS + ", " + id + " null"));
			expect("two accounts of which none is in euro refresh, " + id, goOn(foreign, 3, true, inCurrency("USD", DOLLARS, DOLLARS), inCurrency("CHF", id, null)), Collections.nCopies(3,
				"HKSAL:8 " + DOLLARS + BIC + ", HKCAZ:1 " + DOLLARS + BIC + ", " + number + ", " + DOLLARS + " 300.03 3 rows of 300.03 USD, " + id + " 400.04 no rows noIBAN"));
			MadeUpBank twice = listing(List.of(euro, euro), MadeUpBank.sepa(subnumber, FIRST));
			expect("an account that the bank lists twice, " + id, dialogs(twice, 1, true), List.of(id + " " + FIRST + ", " + id + " null"));
			expect("an account that the bank lists twice refreshes, " + id, goOn(twice, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN + ", " + ofEuro));
			for (boolean copied : new boolean[] {false, true}) {
				// The earlier build gave the IBAN to the first entry.
				MadeUpBank right = inDollars(misplaced(List.of(euro, dollar), copied, "0", MadeUpBank.sepa(subnumber, FIRST)));
				expect("both accounts of an earlier build go on, " + id + ", copied " + copied, goOn(right, 3, true, inCurrency("EUR", FIRST, FIRST), inCurrency("USD", id, null)),
					Collections.nCopies(3, byIBAN + ", " + number + ", " + ofEuro + ", " + ofDollar));
				MadeUpBank wrong = inDollars(misplaced(List.of(dollar, euro), copied, "0", MadeUpBank.sepa(subnumber, FIRST)));
				wrong.balances = Map.of(FIRST, "C:100,01", id, "C:100,01");
				expect("an account in dollars that an earlier build added with the IBAN never gets data in euro, " + id + ", copied " + copied,
					goOn(wrong, 3, true, inCurrency("USD", FIRST, FIRST), inCurrency("EUR", id, null)),
					Collections.nCopies(3, byIBAN + ", " + number + ", " + FIRST + " fails: sameAccount, " + id + " 100.01 no rows noIBAN"));
				MadeUpBank dollars = misplaced(List.of(dollar, euro), copied, "0", MadeUpBank.sepa(subnumber, DOLLARS));
				dollars.balances = Map.of(DOLLARS, "C:300,03:USD", id, "C:100,01");
				String own = "HKSAL:8 " + DOLLARS + BIC + ", HKCAZ:1 " + DOLLARS + BIC + ", " + number + ", " + DOLLARS + " 300.03 3 rows of 300.03 USD, " + id + " 100.01 no rows noIBAN";
				expect("an account in dollars that has its own IBAN from an earlier build goes on, " + id + ", copied " + copied,
					goOn(dollars, 3, true, inCurrency("USD", DOLLARS, DOLLARS), inCurrency("EUR", id, null)), Collections.nCopies(3, own));
				expect("the setup keeps it, " + id + ", copied " + copied, goOn(dollars, 1, true), List.of(id + " " + DOLLARS + ", " + id + " null"));
				expect("it goes on after the setup, " + id + ", copied " + copied, goOn(dollars, 3, true, inCurrency("USD", DOLLARS, DOLLARS), inCurrency("EUR", id, null)), Collections.nCopies(3, own));
			}
		}
	}

	/// A made-up bank that lists `entries`, and the state that an earlier build of the helper stored for it: hbci4java gave
	/// each IBAN of the SEPA account data to the first entry with the number, and the last one stayed. With `copied` the next
	/// login copied it to the other entries.
	static MadeUpBank misplaced(List<MadeUpBank.Entry> entries, boolean copied, String userVersion, String... sepa) throws Exception {
		MadeUpBank bank = listing(entries, sepa);
		bank.userVersion = userVersion;
		dialogs(bank, 1, true);
		FinTSHelper.Passport.State stored = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state));
		java.util.Properties upd = stored.data().upd;
		upd.keySet().removeIf(k -> k.toString().startsWith("_iban"));
		upd.setProperty("_fetchedSepaInfo", "Thu Dec 17 10:15:59 CET 2026");
		upd.setProperty("tanmedia.names", "Telefon");
		String last = Stream.of(sepa).filter(s -> s.startsWith("J")).reduce((x, y) -> y).orElseThrow().split(":")[1];
		for (int i = 0; i < entries.size(); i++) {
			String info = "KInfo" + (i == 0 ? "" : "_" + (i + 1));
			for (String key : new String[] {".iban", ".KTV.iban", ".KTV.bic"}) if (entries.get(i).iban().isEmpty() || !key.equals(".iban")) upd.remove(info + key);
			if (i > 0 && !copied) continue;
			if (!copied) upd.setProperty(info + ".iban", last);
			upd.setProperty(info + ".KTV.iban", last);
			upd.setProperty(info + ".KTV.bic", "BYLADEM1001");
		}
		state = Base64.getEncoder().encodeToString(FinTSHelper.Passport.serialize(stored.data(), stored.tanMedium()));
		bank.sepaRequests = 0;
		bank.logins = 0;
		return bank;
	}

	/// An IBAN of the SEPA account data without a subnumber, for an account of an earlier build and for a new one, also at a
	/// bank whose orders all need the IBAN.
	static void ibansWithoutASubnumber() throws Exception {
		for (List<Integer> versions : List.of(List.of(5, 6, 8), List.of(8))) {
			for (String main : new String[] {"00", ""}) {
				for (String sent : new String[] {"", "00"}) {
					String id = main.isEmpty() ? "202051" : "202051/00", name = ", " + id + " and /01, HISPA with \"" + sent + "\", balance " + versions;
					String listed = id + " " + FIRST + ", 202051/01 null";
					MadeUpBank fresh = listing(entries(main, "01"), MadeUpBank.sepa(sent, FIRST));
					fresh.balanceVersions = versions;
					expect("the setup gives the IBAN to the main account" + name, dialogs(fresh, 1, true), List.of(listed));
					expect("the main account refreshes after the setup" + name, goOn(fresh, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
					for (boolean copied : new boolean[] {false, true}) {
						MadeUpBank bank = misplaced(entries(main, "01"), copied, "0", MadeUpBank.sepa(sent, FIRST));
						bank.balanceVersions = versions;
						expect("an account that an earlier build added with the IBAN goes on, copied " + copied + name, goOn(bank, 3, true, requested(FIRST, FIRST)),
							Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
						expect("the setup lists it with the IBAN, copied " + copied + name, goOn(bank, 1, true), List.of(listed));
						expect("it goes on after the setup, copied " + copied + name, goOn(bank, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
						expect("the helper asks for the SEPA account data once more, copied " + copied + name, bank.sepaRequests, 1);
					}
				}
			}
			for (boolean copied : new boolean[] {false, true}) {
				// None of the subaccounts is the main account, so only the earlier build tells which one has the IBAN.
				MadeUpBank open = misplaced(entries("01", "02"), copied, "0", MadeUpBank.sepa("", FIRST));
				open.balanceVersions = versions;
				open.answering = Map.of();
				String name = ", copied " + copied + ", balance " + versions;
				expect("an account of an earlier build keeps an IBAN that nothing gives to another one" + name, goOn(open, 3, true, requested(FIRST, FIRST)),
					Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
				expect("the setup lists it with this IBAN" + name, goOn(open, 1, true), List.of("202051/01 " + FIRST + ", 202051/02 null"));
				expect("it goes on after the setup" + name, goOn(open, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
				open.answering = Map.of(FIRST, "02");
				expect("it gets no data when the answer of the bank names another subaccount" + name, goOn(open, 3, true, requested(FIRST, FIRST)),
					Collections.nCopies(3, "HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", " + FIRST + " fails: sameAccount"));
				MadeUpBank refusing = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("00", FIRST));
				refusing.balanceVersions = versions;
				refusing.refusesSepaAccounts = true;
				expect("a refused request for the SEPA account data takes no IBAN away" + name, goOn(refusing, 2, true, requested(FIRST, FIRST)), Collections.nCopies(2, byIBAN(FIRST, FIRST, "100.01")));
				goOn(refusing, 1, true, requested(FIRST, FIRST));
				expect("three refreshes ask for the refused SEPA account data once, with one more login" + name, refusing.sepaRequests + " " + refusing.logins, "1 4");
				goOn(refusing, 1, true);
				expect("a setup asks again" + name, refusing.sepaRequests + " " + refusing.logins, "2 5");
				goOn(refusing, 2, true, requested(FIRST, FIRST));
				expect("the refreshes after it do not" + name, refusing.sepaRequests + " " + refusing.logins, "2 7");
				refusing.bankVersion = "79";
				goOn(refusing, 4, true, requested(FIRST, FIRST));
				expect("new bank parameters ask once more" + name, refusing.sepaRequests + " " + refusing.logins, "3 12");
				refusing.refusesSepaAccounts = false;
				expect("the setup lists the IBAN when the bank answers" + name, goOn(refusing, 1, true), List.of("202051/00 " + FIRST + ", 202051/01 null"));
				expect("the account goes on after it" + name, goOn(refusing, 2, true, requested(FIRST, FIRST)), Collections.nCopies(2, byIBAN(FIRST, FIRST, "100.01")));
				expect("the helper asks no more after the answer" + name, refusing.sepaRequests + " " + refusing.logins, "4 15");
			}
		}
		// The account number in DOLLARS is another one than 202051, so only the other entries tell whose IBAN it is.
		String open = MadeUpBank.sepa("", DOLLARS);
		expect("an IBAN with another account number and no subnumber stays out", dialogs(listing(entries("00", "01"), open), 1, true), List.of("202051/00 null, 202051/01 null"));
		expect("it goes to the only account that no other entry names", dialogs(listing(entries("00", "01"), MadeUpBank.sepa("", FIRST), open), 1, true),
			List.of("202051/00 " + FIRST + ", 202051/01 " + DOLLARS));
		expect("also when the other account is not SEPA", dialogs(listing(entries("00", "01"), MadeUpBank.sepa("00", ""), open), 1, true), List.of("202051/00 null, 202051/01 " + DOLLARS));
		expect("an IBAN of a main account that the bank does not list goes the same way", dialogs(listing(entries("01", "02"), MadeUpBank.sepa("", FIRST), MadeUpBank.sepa("02", "")), 1, true),
			List.of("202051/01 " + FIRST + ", 202051/02 null"));
		expect("an IBAN of a main account that the bank does not list stays out", dialogs(listing(entries("01", "02"), MadeUpBank.sepa("", FIRST)), 1, true), List.of("202051/01 null, 202051/02 null"));
		expect("two such IBANs stay out", dialogs(listing(entries("00", "01"), MadeUpBank.sepa("00", FIRST), open, MadeUpBank.sepa("", "DE91120300000000202098")), 1, true),
			List.of("202051/00 " + FIRST + ", 202051/01 null"));
		expect("the digits of an IBAN of another bank name no subaccount", dialogs(listing(entries("00", "01"), MadeUpBank.sepa("", "DE36100100100020205101")), 1, true), List.of("202051/00 null, 202051/01 null"));
		expect("accounts with the subnumber 0 and without one stay apart", dialogs(listing(entries("", "00"), MadeUpBank.sepa("00", FIRST)), 1, true), List.of("202051 null, 202051/00 " + FIRST));
		expect("two entries for one account, of which one is not SEPA", dialogs(listing(entries("00"), MadeUpBank.sepa("00", FIRST), MadeUpBank.sepa("00", "")), 1, true), List.of("202051/00 " + FIRST));
		expect("two entries of which none names the only account", dialogs(listing(entries("EUR"), MadeUpBank.sepa("00", FIRST), MadeUpBank.sepa("01", SECOND)), 1, true), List.of("202051/EUR null"));
		MadeUpBank.Entry securities = new MadeUpBank.Entry("", "", "EUR", "30");
		expect("the IBAN of a main account, and only a securities account without a subnumber", dialogs(listing(List.of(securities, entry("01")), MadeUpBank.sepa("", FIRST)), 1, true),
			List.of("202051 null, 202051/01 " + FIRST));
		expect("an entry that is not SEPA can be the securities account", dialogs(listing(List.of(securities, entry("")), MadeUpBank.sepa("", ""), MadeUpBank.sepa("00", FIRST)), 1, true),
			List.of("202051 null, 202051 " + FIRST));
		expect("two currencies, and an entry that is not SEPA", dialogs(listing(List.of(entry("00"), new MadeUpBank.Entry("00", "", "USD")), MadeUpBank.sepa("00", ""), MadeUpBank.sepa("", FIRST)), 1, true),
			List.of("202051/00 " + FIRST + ", 202051/00 null"));

		for (boolean copied : new boolean[] {false, true}) {
			String name = ", copied " + copied, none = SECOND + " fails: ibanNotConfirmed";
			MadeUpBank twice = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("", FIRST));
			expect("the setup" + name, goOn(twice, 1, true), List.of("202051/00 " + FIRST + ", 202051/01 null"));
			expect("the account with its own IBAN comes first after the setup, before a second one by the number" + name, goOn(twice, 2, true, requested(FIRST, FIRST), requested("202051/00", null)),
				Collections.nCopies(2, "HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", 202051/00 fails: sameAccount, " + FIRST + " 100.01 3 rows of 100.01 EUR"));
			MadeUpBank silent = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("01", SECOND));
			silent.refusesSepaAccounts = true;
			expect("an IBAN that names another subaccount does not come back" + name, goOn(silent, 2, true, requested(SECOND, SECOND)), Collections.nCopies(2, none));
			MadeUpBank later = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("01", DOLLARS));
			later.answering = Map.of();
			later.refusesSepaAccounts = true;
			expect("the setup while the bank refuses the SEPA account data" + name, goOn(later, 1, true), List.of("202051/00 " + DOLLARS + ", 202051/01 null"));
			later.refusesSepaAccounts = false;
			later.bankVersion = "79";
			goOn(later, 1, true, requested("202051/01", null));
			expect("a setup during the refusal confirms no IBAN" + name, goOn(later, 2, true, requested(DOLLARS, DOLLARS)), Collections.nCopies(2, DOLLARS + " fails: ibanNotConfirmed"));
			expect("the names of the TAN media stay" + name, FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state)).data().upd.getProperty("tanmedia.names"), "Telefon");
			// The account data has the IBAN of the account 00, and the SEPA account data does not.
			MadeUpBank sent = misplaced(List.of(new MadeUpBank.Entry("00", FIRST, "EUR"), entry("01")), copied, "0", MadeUpBank.sepa("01", SECOND));
			expect("the setup of an earlier state has the IBANs of both lists" + name, goOn(sent, 1, true), List.of("202051/00 " + FIRST + ", 202051/01 " + SECOND));
			sent = misplaced(List.of(new MadeUpBank.Entry("00", FIRST, "EUR"), entry("01")), copied, "0", MadeUpBank.sepa("01", SECOND));
			expect("the first refresh of an earlier state has the IBANs of both lists" + name, goOn(sent, 2, true, requested("202051/00", null)), Collections.nCopies(2, byIBAN(FIRST, "202051/00", "100.01")));
		}

		expect("an IBAN of two other subaccounts stays out", dialogs(listing(entries("00", "01"), MadeUpBank.sepa("01", FIRST), MadeUpBank.sepa("02", FIRST)), 1, true), List.of("202051/00 null, 202051/01 null"));
		expect("an IBAN of a subaccount that the account data does not list", dialogs(listing(entries(""), MadeUpBank.sepa("02", DOLLARS)), 1, true), List.of("202051 null"));
		MadeUpBank unlisted = listing(entries("00"), MadeUpBank.sepa("02", FIRST));
		expect("an account that the app holds with such an IBAN gets no data", dialogs(unlisted, 2, true, requested(FIRST, FIRST)), Collections.nCopies(2, FIRST + " fails: unsupported"));
		expect("an account that the app knows by its number does not use it", dialogs(unlisted, 2, true, requested("202051/00", FIRST)), Collections.nCopies(2, byNumber("00", "202051/00", "100.01")));
		expect("also beside a securities account", dialogs(listing(List.of(securities, entry("")), MadeUpBank.sepa("02", DOLLARS)), 1, true), List.of("202051 null, 202051 null"));
		expect("an IBAN of a subaccount for none of two currencies", dialogs(listing(List.of(new MadeUpBank.Entry("", "", "USD"), entry("")), MadeUpBank.sepa("02", DOLLARS)), 1, true), List.of("202051 null, 202051 null"));

		// The answer to an order names the account, also for an order by the number.
		String second = ", 202051/01 200.02 no rows noIBAN", orders = "HKSAL:6 202051:00:280:" + MadeUpBank.CODE + ", HKSAL:6 202051:01:280:" + MadeUpBank.CODE;
		MadeUpBank other = listing(entries("00", "01"));
		other.answering = Map.of("202051/00", "01", "202051/01", "01");
		expect("a balance of another subaccount fails only its account", dialogs(other, 3, true, requested("202051/00", null), requested("202051/01", null)),
			Collections.nCopies(3, orders + ", 202051/00 fails: sameAccount" + second));
		MadeUpBank only = listing(entries("00"), MadeUpBank.sepa("00", FIRST));
		only.answering = Map.of(FIRST, "01");
		String refused = "HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", " + FIRST + " fails: sameAccount";
		expect("a balance of another subaccount fails the only account with a number", dialogs(only, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, refused));
		only.entries = entries("");
		expect("also the only account without a subnumber", dialogs(only, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, refused));
		for (String[] pair : new String[][] {{"", "0"}, {"", "00"}, {"0", "00"}, {"00", "0"}, {"00", ""}, {"EUR", "00"}, {"1", "01"}, {"01", "1"}}) {
			MadeUpBank written = listing(entries(pair[0]), MadeUpBank.sepa(pair[0], FIRST));
			written.answering = Map.of(FIRST, pair[1]);
			expect("a balance with the subnumber written differently, " + List.of(pair), dialogs(written, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
		}
	}

	/// A stored state with an IBAN at the wrong subaccount heals with the next refresh (issue #656).
	static void statesWithMisplacedIBANs() throws Exception {
		String a = MadeUpBank.sepa("00", FIRST), b = MadeUpBank.sepa("01", SECOND), wrong = " fails: ibanNotConfirmed";
		for (boolean copied : new boolean[] {false, true}) {
			for (String version : new String[] {"0", "7"}) {
				String name = (copied ? ", copied to both" : "") + ", user parameters " + version;
				MadeUpBank bank = misplaced(entries("00", "01"), copied, version, a, b);
				expect("each subaccount gets its own data again" + name, goOn(bank, 3, true, requested("202051/00", null), requested("202051/01", null)), Collections.nCopies(3,
					"HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC + ", 202051/00 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR"));
				expect("the helper asks for the SEPA account data once more, with one more login" + name, bank.sepaRequests + " " + bank.logins, "1 4");

				// The app added 00 with the IBAN of 01. Its name is the one of 00, so it must not go on with the data of 01.
				bank = misplaced(entries("00", "01"), copied, version, a, b);
				expect("an account that the app holds with the IBAN of another subaccount fails" + name, goOn(bank, 3, true, requested(SECOND, SECOND), requested("202051/01", null)),
					Collections.nCopies(3, "HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC + ", " + SECOND + wrong + ", 202051/01 200.02 3 rows of 200.02 EUR"));
				expect("the setup lists both with their IBANs" + name, goOn(bank, 1, true), List.of("202051/00 " + FIRST + ", 202051/01 " + SECOND));
				expect("an account that the app knows by its number keeps its data after it, also beside the one with the wrong IBAN" + name,
					goOn(bank, 2, true, requested(SECOND, SECOND), requested("202051/01", null)), Collections.nCopies(2,
						"HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC + ", " + SECOND + " fails: sameAccount, 202051/01 200.02 3 rows of 200.02 EUR"));
				expect("the accounts go on after it" + name, goOn(bank, 2, true, requested(FIRST, FIRST), requested(SECOND, SECOND)), Collections.nCopies(2,
					"HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC + ", " + FIRST + " 100.01 3 rows of 100.01 EUR, " + SECOND + " 200.02 3 rows of 200.02 EUR"));
			}
			MadeUpBank right = misplaced(entries("00", "01"), copied, "0", b, a);
			expect("an account whose IBAN was right goes on", goOn(right, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
			MadeUpBank plain = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("00", ""), MadeUpBank.sepa("01", FIRST));
			expect("an account with the IBAN of another subaccount never gets the data of its own subaccount into its history", goOn(plain, 3, true, requested(FIRST, FIRST)),
				Collections.nCopies(3, FIRST + wrong));
			MadeUpBank depot = misplaced(List.of(new MadeUpBank.Entry("", "", "EUR", "30"), entry("")), copied, "0", MadeUpBank.sepa("", FIRST));
			String depotOrder = "HKWPD:5 202051::280:" + MadeUpBank.CODE, giroOrder = "HKSAL:6 202051::280:" + MadeUpBank.CODE;
			for (int turn = 0; turn < 2; turn++) {
				expect("a securities account that the app holds with the IBAN of the giro account goes on, and so does the giro account, " + turn,
					goOn(depot, 3, true, requested(FIRST, FIRST), requested("202051", null)),
					Collections.nCopies(3, depotOrder + ", " + giroOrder + ", " + FIRST + " 1234.56 no rows, 202051 1234.56 no rows noIBAN"));
				if (turn == 0) expect("the setup keeps the IBAN of the securities account", goOn(depot, 1, true), List.of("202051 " + FIRST + ", 202051 null"));
			}
			MadeUpBank three = misplaced(List.of(new MadeUpBank.Entry("", "", "EUR", "30"), entry(""), entry("01")), copied, "0", b);
			expect("a securities account that the app holds with the IBAN of a subaccount goes on", goOn(three, 2, true, requested(SECOND, SECOND), requested("202051", null), requested("202051/01", null)),
				Collections.nCopies(2, depotOrder + ", " + giroOrder + ", HKSAL:6 202051:01:280:" + MadeUpBank.CODE + ", " + SECOND + " 1234.56 no rows, 202051 1234.56 no rows noIBAN, 202051/01 200.02 no rows noIBAN"));
			String foreign = DOLLARS + wrong, ofNumber = "HKSAL:6 202051:00:280:" + MadeUpBank.CODE + ", 202051/00 100.01 no rows noIBAN";
			MadeUpBank absent = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("02", DOLLARS));
			absent.balances = Map.of(DOLLARS, "C:900,09", "202051/00", "C:100,01");
			absent.answering = Map.of();
			expect("an IBAN of a subaccount that the account data does not list never comes back, copied " + copied, goOn(absent, 3, true, requested(DOLLARS, DOLLARS)), Collections.nCopies(3, foreign));
			absent.userVersion = "8";
			expect("also not with the next account data, copied " + copied, goOn(absent, 2, true, requested(DOLLARS, DOLLARS)), Collections.nCopies(2, foreign));
			expect("the helper asks for the SEPA account data once, copied " + copied, absent.sepaRequests, 1);
			expect("the setup lists no account with it, copied " + copied, goOn(absent, 1, true), List.of("202051/00 null, 202051/01 null"));
			expect("the account with this IBAN gets no data after it, copied " + copied, goOn(absent, 2, true, requested(DOLLARS, DOLLARS)), Collections.nCopies(2, foreign));
			expect("the account goes on by its number, copied " + copied, goOn(absent, 2, true, requested("202051/00", DOLLARS)), Collections.nCopies(2, ofNumber));
			// FIRST has the plain account number, so it fits the giro account.
			MadeUpBank fitting = misplaced(List.of(entry("00"), new MadeUpBank.Entry("01", "", "EUR", "30")), copied, "0", MadeUpBank.sepa("02", FIRST));
			fitting.balances = Map.of(FIRST, "C:900,09", "202051/00", "C:100,01");
			fitting.answering = Map.of();
			expect("also an IBAN that fits the account, copied " + copied, goOn(fitting, 2, true, requested(FIRST, FIRST)), Collections.nCopies(2, FIRST + wrong));
			goOn(fitting, 1, true);
			expect("an IBAN that fits the account gets no data after the setup, copied " + copied, goOn(fitting, 2, true, requested(FIRST, FIRST)), Collections.nCopies(2, FIRST + wrong));
			expect("an IBAN that fits the account goes out for no other one, copied " + copied, goOn(fitting, 2, true, requested("202051/00", FIRST)), Collections.nCopies(2, ofNumber));
			for (String number : new String[] {"4711223344", "4711223355"}) {
				MadeUpBank elsewhere = misplaced(entries("00", "01"), copied, "0", "J:" + DOLLARS + ":BYLADEM1001:" + number + "::280:" + MadeUpBank.CODE);
				elsewhere.answering = Map.of();
				expect("also not an IBAN of an account with another number, which the account data " + (number.endsWith("44") ? "lists" : "does not list") + ", copied " + copied,
					goOn(elsewhere, 2, true, requested(DOLLARS, DOLLARS)), Collections.nCopies(2, foreign));
			}
			// The securities account has the number of the giro account, which had the IBAN of 02.
			MadeUpBank pair = misplaced(List.of(entry("00"), new MadeUpBank.Entry("00", "", "EUR", "30")), copied, "0", MadeUpBank.sepa("02", DOLLARS));
			for (int turn = 0; turn < 2; turn++) {
				expect("a securities account does not get the data of the giro account with its number, copied " + copied + ", " + turn, goOn(pair, 2, true, requested("202051/00", null), requested(DOLLARS, DOLLARS)),
					Collections.nCopies(2, "HKWPD:5 202051:00:280:" + MadeUpBank.CODE + ", " + foreign + ", 202051/00 1234.56 no rows"));
				goOn(pair, 1, true);
			}
			MadeUpBank gone = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("01", DOLLARS));
			gone.answering = Map.of();
			goOn(gone, 1, true, requested(DOLLARS, DOLLARS));
			gone.entries = entries("00");
			gone.userVersion = "8";
			expect("an IBAN whose account the bank no longer lists does not come back, copied " + copied, goOn(gone, 3, true, requested(DOLLARS, DOLLARS)), Collections.nCopies(3, foreign));

			// The account in dollars keeps its IBAN, and the bank answers for 01, also in dollars.
			MadeUpBank dollars = misplaced(List.of(new MadeUpBank.Entry("00", "", "USD"), entry("00")), copied, "0", MadeUpBank.sepa("00", DOLLARS));
			dollars.balances = Map.of(DOLLARS, "C:300,03:USD", "202051/00", "C:100,01");
			String inDollars = "HKSAL:8 " + DOLLARS + BIC + ", HKCAZ:1 " + DOLLARS + BIC + ", " + DOLLARS;
			dollars.answering = Map.of(DOLLARS, "01");
			expect("a balance of another subaccount in the same currency fails the account, copied " + copied, goOn(dollars, 3, true, inCurrency("USD", DOLLARS, DOLLARS)),
				Collections.nCopies(3, inDollars + " fails: sameAccount"));
			for (String written : new String[] {"00", "0", ""}) {
				dollars.answering = Map.of(DOLLARS, written);
				expect("a balance with its own subnumber \"" + written + "\" does not, copied " + copied, goOn(dollars, 2, true, inCurrency("USD", DOLLARS, DOLLARS)),
					Collections.nCopies(2, inDollars + " 300.03 3 rows of 300.03 USD"));
			}

			MadeUpBank late = misplaced(entries("00", "01"), copied, "0", MadeUpBank.sepa("00", ""), MadeUpBank.sepa("01", FIRST));
			late.answering = Map.of();
			late.refusesSepaAccounts = true;
			goOn(late, 1, true, requested(FIRST, FIRST));
			late.refusesSepaAccounts = false;
			late.bankVersion = "79";
			goOn(late, 1, true, requested("202051/01", null));
			expect("the IBAN goes to its subaccount as soon as the bank answers", goOn(late, 2, true, requested(FIRST, FIRST), requested("202051/01", null)).stream().map(l -> l.replaceAll("^.*?, " + FIRST + " ", "")).toList(),
				Collections.nCopies(2, "fails: ibanNotConfirmed, 202051/01 100.01 3 rows of 100.01 EUR"));
			expect("the helper asks no more after the answer that new bank parameters brought", late.sepaRequests, 2);
		}
		MadeUpBank sent = misplaced(List.of(new MadeUpBank.Entry("00", FIRST, "EUR"), new MadeUpBank.Entry("01", SECOND, "EUR")), true, "7", MadeUpBank.sepa("", FIRST), MadeUpBank.sepa("", SECOND));
		expect("the IBANs of the account data come back, also when its version is the same", goOn(sent, 3, true, requested("202051/00", null), requested("202051/01", null)), Collections.nCopies(3,
			"HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC + ", 202051/00 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR"));

		// A change of the TAN method starts a new dialog with the passport of the first one, which may not have asked yet.
		misplaced(entries("00", "01"), false, "0", a, b);
		Replay.start(new FinTSHelper.Callback(Map.of()));
		try {
			FinTSHelper.Passport.loaded = FinTSHelper.Passport.deserialize(Base64.getDecoder().decode(state)).data();
			FinTSHelper.Passport.loaded = new FinTSHelper.Passport().data();
			FinTSHelper.Passport next = new FinTSHelper.Passport();
			expect("a second dialog still asks for the SEPA account data, and knows the account of the IBAN", next.getUPD().containsKey("_fetchedSepaInfo") + " " + next.listedFor.keySet(),
				"false [" + SECOND + "]");
		} finally {
			FinTSHelper.Passport.loaded = null;
			HBCIUtils.done();
		}
		MadeUpBank single = misplaced(entries("00"), false, "0", a);
		expect("an access without subaccounts goes on", goOn(single, 3, true, requested(FIRST, FIRST)), Collections.nCopies(3, byIBAN(FIRST, FIRST, "100.01")));
		expect("without another request for the SEPA account data, and with one login for each refresh", single.sepaRequests + " " + single.logins, "0 3");
	}

	/// The first refresh after the update from hbci4java 4.1.17 reads the bank parameters again. The IBANs of a state heal in
	/// the same run, and both together take no more logins than the IBANs alone.
	static void updateAndMisplacedIBANs() throws Exception {
		String a = MadeUpBank.sepa("00", FIRST), b = MadeUpBank.sepa("01", SECOND);
		Object[] accounts = {requested("202051/00", null), requested("202051/01", null)};
		List<String> read = Collections.nCopies(3, "HKSAL:8 " + FIRST + BIC + ", HKCAZ:1 " + FIRST + BIC + ", HKSAL:8 " + SECOND + BIC + ", HKCAZ:1 " + SECOND + BIC
			+ ", 202051/00 100.01 3 rows of 100.01 EUR, 202051/01 200.02 3 rows of 200.02 EUR");
		for (boolean copied : new boolean[] {false, true}) {
			for (boolean anonymous : new boolean[] {true, false}) {
				String name = (copied ? ", copied to both" : "") + (anonymous ? "" : ", at a bank without anonymous dialogs");
				for (String[] run : new String[][] {{"the IBANs alone", "2 3 4, 0 parameters, 1 HKSPA"}, {"the update alone", "1 2 3, 1 parameters, 0 HKSPA"}, {"both together", "2 3 4, 1 parameters, 1 HKSPA"}}) {
					MadeUpBank bank;
					if (run[0].equals("the update alone")) {
						bank = listing(entries("00", "01"), a, b);
						dialogs(bank, 1, true);
						bank.sepaRequests = bank.logins = 0;
					} else bank = misplaced(entries("00", "01"), copied, "0", a, b);
					if (!run[0].equals("the IBANs alone")) {
						lastState = state;
						state = OrdersSelfTest.stateOf4_1_17();
					}
					bank.parameterRequests = 0;
					bank.refusesAnonymous = !anonymous;
					asked.clear();
					List<String> results = new ArrayList<>(), logins = new ArrayList<>();
					for (int i = 0; i < 3; i++) {
						results.addAll(goOn(bank, 1, true, accounts));
						logins.add("" + bank.logins);
					}
					expect("each subaccount gets its own data after " + run[0] + name, results, read);
					expect("the logins after each refresh, " + run[0] + name, String.join(" ", logins) + ", " + bank.parameterRequests + " parameters, " + bank.sepaRequests + " HKSPA", run[1]);
					expect("the user types no TAN, " + run[0] + name, asked.contains("tan"), false);
				}
			}
		}
		// The new parameters come before the request that the bank refuses, so they do not ask once more.
		MadeUpBank refusing = misplaced(entries("00", "01"), false, "0", a, b);
		lastState = state;
		state = OrdersSelfTest.stateOf4_1_17();
		refusing.bankVersion = "79";
		refusing.refusesSepaAccounts = true;
		goOn(refusing, 3, true, accounts);
		expect("a refusal counts for the parameters that the same run read", refusing.sepaRequests + " " + refusing.logins, "1 4");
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

	/// The lines that a replay of the dialog reads, and the risks of its bank parameters. A dialog without parameters fails.
	static List<String> replayed(List<Recorder.Message> messages) throws Exception {
		if (messages.stream().anyMatch(m -> m.text().contains("HNVSD"))) return Replay.lines(messages);
		List<String> read = new ArrayList<>();
		Properties parameters = new Properties();
		read.add(0, anonymousOutput(Replay.recorded(messages, read), null, parameters));
		if (parameters.isEmpty()) throw new IllegalArgumentException(read.get(0));
		read.addAll(Risks.lines(parameters));
		return read;
	}

	/// Replays every dialog of `folder`, one with a login through the helper and an anonymous one through the probe, and
	/// compares the lines and the risks of the bank parameters with the file "<name>.lines" next to it. A difference writes the
	/// new lines there and fails, so that the change shows in git. A recording that does not read fails without lines.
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
				checks++;
				List<String> read;
				try {
					read = replayed(Recorder.read(Files.readString(file)));
				} catch (RuntimeException e) {
					failures.add(file + " does not read: " + e.getMessage());
					continue;
				}
				String name = file.getFileName().toString().replaceAll("\\.txt$", "");
				read.stream().filter(l -> l.startsWith("risk")).forEach(l -> reports.add(name + ": " + l));
				String lines = String.join("\n", read) + "\n";
				if (Files.exists(expected) && Files.readString(expected).equals(lines)) continue;
				Files.writeString(expected, lines);
				failures.add("other lines come from " + file + ", see git diff " + expected);
			}
		}
	}
}
