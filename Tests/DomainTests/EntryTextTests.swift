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

	/// The rows of an entry without details whose text has SEPA tags (issue #702): a refresh reads the purpose and the
	/// reference out of the tags, and a file has the text as the booking text alone.
	static let taggedText = "EREF+RE-2026-7 MREF+M-1 SVWZ+Miete November"
	func taggedBank(_ minor: Int64 = -30_000, pending: Bool = false) -> Transaction {
		entry("Miete November", text: Self.taggedText, minor, pending: pending, e2e: "RE-2026-7")
	}
	func taggedFile(_ minor: Int64 = -30_000, pending: Bool = false) -> Transaction { entry("", text: Self.taggedText, minor, pending: pending) }

	@Test("An entry whose text has SEPA tags is one row in either order, and a second refresh and a second import change nothing",
		arguments: [false, true], [false, true])
	func taggedTextFromBothSources(fileFirst: Bool, pending: Bool) {
		func bank() -> Delivery { refresh([taggedBank(pending: pending)]) }
		func file() -> Delivery { .file([taggedFile(pending: pending)]) }
		let first = history(after: [fileFirst ? file() : bank()])
		var rows = history(first, after: [fileFirst ? bank() : file()])
		#expect(rows.map(\.id) == first.map(\.id))
		#expect(rows.map(\.amountMinor) == [-30_000])
		for round in 1...2 {
			expectNoChange(bank(), stored: rows, "refresh \(round)")
			rows = history(rows, after: [bank()])
			expectNoChange(file(), stored: rows, "import \(round)")
			rows = history(rows, after: [file()])
		}
		#expect(rows.map(\.id) == first.map(\.id))
	}

	@Test("A row of an earlier version whose text has SEPA tags takes the row of the other source, also next to a pending transaction", arguments: [false, true])
	func taggedTextOfEarlierVersion(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		// Versions before the file identity stored a row of a file without one.
		#expect(merge(refresh([taggedBank()] + others), stored: [taggedFile()] + others).added.isEmpty)
		#expect(merge(.file([taggedFile()]), stored: [stored(taggedBank())] + others).added.isEmpty)
	}

	@Test("The tags give the purpose and the reference as a refresh reads them", arguments: [
		("SVWZ+Abschlag  Strom EREF+NOTPROVIDED", "Abschlag Strom", nil), ("EREF+RE-2026-8", "RE-2026-8", "RE-2026-8"), ("EREF+RE-9 SVWZ+", "RE-9", "RE-9"),
		("KREF+K-7 SVWZ+Rechnung 1001 IBAN+DE02120300000000202051", "Rechnung 1001", nil), ("EREF+A SVWZ+Kunde 7 EREF+B SVWZ+Kunde 8", "Kunde 7", "A"),
		("Gutschrift SVWZ+M\u{fc}ller\n Posten 3", "M\u{fc}ller Posten 3", nil), ("SVWZ+1+1 gratis", "1+1 gratis", nil),
		// Java trims no space that does not break, so the reference stays.
		("EREF+\u{a0}NOTPROVIDED SVWZ+Strom", "Strom", "\u{a0}NOTPROVIDED"), ("EREF+\u{a0} SVWZ+Wasser", "Wasser", "\u{a0}"),
	] as [(String, String, String?)])
	func tagsOfText(text: String, purpose: String, reference: String?) {
		let bank = entry(purpose, text: text, e2e: reference), file = entry("", text: text)
		#expect(merge(.file([file]), stored: [stored(bank)]).added.isEmpty)
		#expect(merge(refresh([bank]), stored: [file]).added.isEmpty)
	}

	@Test("An entry whose text has SEPA tags takes the comment, the checkmark, and the category of the file once", arguments: [false, true])
	func taggedTextTakesImportedFields(pending: Bool) {
		let work = UUID()
		var file = taggedFile(pending: pending)
		file.comment = "Tax 2026"
		file.isChecked = true
		file.categoryID = work
		file.categorizedBy = .manual
		var rows = history(after: [refresh([taggedBank(pending: pending)]), .file([file])])
		#expect(rows.map(\.comment) == ["Tax 2026"] && rows.map(\.isChecked) == [true] && rows.map(\.categoryID) == [work])
		rows[0].comment = nil
		rows[0].isChecked = false
		rows[0].categoryID = nil
		rows[0].categorizedBy = .none
		#expect(history(rows, after: [.file([file])]) == rows)
	}

	@Test("Two bookings of one day and amount stay apart when the tags of the text do not say what the other row has", arguments: [false, true])
	func taggedTextStaysApart(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let bank = taggedBank(), file = taggedFile()
		let text = Self.taggedText, iban = "DE02120300000000202051"
		let pairs: [(String, Transaction, Transaction)] = [
			("another purpose", entry("Miete Dezember", text: text, e2e: "RE-2026-7"), file),
			("a purpose that holds more", entry("Miete November Garage", text: text, e2e: "RE-2026-7"), file),
			("another reference", entry("Miete November", text: text, e2e: "RE-2026-8"), file),
			("no reference", entry("Miete November", text: text), file),
			("the purpose of the tags below another text", entry("Miete November", text: "Gutschrift", e2e: "RE-2026-7"), file),
			("a text with another purpose in the file", bank, entry("", text: "EREF+RE-2026-7 MREF+M-1 SVWZ+Miete Dezember")),
			("a text with another mandate in the file", bank, entry("", text: "EREF+RE-2026-7 MREF+M-2 SVWZ+Miete November")),
			("a text without tags in the file", bank, entry("", text: "Miete November")),
			("no text in the file", bank, entry("", text: nil)),
			("a real purpose in the file", bank, entry("Miete Dezember", text: text)),
			("a name in the file", bank, entry("", text: text, name: "Vermieter A")),
			("a name at the bank", entry("Miete November", text: text, name: "Vermieter A", e2e: "RE-2026-7"), file),
			("an IBAN in the file", bank, entry("", text: text, iban: iban)),
			("an IBAN at the bank", entry("Miete November", text: text, iban: iban, e2e: "RE-2026-7"), file),
			("a reference in the file", bank, entry("", text: text, e2e: "RE-2026-7")),
			("another day", bank, entry("", text: text, day: 13)),
			("another amount", bank, taggedFile(-30_001)),
		]
		for (name, bank, file) in pairs {
			#expect(merge(.file([file]), stored: [stored(bank)] + others).added.map(\.id) == [file.id], "file after refresh: \(name)")
			#expect(merge(refresh([bank] + others), stored: [file] + others).added.map(\.id) == [bank.id], "refresh after file: \(name)")
		}
	}

	@Test("Equal entries whose text has SEPA tags are all real, so each one of a file takes one of the bank", arguments: [1, 2, 3], [1, 2, 3])
	func equalTaggedEntriesCount(inFile: Int, atBank: Int) {
		func bank() -> Delivery { refresh((0..<atBank).map { _ in taggedBank() }) }
		func file() -> Delivery { .file((0..<inFile).map { _ in taggedFile() }) }
		for order in [[file(), bank()], [bank(), file()]] {
			let rows = history(after: order)
			#expect(rows.count == max(inFile, atBank))
			expectNoChange(bank(), stored: rows, "second refresh")
			expectNoChange(file(), stored: rows, "second import")
		}
	}

	@Test("A deleted entry whose text has SEPA tags keeps out one row of the other source, and only with evidence", arguments: [false, true])
	func deletedTaggedText(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let bank = taggedBank(), file = taggedFile()
		let ofBank = deleted(refresh([bank]))
		#expect(merge(.file([file]), stored: others, deleted: ofBank).added.isEmpty)
		#expect(merge(.file([file, taggedFile()]), stored: others, deleted: ofBank).added.count == 1)
		#expect(merge(.file([entry("", text: "EREF+RE-2026-7 SVWZ+Miete Dezember")]), stored: others, deleted: ofBank).added.count == 1)
		#expect(merge(.file([entry("", text: "EREF+RE-2026-8 SVWZ+Miete November")]), stored: others, deleted: ofBank).added.count == 1)
		// The bank had brought the row first, so the record has the purpose and the reference.
		let ofBoth = history(after: [refresh([bank]), .file([file])]).map { DeletedTransaction($0, deletedAt: now) }
		#expect(ofBoth.count == 1)
		#expect(merge(refresh([bank] + others), stored: others, deleted: ofBoth).added.isEmpty)
		#expect(merge(refresh([bank, taggedBank()] + others), stored: others, deleted: ofBoth).added.count == 1)
		#expect(merge(.file([file]), stored: others, deleted: ofBoth).added.isEmpty)
		// A row that only a file brought keeps no text, so nothing shows that the booking of the bank is the same one.
		#expect(merge(refresh([bank] + others), stored: others, deleted: deleted(.file([file]))).added.count == 1)
		#expect(merge(refresh([bank] + others), stored: others, deleted: deleted(.file([entry("", text: "Entgelt")]))).added.count == 1)
	}

	@Test("A deleted row without a purpose hides no booking with a purpose of its own, also when a refresh had delivered the row", arguments: [false, true])
	func deletedRowHidesNoTaggedBooking(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let fee = history(after: [.file([entry("", text: "Entgelt")]), refresh([entry("Entgelt", text: "Entgelt")])]).map { DeletedTransaction($0, deletedAt: now) }
		#expect(fee.count == 1 && fee[0].wasFetched)
		var rent = entry("Miete November", text: "SVWZ+Miete November")
		#expect(merge(.file([rent]), stored: others, deleted: fee).added.map(\.id) == [rent.id])
		rent.id = UUID()
		#expect(merge(refresh([rent] + others), stored: others, deleted: fee).added.map(\.id) == [rent.id])
	}

	@Test("Next to a deleted booking, another one of the same day and amount stays visible in every refresh", arguments: [false, true])
	func otherBookingNextToDeletedOne(otherFirst: Bool) {
		let a = taggedBank(), b = entry("Strom November", text: "EREF+RE-2 SVWZ+Strom November", e2e: "RE-2")
		func bank() -> Delivery { refresh(otherFirst ? [fresh(b, text: b.bookingText), fresh(a, text: a.bookingText)] : [fresh(a, text: a.bookingText), fresh(b, text: b.bookingText)]) }
		var rows = history(after: [.file([taggedFile()]), refresh([a])])
		var records: [DeletedTransaction] = []
		// The first refresh brings the deleted booking back once, because its record of the file has no text. The user deletes it again.
		for _ in 0..<2 {
			records += rows.filter { $0.purpose != b.purpose }.map { DeletedTransaction($0, deletedAt: now) }
			rows.removeAll { $0.purpose != b.purpose }
			rows = history(rows, after: merge(bank(), stored: rows, deleted: records))
			#expect(rows.contains { $0.purpose == b.purpose })
		}
		#expect(rows.map(\.purpose) == [b.purpose])
	}

	private func fresh(_ t: Transaction, text: String?) -> Transaction {
		var t = fresh(t)
		t.bookingText = text
		return t
	}

	@Test("A deleted row without a reference keeps out no row whose text has more than its purpose", arguments: [false, true])
	func deletedPurposeWithoutReference(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let record = deleted(refresh([entry("Miete November", text: "MREF+A SVWZ+Miete November")]))
		#expect(merge(.file([entry("", text: "MREF+B SVWZ+Miete November")]), stored: others, deleted: record).added.count == 1)
		#expect(merge(.file([entry("", text: "Miete November")]), stored: others, deleted: record).added.isEmpty)
	}
}
