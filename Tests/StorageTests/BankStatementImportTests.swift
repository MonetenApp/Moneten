import Domain
import Foundation
import Import
import Testing
import TestSupport
@testable import Storage

/// The made-up statements of `Fixtures/bank-statements` through the steps of the import in the app: read the file, find its
/// account, and merge its rows into the database. No transaction comes twice, and equal payments stay (issue #23).
@Suite("Import of statements in the formats of German banks")
struct BankStatementImportTests {
	static let giro = Account(position: 0, name: "Giro", kind: .giro, source: .offline, iban: "DE02120300000000202051")
	static let savings = Account(position: 1, name: "Savings", kind: .savings, source: .offline)

	/// Imports the file with "Savings" selected. The file has to find "Giro" by the account that it names.
	static func importFile(_ name: String, into store: Store) async throws -> Reconciliation {
		let accounts = try store.loadLedger().accounts
		let file = try TransactionFileImporter.parse(bankStatement(name), currency: savings.currency)
		let decision = try TransactionFileImporter.accountDecision([file.account], selected: savings, accounts: accounts, currency: "EUR")
		guard case let .other(account) = decision.destination, account.id == giro.id else {
			Issue.record("\(name) goes to \(decision.destination)")
			return Reconciliation()
		}
		return try await store.mergeFile(file.transactions, categories: file.categories, creatingCategories: false, into: account.id).reconciliation
	}

	static func makeStore() throws -> Store {
		let store = try SchemaTests.emptyStore()
		try store.save(accounts: [giro, savings])
		return store
	}

	static func amounts(_ store: Store) throws -> [Int64] {
		try store.loadLedger().transactions.sorted { ($0.bookingDate, $0.amountMinor) < ($1.bookingDate, $1.amountMinor) }.map(\.amountMinor)
	}

	@Test("A statement goes to the account that it names, its second import adds nothing, and two equal payments of one day both stay", arguments: [
		("sparkasse-1.sta", [-75_000, -320, -320, 245_000]),
		("sparkasse-2.sta", [-320, -320, 245_000, -5_890, 1_200]),
		("vr-bank-1.sta", [12_000, 1_500, 1_500, 4_800]),
		("vr-bank-2.sta", [1_500, 1_500, 4_800, -3_499]),
		("aareal-bank.sta", [125_000, 7_500, 7_500, -8_900]),
		("aareal-bank.xml", [125_000, 7_500, 7_500, -8_900, -4_200]),
		("hypovereinsbank-1.xml", [-65_430, -184_000, 4_500, 4_500, -5_890]),
		("hypovereinsbank-2.xml", [4_500, 4_500, -5_890, 65_430]),
	] as [(String, [Int64])])
	func sameFileTwice(name: String, expected: [Int64]) async throws {
		let store = try Self.makeStore()
		defer { try? store.close() }
		let first = try await Self.importFile(name, into: store)
		#expect(first.added.count == expected.count && first.skipped == 0)
		#expect(try Self.amounts(store) == expected)
		let stored = try store.loadLedger().transactions
		let second = try await Self.importFile(name, into: store)
		#expect(second.added.isEmpty && second.booked.isEmpty && second.updated.isEmpty && second.skipped == expected.count)
		#expect(try store.loadLedger().transactions == stored)
	}

	/// The files of one bank share the days 9 and 10 November. Those of Aareal Bank are the same period as MT940 and as CAMT, and
	/// the CAMT file goes on to 16 November.
	@Test("Two statements whose periods overlap bring each transaction once, in either order", arguments: [
		("sparkasse-1.sta", "sparkasse-2.sta", 3, [-75_000, -320, -320, 245_000, -5_890, 1_200]),
		("vr-bank-1.sta", "vr-bank-2.sta", 3, [12_000, 1_500, 1_500, 4_800, -3_499]),
		("hypovereinsbank-1.xml", "hypovereinsbank-2.xml", 3, [-65_430, -184_000, 4_500, 4_500, -5_890, 65_430]),
		("aareal-bank.sta", "aareal-bank.xml", 4, [125_000, 7_500, 7_500, -8_900, -4_200]),
	] as [(String, String, Int, [Int64])], [false, true])
	func overlap(files: (first: String, second: String, shared: Int, expected: [Int64]), reversed: Bool) async throws {
		let store = try Self.makeStore()
		defer { try? store.close() }
		_ = try await Self.importFile(reversed ? files.second : files.first, into: store)
		let later = try await Self.importFile(reversed ? files.first : files.second, into: store)
		#expect(later.skipped == files.shared)
		#expect(try Self.amounts(store) == files.expected)
		let again = try await Self.importFile(reversed ? files.second : files.first, into: store)
		#expect(again.added.isEmpty)
	}

	/// The rows as a refresh brings them, written by hand from the statement and not read from the file.
	@Test("A statement of a savings bank adds only what the refresh of the same days did not bring, and a refresh after it adds nothing", arguments: [false, true])
	func refresh(fileFirst: Bool) async throws {
		let store = try Self.makeStore()
		defer { try? store.close() }
		func row(_ day: Int, _ amount: Int64, _ name: String, _ iban: String, _ purpose: String, endToEnd: String? = nil) -> Transaction {
			Transaction(accountID: Self.giro.id, bookingDate: Day(year: 2026, month: 11, day: day), valueDate: Day(year: 2026, month: 11, day: day), amountMinor: amount,
				name: name, purpose: purpose, counterpartyIBAN: iban, endToEndReference: endToEnd)
		}
		let tram = { row(9, -320, "VERKEHRSBETRIEBE MUSTERSTAD", "DE75512108001245126199", "2026-11-09T08.15 Debitk.1 2028-12") }
		let fetched = [tram(), tram(), row(10, 245_000, "Beispielwerke Gerätebau Süd", "DE12500105170648489890", "Gehalt November 2026", endToEnd: "GEHALT-2026-11-4711")]
		let delivery = Delivery.refresh(RefreshResult(balance: nil, transactions: FetchedTransactions(rows: fetched, from: Day(year: 2026, month: 11, day: 9))))
		if fileFirst {
			_ = try await Self.importFile("sparkasse-1.sta", into: store)
			let result = try store.merge(delivery, into: Self.giro.id)
			#expect(result.added.isEmpty && result.skipped == 3)
		} else {
			_ = try store.merge(delivery, into: Self.giro.id)
			let result = try await Self.importFile("sparkasse-1.sta", into: store)
			#expect(result.added.map(\.amountMinor) == [-75_000] && result.skipped == 3)
		}
		#expect(try Self.amounts(store) == [-75_000, -320, -320, 245_000])
	}
}
