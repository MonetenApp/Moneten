import Foundation
import Testing
@testable import Domain

/// "Comment of an imported booking" and "Checkmark and category of an imported booking": a file or a migration brings the
/// booking of a pending row on 23 December 2026 with fields that the user wrote in another app (issue #679).
extension ReconcileTests {
	/// The pending row and its booking: at most 7 days apart, and 39 days apart with the only equal reference.
	enum BookingGap: CaseIterable { case near, late }

	func pendingHotel(_ gap: BookingGap, comment: String? = nil) -> Transaction {
		var t = gap == .near ? hold(20, month: 12) : hold(13, e2e: "RES-4711")
		t.comment = comment
		return t
	}

	func bookedHotel(_ gap: BookingGap, comment: String? = nil) -> Transaction {
		var t = booking(e2e: gap == .near ? nil : "RES-4711")
		t.comment = comment
		return t
	}

	@Test("The comment that only the imported booking has stays, and a rule reads it", arguments: BookingGap.allCases, [false, true])
	func importedCommentStays(gap: BookingGap, migrated: Bool) {
		for own in [nil, ""] as [String?] {
			let pending = pendingHotel(gap, comment: own)
			let r = imported([bookedHotel(gap, comment: "Tax 2026")], migrated: migrated, stored: [pending])
			#expect(r.booked.map(\.id) == [pending.id])
			#expect(r.booked.map(\.comment) == ["Tax 2026"])
			#expect(r.added.isEmpty)
		}
		let taxes = Domain.Category(position: 0, name: "Taxes", rule: #"comment:"Tax 2026""#)
		let r = merge(.file([bookedHotel(gap, comment: "Tax 2026")]), stored: [pendingHotel(gap)], categories: [taxes], at: noon(23, month: 12))
		#expect(r.booked.map(\.categoryID) == [taxes.id])
	}

	@Test("The lines of the import that the comment in the app lacks follow it, and a second import adds nothing",
		arguments: BookingGap.allCases, [false, true])
	func importedCommentJoins(gap: BookingGap, migrated: Bool) {
		let cases: [(own: String?, imported: String?, result: String?)] = [
			("Trip", "Tax 2026", "Trip\nTax 2026"),
			("Trip", "Trip", "Trip"),
			("Trip, Tax 2026", "Tax 2026", "Trip, Tax 2026\nTax 2026"),
			("Trip", "Trip, Tax 2026", "Trip\nTrip, Tax 2026"),
			// A part of a word is another comment.
			("Tax", "Taxi to the airport", "Tax\nTaxi to the airport"),
			("Taxi to the airport", "Tax", "Taxi to the airport\nTax"),
			// The line breaks, the spaces at the ends of a line, and the form of an umlaut make no new line.
			("Trip\nHotel", "Trip\r\nHotel", "Trip\nHotel"),
			("Trip \nHotel", "Hotel\r\n Trip\r\nTax 2026", "Trip \nHotel\nTax 2026"),
			("M\u{FC}ller", "Mu\u{308}ller", "M\u{FC}ller"),
			// A blank line is no text, and a line that the import repeats stays repeated.
			("Trip\n\nHotel", "Trip\n\nTax 2026", "Trip\n\nHotel\nTax 2026"),
			("Trip", "Coffee\n \nCoffee", "Trip\nCoffee\nCoffee"),
			("Trip", nil, "Trip"),
			("Trip", "", "Trip"),
			(nil, nil, nil),
		]
		for c in cases {
			let pending = pendingHotel(gap, comment: c.own)
			let delivered = [bookedHotel(gap, comment: c.imported)]
			let r = imported(delivered, migrated: migrated, stored: [pending])
			#expect(r.booked.map(\.comment) == [c.result])
			let rows = history([pending], after: r)
			let again = imported(delivered, migrated: migrated, stored: rows)
			#expect(changesNothing(again))
			#expect(history(rows, after: again).map(\.comment) == [c.result])
			// The joined comment on a pending row, such as one that the user wrote there, takes nothing twice either.
			let joined = imported(delivered, migrated: migrated, stored: [pendingHotel(gap, comment: c.result)])
			#expect(joined.booked.map(\.comment) == [c.result])
		}
	}

	@Test("The checkmark and the hand-set category of the imported booking stay, and a category set by hand in the app wins", arguments: BookingGap.allCases)
	func importedCheckmarkAndCategory(gap: BookingGap) {
		let travel = Domain.Category(position: 0, name: "Travel", rule: #"name:"Hotel""#)
		let family = Domain.Category(position: 1, name: "Family")
		let work = Domain.Category(position: 2, name: "Work")
		var delivered = bookedHotel(gap)
		delivered.sourceID = Transaction.migrationIDPrefix + "7"
		delivered.isChecked = true
		delivered.categoryID = work.id
		delivered.categorizedBy = .manual
		for (own, by, result) in [(travel, .rule, work), (family, .manual, family)] as [(Domain.Category, Categorization, Domain.Category)] {
			var pending = pendingHotel(gap)
			pending.isNew = true
			pending.categoryID = own.id
			pending.categorizedBy = by
			let r = merge(.migration([delivered]), stored: [pending], categories: [travel, family, work], at: noon(23, month: 12))
			#expect(r.booked.map(\.id) == [pending.id])
			#expect(r.booked.map(\.categoryID) == [result.id])
			#expect(r.booked.map(\.categorizedBy) == [.manual])
			#expect(r.booked.map(\.isChecked) == [true])
			#expect(r.booked.map(\.isNew) == [false])
		}
		// A booking without a checkmark takes away neither the checkmark of the user nor the new mark.
		var checked = pendingHotel(gap)
		checked.isChecked = true
		var new = pendingHotel(gap)
		new.isNew = true
		#expect(imported([bookedHotel(gap)], migrated: true, stored: [checked]).booked.map(\.isChecked) == [true])
		#expect(imported([bookedHotel(gap)], migrated: true, stored: [new]).booked.map(\.isNew) == [true])
	}

	@Test("The booking that the source of an earlier migration made keeps the comment that the user changed in the app")
	func migratedRowKeepsItsComment() {
		var pending = row(20, -1_000, "Kiosk", month: 12, pending: true, sourceID: Transaction.migrationIDPrefix + "5")
		pending.comment = "Lunch with Max"
		var delivered = row(21, -1_000, "Kiosk", month: 12, sourceID: Transaction.migrationIDPrefix + "5")
		delivered.comment = "Lunch"
		let r = merge(.migration([delivered]), stored: [pending], at: noon(23, month: 12))
		#expect(r.booked.map(\.isPending) == [false])
		#expect(r.booked.map(\.comment) == ["Lunch with Max"])
	}
}
