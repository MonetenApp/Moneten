import Foundation
import Testing
@testable import Domain

/// "Fields of an import for a stored transaction" and "Each field from an import only once": the bank brought a row first,
/// and a file or a migration brings the same row with fields that the user wrote in another app (issue #694).
extension ReconcileTests {
	/// The row as the refresh of 22 December stored it. A bank with IDs, such as an extension, keeps its own ID in the row, so
	/// nothing in it says that a migration found it.
	func fetchedHotel(pending: Bool = false, id: String? = nil) -> Transaction {
		var t = stored(pending ? hold(20, month: 12) : booking())
		t.sourceID = id
		return t
	}

	/// The same row from an import, with a comment, a checkmark, and a category set by hand.
	func fullImport(of t: Transaction, _ category: UUID?, comment: String? = "Tax 2026", checked: Bool = true) -> Transaction {
		var delivered = fresh(t)
		delivered.sourceID = nil
		delivered.comment = comment
		delivered.isChecked = checked
		delivered.categoryID = category
		delivered.categorizedBy = category == nil ? .none : .manual
		return delivered
	}

	var imports: [(migrated: Bool, pending: Bool, id: String?)] {
		[false, true].flatMap { migrated in [(migrated, false, nil), (migrated, false, "bank-7"), (migrated, true, nil)] }
	}

	@Test("A row that the bank brought first takes the comment, the checkmark, and the category that only the import has, and a refresh keeps them")
	func importFillsFetchedRow() {
		let travel = UUID(), work = UUID()
		for c in imports {
			for (own, by) in [(nil, .none), (travel, .rule)] as [(UUID?, Categorization)] {
				var bank = fetchedHotel(pending: c.pending, id: c.id)
				bank.categoryID = own
				bank.categorizedBy = by
				bank.isNew = true
				let r = imported([fullImport(of: bank, work)], migrated: c.migrated, stored: [bank])
				#expect(r.added.isEmpty && r.booked.isEmpty && r.skipped == 1, "\(c)")
				let rows = history([bank], after: r)
				#expect(rows.map(\.id) == [bank.id] && rows.map(\.amountMinor) == [-50_000], "\(c)")
				#expect(rows.map(\.comment) == ["Tax 2026"], "\(c)")
				#expect(rows.map(\.isChecked) == [true] && rows.map(\.isNew) == [false], "\(c)")
				#expect(rows.map(\.categoryID) == [work] && rows.map(\.categorizedBy) == [.manual], "\(c)")
				var again = fresh(bank)
				again.sourceID = c.id
				#expect(history(rows, after: merge(refresh([again]), stored: rows, at: noon(23, month: 12))) == rows, "\(c)")
			}
		}
	}

	@Test("The comment of the user stays before the one of the import, and the category that the user set by hand and the checkmark stay")
	func importKeepsFieldsOfTheUser() {
		let family = UUID(), work = UUID()
		for c in imports {
			var bank = fetchedHotel(pending: c.pending, id: c.id)
			bank.comment = "Trip"
			bank.categoryID = family
			bank.categorizedBy = .manual
			bank.isChecked = true
			for (comment, joined) in [("Tax 2026", "Trip\nTax 2026"), ("Trip\nTax 2026", "Trip\nTax 2026"), ("Trip", "Trip"), (nil, "Trip")] as [(String?, String)] {
				let r = imported([fullImport(of: bank, work, comment: comment, checked: false)], migrated: c.migrated, stored: [bank])
				let rows = history([bank], after: r)
				#expect(rows.map(\.comment) == [joined], "\(c)")
				#expect(rows.map(\.categoryID) == [family] && rows.map(\.isChecked) == [true], "\(c)")
			}
		}
	}

	@Test("A second import leaves what the user cleared or changed after the first one, and has nothing to write")
	func secondImportKeepsClearedFields() {
		let travel = UUID(), work = UUID()
		for c in imports {
			let bank = fetchedHotel(pending: c.pending, id: c.id)
			let delivered = fullImport(of: bank, work)
			let first = history([bank], after: imported([delivered], migrated: c.migrated, stored: [bank]))
			#expect(imported([delivered], migrated: c.migrated, stored: first).updated.isEmpty, "\(c)")
			for (comment, category, by) in [(nil, nil, .none), ("Holiday", travel, .manual), ("", travel, .rule)] as [(String?, UUID?, Categorization)] {
				var changed = first[0]
				changed.comment = comment
				changed.isChecked = false
				changed.categoryID = category
				changed.categorizedBy = by
				// The other kind of import brings the same fields from the same app, so it brings nothing back either.
				for migrated in [c.migrated, !c.migrated] {
					let rows = history([changed], after: imported([delivered], migrated: migrated, stored: [changed]))
					#expect(rows.map(\.comment) == [comment] && rows.map(\.isChecked) == [false], "\(c)")
					#expect(rows.map(\.categoryID) == [category] && rows.map(\.categorizedBy) == [by], "\(c)")
				}
			}
		}
	}

	@Test("A file with only a category leaves the comment and the checkmark to a later migration")
	func laterImportFillsTheRest() {
		let work = UUID(), travel = UUID()
		let bank = fetchedHotel()
		let file = history([bank], after: imported([fullImport(of: bank, work, comment: nil, checked: false)], migrated: false, stored: [bank]))
		#expect(file.map(\.categoryID) == [work] && file.map(\.comment) == [nil])
		let rows = history(file, after: imported([fullImport(of: bank, travel)], migrated: true, stored: file))
		#expect(rows.map(\.comment) == ["Tax 2026"] && rows.map(\.isChecked) == [true] && rows.map(\.categoryID) == [work])
	}

	@Test("A file with the category that a rule gave leaves it to the rules, and a migration or a booking makes it one set by hand")
	func sameCategoryStaysWithTheRule() {
		let travel = Domain.Category(position: 0, name: "Travel", rule: #"name:"Hotel""#)
		for (migrated, pending, by) in [(false, false, .rule), (false, true, .manual), (true, false, .manual)] as [(Bool, Bool, Categorization)] {
			var bank = fetchedHotel(pending: pending)
			bank.categoryID = travel.id
			bank.categorizedBy = .rule
			var delivered = fullImport(of: booking(), travel.id)
			if migrated { delivered.sourceID = Transaction.migrationIDPrefix + "7" }
			let r = merge(migrated ? .migration([delivered]) : .file([delivered]), stored: [bank], categories: [travel], at: noon(23, month: 12))
			let rows = history([bank], after: r)
			#expect(rows.map(\.isPending) == [false] && rows.map(\.categoryID) == [travel.id] && rows.map(\.categorizedBy) == [by])
			#expect(rows.map(\.importedFields) == [.all])
		}
	}

	@Test("A row that a file added keeps its cleared comment when the file or a migration brings it again")
	func addedFileRowKeepsClearedComment() {
		let delivered = fullImport(of: booking(), UUID())
		var added = history([], after: imported([delivered], migrated: false, stored: []))
		#expect(added.map(\.comment) == ["Tax 2026"])
		added[0].comment = nil
		added[0].categoryID = nil
		added[0].categorizedBy = .none
		for migrated in [false, true] {
			let rows = history(added, after: imported([delivered], migrated: migrated, stored: added))
			#expect(rows.map(\.comment) == [nil] && rows.map(\.categoryID) == [nil])
		}
	}

	@Test("The booking of a file does not bring back a comment that the user cleared on the pending row, and joins one that is there")
	func bookingKeepsClearedComment() {
		let pending = fetchedHotel(pending: true)
		var taken = history([pending], after: imported([fullImport(of: pending, nil)], migrated: false, stored: [pending]))
		#expect(taken.map(\.comment) == ["Tax 2026"])
		let booked = fullImport(of: booking(), nil, comment: "Tax 2026\nReceipt")
		#expect(imported([booked], migrated: false, stored: taken).booked.map(\.comment) == ["Tax 2026\nReceipt"])
		taken[0].comment = nil
		taken[0].isChecked = false
		let r = imported([booked], migrated: false, stored: taken)
		#expect(r.booked.map(\.comment) == [nil] && r.booked.map(\.isChecked) == [false])
	}

	@Test("A pending row under review takes the comment of an import, but no checkmark, so the next refresh does not drop it")
	func reviewTakesNoCheckmark() {
		var pending = fetchedHotel(pending: true)
		pending.review = .unclearBooking
		for migrated in [false, true] {
			let rows = history([pending], after: imported([fullImport(of: pending, nil)], migrated: migrated, stored: [pending]))
			#expect(rows.map(\.comment) == ["Tax 2026"] && rows.map(\.isChecked) == [false] && rows.map(\.review) == [.unclearBooking])
			#expect(merge(refresh([]), stored: rows, at: noon(23, month: 12)).dropped.isEmpty)
		}
	}

	@Test("A booked row under review takes the checkmark of an import and stays under review, because the user has not seen the mark")
	func importedCheckmarkKeepsReview() {
		var bank = fetchedHotel()
		bank.review = .splitUndone
		for migrated in [false, true] {
			let rows = history([bank], after: imported([fullImport(of: bank, nil)], migrated: migrated, stored: [bank]))
			#expect(rows.map(\.isChecked) == [true] && rows.map(\.review) == [.splitUndone])
		}
	}

	@Test("A refresh takes no comment, no checkmark, and no category, and leaves them to a later import")
	func refreshTakesNoFields() {
		for id in [nil, "bank-7"] as [String?] {
			let bank = fetchedHotel(id: id)
			var delivered = fullImport(of: bank, UUID())
			delivered.sourceID = id
			#expect(merge(refresh([delivered]), stored: [bank], at: noon(23, month: 12)).updated.isEmpty)
		}
	}
}
