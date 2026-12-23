import Domain
import Foundation
import Import
import Testing
@testable import Storage

extension MergeTests {
	@Test("Gate 3: persisted file identity survives bank fields booking deletion and re-import", arguments: [false, true], [false, true])
	func pendingFileIdentityStored(booked: Bool, reference: Bool) throws {
		let store = try makeStore()
		defer { try? FileManager.default.removeItem(at: folder.root) }
		let date = Day(year: 2026, month: 12, day: 1)
		let now = Day(year: 2026, month: 11, day: 20).date()
		let file = Transaction(accountID: giro.id, bookingDate: date, amountMinor: -80_000, name: "Vermieter A", purpose: "Miete Dezember",
			counterpartyIBAN: "DE02120300000000202051", endToEndReference: reference ? "RENT-A" : nil, isPending: true)
		_ = try store.merge(.file([file]), into: giro.id, now: now)
		let bank = Transaction(accountID: giro.id, bookingDate: date, amountMinor: -80_000, name: "Vermieter A", purpose: "BANK",
			counterpartyIBAN: "DE02120300000000202051", isPending: true)
		_ = try store.merge(refresh([bank]), into: giro.id, now: now)
		if booked {
			var booking = bank
			booking.isPending = false
			booking.purpose = "BOOKED BANK"
			_ = try store.merge(refresh([booking]), into: giro.id, now: now)
		}
		let rows = try store.loadLedger().transactions(ofAccount: giro.id)
		#expect(rows.map(\.id) == [file.id])
		#expect(rows.map(\.endToEndReference) == [reference ? "RENT-A" : nil])
		#expect(rows.map(\.isPending) == [!booked])
		let identity = "file:1:8:202612016:-800003:EUR13:mietedezember27:iban:DE021203000000002020510:" + (reference ? "6:RENT-A" : "0:")
		#expect(rows.map(\.fileIdentity) == [identity])
		let liveRepeat = try store.merge(.file([file]), into: giro.id, now: now)
		#expect(liveRepeat.skipped == 1 && liveRepeat.added == [])
		try store.deleteTransactions([file.id])
		#expect(try store.deletedTransactions().map(\.fileIdentity) == [identity])
		#expect(try store.deletedTransactions().map(\.endToEndReference) == [reference ? "RENT-A" : nil])
		let repeatResult = try store.merge(.file([file]), into: giro.id, now: now)
		#expect(repeatResult.skipped == 1)
		#expect(repeatResult.added == [])
		#expect(try store.loadLedger().transactions(ofAccount: giro.id) == [])
	}
	/// The fetched pending row of -500,00 € with the comment "Trip", and the made-up booking of an import two days later.
	func pendingHotel(in store: Store) throws -> Transaction {
		let pending = Transaction(accountID: giro.id, bookingDate: Day(year: 2025, month: 12, day: 20), amountMinor: -50_000, name: "Hotel Beispiel",
			purpose: "Reservierung", comment: "Trip", isPending: true, isNew: true, isFetched: true)
		try store.save(transactions: [pending])
		return pending
	}

	@Test("The booking of a file stores both comments and its category, the ledger of the app matches the database, and a second import changes nothing")
	func importedBookingFieldsStored() async throws {
		let store = try makeStore()
		defer { try? FileManager.default.removeItem(at: folder.root) }
		let work = Domain.Category(position: 0, name: "Work")
		try store.save(categories: [work])
		let pending = try pendingHotel(in: store)
		var ledger = try store.loadLedger()
		let now = Day(year: 2025, month: 12, day: 23).date()
		for _ in 1...2 {
			let booking = Transaction(accountID: giro.id, bookingDate: Day(year: 2025, month: 12, day: 22), amountMinor: -50_000, name: "Hotel Beispiel",
				purpose: "Aufenthalt", comment: "Tax 2026")
			ledger.apply(try await store.mergeFile([booking], categories: [booking.id: "Work"], creatingCategories: false, into: giro.id, now: now).reconciliation)
			let loaded = try store.loadLedger().transactions(ofAccount: giro.id)
			#expect(loaded == ledger.transactions(ofAccount: giro.id))
			#expect(loaded.map(\.id) == [pending.id])
			#expect(loaded.map(\.isPending) == [false])
			#expect(loaded.map(\.comment) == ["Trip\nTax 2026"])
			#expect(loaded.map(\.categoryID) == [work.id])
		}
	}

	@Test("The booking of a migration stores both comments and its checkmark, and a second run changes nothing")
	func migratedBookingFieldsStored() async throws {
		let store = try makeStore()
		defer { try? FileManager.default.removeItem(at: folder.root) }
		var bank = giro
		bank.sourceID = "A1"
		try store.save(bank)
		let pending = try pendingHotel(in: store)
		func plist(_ object: Any) throws -> Data { try PropertyListSerialization.data(fromPropertyList: object, format: .binary, options: 0) }
		for _ in 1...2 {
			let plan = try MoneyMoneyMigration().plan(
				accounts: plist([["uuid": "A1", "name": "Giro", "type": "Giro account", "balance": [[-500.0, "EUR"]]]]),
				categories: plist([[String: String]]()),
				transactions: plist(["transactions": [["id": 7, "accountUuid": "A1", "bookingDate": Day(year: 2025, month: 12, day: 22).date(), "amount": -500.0,
					"name": "Hotel Beispiel", "purpose": "Aufenthalt", "comment": "Tax 2026", "checkmark": true, "booked": true]]]), into: store.loadLedger())
			_ = try await store.importMigration(plan)
			let loaded = try store.loadLedger().transactions(ofAccount: giro.id)
			#expect(loaded.map(\.id) == [pending.id])
			#expect(loaded.map(\.isPending) == [false])
			#expect(loaded.map(\.comment) == ["Trip\nTax 2026"])
			#expect(loaded.map(\.isChecked) == [true])
			#expect(loaded.map(\.isNew) == [false])
		}
	}
}
