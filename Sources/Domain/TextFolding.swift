import Foundation

public enum TextFolding {
	/// Lower case, composed Unicode, umlauts and ß spelled out. "Bäckerei" becomes "baeckerei".
	public static func fold(_ text: String) -> String {
		// Plain ASCII has nothing to compose, and lower-casing it is much cheaper than the Unicode mapping.
		if text.utf8.allSatisfy({ $0 < 0x80 }) { return text.lowercased() }
		var s = text.precomposedStringWithCanonicalMapping.lowercased()
		// The list shows amounts with the minus sign U+2212. Copied from there, they still match.
		if s.contains("\u{2212}") { s = s.replacingOccurrences(of: "\u{2212}", with: "-") }
		if s.contains(where: { "äöüß".contains($0) }) {
			s = s.replacingOccurrences(of: "ä", with: "ae")
				.replacingOccurrences(of: "ö", with: "oe")
				.replacingOccurrences(of: "ü", with: "ue")
				.replacingOccurrences(of: "ß", with: "ss")
		}
		return s
	}

	/// A name as the bank meant it: "Müller" for the "MÃ¼ller" that the app stored before the FinTS helper read such a name as
	/// UTF-8 (#662). The rule is the one of `Utf8Name` in `Tools/FinTSHelper`: a name changes only when every character outside
	/// ASCII is part of a letter from "À" to "ſ" in UTF-8. Only a comparison of counterparties reads a name through this, and
	/// before `fold`, which changes these characters.
	static func rereadAsUTF8(_ name: String) -> String {
		if name.utf8.allSatisfy({ $0 < 0x80 }) { return name }
		var result = String.UnicodeScalarView()
		var lead: UInt32?
		for scalar in name.unicodeScalars {
			switch (lead, scalar.value) {
			case (nil, 0..<0x80): result.append(scalar)
			case (nil, 0xC3...0xC5): lead = scalar.value
			case let (first?, 0x80...0xBF):
				guard let letter = Unicode.Scalar((first & 0x1F) << 6 | scalar.value & 0x3F) else { return name }
				result.append(letter)
				lead = nil
			default: return name
			}
		}
		return lead == nil ? String(result) : name
	}

	/// The folded words of a text, split at white space.
	public static func words(_ text: String) -> [Substring] {
		fold(text).split(whereSeparator: { $0.isWhitespace })
	}

	/// Account numbers and IBANs compare without spaces and without case. Some exports group an IBAN with U+00A0 or
	/// U+202F, so every space separator of Unicode counts, not only U+0020.
	public static func accountKey(_ text: String) -> String {
		// Plain ASCII has no other space, and the search builds this key for every row. An IBAN in its electronic form
		// is its own key, and a rule reads one for each row.
		if text.utf8.allSatisfy({ $0 < 0x80 }) {
			if !text.utf8.contains(where: { $0 == UInt8(ascii: " ") || (UInt8(ascii: "a")...UInt8(ascii: "z")).contains($0) }) { return text }
			return text.replacingOccurrences(of: " ", with: "").uppercased()
		}
		var scalars = String.UnicodeScalarView()
		scalars.append(contentsOf: text.unicodeScalars.filter { $0.properties.generalCategory != .spaceSeparator })
		return String(scalars).uppercased()
	}
}

/// Matches one word against a pattern with the wildcards `*` (any number of characters) and `?` (one character).
struct WildcardPattern: Hashable, Sendable {
	let characters: [Character]
	let hasWildcards: Bool

	init(_ folded: String) {
		characters = Array(folded)
		hasWildcards = folded.contains("*") || folded.contains("?")
	}

	func matches(_ word: Substring) -> Bool {
		if !hasWildcards { return word.elementsEqual(characters) }
		let w = Array(word)
		var p = 0, i = 0, star = -1, mark = 0
		while i < w.count {
			// A `*` in the pattern is a wildcard, also where the word holds a `*`, as in "****1234".
			if p < characters.count, characters[p] == "*" {
				star = p
				mark = i
				p += 1
			} else if p < characters.count, characters[p] == "?" || characters[p] == w[i] {
				p += 1
				i += 1
			} else if star >= 0 {
				p = star + 1
				mark += 1
				i = mark
			} else {
				return false
			}
		}
		while p < characters.count, characters[p] == "*" { p += 1 }
		return p == characters.count
	}
}
