// Replaces every value of a FinTS message that is not known to be safe with a placeholder, so that a recorded dialog can
// become test data (issue #650). It is an allow list by place: SEGMENTS, the parameter segments of the FinTS
// specification in hbci4java, SWIFT, and XML_CODES name each place whose value stays, and the form that it must have
// there. A segment, a version, a field, or an element that they do not name is masked.
//
// A recording is public, so these placeholders have a fixed length and do not tell the size of the value:
// - the PIN and the TAN,
// - every amount, quantity, price, and rate: 1,00 or 1.00,
// - every value at a place that no table names, and a text that does not read, which could hold any of them,
// - the reference of a signature, a random number whose length differs from run to run.
// The lengths of binary data and the size of the message in HNHBK follow, so the message stays valid. The other
// placeholders, such as those of a name, a purpose, an ID, or a day, keep the length of the value. There, digits become 1,
// because 111111 and 1111 are also days that hbci4java reads, and other text becomes X.
//
// The message is a string with one character per byte (ISO 8859-1), as hbci4java hands it to HBCICallback.status.

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.kapott.hbci.manager.HBCIUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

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

	/// The form that a value must have to stay, by the kind of its place.
	static final Map<Character, Pattern> KINDS = Map.of(
		'n', Pattern.compile("\\d{1,4}"),
		'k', Pattern.compile("[A-Z]|\\d{1,3}"),
		'z', Pattern.compile("\\d{12}"),
		'j', Pattern.compile("[JN]"),
		'c', Pattern.compile(CURRENCY),
		'o', Pattern.compile("280|276|040|442|756"),
		's', Pattern.compile("[HD][NKI][A-Z]{3,4}"),
		'v', Pattern.compile("\\d{1,3}(,\\d{1,3}){0,3}"),
		// The format of a statement or of an order.
		'f', Pattern.compile("(urn\\?:iso\\?:std\\?:iso\\?:20022\\?:tech\\?:xsd\\?:|urn\\?:swift\\?:xsd\\?:\\$?|urn\\?:sepade\\?:xsd\\?:|sepade(\\?:xsd)?(\\?:|\\.))?(pain|camt)\\.\\d{3}\\.\\d{3}\\.\\d{2}(\\.xsd)?"),
		// The technical name of a TAN method, its version, or its shown name: known words, and one number at the end.
		't', Pattern.compile("HHD(UC|OPT)?\\d?(\\.\\d{1,2}){0,3}|\\d(\\.\\d{1,2}){1,3}|(MS|Q)1(\\.\\d){0,2}S?|DecoupledPush|Decoupled"
			+ "|(?i:((chip|smart|sms|push|photo|mobile|app|qr|i|m|x|easy)?-?tan|chip|smart|sms|push|photo|mobile|app|qr|usb|bluetooth|plus|optisch|optic|manuell|manual|komfort|comfort"
			+ "|SecureGo|BestSign|Verfahren|Nummer|Code|per|mit|und|[ /-])+)(?-i:\\d(\\.\\d)?)?"));

	/// The rules of a segment: the kinds of the components of each field, and whether the last field repeats.
	record Rules(List<List<String>> fields, boolean repeats) {
		static final Rules NONE = new Rules(List.of(), false);

		/// The kinds of field `i`, empty for a field that no rule names.
		List<String> kinds(int i) {
			return i < fields.size() ? fields.get(i) : repeats ? fields.get(fields.size() - 1) : List.of();
		}
	}

	/// The fields of each segment after its head, by its code and version: fields are separated by " + ", and the components
	/// of a field by a space. A letter is a kind of KINDS, "=A|B" keeps exactly the values A and B, "." is masked and keeps
	/// its length, "m" is an amount, "a" is an account of the login, "S" a PIN or a TAN, "F" the reference of a signature,
	/// "R" a parameter of a return code, and M, C, W, and N are binary data with MT940, CAMT, MT535, and segments. "*"
	/// repeats a component or the last field. A component that no rule names gets a placeholder of a fixed length.
	static final Map<String, Rules> SEGMENTS = new HashMap<>();
	static {
		String account = "a . o .", iban = "a . a . o .", security = "=PIN|RDH|DDV|RAH n", booked = " + =C|D m c . .", amount = " + m c";
		rules("HNHBK", "3", "z + n + =0 + n + =0 n");
		rules("HNHBS", "1", "n");
		rules("HNVSK", "3", security + " + n + n + n . =0 + n . . + n n n . n n . + o . . =S|V|D n n + n");
		rules("HNVSD", "1", "N");
		// In every version, so that no PIN depends on it.
		SEGMENTS.put("HNSHA", rules("F + S* *"));
		rules("HNSHK", "4", security + " + n + F + n + n + n . =0 + . + n . . + n n n . + n n n + o . . =S|V|D n n");
		rules("HIRMG HIRMS", "2", "n v . R* *");
		rules("HKIDN", "2", "o . + =9999999999 + =0 + n");
		rules("HKVVB", "3", "n + n + n + . + .");
		rules("HKSYN", "3", "n");
		rules("HISYN", "3 4", ". + n + . + .");
		rules("HKEND", "1", "=0");
		rules("HKTAN", "2 3 4", "=1|2|3|4|S + . + . + . + j + j");
		rules("HKTAN", "5", "=1|2|3|4|S + s + " + iban + " + . + =noref + . + j + j");
		rules("HKTAN", "6 7", "=1|2|3|4|S + s + " + iban + " + . + =noref + j + j");
		rules("HITAN", "1 2 3", "=1|2|3|4|S + . + =noref + =nochallenge + . . + . + . + .");
		rules("HITAN", "4 5", "=1|2|3|4|S + . + =noref + =nochallenge + . + . . + . + . + .");
		rules("HITAN", "6 7", "=1|2|3|4|S + . + =noref + =nochallenge + . + . . + .");
		rules("HKTAB", "1 2 3 4 5", "n + =A|L|G|M|S|B");
		String card = " . . n " + account + " . . .", phone = " " + iban + " n . . *";
		rules("HITAB", "2", "n + =A|L|G|M|S|B n" + card + " ." + phone);
		rules("HITAB", "3", "n + =A|L|G|M|S|B n" + card + " . ." + phone);
		rules("HITAB", "4", "n + =A|L|G|M|S|B n" + card + " . . ." + phone);
		rules("HITAB", "5", "n + =A|L|G|M|S|B n n" + card + " . . ." + phone);
		rules("HKSPA", "1 2 3", account + " *");
		rules("HISPA", "1 2 3", "j " + iban + " *");
		rules("HIBPA", "3", "n + o . + . + n + n* + n* + n + n + n");
		rules("HIKOM", "2 3 4", "o . + n + n . . =MIM|UUE n *");
		rules("HISHV", "3", "j + =PIN|RDH|DDV|RAH n* *");
		rules("HIUPA", "2 3 4", ". + n + n + . + .");
		String limitAndOrders = " + . + . + . + =E|T|W|M|Z m c n + s n =E|T|W|M|Z m c n *";
		rules("HIUPD", "5", account + " + . + n + c" + limitAndOrders);
		rules("HIUPD", "6", account + " + a + . + n + c" + limitAndOrders);
		rules("HKSAL", "5 6", account + " + j + n + .");
		rules("HKSAL", "7 8", iban + " + j + n + .");
		rules("HISAL", "5", account + " + . + c" + booked + booked + amount.repeat(3) + " + . + . + .");
		rules("HISAL", "6", account + " + . + c" + booked + booked + amount.repeat(4) + " + . . + .");
		rules("HISAL", "7 8", iban + " + . + c" + booked + booked + amount.repeat(4) + " + . . + ." + amount);
		rules("HKKAZ", "5 6", account + " + j + . + . + n + .");
		rules("HKKAZ", "7", iban + " + j + . + . + n + .");
		rules("HIKAZ", "4 5 6 7", "M + M");
		rules("HKCAZ", "1", iban + " + f* + j + . + . + n + .");
		rules("HICAZ", "1", iban + " + f + C* + C");
		rules("HKWPD", "4 5 6", account + " + c + n + n + .");
		rules("HIWPD", "3 5 6", "W");
		rules("DKKKU", "2", account + " + a + . + . + . + n + .");
		// The card statement: the amounts with their currencies and marks, and the mark of a final booking.
		rules("DIKKU", "2", "a + . + =C|D m c . . + . + . + a . . . m c =C|D m m c =C|D . . . . . . . . . j . . . . . *");
		rules("HKKKU", "1", iban + " + a + . + . + . + n + .");
		// The same for the common card statement, with the mark of a row that a bill holds.
		rules("HIKKU", "1", "a + . + =C|D m c . . + . + . + a . . . . m c =C|D m m c =C|D . . . . . . . . . . . j . . . . . *");
		rules("HKKKS", "1", iban + " + a + .");
		rules("HIKKS", "1", "a + . + =C|D m c . . + m c =C|D + m c + m c + .");
		parameters();
	}

	private static void rules(String codes, String versions, String text) {
		for (String code : codes.split(" ")) for (String version : versions.split(" ")) SEGMENTS.put(code + ":" + version, rules(text));
	}

	private static Rules rules(String text) {
		boolean repeats = text.endsWith(" *");
		List<List<String>> fields = new ArrayList<>();
		for (String field : (repeats ? text.substring(0, text.length() - 2) : text).split(" \\+ ")) {
			List<String> kinds = new ArrayList<>();
			for (String kind : field.split(" ")) kinds.addAll(kind.endsWith("*") ? Collections.nCopies(99, kind.substring(0, kind.length() - 1)) : List.of(kind));
			fields.add(kinds);
		}
		return new Rules(fields, repeats);
	}

	/// The rules of the segments with the parameters of an order, such as HIKAZS, from the FinTS specification that
	/// hbci4java reads: the type, the size, and the place of each value. They start with the largest number of orders in a
	/// message ("maxnum"), and hold data of the bank and none of the customer.
	private static void parameters() {
		try (InputStream in = HBCIUtils.class.getClassLoader().getResourceAsStream("hbci-300.xml")) {
			Document specification = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
			Map<String, Element> groups = new HashMap<>();
			for (Element group : elements(specification.getElementsByTagName("DEGdef"))) groups.put(group.getAttribute("id"), group);
			for (Element segment : elements(specification.getElementsByTagName("SEGdef"))) {
				Map<String, String> head = new HashMap<>();
				for (Element value : elements(segment.getElementsByTagName("value"))) head.put(value.getAttribute("path"), value.getTextContent());
				String code = head.get("SegHead.code");
				List<Element> fields = elements(segment.getChildNodes()).stream().filter(e -> e.getTagName().startsWith("DE")).toList();
				if (code == null || !code.matches("[HD]I[A-Z]{3}S") || fields.size() < 2 || !fields.get(1).getAttribute("name").equals("maxnum")) continue;
				List<List<String>> kinds = new ArrayList<>();
				for (Element field : fields.subList(1, fields.size())) kinds.add(kinds(code, field, groups));
				SEGMENTS.put(code + ":" + head.get("SegHead.version"), new Rules(kinds, false));
			}
		} catch (IOException | ParserConfigurationException | SAXException e) {
			throw new IllegalStateException("the FinTS specification of hbci4java does not read", e);
		}
	}

	private static List<Element> elements(NodeList nodes) {
		List<Element> elements = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++) if (nodes.item(i) instanceof Element e) elements.add(e);
		return elements;
	}

	/// The kinds of the components of an element of the specification, each as often as it can repeat.
	private static List<String> kinds(String code, Element element, Map<String, Element> groups) {
		List<String> kinds = new ArrayList<>();
		if (element.getTagName().equals("DEG")) {
			for (Element part : elements(groups.get(element.getAttribute("type")).getChildNodes())) if (part.getTagName().startsWith("DE")) kinds.addAll(kinds(code, part, groups));
		} else {
			String name = element.getAttribute("name"), size = element.getAttribute("maxsize");
			kinds.add(switch (element.getAttribute("type")) {
				case "JN" -> "j";
				case "Num", "Dig" -> size.length() == 1 && size.compareTo("4") < 0 ? "n" + size : "n";
				case "Code" -> "k" + (size.isEmpty() ? "2" : size);
				case "Cur" -> "c";
				case "Ctr" -> "o";
				case "Wrt" -> "m";
				default -> name.equals("suppformats") ? "f" : name.equals("segcode") ? "s"
					: code.equals("HITANS") && List.of("id", "zkamethod_name", "zkamethod_version", "name", "inputinfo").contains(name) ? "t" : ".";
			});
		}
		String repeats = element.getAttribute("maxnum");
		return repeats.isEmpty() ? kinds : Collections.nCopies(Integer.parseInt(repeats), kinds).stream().flatMap(List::stream).toList();
	}

	/// The fields of MT940, MT942, and MT535 with what stays of their value: each group of a match. A field that is not
	/// named here goes completely. The patterns read the value after AMOUNTS gave each amount its shape.
	static final Map<String, Pattern> SWIFT = new HashMap<>();
	/// Where the amounts, the quantities, and the prices of a field are: each group of a match.
	static final Map<String, Pattern> AMOUNTS = new HashMap<>();
	/// The fields that must hold an amount. One that does not read goes completely.
	static final Set<String> AMOUNT_TAGS = Set.of("60F", "60M", "62F", "62M", "64", "65", "61", "34F", "90C", "90D", "90A", "90B", "93B", "93C", "19A", "92B");
	/// The other fields of a statement or of holdings, of which only the tag stays.
	static final Set<String> TAGS = Set.of("28", "13", "13A", "13C", "11A", "12A", "22H", "36B", "70C", "70D", "94C", "94F", "95P", "95Q", "95R");
	static {
		String balance = "\\A([CD])\\d{6}(" + CURRENCY + ")[\\d,]+";
		SWIFT.put("20", Pattern.compile("(?!)"));
		SWIFT.put("21", Pattern.compile("\\A(NONREF)\\z"));
		SWIFT.put("25", Pattern.compile("\\A[^/]*(/)(?:\\d+(" + CURRENCY + ")\\z)?"));
		SWIFT.put("28C", Pattern.compile("\\A\\d+(/)\\d+\\z"));
		for (String tag : List.of("60F", "60M", "62F", "62M", "64", "65")) SWIFT.put(tag, Pattern.compile(balance));
		// The mark, the last letter of the currency, and the booking key, and in the next line the original amount and the charges.
		SWIFT.put("61", Pattern.compile("\\A\\d{6}(?:\\d{4})?([RE]?[CD][A-Z]?)[\\d,]+(N[A-Z0-9]{3})(NONREF)?|(?<=[^/])(//)(?!CHGS|EXCH|OCMT)|(/(?:OCMT|CHGS)/" + CURRENCY + ")[\\d,]+(/)?"));
		// The code of the transaction, the numbers of the subfields, and the tags of the purpose. Only a value with a code and
		// subfields has them: see swift.
		SWIFT.put("86", Pattern.compile("\\A(\\d{3})|(\\?(?:\\r\\n)?[0236](?:\\r\\n)?\\d|\\?(?:\\r\\n)?1(?:\\r\\n)?0)|((?:EREF|KREF|MREF|CRED|DEBT|COAM|OAMT|SVWZ|ABWA|ABWE|IBAN|BIC)\\+)"));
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
		SWIFT.put("93C", Pattern.compile("\\A(:(?:BLCA|BLOK|BLOV|BORR|COLI|COLO|COSP|DRAW|GUAR|LOAN|MARG|NOMI|OTHR|PECA|PEDA|PEND|PENR|PLED|REGO|RSTR|SPOS|TAVI|TRAN|WDOC)//)((?:UNIT|FAMT|AMOR)/(?:AVAI|NAVL)/N?)?"));
		SWIFT.put("99A", Pattern.compile("\\A(:DAAC//N?)"));
		SWIFT.put("19A", Pattern.compile("\\A(:(?:HOLD|HOLP|ACRU|BOOK)//N?" + CURRENCY + ")"));
		SWIFT.put("92B", Pattern.compile("\\A(:EXCH//" + CURRENCY + "/" + CURRENCY + "/)"));
		SWIFT.put("12C", Pattern.compile("\\A(:CLAS//)"));
		// The numbers of the lines, their separators, the currency of the security or STK for units, and the one of each amount.
		SWIFT.put("70E", Pattern.compile("\\A(:HOLD//1)(STK|" + CURRENCY + ")?(?=\\+|\\r|\\z)|(?<=\\r\\n)([2-9])[\\d,]*(\\+)(" + CURRENCY + ")(?=\\+|\\r|\\z)|(?<=\\r\\n)([2-9])|(\\+)"));

		String amount = "([\\d.,]+)";
		for (String tag : List.of("60F", "60M", "62F", "62M", "64", "65")) AMOUNTS.put(tag, Pattern.compile("\\A[CD]\\d{6}[A-Z]{3}" + amount));
		AMOUNTS.put("61", Pattern.compile("\\A\\d{6}(?:\\d{4})?[RE]?[CD][A-Z]?" + amount + "|/(?:OCMT|CHGS|EXCH)/(?:[A-Z]{3})?" + amount));
		AMOUNTS.put("86", Pattern.compile("(?:COAM|OAMT)\\+(?:[A-Z]{3} ?)?" + amount));
		AMOUNTS.put("34F", Pattern.compile("\\A[A-Z]{3}[CD]?" + amount));
		for (String tag : List.of("90C", "90D")) AMOUNTS.put(tag, Pattern.compile("\\A\\d+[A-Z]{3}" + amount));
		for (String tag : List.of("90A", "90B")) AMOUNTS.put(tag, Pattern.compile("\\A:[A-Z]{4}//(?:[A-Z]{4}/)?(?:[A-Z]{3})?" + amount));
		for (String tag : List.of("93B", "93C")) AMOUNTS.put(tag, Pattern.compile("\\A:[A-Z]{4}//[A-Z]{4}/(?:[A-Z]{4}/)?N?" + amount));
		AMOUNTS.put("19A", Pattern.compile("\\A:[A-Z]{4}//N?[A-Z]{3}" + amount));
		AMOUNTS.put("92B", Pattern.compile("\\A:[A-Z]{4}//[A-Z]{3}/[A-Z]{3}/" + amount));
		// The days of the accrued interest, and the prices and values behind the numbers of the lines.
		AMOUNTS.put("99A", Pattern.compile("\\A:[A-Z]{4}//N?(\\d+)"));
		AMOUNTS.put("70E", Pattern.compile("(?<=\\n)[2-9]" + amount + "(?=\\+|\\r|\\z)"));
	}
	static final Pattern SWIFT_TAG = Pattern.compile("(?<=\\A|\\n)(-?:(\\d{2}[A-Z]?):)");
	static final Pattern SWIFT_END = Pattern.compile("((?:\\r?\\n-?)+)\\z");

	/// The names of the elements of camt.052, from the schemas in the jar of hbci4java, and those that hold an amount, a
	/// quantity, or a rate.
	static final Set<String> ELEMENTS = new HashSet<>(), AMOUNT_ELEMENTS = new HashSet<>();
	static {
		for (int version = 1; version <= 9; version++) {
			try (InputStream in = HBCIUtils.class.getClassLoader().getResourceAsStream("camt.052.001.0" + version + ".xsd")) {
				if (in == null) throw new IllegalStateException("hbci4java has no schema of camt.052.001.0" + version);
				Document schema = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
				Set<String> decimals = new HashSet<>();
				// A decimal number, and the same with a currency.
				for (Element type : elements(schema.getElementsByTagName("xs:simpleType"))) {
					for (Element base : elements(type.getElementsByTagName("xs:restriction"))) if (base.getAttribute("base").equals("xs:decimal")) decimals.add(type.getAttribute("name"));
				}
				for (Element type : elements(schema.getElementsByTagName("xs:complexType"))) {
					for (Element base : elements(type.getElementsByTagName("xs:extension"))) if (decimals.contains(base.getAttribute("base"))) decimals.add(type.getAttribute("name"));
				}
				// The numbers of statements and entries have the type "Number".
				decimals.remove("Number");
				for (Element element : elements(schema.getElementsByTagName("xs:element"))) {
					ELEMENTS.add(element.getAttribute("name"));
					if (decimals.contains(element.getAttribute("type"))) AMOUNT_ELEMENTS.add(element.getAttribute("name"));
				}
			} catch (IOException | ParserConfigurationException | SAXException e) {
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

	/// The placeholders of a fixed length: a PIN, a TAN, or a text without a known place, and the reference of a signature.
	static final String SECRET = "XXXXXXXX", REFERENCE = "1111111111";

	static final Pattern AMOUNT = Pattern.compile("[-+]?\\d+(?:[.,']\\d{3})*([.,])\\d*");
	/// An amount with two decimal places inside a text. Days such as 10.11.2026 are none.
	static final Pattern AMOUNT_IN_TEXT = Pattern.compile("(?<![\\d.,'])(?:\\d{1,3}(?:[.,']\\d{3})+|\\d+)[.,]\\d{2}(?!\\d|[.,']\\d)");

	/// A placeholder for a text: 1,00 or 1.00 for an amount, 1 for each digit of a number or a day, or else X for each
	/// character. An amount inside a text counts with its shape, so the length of the text does not tell its size.
	static String mask(String text) {
		Matcher amount = AMOUNT.matcher(text);
		if (amount.matches()) return "1" + amount.group(1) + "00";
		// A day with its century, also with a time, stays a day of this century.
		if (text.matches("(19|20)\\d{2}(0[1-9]|1[0-2])([0-2]\\d|3[01])(\\d{6})?")) return "20" + "1".repeat(text.length() - 2);
		return text.matches("[-+]?\\d+") ? text.replaceAll("\\d", "1") : "X".repeat(AMOUNT_IN_TEXT.matcher(text).replaceAll("1,00").length());
	}

	/// The placeholder of a value at a place that no rule names.
	private static String unknown(String value) {
		return value.isEmpty() ? value : binary(value) >= 0 ? "@" + SECRET.length() + "@" + SECRET : AMOUNT.matcher(value).matches() ? mask(value) : value.matches("\\d+") ? "1" : SECRET;
	}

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
		String masked = out.append(rest.matches("\\x00{0,15}[\\x01-\\x10]?") ? rest : SECRET).toString();
		// The size follows the placeholders of a fixed length. A size that the bank got wrong stays wrong by the same amount.
		Matcher size = SIZE.matcher(masked);
		return !size.find() ? masked : size.group(1) + String.format("%012d", Long.parseLong(size.group(2)) + masked.length() - text.length()) + masked.substring(size.end());
	}

	private String segment(List<List<String>> segment) {
		List<String> head = segment.get(0);
		String code = keeps("s", head.get(0)) ? head.get(0) : unknown(head.get(0));
		Rules rules = SEGMENTS.getOrDefault(code + ":" + Message.version(segment), SEGMENTS.getOrDefault(code, Rules.NONE));
		List<String> out = new ArrayList<>(), numbers = new ArrayList<>(List.of(code));
		for (int i = 1; i < head.size(); i++) numbers.add(i < 4 && keeps("n", head.get(i)) ? head.get(i) : unknown(head.get(i)));
		out.add(String.join(":", numbers));
		for (int i = 1; i < segment.size(); i++) {
			List<String> kinds = rules.kinds(i - 1), components = segment.get(i), masked = new ArrayList<>();
			// A row of HIKKU without an original amount has one empty component in its place.
			if (code.equals("HIKKU") && kinds.size() > 8 && components.size() > 5 && components.get(5).isEmpty()) {
				kinds = new ArrayList<>(kinds);
				kinds.subList(6, 8).clear();
			}
			for (int j = 0; j < components.size(); j++) masked.add(j < kinds.size() ? component(components.get(j), kinds.get(j), components.get(0)) : unknown(components.get(j)));
			out.add(String.join(":", masked));
		}
		return String.join("+", out);
	}

	private String component(String value, String kind, String first) {
		if (value.isEmpty()) return value;
		if (kind.equals("S")) return SECRET;
		if (kind.equals("F")) return REFERENCE;
		int start = binary(value);
		if (start >= 0) {
			String content = value.substring(start);
			String masked = switch (kind) {
				case "N" -> message(content);
				case "M", "W" -> swift(content);
				case "C" -> xml(content);
				default -> SECRET;
			};
			return "@" + masked.length() + "@" + masked;
		}
		if (kind.startsWith("=")) return List.of(kind.substring(1).split("\\|")).contains(value) ? value : mask(value);
		return switch (kind) {
			case "a" -> account(value);
			case "m" -> "1,00";
			// Only the TAN methods that the bank allows the user, which are numbers of the bank parameters.
			case "R" -> first.equals("3920") && value.matches("9\\d\\d") ? value : mask(value);
			// Binary data without its length.
			case "M", "W", "C", "N" -> SECRET;
			case "." -> mask(value);
			default -> keeps(kind, value) ? value : mask(value);
		};
	}

	/// Whether `value` has the form of `kind`, a letter of KINDS that a digit can follow: the size of the value.
	static boolean keeps(String kind, String value) {
		return KINDS.get(kind.charAt(0)).matcher(value).matches() && (kind.length() == 1 || value.length() <= kind.charAt(1) - '0');
	}

	/// The placeholder of an account or an IBAN ends with the number of the account in the order of the dialog.
	private String account(String value) {
		String placeholder = value.matches("\\d+") ? "1".repeat(value.length()) : "X".repeat(value.length());
		if (value.length() < 4) return placeholder;
		int number = accounts.computeIfAbsent(value, v -> accounts.size() + 1);
		return placeholder.substring(2) + String.format("%02d", number % 100);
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

	/// MT940, MT942, or MT535: the known tags stay, and of each value what SWIFT names.
	static String swift(String text) {
		StringBuilder out = new StringBuilder();
		Matcher m = SWIFT_TAG.matcher(text);
		int done = 0;
		String tag = "";
		while (true) {
			boolean found = m.find();
			String value = text.substring(done, found ? m.start() : text.length());
			Matcher end = SWIFT_END.matcher(value);
			int length = end.find() ? end.start() : value.length();
			out.append(swift(tag, value.substring(0, length))).append(value.substring(length));
			if (!found) return out.toString();
			tag = m.group(2);
			out.append(SWIFT.containsKey(tag) || TAGS.contains(tag) ? m.group(1) : m.group(1).replaceAll("\\d", "1").replaceAll("[A-Z]", "X"));
			done = m.end();
		}
	}

	private static String swift(String tag, String value) {
		// The purpose of a transaction without subfields. Its code 999 stays, and "?20" in it is text.
		if (tag.equals("86") && !value.matches("(?s)(?!999)\\d{3}(\\r\\n)?\\?.*")) return value.startsWith("999") ? "999" + maskLines(value.substring(3)) : maskLines(value);
		if (!SWIFT.containsKey(tag)) return value.isBlank() ? lineEnds(value) : SECRET;
		StringBuilder out = new StringBuilder();
		int done = 0;
		for (Matcher m = AMOUNTS.getOrDefault(tag, NOTHING).matcher(value); m.find(); ) {
			int group = m.start(1) >= 0 ? 1 : 2;
			if (done == 0 && m.start() > 0 && AMOUNT_TAGS.contains(tag)) break;
			out.append(value, done, m.start(group)).append(tag.equals("99A") ? "111" : "1,00");
			done = m.end(group);
		}
		if (done == 0 && AMOUNT_TAGS.contains(tag)) return value.isEmpty() ? value : SECRET;
		return keep(out.append(value.substring(done)).toString(), SWIFT.get(tag));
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
				out.append(xmlText(text.substring(i, end), element));
			} else if (text.startsWith("<!--", i) || text.startsWith("<![CDATA[", i)) {
				String open = text.startsWith("<!--", i) ? "<!--" : "<![CDATA[", close = open.equals("<!--") ? "-->" : "]]>";
				int at = text.indexOf(close, i + open.length());
				if (at < 0) return out.append(SECRET).toString();
				out.append(open).append(open.equals("<!--") ? SECRET : xmlText(text.substring(i + open.length(), at), element)).append(close);
				end = at + close.length();
			} else {
				end = text.indexOf('>', i) + 1;
				if (end == 0) return out.append(SECRET).toString();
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
			boolean safe = namespace ? XML_NAMESPACE.matcher(value).matches() : currency && keeps("c", value);
			out.append(namespace || currency ? name : name.replaceAll("[^:]", "X")).append(m.group(2)).append(safe ? value : SECRET).append(m.group(4));
			done = m.end();
		}
		return out.append(xmlSpace(text.substring(done))).toString();
	}

	private static String xmlSpace(String text) {
		return text.replaceAll("[^\\s/>]", "X");
	}

	static final Pattern XML_DATE = Pattern.compile("(\\d{4})(-\\d{2}-\\d{2}(?:T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})?)");

	/// The text of `element`, a name without its namespace, or empty behind the end of an element.
	private static String xmlText(String text, String element) {
		String value = text.strip();
		if (value.isEmpty()) return text.replaceAll("[^ \\t\\r\\n]", "X");
		int start = text.indexOf(value);
		Pattern codes = XML_CODES.get(element);
		Matcher date = XML_DATE.matcher(value);
		String masked = AMOUNT_ELEMENTS.contains(element) ? "1.00" : !ELEMENTS.contains(element) ? SECRET : codes != null && codes.matcher(value).matches() ? value
			: date.matches() ? "2011" + date.group(2).replaceAll("\\d", "1") : mask(value);
		return text.substring(0, start) + masked + text.substring(start + value.length());
	}
}
