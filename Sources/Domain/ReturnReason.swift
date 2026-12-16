import Foundation

/// The return reason as the help tag and the transaction sheet show it. A common ISO 20022 code gets a short meaning,
/// so the user need not look it up. The meanings follow the EPC guidance on reason codes for SDD and SCT
/// R-transactions (EPC173-14 v8.0, EPC135-18 v6.0). The stored value and a copied row keep the code alone.
public enum ReturnReason {
	/// "AC04 (Account closed)" for a known code. An unknown code or a bank's own text stays as it is.
	public static func shown(_ code: String) -> String {
		meaning(code).map { "\(code) (\($0))" } ?? code
	}

	private static func meaning(_ code: String) -> String? {
		switch code {
		case "AC01": String(localized: "Incorrect account number")
		case "AC04": String(localized: "Account closed")
		case "AC06": String(localized: "Account blocked")
		case "AC13": String(localized: "Payer's account is a consumer account")
		case "AG01": String(localized: "Transaction forbidden on this account")
		case "AM04": String(localized: "Insufficient funds")
		case "AM05": String(localized: "Duplicate payment")
		case "BE05": String(localized: "Creditor ID incorrect")
		case "FF01": String(localized: "Invalid file format")
		case "MD01": String(localized: "No valid mandate")
		case "MD06": String(localized: "Refund requested by the payer")
		case "MD07": String(localized: "Account holder deceased")
		case "MS02": String(localized: "Refused by the customer")
		case "MS03": String(localized: "Reason not specified")
		case "RR01": String(localized: "Account or identification of the payer missing")
		case "RR02": String(localized: "Name or address of the payer missing")
		case "RR03": String(localized: "Name or address of the payee missing")
		case "RR04": String(localized: "Regulatory reason")
		case "SL01": String(localized: "Blocked by a service of the payer's bank")
		default: nil
		}
	}
}
