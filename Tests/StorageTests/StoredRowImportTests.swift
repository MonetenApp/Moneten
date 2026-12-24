import Domain
import Foundation
import GRDB
import Import
import Testing
@testable import Storage

/// The fields of an import for a row that a refresh stored first (issue #694), through the database.
extension MergeTests {
	/// The booked row of -500,00 € that a refresh stored, with the ID of a bank or without one.
	private func fetchHotel(into store: Store, id: String?) throws -> Transaction {
		var t = row(22, -50_000, "Hotel Beispiel", "Aufenthalt")
		t.sourceID = id
		_ = try store.merge(refresh([t]), into: giro.id)
		return t
	}

	@Test("A file gives a fetched row its comment and its category, the ledger matches the database, and a second import leaves what the user cleared",
		arguments: [nil, "bank-7"], [false, true])
	func fileFillsFetchedRow(id: String?, createsCategory: Bool) async throws {
		let store = try makeStore()
		defer { try? FileManager.default.removeItem(at: folder.root) }
		if !createsCategory { try store.save(categories: [Domain.Category(position: 0, name: "Work")]) }
		let bank = try fetchHotel(into: store, id: id)
		var ledger = try store.loadLedger()
		func importFile() async throws -> Reconciliation {
			var t = row(22, -50_000, "Hotel Beispiel", "Aufenthalt")
			t.comment = "Tax 2026"
			let r = try await store.mergeFile([t], categories: [t.id: "Work"], creatingCategories: createsCategory, into: giro.id, now: Date()).reconciliation
			ledger.apply(r)
			#expect(try store.loadLedger().transactions == ledger.transactions)
			return r
		}
		let first = try await importFile()
		#expect(first.added.isEmpty && first.skipped == 1 && first.updated.count == 1)
		var stored = try #require(ledger.transactions.first)
		#expect(ledger.transactions.map(\.id) == [bank.id])
		let work = try #require(try store.loadLedger().categories.first { $0.name == "Work" })
		#expect(stored.comment == "Tax 2026" && stored.categoryID == work.id && stored.categorizedBy == .manual && stored.amountMinor == -50_000)

		stored.comment = nil
		stored.categoryID = nil
		stored.categorizedBy = .none
		try store.save([stored])
		ledger.update([stored])
		#expect(try await importFile().updated.isEmpty)
		#expect(ledger.transactions == [stored])
	}

	@Test("A migration gives a fetched row its fields and counts it as updated, and a second run finds nothing to do and leaves what the user cleared",
		arguments: [nil, "bank-7"])
	func migrationFillsFetchedRow(id: String?) async throws {
		let store = try makeStore()
		defer { try? FileManager.default.removeItem(at: folder.root) }
		var bank = giro
		bank.iban = IBAN("DE02120300000000202051")
		try store.save(bank)
		let fetched = try fetchHotel(into: store, id: id)
		func plist(_ object: Any) throws -> Data { try PropertyListSerialization.data(fromPropertyList: object, format: .binary, options: 0) }
		func plan() throws -> MoneyMoneyMigration.Plan {
			func transaction(_ id: Int, _ day: Int, _ name: String, _ comment: String) -> [String: Any] {
				["id": id, "accountUuid": "A1", "bookingDate": Day(year: 2026, month: 11, day: day).date(), "amount": -500.0, "name": name,
					"purpose": "Aufenthalt", "comment": comment, "checkmark": true, "categoryUuid": "C1", "booked": true]
			}
			return try MoneyMoneyMigration().plan(
				accounts: plist([["uuid": "A1", "name": "Giro", "type": "Giro account", "accountNumber": "DE02120300000000202051", "balance": [[-1_000.0, "EUR"]]] as [String: Any]]),
				categories: plist([["uuid": "C1", "name": "Work", "indentation": 0, "group": false] as [String: Any]]),
				transactions: plist(["transactions": [transaction(7, 22, "Hotel Beispiel", "Tax 2026"), transaction(8, 3, "Kiosk", "Lunch")]]),
				into: store.loadLedger(), deleted: store.deletedTransactions())
		}
		let first = try plan()
		#expect(first.transactions.map(\.name) == ["Kiosk"] && first.updatedTransactions.map(\.id) == [fetched.id])
		_ = try await store.importMigration(first)
		var rows = try store.loadLedger().transactions
		let work = try #require(try store.loadLedger().categories.first { $0.name == "Work" })
		#expect(rows.count == 2)
		#expect(Set(rows.map(\.comment)) == ["Tax 2026", "Lunch"])
		#expect(rows.allSatisfy { $0.isChecked && $0.categoryID == work.id && $0.categorizedBy == .manual && $0.amountMinor == -50_000 })
		let second = try plan()
		#expect(second.transactions.isEmpty && second.updatedTransactions.isEmpty && second.isEmpty)

		for i in rows.indices {
			rows[i].comment = nil
			rows[i].isChecked = false
			rows[i].categoryID = nil
			rows[i].categorizedBy = .none
		}
		try store.save(rows)
		// The bank then takes the migrated row over with an ID of its own, so the migration no longer finds it by its ID.
		var kiosk = row(3, -50_000, "Kiosk", "Aufenthalt")
		kiosk.sourceID = id.map { _ in "bank-8" }
		_ = try store.merge(refresh([kiosk]), into: giro.id)
		_ = try await store.importMigration(plan())
		let after = try store.loadLedger().transactions
		#expect(after.count == 2)
		#expect(after.allSatisfy { $0.comment == nil && !$0.isChecked && $0.categoryID == nil })
	}

	@Test("A complete export keeps the fields that an import gave, and a file without the key counts the rows as v40 does")
	func importedFieldsInExport() throws {
		var linked = row(1, -100, "Linked", "")
		linked.isFetched = true
		linked.importedFields = [.comment, .category]
		var fetched = row(2, -200, "Fetched", "")
		fetched.isFetched = true
		var manual = row(3, -300, "Manual", "")
		manual.isManual = true
		var migrated = row(4, -400, "Migrated", "")
		migrated.sourceID = "moneymoney:4"
		migrated.importedFields = .comment
		let file = row(5, -500, "File", "")
		// A row with the ID of its bank, in an account that a migration reached and in one that none did.
		var takenOver = row(6, -600, "Taken over", "")
		takenOver.isFetched = true
		takenOver.sourceID = "bank-6"
		var unreached = takenOver
		unreached.id = UUID()
		unreached.accountID = savings.id
		let json = try AllData(accounts: [giro, savings], transactions: [linked, fetched, manual, migrated, file, takenOver, unreached]).json()
		#expect(try AllData(json: json).transactions.map(\.importedFields) == [[.comment, .category], [], [], .comment, [], [], []])
		var object = try #require(try JSONSerialization.jsonObject(with: json) as? [String: Any])
		let entries = try #require(object["transactions"] as? [[String: Any]])
		object["transactions"] = entries.map { $0.filter { $0.key != "importedFields" } }
		let old = try AllData(json: JSONSerialization.data(withJSONObject: object))
		#expect(old.transactions.map(\.importedFields) == [[], [], [], .all, .all, .all, []])
	}
}

extension SchemaTests {
	@Test("v40 counts the fields of every row that an import can have brought as taken, and leaves rows of a refresh and of the user open")
	func importedFieldsMigration() throws {
		let queue = try DatabaseQueue()
		defer { try? queue.close() }
		try Schema.migrator.migrate(queue, upTo: "v39")
		let bank = Account(position: 0, name: "Bank", kind: .giro, source: .bank)
		let reached = Account(position: 1, name: "Reached", kind: .giro, source: .bank)
		let migrated = Account(position: 2, name: "Migrated", kind: .giro, source: .migrated, sourceID: "A1")
		let rows: [(name: String, account: Account, id: String?, file: String?, fetched: Bool, manual: Bool, taken: Bool)] = [
			("fetched", bank, nil, nil, true, false, false),
			("fetched with ID", bank, "bank-1", nil, true, false, false),
			("manual", bank, nil, nil, false, true, false),
			("file", bank, nil, "file:1", true, false, true),
			("old file", bank, nil, nil, false, false, true),
			("linked", reached, "moneymoney:1", nil, true, false, true),
			("booked", reached, "moneymoney-booked:2", nil, true, false, true),
			("taken over", reached, "bank-2", nil, true, false, true),
			("new", reached, nil, nil, true, false, false),
			("taken over later", migrated, "bank-3", nil, true, false, true),
		]
		try queue.write { db in
			for a in [bank, reached, migrated] { try a.insertOld(db) }
			for r in rows {
				try Transaction(accountID: r.account.id, bookingDate: Day(year: 2026, month: 11, day: 3), amountMinor: -100, name: r.name,
					isFetched: r.fetched, sourceID: r.id, fileIdentity: r.file, isManual: r.manual).insertOld(db)
			}
		}
		try Schema.migrator.migrate(queue)
		let after = try Store(queue: queue).loadLedger().transactions
		#expect(Set(after.filter { $0.importedFields == .all }.map(\.name)) == Set(rows.filter(\.taken).map(\.name)))
		#expect(Set(after.filter { $0.importedFields == [] }.map(\.name)) == Set(rows.filter { !$0.taken }.map(\.name)))
	}
}
