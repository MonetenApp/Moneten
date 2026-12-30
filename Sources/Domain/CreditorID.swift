/// The SEPA creditor identifier, such as "DE98ZZZ09999999999": a country code, two check digits, a business code of three
/// characters, and a national part of 1 to 28 characters.
public enum CreditorID {
	/// Whether a text has the form and the check digits of a creditor ID. A CAMT file has the same place for a customer number
	/// or a passport number, which a rule on the creditor ID must not match.
	public static func isValid(_ text: String) -> Bool {
		guard text.wholeMatch(of: /[A-Za-z]{2}[0-9]{2}[A-Za-z0-9]{4,31}/) != nil else { return false }
		// The creditor chooses the business code, so the check digits leave it out.
		let compact = text.uppercased()
		return IBAN.hasValidChecksum(String(compact.prefix(4) + compact.dropFirst(7)))
	}
}
