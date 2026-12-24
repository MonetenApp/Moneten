import Domain
import Foundation
import Testing

/// "Do not store a transaction twice" for an entry without transaction details (issue #698): a refresh has the text of the
/// entry as the booking text and as the purpose, and a file has it as the booking text alone.
extension ReconcileTests {
	func entry(_ purpose: String, text: String? = "Sammelauftrag", _ minor: Int64 = -30_000, day d: Int = 14, name: String = "", pending: Bool = false,
		iban: String? = nil, e2e: String? = nil) -> Transaction {
		var t = row(d, minor, name, purpose, pending: pending, iban: iban, e2e: e2e)
		t.bookingText = text
		return t
	}

	/// The history after each delivery, from an empty one or from `stored`.
	func history(_ stored: [Transaction] = [], after deliveries: [Delivery]) -> [Transaction] {
		deliveries.reduce(stored) { history($0, after: merge($1, stored: $0)) }
	}

	/// A pending row makes the merge take the path that weighs all candidates together, and not the one for booked rows alone.
	var otherPending: Transaction { stored(row(13, -999, "Kiosk Beispiel", "Zeitung", pending: true)) }

	func expectNoChange(_ delivery: Delivery, stored: [Transaction], _ comment: Comment, sourceLocation: SourceLocation = #_sourceLocation) {
		let r = merge(delivery, stored: stored)
		#expect(r.added.isEmpty && r.booked.isEmpty && r.updated.isEmpty && r.marked.isEmpty && r.dropped.isEmpty, comment, sourceLocation: sourceLocation)
	}

	@Test("An entry without details from a file and from the bank is one row in either order, and a second refresh and a second import change nothing",
		arguments: [false, true], [false, true])
	func entryTextFromBothSources(fileFirst: Bool, pending: Bool) {
		func bank() -> Delivery { refresh([entry("Sammelauftrag", pending: pending)]) }
		func file() -> Delivery { .file([entry("", pending: pending)]) }
		let first = history(after: [fileFirst ? file() : bank()])
		var rows = history(first, after: [fileFirst ? bank() : file()])
		#expect(rows.map(\.id) == first.map(\.id))
		#expect(rows.map(\.amountMinor) == [-30_000])
		#expect(rows.map(\.isPending) == [pending])
		for round in 1...2 {
			expectNoChange(bank(), stored: rows, "refresh \(round)")
			rows = history(rows, after: [bank()])
			expectNoChange(file(), stored: rows, "import \(round)")
			rows = history(rows, after: [file()])
		}
		#expect(rows.map(\.id) == first.map(\.id))
	}

	@Test("An entry without details that the bank brought first takes the comment, the checkmark, and the category of the file once", arguments: [false, true])
	func entryTextTakesImportedFields(pending: Bool) {
		let work = UUID()
		var file = entry("", pending: pending)
		file.comment = "Tax 2026"
		file.isChecked = true
		file.categoryID = work
		file.categorizedBy = .manual
		let bank = history(after: [refresh([entry("Sammelauftrag", pending: pending)])])
		var rows = history(bank, after: [.file([file])])
		#expect(rows.map(\.id) == bank.map(\.id))
		#expect(rows.map(\.comment) == ["Tax 2026"] && rows.map(\.isChecked) == [true] && rows.map(\.categoryID) == [work])
		rows[0].comment = nil
		rows[0].isChecked = false
		rows[0].categoryID = nil
		rows[0].categorizedBy = .none
		#expect(history(rows, after: [.file([file])]) == rows)
	}

	@Test("An entry without details is one row next to a pending transaction, with other case and spacing, and after an edit of the purpose")
	func entryTextVariants() {
		let bank = stored(entry("SAMMELAUFTRAG  3 Posten", text: "SAMMELAUFTRAG 3 Posten"))
		let file = entry("", text: "Sammelauftrag\n3 Posten")
		#expect(merge(.file([file]), stored: [bank, otherPending]).added.isEmpty)
		#expect(merge(refresh([bank, otherPending]), stored: [file, otherPending]).added.isEmpty)
		var edited = bank
		edited.edit(OriginalValues(bookingDate: bank.bookingDate, valueDate: nil, amountMinor: bank.amountMinor, name: "Hausverwaltung", purpose: "Miete"))
		expectNoChange(.file([file]), stored: [edited], "the values of the source count")
	}

	@Test("Two bookings of one day and amount stay apart when one has a real purpose, another booking text, a counterparty, or a reference",
		arguments: [false, true])
	func entryTextStaysApart(withPending: Bool) {
		let bank = entry("Sammelauftrag"), file = entry("")
		let iban = "DE02120300000000202051"
		let pairs: [(String, Transaction, Transaction)] = [
			("a real purpose in the file", bank, entry("Miete November")),
			("a real purpose at the bank", entry("Miete November"), file),
			("a purpose that holds more than the text", entry("Sammelauftrag November"), file),
			("another text", bank, entry("", text: "Entgelt")),
			("no text in the file", bank, entry("", text: nil)),
			("an empty text in the file", bank, entry("", text: "")),
			("no text at the bank", entry("Sammelauftrag", text: nil), file),
			("a name in the file", bank, entry("", name: "Vermieter A")),
			("a name at the bank", entry("Sammelauftrag", name: "Vermieter A"), file),
			("an IBAN in the file", bank, entry("", iban: iban)),
			("an IBAN at the bank", entry("Sammelauftrag", iban: iban), file),
			("a reference in the file", bank, entry("", e2e: "RE-1")),
			("a reference at the bank", entry("Sammelauftrag", e2e: "RE-1"), file),
			("another day", bank, entry("", day: 13)),
			("another amount", bank, entry("", -30_001)),
		]
		let others = withPending ? [otherPending] : []
		for (name, bank, file) in pairs {
			#expect(merge(.file([file]), stored: [stored(bank)] + others).added.map(\.id) == [file.id], "file after refresh: \(name)")
			#expect(merge(refresh([bank] + others), stored: [file] + others).added.map(\.id) == [bank.id], "refresh after file: \(name)")
		}
		var dollars = file
		dollars.currency = "USD"
		#expect(merge(.file([dollars]), stored: [stored(bank)] + others).added.count == 1)
	}

	@Test("Equal entries without details are all real, so each one of a file takes one of the bank", arguments: [1, 2, 3], [1, 2, 3])
	func equalEntriesCount(inFile: Int, atBank: Int) {
		func bank() -> Delivery { refresh((0..<atBank).map { _ in entry("Sammelauftrag") }) }
		func file() -> Delivery { .file((0..<inFile).map { _ in entry("") }) }
		for order in [[file(), bank()], [bank(), file()]] {
			let rows = history(after: order)
			#expect(rows.count == max(inFile, atBank))
			expectNoChange(bank(), stored: rows, "second refresh")
			expectNoChange(file(), stored: rows, "second import")
		}
	}

	@Test("An entry without details takes the row of its own text, and leaves the one of a payment without a purpose to that payment", arguments: [false, true])
	func entryTextBeforeMissingCounterparty(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		// A file may lack the IBAN of a payment, so it fits the entry without details as well.
		let payment = stored(entry("", name: "Vermieter A", iban: "DE02120300000000202051")), collective = stored(entry("Sammelauftrag"))
		let file = [entry(""), entry("", name: "Vermieter A")]
		for delivered in [file, file.reversed()] {
			for known in [[payment, collective], [collective, payment]] {
				let r = merge(.file(delivered), stored: known + others)
				#expect(r.added.isEmpty)
				#expect(r.skipped == 2)
			}
		}
	}

	/// The record of a row that `delivery` brought and the user deleted.
	func deleted(_ delivery: Delivery) -> [DeletedTransaction] {
		history(after: [delivery]).map { DeletedTransaction($0, deletedAt: now) }
	}

	@Test("A deleted entry without details stays deleted for the other source, and keeps out one row", arguments: [false, true])
	func deletedEntryText(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let bank = entry("Sammelauftrag"), file = entry("")
		let ofBank = deleted(refresh([bank])), ofFile = deleted(.file([file]))
		#expect(merge(.file([file]), stored: others, deleted: ofBank).added.isEmpty)
		#expect(merge(.file([entry("", text: "Entgelt")]), stored: others, deleted: ofBank).added.count == 1)
		#expect(merge(refresh([bank] + others), stored: others, deleted: ofFile).added.isEmpty)
		#expect(merge(refresh([bank, entry("Sammelauftrag")] + others), stored: others, deleted: ofFile).added.count == 1)
		#expect(merge(refresh([entry("Miete November")] + others), stored: others, deleted: ofFile).added.count == 1)
		// The file and the bank both brought the row before the user deleted it.
		let ofBoth = history(after: [.file([file]), refresh([bank])]).map { DeletedTransaction($0, deletedAt: now) }
		#expect(ofBoth.count == 1)
		#expect(merge(refresh([bank] + others), stored: others, deleted: ofBoth).added.isEmpty)
		#expect(merge(.file([file]), stored: others, deleted: ofBoth).added.isEmpty)
	}

	@Test("A deleted row without a purpose keeps out no booking that nothing connects with it", arguments: [false, true])
	func deletedRowWithoutPurpose(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let fee = entry("Entgelt", text: "Entgelt", -500)
		var withID = fee
		withID.sourceID = "tx-1"
		let iban = "DE02120300000000202051"
		let cases: [(String, [DeletedTransaction], Transaction)] = [
			("an imported row with a name", deleted(.file([entry("", text: "Kartenzahlung", -500, name: "Shop A")])), fee),
			("an imported row with a name and no booking text", deleted(.file([entry("", text: nil, -500, name: "Shop A")])), fee),
			("an imported row with an IBAN", deleted(.file([entry("", -500, iban: iban)])), fee),
			("an imported row with a reference", deleted(.file([entry("", -500, e2e: "RE-1")])), fee),
			("a row of the bank", deleted(refresh([entry("", text: "Kartenzahlung", -500, name: "Shop A")])), fee),
			("a row of the bank with its ID", deleted(.file([entry("", -500)])), withID),
		]
		for (name, records, booking) in cases {
			let r = merge(refresh([booking] + others), stored: others, deleted: records)
			#expect(records.count == 1 && r.added.map(\.amountMinor) == [-500], "\(name)")
		}
	}
}
