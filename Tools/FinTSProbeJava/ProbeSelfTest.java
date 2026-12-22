// The checks of the probe that need no bank: java -cp … FinTSProbeJava --self-test.
// scripts/fints-probe-java.sh --build-only runs them, also in CI. Every bank message here is made up from the
// FinTS specification and no recording of a bank.

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;

final class ProbeSelfTest {
	static final List<String> failures = new ArrayList<>();
	static int checks;

	static void expect(String name, Object actual, Object expected) {
		checks++;
		if (!String.valueOf(expected).equals(String.valueOf(actual))) failures.add(name + "\n  expected " + expected + "\n  got      " + actual);
	}

	static void run() {
		// hbci4java logs to System.out; the report of the checks goes to stdout alone.
		PrintStream report = System.out;
		System.setOut(System.err);
		segments();
		statements();
		holdings();
		camt();
		envelope();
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
		expect("PIN and TAN of a signature go", masked("HNSHA:5:2+4711815++geheim42:123456'"), "HNSHA:5:2+1111111++XXXXXXXX:111111'");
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
		expect("a text that is no FinTS message goes completely", masked("<html>Erika</html>") + " " + masked("HIRMG:2:2+0010::a+@99@abc'"),
			"XXXXXXXXXXXXXXXXXX " + "X".repeat(26));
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
		String maskedInner = "HNSHK:2:4+PIN:2+921+1111111+1+1+1::XXXXXXX+1+1:20111111:111111+1:999:1+6:10:16+280:11111111:XXXXXXX:S:0:0'HKEND:3:1+XXXX'HNSHA:4:2+1111111++XXXXXXXX'";
		expect("the content of the envelope HNVSD is read as segments, with its padding", masked("HNVSD:999:1+" + binary(inner + "\0\0\3") + "'"),
			"HNVSD:999:1+" + binary(maskedInner + "\0\0\3") + "'");
		expect("an envelope that does not read as segments goes completely", masked("HNVSD:999:1+@8@verwuerf'"), "HNVSD:999:1+@8@XXXXXXXX'");
	}
}
