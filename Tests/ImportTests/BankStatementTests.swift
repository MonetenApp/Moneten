import Domain
import Foundation
import Import
import Testing
import TestSupport

/// Made-up statements in the formats of a savings bank, the cooperative banks, Aareal Bank, and HypoVereinsbank (issue #23).
/// `Fixtures/bank-statements/README.md` names the source of each format. BankStatementImportTests stores the same files.
@Suite("Statements in the formats of German banks")
struct BankStatementTests {
	/// What a file says about a transaction. A field that the file does not have stays nil.
	struct Row: Equatable {
		var day: Int
		var value: Int?
		var amount: Int64
		var name = ""
		var iban: String?
		var bic: String?
		var purpose = ""
		var text: String?
		var endToEnd: String?
		var mandate: String?
		var creditor: String?
		var returnReason: String?
		var deviatingParty: String?
	}

	static func rows(_ file: TransactionFileImporter.Parsed) -> [Row] {
		file.transactions.map { t in
			Row(day: t.bookingDate.rawValue, value: t.valueDate?.rawValue, amount: t.amountMinor, name: t.name, iban: t.counterpartyIBAN, bic: t.counterpartyBIC,
				purpose: t.purpose, text: t.bookingText, endToEnd: t.endToEndReference, mandate: t.mandateReference, creditor: t.creditorID,
				returnReason: t.returnReason, deviatingParty: t.deviatingParty)
		}
	}

	static func parse(_ name: String) throws -> TransactionFileImporter.Parsed {
		let file = try TransactionFileImporter.parse(bankStatement(name), currency: "USD")
		// The currency comes from the file, not from the account.
		#expect(file.declaredCurrency == "EUR" && file.transactions.allSatisfy { $0.currency == "EUR" && !$0.isPending && $0.originalAmount == nil })
		#expect(file.warnings.isEmpty)
		return file
	}

	static let tram = Row(day: 20261109, value: 20261109, amount: -320, name: "VERKEHRSBETRIEBE MUSTERSTADT", iban: "DE75512108001245126199", bic: "SOGEDEFFXXX",
		purpose: "2026-11-09T08.15 Debitk.1 2028-12", text: "KARTENZAHLUNG")
	static let salary = Row(day: 20261110, value: 20261110, amount: 245_000, name: "Beispielwerke Gerätebau Süd GmbH", iban: "DE12500105170648489890", bic: "INGDDEFFXXX",
		purpose: "Gehalt November 2026", text: "LOHN GEHALT", endToEnd: "GEHALT-2026-11-4711")

	@Test("MT940 of a savings bank: lines of 65 characters, the letter R of EUR after the mark, an umlaut in UTF-8, and a reversal")
	func sparkasse() throws {
		let first = try Self.parse("sparkasse-1.sta")
		#expect(first.account == .iban("DE02120300000000202051"))
		#expect(Self.rows(first) == [
			Row(day: 20261102, value: 20261102, amount: -75_000, name: "Hausverwaltung Muster GmbH", iban: "DE89370400440532013000", bic: "COBADEFFXXX",
				purpose: "Miete November Wohnung Musterweg 5", text: "DAUERAUFTRAG"),
			Self.tram, Self.tram, Self.salary,
		])
		let second = try Self.parse("sparkasse-2.sta")
		#expect(second.account == .iban("DE02120300000000202051"))
		#expect(Self.rows(second) == [
			Self.tram, Self.tram, Self.salary,
			Row(day: 20261116, value: 20261116, amount: -5_890, name: "Telefon Beispiel AG", iban: "DE75512108001245126199", bic: "SOGEDEFFXXX",
				purpose: "Rechnung November Kundennummer 0815 Vertrag Mobilfunk", text: "FOLGELASTSCHRIFT", endToEnd: "RE-2026-1101", mandate: "M-0815", creditor: "DE98ZZZ09999999999"),
			Row(day: 20261116, value: 20261116, amount: 1_200, name: "SPARKASSE MUSTERSTADT", iban: "0000000000", bic: "3000000000",
				purpose: "Storno Entgelt vom 02.11.2026", text: "STORNO"),
		])
	}

	static let club = Row(day: 20261109, value: 20261109, amount: 1_500, name: "Max Beispiel", iban: "DE89370400440532013000", bic: "COBADEFFXXX",
		purpose: "Trainingsbeitrag IBAN: DE89370400440532013000 BIC: COBADEFFXXX", text: "UEBERWEISUNG")
	static let fee = Row(day: 20261110, value: 20261110, amount: 4_800, name: "Sportfreunde Musterstadt", iban: "DE75512108001245126199", bic: "SOGEDEFFXXX",
		purpose: "Beitrag November EREF: BEITRAG-2026-11-0000004711 IBAN: DE75512108001245126199 BIC: SOGEDEFFXXX", text: "UEBERWEISUNG",
		endToEnd: "BEITRAG-2026-11-0000004711")

	@Test("MT940 of a cooperative bank: no booking date and no reference in field 61, and the IBAN and the BIC once more in the purpose")
	func vrBank() throws {
		let first = try Self.parse("vr-bank-1.sta")
		#expect(first.account == .number(bankCode: "12030000", account: "202051"))
		#expect(Self.rows(first) == [
			Row(day: 20261103, value: 20261103, amount: 12_000, name: "Erika Mustermann", iban: "DE12500105170648489890", bic: "INGDDEFFXXX",
				purpose: "Geschenk zum Geburtstag IBAN: DE12500105170648489890 BIC: INGDDEFFXXX", text: "UEBERWEISUNG"),
			Self.club, Self.club, Self.fee,
		])
		let second = try Self.parse("vr-bank-2.sta")
		#expect(second.account == .number(bankCode: "12030000", account: "202051"))
		#expect(Self.rows(second) == [
			Self.club, Self.club, Self.fee,
			Row(day: 20261117, value: 20261117, amount: -3_499, name: "Versicherung Beispiel AG Direktion Nord", iban: "DE89370400440532013000", bic: "COBADEFFXXX",
				purpose: "Beitrag Haftpflicht", text: "LASTSCHRIFT", endToEnd: "V-2026-11", mandate: "M-4711", creditor: "DE98ZZZ09999999999"),
		])
	}

	static let aareal: [Row] = {
		let parking = Row(day: 20261109, value: 20261109, amount: 7_500, name: "Jürgen Beispiel", iban: "DE89370400440532013000", bic: "COBADEFFXXX",
			purpose: "Stellplatz November", text: "Überweisung")
		return [
			Row(day: 20261102, value: 20261102, amount: 125_000, name: "Erika Mustermann", iban: "DE12500105170648489890", bic: "INGDDEFFXXX",
				purpose: "Miete November Wohnung 12", text: "Überweisung", endToEnd: "MIETE-2026-11"),
			parking, parking,
			Row(day: 20261110, value: 20261110, amount: -8_900, name: "Hausverwaltung Beispielstadt Nord GmbH", iban: "DE75512108001245126199", bic: "SOGEDEFFXXX",
				purpose: "Abschlag Strom November 2026 Kundennummer 4711", text: "Lastschrift", endToEnd: "RE-4711", mandate: "M-0815", creditor: "DE98ZZZ09999999999"),
		]
	}()

	@Test("MT940 of Aareal Bank: ten zeros before the purpose, empty lines between the transactions, and an umlaut in Windows-1252")
	func aarealMT940() throws {
		let file = try Self.parse("aareal-bank.sta")
		#expect(file.account == .number(bankCode: "12030000", account: "0000202051"))
		#expect(Self.rows(file) == Self.aareal)
	}

	@Test("camt.053.001.02 of Aareal Bank: a status without a code, no booking date, and both parties in each entry, with the same transactions as its MT940")
	func aarealCAMT() throws {
		let file = try Self.parse("aareal-bank.xml")
		#expect(file.account == .iban("DE02120300000000202051"))
		#expect(Self.rows(file) == Self.aareal + [
			Row(day: 20261116, value: 20261116, amount: -4_200, name: "Buchhandlung Beispiel", iban: "DE89370400440532013000", bic: "COBADEFFXXX",
				purpose: "Rechnung 0815", text: "Überweisung", endToEnd: "BUCH-0815"),
		])
	}

	static let course = Row(day: 20261109, value: 20261109, amount: 4_500, name: "Erika Mustermann", iban: "DE12500105170648489890", bic: "INGDDEFFXXX",
		purpose: "Kursgebühr November", text: "SEPA-Gutschrift")
	static let phone = Row(day: 20261110, value: 20261110, amount: -5_890, name: "Telefon Beispiel AG", iban: "DE75512108001245126199", bic: "SOGEDEFFXXX",
		purpose: "Rechnung November Kundennummer 0815", text: "SEPA-Lastschrift", endToEnd: "RE-2026-1101", mandate: "M-0815", creditor: "DE98ZZZ09999999999")

	@Test("camt.053.001.08 of HypoVereinsbank: a deviating recipient, a batch without its payments, a direct debit with its creditor ID, and a return")
	func hypoVereinsbank() throws {
		let first = try Self.parse("hypovereinsbank-1.xml")
		#expect(first.account == .iban("DE02120300000000202051"))
		#expect(Self.rows(first) == [
			Row(day: 20261103, value: 20261103, amount: -65_430, name: "Zahlungsdienst Muster GmbH", iban: "DE89370400440532013000", bic: "COBADEFFXXX",
				purpose: "Rechnung 2026-0815 vom 28.10.2026", text: "SEPA-Ueberweisung", endToEnd: "RE-2026-0815", deviatingParty: "Buchhandlung Beispiel"),
			Row(day: 20261105, value: 20261105, amount: -184_000, text: "SEPA-Sammelueberweisung"),
			Self.course, Self.course, Self.phone,
		])
		let second = try Self.parse("hypovereinsbank-2.xml")
		#expect(second.account == .iban("DE02120300000000202051"))
		#expect(Self.rows(second) == [
			Self.course, Self.course, Self.phone,
			Row(day: 20261116, value: 20261117, amount: 65_430, purpose: "Rechnung 2026-0815 vom 28.10.2026", text: "SEPA-Ueberweisungsrueckgabe",
				endToEnd: "RE-2026-0815", returnReason: "AC01"),
		])
	}
}
