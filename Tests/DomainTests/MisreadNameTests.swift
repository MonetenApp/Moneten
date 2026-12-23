import Domain
import Foundation
import Testing

/// "Name of an MT940 transaction in UTF-8" (#662): before the update, the app stored "Müller" as "MÃ¼ller" when a bank sent
/// the name in UTF-8. The next refresh delivers "Müller". Both are the same counterparty, so no payment counts twice. No row
/// here has an IBAN, because the name is the counterparty only then.
private let misread = "M\u{C3}\u{BC}ller GmbH"
private let correct = "Müller GmbH"

extension ReconcileTests {
	@Test("A pending row with a misread name is replaced by its booking, and keeps the comment, the category, and the checkmark")
	func misreadPending() {
		let home = Domain.Category(position: 0, name: "Home")
		for reference in [nil, "RE-1001"] {
			var pending = stored(row(3, -50_000, misread, "Rechnung", pending: true, e2e: reference))
			pending.comment = "Kitchen"
			pending.categoryID = home.id
			pending.categorizedBy = .manual
			pending.isChecked = true
			let r = merge(refresh([row(5, -50_000, correct, "Rechnung 1001", e2e: reference)]), stored: [pending], categories: [home])
			#expect(r.booked.map(\.id) == [pending.id])
			let after = history([pending], after: r)
			#expect(after.map(\.id) == [pending.id])
			#expect(after.map(\.name) == [correct])
			#expect(after.map(\.comment) == ["Kitchen"])
			#expect(after.map(\.categoryID) == [home.id])
			#expect(after.map(\.isChecked) == [true])
			#expect(sum(after) == -50_000)
		}
	}

	@Test("A misread name of a pending row from before the refresh is the name of its late booking, so the amount counts once")
	func misreadLateBooking() {
		let pending = hold(13, misread)
		let marked = late([booking(22, correct)], stored: [pending])
		#expect(marked.marked.map(\.id) == [pending.id])
		#expect(marked.added.map(\.review) == [.unclearBooking])
		#expect(sum(history([pending], after: marked)) == -50_000)

		let referenced = hold(13, misread, e2e: "RES-4711")
		let r = late([booking(22, correct, e2e: "RES-4711")], stored: [referenced])
		#expect(r.booked.map(\.id) == [referenced.id])
		#expect(r.added.isEmpty)
		#expect(sum(history([referenced], after: r)) == -50_000)
	}

	@Test("A misread name of an old pending row is the name of the booking that a file or a migration brings, so the amount counts once", arguments: [false, true])
	func misreadImportedBooking(migrated: Bool) {
		let pending = hold(13, misread)
		let marked = imported([booking(22, correct)], migrated: migrated, stored: [pending])
		#expect(marked.marked.map(\.id) == [pending.id])
		#expect(marked.added.map(\.review) == [.unclearBooking])
		#expect(sum(history([pending], after: marked)) == -50_000)

		let referenced = hold(13, misread, e2e: "RES-4711")
		let r = imported([booking(22, correct, e2e: "RES-4711")], migrated: migrated, stored: [referenced])
		#expect(r.booked.map(\.id) == [referenced.id])
		#expect(r.added.isEmpty)
		#expect(sum(history([referenced], after: r)) == -50_000)
	}

	@Test("A booked row with a misread name that the bank sends again stays one row and keeps the name that it has")
	func misreadBookedAgain() {
		let known = stored(row(3, -50_000, misread, "Rechnung 1001"))
		let r = merge(refresh([row(3, -50_000, correct, "Rechnung 1001")]), stored: [known])
		#expect(r.added.isEmpty && r.dropped.isEmpty && r.updated.isEmpty)
		#expect(history([known], after: r).map(\.id) == [known.id])
	}

	@Test("A name counts as misread only when every character outside ASCII is part of a letter in UTF-8", arguments: [
		// A real "Ã" is no letter in UTF-8, a name that mixes both encodings is no text of one bank, and another letter differs.
		("S\u{C3}O PAULO", "SO PAULO"), ("M\u{C3}\u{BC}ller Söhne", "Müller Söhne"), ("M\u{C3}\u{B6}ller GmbH", correct),
	])
	func notMisread(old: String, new: String) {
		let pending = stored(row(3, -50_000, old, "Rechnung", pending: true))
		let r = merge(refresh([row(5, -50_000, new, "Rechnung 1001")]), stored: [pending])
		#expect(r.booked.isEmpty)
		#expect(r.added.map(\.name) == [new])

		// The same name again is one row and stays as it is.
		let same = merge(refresh([row(5, -50_000, old, "Rechnung 1001")]), stored: [pending])
		#expect(history([pending], after: same).map(\.name) == [old])
	}
}

extension MovedBookingTests {
	@Test("A booking with a misread name that the bank moved to another day stays one row, and the amount counts once")
	func misreadMovedBooking() {
		let old = stored(row(8, -1_990, misread, purpose: "Miete"))
		let r = merge([row(10, -1_990, correct, purpose: "MIETE")], stored: [old])
		#expect(r.added == [])
		let after = history([old], after: r)
		#expect(after.map(\.id) == [old.id])
		#expect(after.map(\.name) == [correct])
		#expect(after.reduce(0) { $0 + $1.amountMinor } == -1_990)
	}
}
