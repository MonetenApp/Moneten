// A name of an MT940 statement in UTF-8. FinTS sends MT940 in ISO 8859-1, and hbci4java reads it so, but some banks send UTF-8,
// so "Müller" arrives as "MÃ¼ller" (hbci4j/hbci4java#99, issue #662).

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class Utf8Name {
	/// Two characters that are one letter from "À" to "ſ" in UTF-8. In ISO 8859-1 the second one is a control character or a
	/// sign, such as "¼", which hardly follows "Ã", "Ä", or "Å" in a name.
	private static final Pattern LETTER = Pattern.compile("[\\u00C3-\\u00C5][\\u0080-\\u00BF]");

	/// The name as the bank meant it. It changes only when every character outside ASCII is part of such a letter, so a name
	/// that holds a real "Ã", or that mixes both encodings, stays as it is. `TextFolding.rereadAsUTF8` in `Sources/Domain` has
	/// the same rule for the names that the app stored before.
	static String read(String name) {
		if (name == null || !LETTER.matcher(name).replaceAll("").chars().allMatch(c -> c < 0x80)) return name;
		// The pairs are valid UTF-8, and ASCII is the same in both encodings.
		return new String(name.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
	}
}
