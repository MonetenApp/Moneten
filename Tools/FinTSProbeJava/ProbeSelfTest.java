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
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import javax.net.ssl.SSLHandshakeException;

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
		segments();
		statements();
		holdings();
		camt();
		envelope();
		recordingFile();
		Replay.install();
		recordedLogin();
		lengthOfSecrets();
		anonymousDialog();
		options();
		replays(dialogs);
		for (String f : failures) report.println("FAILED " + f);
		report.println("FinTSProbeJava self-test: " + (checks - failures.size()) + " of " + checks + " checks passed");
		System.exit(failures.isEmpty() ? 0 : 1);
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
			masked("HIKAZS:20:7:3+1+1+1+360:J:N'HICAZS:21:1:3+1+1+1+450:N:N:urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08'HIXYZS:22:1:3+1+1+1+Erika:12345'"),
			"HIKAZS:20:7:3+1+1+1+360:J:N'HICAZS:21:1:3+1+1+1+450:N:N:urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08'HIXYZS:22:1:3+1+1+1+XXXXX:11111'");
		expect("TAN methods keep their technical names and the names of known words",
			masked("HITANS:30:6:4+1+1+1+J:N:0:921:2:HHD1.3.2:Decoupled:1.0:pushTAN 2.0:6:1:TAN-Nummer:3:J:2:N:0:0:N:N:00:0:N:1:922:2:MB:::Erikas Verfahren'"),
			"HITANS:30:6:4+1+1+1+J:N:0:921:2:HHD1.3.2:Decoupled:1.0:pushTAN 2.0:6:1:TAN-Nummer:3:J:2:N:0:0:N:N:00:0:N:1:922:2:XX:::XXXXXXXXXXXXXXXX'");
		expect("the account of a login: the type, the currency, and the orders stay, and each account gets its own number",
			masked("HIUPD:7:6:3+202051::280:12030000+DE02120300000000202051+erika77+1+EUR+Erika Mustermann++Girokonto+T:1000,:EUR+HKSAL:1+HKCAZ:1:T:500,:EUR+Privat'"
				+ "HIUPD:8:6:3+202052::280:12030000++erika77+30+EUR+Mustermann'"),
			"HIUPD:7:6:3+111101::280:11111111+XXXXXXXXXXXXXXXXXXXX02+XXXXXXX+1+EUR+XXXXXXXXXXXXXXXX++XXXXXXXXX+T:1111,:EUR+HKSAL:1+HKCAZ:1:T:111,:EUR+XXXXXX'"
				+ "HIUPD:8:6:3+111103::280:11111111++XXXXXXX+30+EUR+XXXXXXXXXX'");
		expect("a balance: the mark, the currency, and the shape stay, and the amount and the day go",
			masked("HISAL:5:5:3+202051::280:12030000+Girokonto Plus+EUR+D:1234,56:EUR:20261103:101500++500,:EUR'"),
			"HISAL:5:5:3+111101::280:11111111+XXXXXXXXXXXXXX+EUR+D:1111,11:EUR:20111111:111111++111,:EUR'");
		expect("a challenge goes, and the marks of an exempt login stay", masked("HITAN:5:6:4+4++noref+nochallenge'HITAN:5:6:4+4++3711-08-1509+Bitte Konto 202051 freigeben+@4@1234++Erikas Handy'"),
			"HITAN:5:6:4+4++noref+nochallenge'HITAN:5:6:4+4++XXXXXXXXXXXX+XXXXXXXXXXXXXXXXXXXXXXXXXXXX+@4@XXXX++XXXXXXXXXXXX'");
		expect("a segment that the tool does not know keeps only its head", masked("HIABC:9:1:3+J+1+EUR+280'ERIKA:1:1+J'"), "HIABC:9:1:3+X+1+XXX+111'XXXXX:1:1+X'");
		expect("a text that is no FinTS message goes completely", resized("<html>Erika</html>") + " " + resized("HIRMG:2:2+0010::a+@99@abc'"),
			"XXXXXXXX XXXXXXXX");
		expect("a delimiter in a name or a binary value ends no field", masked("HIUPA:6:4:3+erika?'77+0+0+Erika ?+ Max'HISYN:7:4:3+a?:b+@3@+:''"),
			"HIUPA:6:4:3+XXXXXXXXX+0+0+XXXXXXXXXXXX'HISYN:7:4:3+XXXX+@3@XXX'");
	}

	static void statements() {
		String mt940 = String.join("\r\n", "", ":20:STARTUMS", ":21:NONREF", ":25:12030000/0000202051EUR", ":28C:00012/001", ":60F:C261101EUR1000,00",
			":61:2611021102DR46,12NMSCKREF+4711//BANKREF77", "/OCMT/USD50,00//CHGS/EUR1,50/",
			":86:106?00KARTENZAHLUNG?10931?20EREF+RE-2026?21SVWZ+Miete Muster?22mann?30BYLADEM1001?31DE021203", "00000000202051?32Erika Mustermann?34997",
			":61:2611021102RC5,NTRFNONREF", ":86:999Erika Mustermann", ":62F:C261102EUR958,88", "-", "");
		String expected = String.join("\r\n", "", ":20:XXXXXXXX", ":21:NONREF", ":25:11111111/1111111111EUR", ":28C:11111/111", ":60F:C111111EUR1111,11",
			":61:1111111111DR11,11NMSCXXXXXXXXX//XXXXXXXXX", "/OCMT/USD11,11//CHGS/EUR1,11/",
			":86:106?00XXXXXXXXXXXXX?10111?20EREF+XXXXXXX?21SVWZ+XXXXXXXXXXXX?22XXXX?30XXXXXXXXXXX?31XXXXXXXX", "11111111111111?32XXXXXXXXXXXXXXXX?34111",
			":61:1111111111RC1,NTRFNONREF", ":86:999XXXXXXXXXXXXXXXX", ":62F:C111111EUR111,11", "-", "");
		expect("MT940 keeps its fields, marks, currencies, and booking keys", masked("HIKAZ:5:5:3+" + binary(mt940) + "'"), "HIKAZ:5:5:3+" + binary(expected) + "'");
		String mt942 = String.join("\r\n", "", ":20:S", ":25:12030000/202051", ":28C:1/1", ":34F:EURD0,", ":13D:2611141200+0100", ":90D:1EUR10,00", ":99Z:Erika", "-", "");
		expect("MT942, and an unknown field", masked("HIKAZ:5:5:3++" + binary(mt942) + "'"), "HIKAZ:5:5:3++" + binary(String.join("\r\n", "", ":20:X", ":25:11111111/111111",
			":28C:1/1", ":34F:EURD1,", ":13D:1111111111+1111", ":90D:1EUR11,11", ":99Z:XXXXX", "-", "")) + "'");
	}

	static void holdings() {
		String mt535 = String.join("\r\n", "", ":16R:GENL", ":28E:1/ONLY", ":20C::SEME//REF4711", ":23G:NEWM", ":98C::PREP//20261112101500", ":98A::STAT//20261112", ":22F::STTY//CUST",
			":97A::SAFE//12030000/7654321", ":17B::ACTI//Y", ":16S:GENL", ":16R:FIN", ":35B:ISIN DE0001234567", "/DE/123456", "Musterwerke AG", ":90B::MRKT//ACTU/USD60,25",
			":94B::PRIC//LMAR/XETR", ":93B::AGGR//UNIT/N40,125", ":19A::HOLD//EUR2230,10", ":92B::EXCH//EUR/USD/1,0834", ":70E::HOLD//1USD+AKTIE+BANK++20250102", "255,10+EUR", ":12C::CLAS//ESVUFR",
			":16S:FIN", ":16R:ERIKA", "-", "");
		String expected = String.join("\r\n", "", ":16R:GENL", ":28E:1/ONLY", ":20C::SEME//XXXXXXX", ":23G:NEWM", ":98C::PREP//20111111111111", ":98A::STAT//20111111", ":22F::STTY//CUST",
			":97A::SAFE//11111111/1111111", ":17B::ACTI//Y", ":16S:GENL", ":16R:FIN", ":35B:ISIN XXXXXXXXXXXX", "/DE/111111", "XXXXXXXXXXXXXX", ":90B::MRKT//ACTU/USD11,11",
			":94B::PRIC//LMAR/XXXX", ":93B::AGGR//UNIT/N11,111", ":19A::HOLD//EUR1111,11", ":92B::EXCH//EUR/USD/1,1111", ":70E::HOLD//1USD+XXXXX+XXXX++20111111", "211,11+EUR", ":12C::CLAS//XXXXXX",
			":16S:FIN", ":16R:XXXXX", "-", "");
		expect("MT535 keeps its fields, qualifiers, and currencies", masked("HIWPD:5:6:3+" + binary(mt535) + "'"), "HIWPD:5:6:3+" + binary(expected) + "'");
	}

	static void camt() {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.052.001.08\" owner=\"Erika\"><!-- Erika -->"
			+ "<BkToCstmrAcctRpt><Ntry><Amt Ccy=\"EUR\">46.12</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts><BookgDt><Dt>2026-11-09</Dt></BookgDt>"
			+ "<ValDt><DtTm>2026-11-09T10:15:00+01:00</DtTm></ValDt><Nm>M\u00c3\u00bcller &amp; Erika</Nm><Cd>ERIK</Cd><Erika>x</Erika><Ustrd/></Ntry></BkToCstmrAcctRpt></Document>";
		String expected = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.052.001.08\" XXXXX=\"XXXXX\"><!--XXXXXXX-->"
			+ "<BkToCstmrAcctRpt><Ntry><Amt Ccy=\"EUR\">11.11</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts><BookgDt><Dt>2011-11-11</Dt></BookgDt>"
			+ "<ValDt><DtTm>2011-11-11T11:11:11+11:11</DtTm></ValDt><Nm>XXXXXXXXXXXXXXXXXXX</Nm><Cd>XXXX</Cd><XXXXX>X</XXXXX><Ustrd/></Ntry></BkToCstmrAcctRpt></Document>";
		String head = "HICAZ:5:1:3+DE02120300000000202051:BYLADEM1001:202051::280:12030000+urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08+";
		String maskedHead = "HICAZ:5:1:3+XXXXXXXXXXXXXXXXXXXX01:XXXXXXXXXXX:111102::280:11111111+urn?:iso?:std?:iso?:20022?:tech?:xsd?:camt.052.001.08+";
		expect("CAMT keeps the elements of the schema, its codes, and currencies", masked(head + binary(xml) + ":" + binary("Erika") + "'"),
			maskedHead + binary(expected) + ":" + binary("XXXXX") + "'");
	}

	static void envelope() {
		String inner = "HNSHK:2:4+PIN:2+921+4711815+1+1+1::SYS4711+1+1:20261112:101500+1:999:1+6:10:16+280:12030000:erika77:S:0:0'HKEND:3:1+DLG1'HNSHA:4:2+4711815++geheim42'";
		String maskedInner = "HNSHK:2:4+PIN:2+921+1111111111+1+1+1::XXXXXXX+1+1:20111111:111111+1:999:1+6:10:16+280:11111111:XXXXXXX:S:0:0'HKEND:3:1+XXXX'HNSHA:4:2+1111111111++XXXXXXXX'";
		expect("the content of the envelope HNVSD is read as segments, with its padding", resized("HNVSD:999:1+" + binary(inner + "\0\0\3") + "'"),
			"HNVSD:999:1+" + binary(maskedInner + "\0\0\3") + "'");
		expect("an envelope that does not read as segments goes completely", resized("HNVSD:999:1+@11@verwuerfelt'"), "HNVSD:999:1+@8@XXXXXXXX'");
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
		MadeUpBank bank = new MadeUpBank(MadeUpBank.Mode.ANSWERS);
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
			// Only a request holds a PIN and the reference of its signature.
			if (!messages.get(i).request()) expect("the length of message " + (i + 1), messages.get(i).text().length(), raw.get(i).length());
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
