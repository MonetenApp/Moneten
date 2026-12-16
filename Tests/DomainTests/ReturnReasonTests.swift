import Domain
import Testing

@Suite("The meaning of a return reason")
struct ReturnReasonTests {
	@Test("A known ISO 20022 code shows its meaning after the code", arguments: [
		("AC01", "AC01 (Incorrect account number)"), ("AC04", "AC04 (Account closed)"), ("AC06", "AC06 (Account blocked)"),
		("AC13", "AC13 (Payer's account is a consumer account)"), ("AG01", "AG01 (Transaction forbidden on this account)"),
		("AM04", "AM04 (Insufficient funds)"), ("AM05", "AM05 (Duplicate payment)"), ("BE05", "BE05 (Creditor ID incorrect)"),
		("FF01", "FF01 (Invalid file format)"), ("MD01", "MD01 (No valid mandate)"), ("MD06", "MD06 (Refund requested by the payer)"),
		("MD07", "MD07 (Account holder deceased)"), ("MS02", "MS02 (Refused by the customer)"), ("MS03", "MS03 (Reason not specified)"),
		("RR01", "RR01 (Account or identification of the payer missing)"), ("RR02", "RR02 (Name or address of the payer missing)"),
		("RR03", "RR03 (Name or address of the payee missing)"), ("RR04", "RR04 (Regulatory reason)"),
		("SL01", "SL01 (Blocked by a service of the payer's bank)"),
	])
	func known(code: String, shown: String) {
		#expect(ReturnReason.shown(code) == shown)
	}

	@Test("An unknown code or a bank's own text shows only itself", arguments: ["XT99", "Konto erloschen", "ac04"])
	func unknown(code: String) {
		#expect(ReturnReason.shown(code) == code)
	}
}
