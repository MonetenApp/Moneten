// Replaces every value of a FinTS message that is not known to be safe with a placeholder, so that a recorded dialog can
// become test data (issue #650). It is an allow list: SEGMENTS, SWIFT, and XML_CODES below name
// everything that stays, and a segment, a field, or a value that they do not name is masked.
//
// The PIN and the TAN get a placeholder of one fixed length, because a recording is public and must not tell how long
// they are. So does the reference of a signature, a random number whose length differs from run to run, and a text that
// does not read as a message, which could hold a PIN. The length of the envelope HNVSD and the size of the message in
// HNHBK follow, so the message stays valid. The placeholder of every other value keeps its length. There, digits become
// 1, because 111111 and 1111 are also days that hbci4java reads, and other text becomes X.
//
// The message is a string with one character per byte (ISO 8859-1), as hbci4java hands it to HBCICallback.status.

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.kapott.hbci.manager.HBCIUtils;

final class Anonymizer {
	/// A FinTS message: its segments, and what follows the last one, such as the padding of an envelope. A segment has
	/// fields, and a field has components, each as it stands in the message, with its escapes and its "@length@".
	record Message(List<List<List<String>>> segments, String rest) {
		/// The code of a segment, such as "HIBPA", and its version.
		static String code(List<List<String>> segment) {
			return segment.get(0).get(0);
		}

		static String version(List<List<String>> segment) {
			return segment.get(0).size() > 2 ? segment.get(0).get(2) : "";
		}

		/// All segments, with those inside an envelope HNVSD in place of it.
		List<List<List<String>>> flat() {
			List<List<List<String>>> all = new ArrayList<>();
			for (List<List<String>> s : segments) {
				if (code(s).equals("HNVSD") && s.size() > 1) all.addAll(parse(content(s.get(1).get(0))).flat());
				else all.add(s);
			}
			return all;
		}
	}

	/// The content of a binary component without its "@length@", or the component itself.
	static String content(String component) {
		int start = binary(component);
		return start < 0 ? component : component.substring(start);
	}

	static final Pattern BINARY = Pattern.compile("@(\\d{1,9})@");

	/// Where the content of a binary component starts, or -1 for a component that is not binary.
	static int binary(String component) {
		Matcher m = BINARY.matcher(component);
		return m.lookingAt() ? m.end() : -1;
	}

	/// Splits a message. "?" escapes the next character, and the bytes of "@length@" are no delimiters.
	static Message parse(String text) {
		List<List<List<String>>> segments = new ArrayList<>();
		List<List<String>> segment = new ArrayList<>();
		List<String> field = new ArrayList<>();
		int start = 0, last = 0, i = 0;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (c == '?') {
				i += 2;
				continue;
			}
			if (c == '@' && i == start) {
				Matcher m = BINARY.matcher(text).region(i, text.length());
				if (!m.lookingAt()) throw new IllegalArgumentException("a binary value without a length");
				i = m.end() + Integer.parseInt(m.group(1));
				if (i > text.length()) throw new IllegalArgumentException("a binary value longer than the message");
				continue;
			}
			i++;
			if (c != '\'' && c != '+' && c != ':') continue;
			field.add(text.substring(start, i - 1));
			start = i;
			if (c == ':') continue;
			segment.add(field);
			field = new ArrayList<>();
			if (c == '+') continue;
			segments.add(segment);
			segment = new ArrayList<>();
			last = i;
		}
		return new Message(segments, text.substring(last));
	}

	static final Set<String> CURRENCIES = Currency.getAvailableCurrencies().stream().map(Currency::getCurrencyCode).collect(Collectors.toSet());
	static final String CURRENCY = "(?:" + CURRENCIES.stream().sorted().collect(Collectors.joining("|")) + ")";

	/// The kinds of values that stay, each only when the whole value has this form. A segment names them by a letter.
	static final Map<Character, Pattern> KINDS = Map.of(
		'n', Pattern.compile("\\d{1,4}"),
		'z', Pattern.compile("\\d{12}"),
		'j', Pattern.compile("[JN]"),
		'c', Pattern.compile(CURRENCY),
		'o', Pattern.compile("280|276|040|442|756"),
		's', Pattern.compile("[HD][NKI][A-Z]{3,4}"),
		'r', Pattern.compile("\\d{4}"),
		'v', Pattern.compile("\\d{1,3}(,\\d{1,3}){0,3}"),
		'u', Pattern.compile("urn\\?:iso\\?:std\\?:iso\\?:20022\\?:tech\\?:xsd\\?:camt\\.\\d{3}\\.\\d{3}\\.\\d{2}"),
		// A bank parameter: a number, J or N, a code of one letter, an order, a SEPA format, or the technical or the shown name of a TAN method.
		'p', Pattern.compile("\\d{1,4}|[A-Z]|[HD][KI][A-Z]{3,4}"
			+ "|(urn\\?:iso\\?:std\\?:iso\\?:20022\\?:tech\\?:xsd\\?:|urn\\?:swift\\?:xsd\\?:\\$?|urn\\?:sepade\\?:xsd\\?:|sepade(\\?:xsd)?(\\?:|\\.))?(pain|camt)\\.\\d{3}\\.\\d{3}\\.\\d{2}(\\.xsd)?"
			+ "|HHD(UC|OPT)?\\d?(\\.\\d{1,2}){0,3}|\\d(\\.\\d{1,2}){1,3}|(MS|Q)1(\\.\\d){0,2}S?|DecoupledPush|Decoupled"
			+ "|(?i:(chip|smart|sms|push|photo|mobile|app|qr|i|m|x|easy)?-?tan|chip|smart|sms|push|photo|mobile|app|qr|usb|bluetooth|plus|optisch|optic|manuell|manual|komfort|comfort"
			+ "|SecureGo|BestSign|Verfahren|Nummer|Code|per|mit|und|(?<!\\d)\\d(\\.\\d)?(?!\\d)|[ /-])+"));

	/// The fields of each segment after its head: fields are separated by " + ", and the components of a field by a
	/// space. A letter is a kind of KINDS, "=A|B" keeps exactly the values A and B, "." is masked, "a" is an account of the
	/// login, "S" a PIN or a TAN and "F" the reference of a signature, both with a placeholder of a fixed length, "R" a
	/// parameter of a return code, and M, C, W, and N are binary data with MT940, CAMT, MT535, and segments. "*" repeats a
	/// component or a field up to the end. A key with a version comes before the one without. Everything after the
	/// last field named here is masked too.
	static final Map<String, String> SEGMENTS = new HashMap<>();
	static {
		String account = "a . o .", iban = "a . a . o .", amount = " + . c", security = "=PIN|RDH|DDV|RAH n", booked = " + =C|D . c . .";
		SEGMENTS.put("HNHBK", "z + n + =0 + n + =0 n");
		SEGMENTS.put("HNHBS", "n");
		SEGMENTS.put("HNVSK", security + " + n + n + n . =0 + n . . + n n n . n n . + o . . =S|V|D n n + n");
		SEGMENTS.put("HNVSD", "N");
		SEGMENTS.put("HNSHA", "F + S* *");
		SEGMENTS.put("HNSHK", security + " + n + F + n + n + n . =0 + . + n . . + n n n . + n n n + o . . =S|V|D n n");
		SEGMENTS.put("HIRMG", "r v . R* *");
		SEGMENTS.put("HIRMS", "r v . R* *");
		SEGMENTS.put("HKIDN", "o . + =9999999999 + =0 + n");
		SEGMENTS.put("HKVVB", "n + n + n");
		SEGMENTS.put("HKSYN", "n");
		SEGMENTS.put("HKEND", "=0");
		SEGMENTS.put("HKTAN", "=1|2|3|4|S");
		SEGMENTS.put("HKTAN:6", "=1|2|3|4|S + s + " + iban + " + . + =noref + j + j + . + n");
		SEGMENTS.put("HKTAN:7", SEGMENTS.get("HKTAN:6"));
		SEGMENTS.put("HITAN", "=1|2|3|4|S + . + =noref + =nochallenge");
		SEGMENTS.put("HKTAB", "n + =A|L|G|M|S|B");
		SEGMENTS.put("HITAB", "n + =A|L|G|M|S|B n *");
		SEGMENTS.put("HKSPA", account + " *");
		SEGMENTS.put("HISPA", "j " + iban + " *");
		SEGMENTS.put("HIBPA", "n + o . + . + n + n* + n* + n + n + n");
		SEGMENTS.put("HIKOM", "o . + n + n . . =MIM|UUE n *");
		SEGMENTS.put("HISHV", "j + =PIN|RDH|DDV|RAH n* *");
		SEGMENTS.put("HIUPA", ". + n + n");
		String limitAndOrders = " + . + . + . + =E|T|W|M|Z . c n + s n =E|T|W|M|Z . c n *";
		SEGMENTS.put("HIUPD:5", account + " + . + n + c" + limitAndOrders);
		SEGMENTS.put("HIUPD:6", account + " + a + . + n + c" + limitAndOrders);
		for (String version : List.of("5", "6")) SEGMENTS.put("HKSAL:" + version, account + " + j + n");
		for (String version : List.of("7", "8")) SEGMENTS.put("HKSAL:" + version, iban + " + j + n");
		SEGMENTS.put("HISAL:5", account + " + . + c" + booked + booked + amount.repeat(3));
		SEGMENTS.put("HISAL:6", account + " + . + c" + booked + booked + amount.repeat(4));
		for (String version : List.of("7", "8")) SEGMENTS.put("HISAL:" + version, iban + " + . + c" + booked + booked + amount.repeat(4) + " + . . + ." + amount);
		for (String version : List.of("5", "6")) SEGMENTS.put("HKKAZ:" + version, account + " + j + . + . + n");
		SEGMENTS.put("HKKAZ:7", iban + " + j + . + . + n");
		SEGMENTS.put("HIKAZ", "M + M");
		SEGMENTS.put("HKCAZ", iban + " + u* + j + . + . + n");
		SEGMENTS.put("HICAZ", iban + " + u + C* + C");
		SEGMENTS.put("HKWPD", account + " + c + n + n");
		SEGMENTS.put("HIWPD", "W");
		SEGMENTS.put("DKKKU", account + " + a + . + . + . + n");
		// The card statement: the amounts with their currencies and marks, and the mark of a final booking.
		SEGMENTS.put("DIKKU", "a + . + =C|D . c . . + . + . + a . . . . c =C|D . . c =C|D . . . . . . . . . j *");
	}

	/// The segments with the parameters of an order, whose code ends with S.
	static final Pattern PARAMETERS = Pattern.compile("HI[A-Z]{3}S|DIKKUS");

	/// The fields of MT940, MT942, and MT535 with what stays of their value: each group of a match. A field that is not
	/// named here keeps only its tag.
	static final Map<String, Pattern> SWIFT = new HashMap<>();
	static {
		String balance = "\\A([CD])\\d{6}(" + CURRENCY + ")[\\d,]+";
		SWIFT.put("21", Pattern.compile("\\A(NONREF)\\z"));
		SWIFT.put("25", Pattern.compile("\\A[^/]*(/)(?:\\d+(" + CURRENCY + ")\\z)?"));
		SWIFT.put("28C", Pattern.compile("\\A\\d+(/)\\d+\\z"));
		for (String tag : List.of("60F", "60M", "62F", "62M", "64", "65")) SWIFT.put(tag, Pattern.compile(balance));
		// The mark, the last letter of the currency, and the booking key, and in the next line the original amount and the charges.
		SWIFT.put("61", Pattern.compile("\\A\\d{6}(?:\\d{4})?(R?[CD][A-Z]?)[\\d,]+(N[A-Z0-9]{3})(NONREF)?|(?<=[^/])(//)(?!CHGS|EXCH|OCMT)|(/(?:OCMT|CHGS)/" + CURRENCY + ")[\\d,]+(/)?"));
		// The code of the transaction, the numbers of the subfields, and the tags of the purpose.
		SWIFT.put("86", Pattern.compile("\\A(\\d{3})(?=\\?)|\\A(999)|(\\?(?:\\r\\n)?[0236](?:\\r\\n)?\\d|\\?(?:\\r\\n)?1(?:\\r\\n)?0)|((?:EREF|KREF|MREF|CRED|DEBT|COAM|OAMT|SVWZ|ABWA|ABWE|IBAN|BIC)\\+)"));
		SWIFT.put("34F", Pattern.compile("\\A(" + CURRENCY + "[CD]?)[\\d,]+"));
		SWIFT.put("13D", Pattern.compile("\\A\\d{10}([+-])\\d{4}\\z"));
		for (String tag : List.of("90C", "90D")) SWIFT.put(tag, Pattern.compile("\\A\\d+(" + CURRENCY + ")[\\d,]+"));

		for (String tag : List.of("16R", "16S")) SWIFT.put(tag, Pattern.compile("\\A(GENL|LINK|SUBSAFE|FIN|FIA|PRIC|SUBBAL|BREAK|ADDINFO|FX|LOAN|EXTRA)\\z"));
		SWIFT.put("28E", Pattern.compile("\\A\\d+(/(?:ONLY|MORE|LAST))\\z"));
		SWIFT.put("20C", Pattern.compile("\\A(:SEME//)(NONREF\\z)?"));
		SWIFT.put("23G", Pattern.compile("\\A(NEWM|CANC)\\z"));
		SWIFT.put("22F", Pattern.compile("\\A(:(?:SFRE|CODE|STTY|STBA)//)(CUST|ACCT|COMP|TRAD|SETT|DAIL|WEEK|MNTH|INDA|ADHO)?"));
		SWIFT.put("17B", Pattern.compile("\\A(:(?:ACTI|AUDT|CONS)//)([YN])?"));
		SWIFT.put("97A", Pattern.compile("\\A(:SAFE//)[^/]*(/)?"));
		for (String tag : List.of("98A", "98C")) SWIFT.put(tag, Pattern.compile("\\A(:(?:PREP|STAT|PRIC|SETT|MATU|COUP)//)"));
		SWIFT.put("35B", Pattern.compile("\\A(ISIN )|(?<=\\r\\n)(/DE/)"));
		for (String tag : List.of("90A", "90B")) SWIFT.put(tag, Pattern.compile("\\A(:(?:MRKT|INDC)//)(PRCT/|ACTU/)?(" + CURRENCY + ")?"));
		SWIFT.put("94B", Pattern.compile("\\A(:PRIC//)(LMAR|THEO|VEND)?(/)?"));
		SWIFT.put("93B", Pattern.compile("\\A(:(?:AGGR|AVAI|NAVL)//)((?:UNIT|FAMT|AMOR)/N?)?"));
		SWIFT.put("93C", Pattern.compile("\\A(:[A-Z]{4}//)((?:UNIT|FAMT|AMOR)/(?:AVAI|NAVL)/N?)?"));
		SWIFT.put("99A", Pattern.compile("\\A(:DAAC//N?)"));
		SWIFT.put("19A", Pattern.compile("\\A(:(?:HOLD|HOLP|ACRU|BOOK)//N?" + CURRENCY + ")"));
		SWIFT.put("92B", Pattern.compile("\\A(:EXCH//" + CURRENCY + "/" + CURRENCY + "/)"));
		SWIFT.put("12C", Pattern.compile("\\A(:CLAS//)"));
		// The numbers of the lines, their separators, the currency of the security or STK for units, and the one of the purchase price.
		SWIFT.put("70E", Pattern.compile("\\A(:HOLD//1)(STK|" + CURRENCY + ")?(?=\\+|\\r|\\z)|(?<=\\r\\n)(2)[\\d,]*(\\+)(" + CURRENCY + ")(?=\\+|\\r|\\z)|(?<=\\r\\n)([2-9])|(\\+)"));
	}
	static final Pattern SWIFT_TAG = Pattern.compile("(?<=\\A|\\n)(-?:(\\d{2}[A-Z]?):)");
	static final Pattern SWIFT_END = Pattern.compile("((?:\\r?\\n-?)+)\\z");

	/// The names of the elements of camt.052, from the schemas in the jar of hbci4java.
	static final Set<String> ELEMENTS = new HashSet<>();
	static {
		for (int version = 1; version <= 9; version++) {
			try (InputStream in = HBCIUtils.class.getClassLoader().getResourceAsStream("camt.052.001.0" + version + ".xsd")) {
				if (in == null) throw new IllegalStateException("hbci4java has no schema of camt.052.001.0" + version);
				Matcher m = Pattern.compile("<xs:element [^>]*?name=\"([A-Za-z0-9]+)\"").matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
				while (m.find()) ELEMENTS.add(m.group(1));
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		}
	}
	/// The texts of CAMT elements that stay: the marks and states of a booking, the kinds of a balance, and the ISO codes
	/// of a transaction.
	static final Map<String, Pattern> XML_CODES = Map.of(
		"CdtDbtInd", Pattern.compile("CRDT|DBIT"),
		"RvslInd", Pattern.compile("true|false"),
		"Sts", Pattern.compile("BOOK|PDNG|INFO|FUTR"),
		"Cd", Pattern.compile("BOOK|PDNG|INFO|FUTR|OPBD|CLBD|PRCD|ITBD|CLAV|FWAV|OPAV|ITAV|XPCD|PMNT|LDAS|SECU|CAMT|ACMT|XTND|TRAD|DERV|FORX|PMET|CMDT"
			+ "|RCDT|ICDT|RRCT|IRCT|RDDT|IDDT|CCRD|MCRD|CNTR|MCOP|MDOP|OTHR|NTAV|OPCL"),
		"SubFmlyCd", Pattern.compile("ESCT|SALA|XBCT|STDO|DMCT|BOOK|AUTT|ESDD|BBDD|PMDD|UPDD|RRTN|POSD|CWDL|INTR|CHRG|FEES|OTHR|NTAV|DAJT|CAJT"),
		"Ccy", Pattern.compile(CURRENCY));
	static final Pattern XML_ATTRIBUTE = Pattern.compile("([A-Za-z_][\\w.-]*(?::[\\w.-]+)?)(\\s*=\\s*[\"'])([^\"'<]*)([\"'])");
	static final Pattern XML_DECLARATION = Pattern.compile("<\\?xml version=[\"']1\\.0[\"'](?: encoding=[\"'](?i:UTF-8|ISO-8859-1|ISO-8859-15)[\"'])?(?: standalone=[\"'](?:yes|no)[\"'])?\\s*\\?>");
	static final Pattern XML_NAMESPACE = Pattern.compile("(?:urn:iso:std:iso:20022:tech:xsd:camt\\.052\\.001\\.\\d{2}(?: camt\\.052\\.001\\.\\d{2}\\.xsd)?)|http://www\\.w3\\.org/2001/XMLSchema-instance");
	static final Pattern XML_NAME = Pattern.compile("(?:(ns\\d{0,2}|camt|xsi|xmlns):)?([A-Za-z0-9]+)");

	/// The accounts of the dialog, so that each one keeps a placeholder of its own and a replay finds it again.
	private final Map<String, Integer> accounts = new HashMap<>();

	/// A placeholder for a text: 1 for each digit of a number, an amount, or a date, or else X for each character.
	static String mask(String text) {
		if (!text.matches("[-+]?\\d+([.,]\\d*)?")) return "X".repeat(text.length());
		// A day with its century, also with a time, stays a day of this century.
		if (text.matches("(19|20)\\d{2}(0[1-9]|1[0-2])([0-2]\\d|3[01])(\\d{6})?")) return "20" + "1".repeat(text.length() - 2);
		return text.replaceAll("\\d", "1");
	}

	/// The placeholders of a fixed length: a PIN, a TAN, or a text that does not read, and the reference of a signature.
	static final String SECRET = "XXXXXXXX", REFERENCE = "1111111111";
	static final Pattern SIZE = Pattern.compile("\\A(HNHBK:\\d{1,4}:\\d{1,4}\\+)(\\d{12})(?=\\+)");

	/// The message with every value that is not known to be safe replaced. A text that does not read as a message goes
	/// completely.
	String message(String text) {
		StringBuilder out = new StringBuilder();
		Message message;
		try {
			message = parse(text);
			if (message.segments().isEmpty()) return SECRET;
			for (List<List<String>> segment : message.segments()) out.append(segment(segment)).append('\'');
		} catch (RuntimeException | StackOverflowError e) {
			return SECRET;
		}
		// The padding of an envelope: zeros and its length.
		String rest = message.rest();
		String masked = out.append(rest.matches("\\x00{0,15}[\\x01-\\x10]?") ? rest : "X".repeat(rest.length())).toString();
		// The size follows the placeholders of a fixed length. A size that the bank got wrong stays wrong by the same amount.
		Matcher size = SIZE.matcher(masked);
		return !size.find() ? masked : size.group(1) + String.format("%012d", Long.parseLong(size.group(2)) + masked.length() - text.length()) + masked.substring(size.end());
	}

	private String segment(List<List<String>> segment) {
		List<String> head = segment.get(0);
		String code = keeps('s', head.get(0)) ? head.get(0) : null;
		String rules = code == null ? null : PARAMETERS.matcher(code).matches() ? "p* *" : SEGMENTS.getOrDefault(code + ":" + Message.version(segment), SEGMENTS.get(code));
		String[] fields = rules == null ? new String[0] : rules.split(" \\+ ");
		List<String> out = new ArrayList<>();
		List<String> numbers = new ArrayList<>(List.of(code == null ? mask(head.get(0)) : code));
		for (String number : head.subList(1, head.size())) numbers.add(keeps('n', number) ? number : mask(number));
		out.add(String.join(":", numbers));
		for (int i = 1; i < segment.size(); i++) {
			String rule = i <= fields.length ? fields[i - 1] : fields.length > 0 && fields[fields.length - 1].endsWith(" *") ? fields[fields.length - 1] : "";
			out.add(field(segment.get(i), rule.endsWith(" *") ? rule.substring(0, rule.length() - 2) : rule));
		}
		return String.join("+", out);
	}

	private String field(List<String> components, String rule) {
		String[] kinds = rule.split(" ");
		List<String> out = new ArrayList<>();
		for (int i = 0; i < components.size(); i++) {
			String last = kinds[kinds.length - 1];
			String kind = i < kinds.length ? kinds[i] : last.endsWith("*") ? last : ".";
			out.add(component(components.get(i), kind.endsWith("*") ? kind.substring(0, kind.length() - 1) : kind, components.get(0)));
		}
		return String.join(":", out);
	}

	private String component(String value, String kind, String first) {
		if (value.isEmpty()) return value;
		if (kind.equals("S")) return SECRET;
		if (kind.equals("F")) return REFERENCE;
		int start = binary(value);
		if (start >= 0) {
			String content = value.substring(start);
			if (kind.equals("N")) {
				String inner = message(content);
				return "@" + inner.length() + "@" + inner;
			}
			return value.substring(0, start) + switch (kind) {
				case "M", "W" -> swift(content);
				case "C" -> xml(content);
				default -> "X".repeat(content.length());
			};
		}
		if (kind.startsWith("=")) return List.of(kind.substring(1).split("\\|")).contains(value) ? value : mask(value);
		return switch (kind) {
			case "a" -> account(value);
			// Only the TAN methods that the bank allows the user, which are numbers of the bank parameters.
			case "R" -> first.equals("3920") && value.matches("9\\d\\d") ? value : mask(value);
			case "", ".", "M", "W", "C", "N" -> mask(value);
			default -> keeps(kind.charAt(0), value) ? value : mask(value);
		};
	}

	static boolean keeps(char kind, String value) {
		return KINDS.get(kind).matcher(value).matches();
	}

	/// The placeholder of an account or an IBAN ends with the number of the account in the order of the dialog.
	private String account(String value) {
		String placeholder = mask(value);
		if (value.length() < 4) return placeholder;
		int number = accounts.computeIfAbsent(value, v -> accounts.size() + 1);
		return placeholder.substring(0, value.length() - 2) + String.format("%02d", number % 100);
	}

	/// `text` with only the groups of each match of `safe`, and its line ends.
	static String keep(String text, Pattern safe) {
		StringBuilder out = new StringBuilder();
		int done = 0;
		for (Matcher m = safe.matcher(text); m.find(); ) {
			for (int group = 1; group <= m.groupCount(); group++) {
				if (m.start(group) < 0) continue;
				out.append(maskLines(text.substring(done, m.start(group)))).append(m.group(group));
				done = m.end(group);
			}
		}
		return out.append(maskLines(text.substring(done))).toString();
	}

	private static String maskLines(String text) {
		StringBuilder out = new StringBuilder();
		for (Matcher m = Pattern.compile("[\\r\\n]+|[^\\r\\n]+").matcher(text); m.find(); ) out.append(m.group().charAt(0) < ' ' ? lineEnds(m.group()) : mask(m.group()));
		return out.toString();
	}

	private static String lineEnds(String text) {
		return text.replaceAll("[^\\r\\n]", "X");
	}

	static final Pattern NOTHING = Pattern.compile("(?!)");

	/// MT940, MT942, or MT535: the tags stay, and of each value what SWIFT names.
	static String swift(String text) {
		StringBuilder out = new StringBuilder();
		Matcher m = SWIFT_TAG.matcher(text);
		int done = 0;
		Pattern safe = NOTHING;
		while (true) {
			boolean found = m.find();
			String value = text.substring(done, found ? m.start() : text.length());
			Matcher end = SWIFT_END.matcher(value);
			int length = end.find() ? end.start() : value.length();
			out.append(keep(value.substring(0, length), safe)).append(value.substring(length));
			if (!found) return out.toString();
			out.append(m.group(1));
			done = m.end();
			safe = SWIFT.getOrDefault(m.group(2), NOTHING);
		}
	}

	/// CAMT: the elements of the schema, its namespaces, and the codes of XML_CODES stay.
	static String xml(String text) {
		StringBuilder out = new StringBuilder();
		String element = "";
		int i = 0;
		while (i < text.length()) {
			int end;
			if (text.charAt(i) != '<') {
				end = text.indexOf('<', i);
				if (end < 0) end = text.length();
				out.append(xmlText(text.substring(i, end), XML_CODES.get(element)));
			} else if (text.startsWith("<!--", i) || text.startsWith("<![CDATA[", i)) {
				String open = text.startsWith("<!--", i) ? "<!--" : "<![CDATA[", close = open.equals("<!--") ? "-->" : "]]>";
				int at = text.indexOf(close, i + open.length());
				if (at < 0) return out.append("X".repeat(text.length() - i)).toString();
				out.append(open).append("X".repeat(at - i - open.length())).append(close);
				end = at + close.length();
			} else {
				end = text.indexOf('>', i) + 1;
				if (end == 0) return out.append("X".repeat(text.length() - i)).toString();
				String tag = text.substring(i, end);
				if (XML_DECLARATION.matcher(tag).matches()) {
					out.append(tag);
				} else {
					int nameStart = tag.startsWith("</") ? 2 : 1, nameEnd = nameStart;
					while (" \t\r\n/>".indexOf(tag.charAt(nameEnd)) < 0) nameEnd++;
					String name = tag.substring(nameStart, nameEnd);
					element = nameStart == 1 ? name.substring(name.indexOf(':') + 1) : "";
					out.append(tag, 0, nameStart).append(xmlName(name)).append(attributes(tag.substring(nameEnd)));
				}
			}
			i = end;
		}
		return out.toString();
	}

	private static String xmlName(String name) {
		Matcher m = XML_NAME.matcher(name);
		return m.matches() && ELEMENTS.contains(m.group(2)) ? name : name.replaceAll("[^:]", "X");
	}

	/// The attributes of a tag up to its end.
	private static String attributes(String text) {
		StringBuilder out = new StringBuilder();
		Matcher m = XML_ATTRIBUTE.matcher(text);
		int done = 0;
		while (m.find()) {
			out.append(xmlSpace(text.substring(done, m.start())));
			String name = m.group(1), value = m.group(3);
			boolean namespace = name.matches("xmlns(:(ns\\d{0,2}|camt|xsi))?|xsi:schemaLocation"), currency = name.equals("Ccy");
			boolean safe = namespace ? XML_NAMESPACE.matcher(value).matches() : currency && keeps('c', value);
			out.append(namespace || currency ? name : name.replaceAll("[^:]", "X")).append(m.group(2)).append(safe ? value : "X".repeat(value.length())).append(m.group(4));
			done = m.end();
		}
		return out.append(xmlSpace(text.substring(done))).toString();
	}

	private static String xmlSpace(String text) {
		return text.replaceAll("[^\\s/>]", "X");
	}

	static final Pattern XML_DATE = Pattern.compile("(\\d{4})(-\\d{2}-\\d{2}(?:T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})?)");

	private static String xmlText(String text, Pattern codes) {
		String value = text.strip();
		int start = text.indexOf(value);
		if (value.isEmpty()) return text.replaceAll("[^ \\t\\r\\n]", "X");
		Matcher date = XML_DATE.matcher(value);
		String masked = codes != null && codes.matcher(value).matches() ? value : date.matches() ? "2011" + date.group(2).replaceAll("\\d", "1") : mask(value);
		return text.substring(0, start) + masked + text.substring(start + value.length());
	}
}
