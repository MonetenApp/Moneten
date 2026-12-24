import Domain
import Foundation
import Testing

/// "Do not store a transaction twice" for a booking with an end-to-end reference and no purpose (issue #705): a refresh has the
/// reference as the purpose. A CAMT file leaves the purpose empty, and an MT940 file keeps the whole text with its SEPA tags.
extension ReconcileTests {
	static let reference = "RE-2026-7"
	static let iban = "DE02120300000000202051"
	/// The purpose of the row in a CAMT file and in an MT940 file.
	static let filePurposes = ["", "EREF+RE-2026-7 MREF+M-1 CRED+DE98ZZZ09999999999"]

	func paid(_ purpose: String = "RE-2026-7", _ minor: Int64 = -30_000, day d: Int = 14, name: String = "Stadtwerke Musterstadt", pending: Bool = false,
		iban: String? = ReconcileTests.iban, e2e: String? = ReconcileTests.reference, mandate: String? = nil) -> Transaction {
		var t = entry(purpose, text: nil, minor, day: d, name: name, pending: pending, iban: iban, e2e: e2e)
		t.mandateReference = mandate
		return t
	}

	@Test("A booking with a reference and no purpose is one row in either order, and a second refresh and a second import change nothing",
		arguments: [false, true], [false, true])
	func referenceAloneFromBothSources(fileFirst: Bool, pending: Bool) {
		for purpose in Self.filePurposes {
			func bank() -> Delivery { refresh([paid(pending: pending)]) }
			func file() -> Delivery { .file([paid(purpose, pending: pending)]) }
			let first = history(after: [fileFirst ? file() : bank()])
			var rows = history(first, after: [fileFirst ? bank() : file()])
			#expect(rows.map(\.id) == first.map(\.id))
			#expect(rows.map(\.amountMinor) == [-30_000])
			#expect(rows.map(\.purpose) == first.map(\.purpose))
			for round in 1...2 {
				expectNoChange(bank(), stored: rows, "refresh \(round)")
				rows = history(rows, after: [bank()])
				expectNoChange(file(), stored: rows, "import \(round)")
				rows = history(rows, after: [file()])
			}
			#expect(rows.map(\.id) == first.map(\.id))
		}
	}

	@Test("A row of an earlier version with a reference and no purpose takes the row of the other source, also next to a pending transaction", arguments: [false, true])
	func referenceAloneOfEarlierVersion(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		for purpose in Self.filePurposes {
			// Versions before the file identity stored a row of a file without one.
			#expect(merge(refresh([paid()] + others), stored: [paid(purpose)] + others).added.isEmpty)
			#expect(merge(.file([paid(purpose)]), stored: [stored(paid())] + others).added.isEmpty)
		}
	}

	@Test("A reference with other spacing in the purpose, a name or an IBAN that one source lacks, and a name that MT940 cuts keep a booking one row",
		arguments: [false, true])
	func referenceAloneVariants(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let pairs: [(String, Transaction, Transaction)] = [
			("other spacing and case", paid("re 2026 7", e2e: "RE 2026 7"), paid("", e2e: "RE 2026 7")),
			("no IBAN in the file", paid(), paid("", iban: nil)),
			("no IBAN at the bank", paid(iban: nil), paid("")),
			("no name on both sides", paid(name: "", iban: nil), paid("", name: "", iban: nil)),
			("a name that is cut inside a word", paid(name: "Stadtwerke Musterstadt Vers", iban: nil), paid("", name: "Stadtwerke Musterstadt Versorgung GmbH", iban: nil)),
			("a cut name of the row with the IBAN", paid(name: "Stadtwerke Musterstadt Vers"), paid("", name: "Stadtwerke Musterstadt Versorgung GmbH", iban: nil)),
			("a name that is cut at a space", paid(name: "Stadtwerke Musterstadt Ost", iban: nil), paid("", name: "Stadtwerke Musterstadt Ost GmbH", iban: nil)),
			("a name with other case, spaces, and umlauts", paid(name: "MÜLLER GMBH", iban: nil), paid("", name: "Mueller  GmbH", iban: nil)),
			("one mandate with other spacing", paid(mandate: "MANDAT 7"), paid("", mandate: "Mandat7")),
			("a mandate that one source lacks", paid(mandate: "Mandat-A"), paid("")),
			("another name of the same IBAN", paid(name: "SWM"), paid("")),
			("a text before the tags", paid(), paid("Abschlag EREF+RE-2026-7")),
			("a reference that a line end cuts", paid(), paid("EREF+RE-20 26-7 KREF+K-7")),
		]
		for (name, bank, file) in pairs {
			#expect(merge(.file([file]), stored: [stored(bank)] + others).added.isEmpty, "file after refresh: \(name)")
			#expect(merge(refresh([bank] + others), stored: [file] + others).added.isEmpty, "refresh after file: \(name)")
		}
	}

	@Test("A pending booking with a reference and no purpose is one row with its booked version from the other source", arguments: ReconcileTests.filePurposes)
	func referenceAloneGetsBooked(purpose: String) {
		#expect(history(after: [.file([paid(purpose, pending: true)]), refresh([paid()])]).map(\.isPending) == [false])
		#expect(history(after: [refresh([paid(pending: true)]), .file([paid(purpose)])]).map(\.isPending) == [false])
		// A pending repeat of a booked row.
		#expect(history(after: [.file([paid(purpose)]), refresh([paid(pending: true)])]).map(\.isPending) == [false])
		#expect(history(after: [refresh([paid()]), .file([paid(purpose, pending: true)])]).map(\.isPending) == [false])
	}

	@Test("A booking with a reference and no purpose takes the comment, the checkmark, and the category of the file once", arguments: [false, true])
	func referenceAloneTakesImportedFields(pending: Bool) {
		let work = UUID()
		for purpose in Self.filePurposes {
			var file = paid(purpose, pending: pending)
			file.comment = "Tax 2026"
			file.isChecked = true
			file.categoryID = work
			file.categorizedBy = .manual
			var rows = history(after: [refresh([paid(pending: pending)]), .file([file])])
			#expect(rows.map(\.comment) == ["Tax 2026"])
			#expect(rows.map(\.isChecked) == [true])
			#expect(rows.map(\.categoryID) == [work])
			rows[0].comment = nil
			rows[0].isChecked = false
			rows[0].categoryID = nil
			rows[0].categorizedBy = .none
			#expect(history(rows, after: [.file([file])]) == rows)
		}
	}

	@Test("Two bookings of one day and amount stay apart when a purpose, the reference, or the counterparty differs", arguments: [false, true])
	func referenceAloneStaysApart(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let bank = paid(), file = paid("")
		let pairs: [(String, Transaction, Transaction)] = [
			("a real purpose at the bank", paid("Miete November"), file),
			("a purpose that holds more than the reference", paid("RE-2026-7 Miete"), file),
			("a real purpose in the file", bank, paid("Miete November")),
			("a purpose in the tags of the file", bank, paid("EREF+RE-2026-7 SVWZ+Miete November")),
			("a real purpose at the bank and the tags in the file", paid("Miete November"), paid("EREF+RE-2026-7 MREF+M-1")),
			("another reference", paid("RE-2026-8", e2e: "RE-2026-8"), file),
			("another reference in the tags", bank, paid("EREF+RE-2026-8", e2e: "RE-2026-8")),
			("the purpose of the bank is another reference", paid("RE-2026-8"), file),
			("no reference in the file", bank, paid("", e2e: nil)),
			("no reference at the bank", paid(e2e: nil), file),
			("a placeholder in the file", bank, paid("", e2e: "NOTPROVIDED")),
			("an empty reference in the file", bank, paid("", e2e: "")),
			("another IBAN", paid(iban: "DE89370400440532013000"), file),
			("another name without an IBAN", paid(name: "Vermieter A", iban: nil), file),
			("a short name that starts a longer one", paid(name: "Nord", iban: nil), paid("", name: "Nordlicht GmbH", iban: nil)),
			("a short name of a whole word", paid(name: "DB"), paid("", name: "DB Vertrieb GmbH", iban: nil)),
			("a name of 25 characters", paid(name: "Stadtwerke Musterstadt Ve", iban: nil), paid("", name: "Stadtwerke Musterstadt Versorgung GmbH", iban: nil)),
			("a name of 28 characters", paid(name: "Stadtwerke Musterstadt Verso", iban: nil), paid("", name: "Stadtwerke Musterstadt Versorgung GmbH", iban: nil)),
			("no name in the file", paid(iban: nil), paid("", name: "", iban: nil)),
			("no counterparty in the file", bank, paid("", name: "", iban: nil)),
			("a name of signs", paid(name: "***", iban: nil), paid("", iban: nil)),
			("a name of signs and no name", paid(name: "***", iban: nil), paid("", name: "", iban: nil)),
			("another mandate", paid(mandate: "Mandat-A"), paid("", mandate: "Mandat-B")),
			("another day", bank, paid("", day: 13)),
			("another amount", bank, paid("", -30_001)),
		]
		for (name, bank, file) in pairs {
			#expect(merge(.file([file]), stored: [stored(bank)] + others).added.map(\.id) == [file.id], "file after refresh: \(name)")
			#expect(merge(refresh([bank] + others), stored: [file] + others).added.map(\.id) == [bank.id], "refresh after file: \(name)")
		}
		var dollars = file
		dollars.currency = "USD"
		#expect(merge(.file([dollars]), stored: [stored(bank)] + others).added.count == 1)
		// Two MT940 rows whose tags differ are two bookings, as before.
		#expect(merge(.file([paid("EREF+RE-2026-7 MREF+M-2")]), stored: [paid("EREF+RE-2026-7 MREF+M-1")] + others).added.count == 1)
	}

	@Test("Equal bookings with one reference are all real, so each one of a file takes one of the bank", arguments: [1, 2, 3], [1, 2, 3])
	func equalReferencesCount(inFile: Int, atBank: Int) {
		for purpose in Self.filePurposes {
			func bank() -> Delivery { refresh((0..<atBank).map { _ in paid() }) }
			func file() -> Delivery { .file((0..<inFile).map { _ in paid(purpose) }) }
			for order in [[file(), bank()], [bank(), file()]] {
				let rows = history(after: order)
				#expect(rows.count == max(inFile, atBank))
				expectNoChange(bank(), stored: rows, "second refresh")
				expectNoChange(file(), stored: rows, "second import")
			}
		}
	}

	@Test("Of two bookings with one reference, the one with the same IBAN comes before one without an IBAN", arguments: [false, true])
	func sameIBANFirst(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let known = [stored(paid(iban: nil)), stored(paid())]
		for file in [[paid(""), paid("", iban: nil)], [paid("", iban: nil), paid("")]] {
			for order in [known, known.reversed()] {
				var delivered = file
				let i = delivered.firstIndex { $0.counterpartyIBAN != nil }!
				delivered[i].comment = "with IBAN"
				let rows = history(order + others, after: [.file(delivered)])
				#expect(rows.count == known.count + others.count)
				#expect(rows.first { $0.comment != nil }?.id == known[1].id)
			}
		}
	}

	@Test("A deleted booking with a reference and no purpose stays deleted for the other source, and keeps out one row", arguments: [false, true])
	func deletedReferenceAlone(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		for purpose in Self.filePurposes {
			let ofBank = deleted(refresh([paid()])), ofFile = deleted(.file([paid(purpose)]))
			#expect(merge(.file([paid(purpose)]), stored: others, deleted: ofBank).added.isEmpty)
			#expect(merge(.file([paid(purpose), paid(purpose)]), stored: others, deleted: ofBank).added.count == 1)
			#expect(merge(refresh([paid()] + others), stored: others, deleted: ofFile).added.isEmpty)
			#expect(merge(refresh([paid(), paid()] + others), stored: others, deleted: ofFile).added.count == 1)
			// The file and the bank both brought the row before the user deleted it.
			for order in [[Delivery.file([paid(purpose)]), refresh([paid()])], [refresh([paid()]), .file([paid(purpose)])]] {
				let ofBoth = history(after: order).map { DeletedTransaction($0, deletedAt: now) }
				#expect(ofBoth.count == 1)
				#expect(merge(refresh([paid()] + others), stored: others, deleted: ofBoth).added.isEmpty)
				#expect(merge(.file([paid(purpose)]), stored: others, deleted: ofBoth).added.isEmpty)
			}
		}
	}

	@Test("A deleted booking keeps out no other booking of the same day and amount without the same reference", arguments: [false, true])
	func deletedReferenceHidesNoOther(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		let bank = paid()
		let cases: [(String, Transaction, Transaction)] = [
			("a deleted row without a reference", paid("", e2e: nil), bank),
			("a deleted row with a placeholder", paid("", e2e: "NOTPROVIDED"), bank),
			("another reference", paid("", e2e: "RE-2026-8"), bank),
			("another reference in the tags", paid("EREF+RE-2026-8 MREF+M-1", e2e: "RE-2026-8"), bank),
			("a real purpose", paid(""), paid("Miete November")),
			("another IBAN", paid("", iban: "DE89370400440532013000"), bank),
		]
		for (name, gone, new) in cases {
			let ofFile = deleted(.file([gone]))
			#expect(merge(refresh([new] + others), stored: others, deleted: ofFile).added.map(\.id) == [new.id], "refresh: \(name)")
			let ofBank = deleted(refresh([new]))
			#expect(merge(.file([gone]), stored: others, deleted: ofBank).added.map(\.id) == [gone.id], "file: \(name)")
		}
	}

	@Test("Next to a deleted booking, another one of the same day and amount with another reference stays visible in every refresh", arguments: [false, true])
	func otherReferenceNextToDeletedOne(otherFirst: Bool) {
		func bank() -> Delivery {
			let references = otherFirst ? ["RE-2026-8", Self.reference] : [Self.reference, "RE-2026-8"]
			return refresh(references.map { paid($0, e2e: $0) })
		}
		let gone = history(after: [.file([paid("")]), refresh([paid()])]).map { DeletedTransaction($0, deletedAt: now) }
		#expect(gone.count == 1)
		var rows: [Transaction] = []
		for _ in 0..<3 {
			rows = history(rows, after: merge(bank(), stored: rows, deleted: gone))
			#expect(rows.map(\.endToEndReference) == ["RE-2026-8"])
		}
	}

	@Test("Without an IBAN, a deleted booking hides none of another name in any refresh, and stays deleted itself", arguments: [false, true], [false, true])
	func otherNameNextToDeletedOne(otherFirst: Bool, withPending: Bool) {
		for purpose in Self.filePurposes {
			func bank() -> Delivery {
				// The order in which the rows are created is the order of the bank.
				let names = otherFirst ? ["Beta", "Alpha"] : ["Alpha", "Beta"]
				return refresh(names.map { paid(name: $0, iban: nil) } + (withPending ? [otherPending] : []))
			}
			var gone = deleted(.file([paid(purpose, name: "Alpha", iban: nil)]))
			var rows: [Transaction] = []
			for _ in 0..<3 {
				rows = history(rows, after: merge(bank(), stored: rows, deleted: gone)).filter { !$0.isPending }
				#expect(rows.map(\.name) == ["Beta"])
				gone += rows.filter { $0.name == "Alpha" }.map { DeletedTransaction($0, deletedAt: now) }
				rows.removeAll { $0.name == "Alpha" }
			}
		}
	}

	@Test("A row without an IBAN takes no stored row away from the booking whose name the bank cuts", arguments: [false, true])
	func cutNameNextToShortOne(otherFirst: Bool) {
		for purpose in Self.filePurposes {
			let file = history(after: [.file([paid(purpose, name: "Stadtwerke Musterstadt Versorgung GmbH", iban: nil)])])
			func bank() -> Delivery {
				let rows = [("Stadtwerke Musterstadt Vers", Self.iban), ("Stadtwerke", nil)]
				return refresh((otherFirst ? rows.reversed() : rows).map { paid(name: $0.0, iban: $0.1) })
			}
			let r = merge(bank(), stored: file)
			#expect(r.added.map(\.name) == ["Stadtwerke"])
			#expect(merge(bank(), stored: history(file, after: r)).added.isEmpty)
		}
	}

	@Test("Without an IBAN, a row takes the stored row of its own name before the one whose name is cut", arguments: [false, true])
	func equalNameBeforeCutName(cutFirst: Bool) {
		let short = "Stadtwerke Musterstadt Vers", long = "Stadtwerke Musterstadt Versorgung GmbH"
		for purpose in Self.filePurposes {
			let names = cutFirst ? [long, short] : [short, long]
			let file = history(after: [.file(names.map { paid(purpose, name: $0, iban: nil) })])
			let r = merge(refresh([paid(name: short, iban: nil)]), stored: file)
			#expect(r.added.isEmpty)
			#expect(r.updated.map(\.id).allSatisfy { id in file.first { $0.id == id }?.name == short })
		}
	}

	@Test("Without an IBAN, a deleted booking of the bank takes no other one away from its stored row of a file", arguments: ReconcileTests.filePurposes)
	func storedNameBeforeDeletedOne(purpose: String) {
		let gone = deleted(refresh([paid(name: "Alpha", iban: nil)]))
		let beta = history(after: [.file([paid(purpose, name: "Beta", pending: true, iban: nil)])])
		// The bank reports Beta first. If Beta took the deleted row, its stored pending row would go.
		let bank = refresh(["Beta", "Alpha"].map { paid(name: $0, pending: true, iban: nil) })
		let deletedPending = gone.map { var d = $0; d.isPending = true; return d }
		let r = merge(bank, stored: beta, deleted: deletedPending)
		#expect(r.added.isEmpty && r.dropped.isEmpty)
		#expect(history(beta, after: r).map(\.name) == ["Beta"])
	}

	@Test("Without an IBAN on both sides, only the name in the file identity of a deleted booking shows that it is the same one", arguments: [false, true])
	func deletedReferenceNeedsEvidence(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		for purpose in Self.filePurposes {
			func added(_ new: Transaction, _ gone: [DeletedTransaction]) -> Int {
				merge(refresh([new] + others), stored: others, deleted: gone).added.count
			}
			let named = deleted(.file([paid(purpose, name: "Alpha", iban: nil)]))
			#expect(added(paid(name: "ALPHA", iban: nil), named) == 0)
			#expect(added(paid(name: "Alpha"), named) == 0, "the file lacks the IBAN")
			var withID = paid(name: "Alpha", iban: nil)
			withID.sourceID = "tx-1"
			#expect(added(withID, named) == 0)
			withID.name = "Beta"
			#expect(added(withID, named) == 1)
			#expect(added(paid(name: "Alp", iban: nil), named) == 1, "the start of the name")
			let long = deleted(.file([paid(purpose, name: "Stadtwerke Musterstadt Versorgung GmbH", iban: nil)]))
			#expect(added(paid(name: "Stadtwerke Musterstadt Vers", iban: nil), long) == 0, "a name that the bank cuts")
			#expect(added(paid(name: "Stadtwerke Musterstadt Wass", iban: nil), long) == 1)
			#expect(added(paid(name: "", iban: nil), named) == 1)
			#expect(added(paid(name: "Beta"), named) == 1)
			let unnamed = deleted(.file([paid(purpose, name: "", iban: nil)]))
			#expect(added(paid(name: "", iban: nil), unnamed) == 0)
			#expect(added(paid(name: "Alpha", iban: nil), unnamed) == 1)
			#expect(added(paid(name: "Alpha", iban: nil), deleted(.file([paid(purpose, name: "Alpha")]))) == 1, "the bank lacks the IBAN")
			// The record of a row that only the bank brought has no name.
			let ofBank = deleted(refresh([paid(name: "Alpha", iban: nil)]))
			#expect(added(paid(name: "Alpha", iban: nil), ofBank) == 0, "an equal row stays deleted")
			#expect(added(paid(name: "Beta"), ofBank) == 1, "only the bank row has an IBAN")
			#expect(merge(.file([paid(purpose, name: "Alpha", iban: nil)]), stored: others, deleted: ofBank).added.count == 1)
			// A pending row of the file that the bank booked keeps the file identity and has the purpose of the bank.
			let booked = history(after: [.file([paid(purpose, name: "Alpha", pending: true, iban: nil)]), refresh([paid(name: "Alpha", iban: nil)])])
				.map { DeletedTransaction($0, deletedAt: now) }
			#expect(booked.count == 1)
			#expect(merge(.file([paid(purpose, name: "Alpha", iban: nil)]), stored: others, deleted: booked).added.isEmpty)
			#expect(merge(.file([paid(purpose, name: "Beta", iban: nil)]), stored: others, deleted: booked).added.count == 1)
		}
	}

	@Test("A stored booking comes before a deleted one, and the deleted one keeps out no second row", arguments: [false, true])
	func storedReferenceBeforeDeleted(withPending: Bool) {
		let others = withPending ? [otherPending] : []
		// The deleted row and the delivered one have an empty purpose, and the stored row has the reference as its purpose.
		let gone = deleted(refresh([paid("")]))
		let r = merge(.file([paid("", iban: nil)]), stored: [stored(paid())] + others, deleted: gone)
		#expect(r.added.isEmpty && r.skipped == 1)
		var file = paid("", iban: nil)
		file.comment = "Tax 2026"
		#expect(merge(.file([file]), stored: [stored(paid())] + others, deleted: gone).updated.map(\.comment) == ["Tax 2026"])
	}
}
