// A name of an MT940 statement in UTF-8. FinTS sends MT940 in ISO 8859-1, and hbci4java reads it so, but some banks send UTF-8,
// so "Müller" arrives as "MÃ¼ller" (hbci4j/hbci4java#99, issue #662).

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class Utf8Name {
	/// Two characters that are one letter from "À" to "ſ" in UTF-8. No name in ISO 8859-1 has such a pair: the second one is
	/// a control character or a sign, such as "¼", and never a letter that can follow "Ã", "Ä", or "Å" in a word.
	private static final Pattern LETTER = Pattern.compile("[\\u00C3-\\u00C5][\\u0080-\\u00BF]");

	/// The name as the bank meant it. It changes only when every character outside ASCII is part of such a letter, so a name
	/// that holds a real "Ã", or that mixes both encodings, stays as it is.
	static String read(String name) {
		if (name == null || !LETTER.matcher(name).find() || !LETTER.matcher(name).replaceAll("").chars().allMatch(c -> c < 0x80)) return name;
		try {
			return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(name.getBytes(StandardCharsets.ISO_8859_1))).toString();
		} catch (CharacterCodingException e) {
			return name;
		}
	}
}
