import Foundation
import Testing
@testable import Domain

/// "Replace a pending transaction from before the refresh by its booking" and "Mark a possible booking of a pending
/// transaction from before the refresh": on 23 December 2026 the bank offers 30 days, so the answer covers the days from
/// 23 November on, and a pending row from 13 November stays in the list although the bank does not send it.
extension ReconcileTests {
	func hold(_ d: Int = 13, _ name: String = "Hotel Beispiel", month: Int = 11, e2e: String? = nil, iban: String? = nil) -> Transaction {
		stored(row(d, -50_000, name, "Reservierung", month: month, pending: true, iban: iban, e2e: e2e))
	}

	func booking(_ d: Int = 22, _ name: String = "Hotel Beispiel", month: Int = 12, _ minor: Int64 = -50_000, e2e: String? = nil, iban: String? = nil) -> Transaction {
		row(d, minor, name, "Aufenthalt", month: month, iban: iban, e2e: e2e)
	}

	/// The refresh of 23 December, whose answer covers the days from `from` on.
	func late(_ rows: [Transaction], stored: [Transaction], from: Day? = Day(year: 2026, month: 11, day: 23)) -> Reconciliation {
		merge(refresh(rows, from: from), stored: stored, at: noon(23, month: 12))
	}

	func sum(_ rows: [Transaction]) -> Int64 { rows.filter(\.countsInSums).reduce(0) { $0 + $1.amountMinor } }

	@Test("A booking with the only equal reference replaces a pending row from before the refresh, and keeps the comment, the category, the checkmark, and the split")
	func lateBookingWithReference() {
		let travel = Domain.Category(position: 0, name: "Travel")
		var pending = hold(e2e: "RES-4711")
		pending.comment = "Trip"
		pending.categoryID = travel.id
		pending.categorizedBy = .manual
		pending.isChecked = true
		// Another booking of the amount, with a reference of its own, is no candidate.
		let other = booking(2, e2e: "RES-4712")
		let rules = Categorizer(ledger: Ledger(accounts: [giro], categories: [travel]))
		let r = reconcile(refresh([booking(e2e: "RES-4711"), other], from: day(23)), into: giro, stored: [pending], deleted: [], split: [pending.id],
			rules: rules, now: noon(23, month: 12))
		#expect(r.booked.map(\.id) == [pending.id])
		#expect(r.unsplit.isEmpty && r.dropped.isEmpty && r.marked.isEmpty)
		#expect(r.added.map(\.endToEndReference) == ["RES-4712"])
		#expect(r.added.map(\.review) == [nil])
		let row = history([pending], after: r).first { $0.id == pending.id }
		#expect(row?.bookingDate == day(22, month: 12))
		#expect(row?.isPending == false)
		#expect(row?.comment == "Trip")
		#expect(row?.categoryID == travel.id)
		#expect(row?.isChecked == true)

		// A pending row that is already under review is booked too.
		pending.review = .unclearBooking
		let again = late([booking(e2e: "RES-4711")], stored: [pending])
		#expect(again.booked.map(\.id) == [pending.id])
		#expect(again.booked.map(\.review) == [nil])
	}

	@Test("Without an equal reference, a later booking of the amount and a pending row from before the refresh are marked, and the amount counts once",
		arguments: [[nil, nil], ["", ""], ["NOTPROVIDED", "NOTPROVIDED"], ["RES-4711", nil], [nil, "RES-4711"], ["RES-4711", "RES-4712"]] as [[String?]])
	func lateBookingWithoutReference(references: [String?]) {
		let pending = hold(e2e: references[0])
		let r = late([booking(e2e: references[1])], stored: [pending])
		#expect(r.booked.isEmpty && r.dropped.isEmpty)
		#expect(r.marked.map(\.id) == [pending.id])
		#expect(r.added.map(\.review) == [.unclearBooking])
		let after = history([pending], after: r)
		#expect(after.count == 2)
		#expect(sum(after) == -50_000)
		// The same answer again changes nothing.
		let again = late([booking(e2e: references[1])], stored: after)
		#expect(again.added.isEmpty && again.marked.isEmpty && again.dropped.isEmpty && again.updated.isEmpty)
	}

	@Test("A reference that more than one pending or booked row has replaces no pending row from before the refresh")
	func lateBookingWithRepeatedReference() {
		let pending = hold(e2e: "RES-4711")
		for rows in permutations([booking(1, e2e: "RES-4711"), booking(22, e2e: "RES-4711")]) {
			let r = late(rows, stored: [pending])
			#expect(r.booked.isEmpty && r.dropped.isEmpty)
			#expect(r.marked.map(\.id) == [pending.id])
			#expect(r.added.map(\.review) == [.unclearBooking, .unclearBooking])
		}
		let second = hold(14, e2e: "RES-4711")
		for all in permutations([pending, second]) {
			let r = late([booking(e2e: "RES-4711")], stored: all)
			#expect(r.booked.isEmpty && r.dropped.isEmpty)
			#expect(Set(r.marked.map(\.id)) == [pending.id, second.id])
			#expect(r.added.map(\.review) == [.unclearBooking])
			#expect(sum(history(all, after: r)) == -50_000)
		}
		// The booking of October shows that each payment has this reference.
		let october = stored(booking(1, month: 10, e2e: "RES-4711"))
		let r = late([booking(e2e: "RES-4711")], stored: [october, pending])
		#expect(r.booked.isEmpty && r.dropped.isEmpty)
		#expect(r.marked.map(\.id) == [pending.id])
		#expect(r.added.map(\.review) == [.unclearBooking])
	}

	@Test("The pending rent of November that the bank dropped and the booked rent of December are marked, and the rent of January is not")
	func lateMonthlyRent() {
		let november = stored(row(2, -80_000, "Hausverwaltung Beispiel", "Miete November", pending: true, e2e: "MIETE-11"))
		let december = row(1, -80_000, "Hausverwaltung Beispiel", "Miete Dezember", month: 12, e2e: "MIETE-12")
		let r = late([december], stored: [november])
		#expect(r.booked.isEmpty && r.dropped.isEmpty)
		#expect(r.marked.map(\.id) == [november.id])
		#expect(r.added.map(\.review) == [.unclearBooking])
		let after = history([november], after: r)
		#expect(sum(after) == -80_000)

		let january = Transaction(accountID: giro.id, bookingDate: Day(year: 2027, month: 1, day: 4), amountMinor: -80_000, name: "Hausverwaltung Beispiel",
			purpose: "Miete Januar", endToEndReference: "MIETE-01")
		let next = merge(refresh([fresh(december), january], from: day(5, month: 12)), stored: after, at: noon(4 + 31, month: 12))
		#expect(next.added.map(\.review) == [nil])
		#expect(next.booked.isEmpty && next.marked.isEmpty && next.dropped.isEmpty)
		#expect(sum(history(after, after: next)) == -160_000)
	}

	@Test("A pending row from before the refresh that names no counterparty is marked with a later booking of its amount")
	func lateBookingOfUnnamedRow() {
		let debit = stored(row(13, -50_000, "Abbuchung", Self.targobankNote, pending: true))
		for pending in [hold(13, ""), debit] {
			let r = late([booking()], stored: [pending])
			#expect(r.marked.map(\.id) == [pending.id])
			#expect(r.added.map(\.review) == [.unclearBooking])
			#expect(sum(history([pending], after: r)) == -50_000)
		}
	}

	@Test("Another counterparty, amount, or currency, an earlier day, and a file mark no pending row from before the refresh")
	func lateBookingOfAnotherPayment() {
		let pending = hold(e2e: "RES-4711", iban: "DE02120300000000202051")
		var dollars = booking(e2e: "RES-4711")
		dollars.currency = "USD"
		let others = [booking(22, "Bahn Beispiel"), booking(e2e: "RES-4711", iban: "DE02500105170137075030"), booking(22, "Hotel Beispiel", -49_900, e2e: "RES-4711"), dollars,
			booking(2, month: 11, e2e: "RES-4712")]
		for other in others.dropFirst() {
			let r = late([other], stored: [pending])
			#expect(r.booked.isEmpty && r.marked.isEmpty && r.dropped.isEmpty)
			#expect(r.added.map(\.review) == [nil])
		}
		let named = late([others[0]], stored: [hold()])
		#expect(named.marked.isEmpty && named.dropped.isEmpty)
		#expect(named.added.map(\.review) == [nil])
		let file = merge(.file([booking()]), stored: [hold()], at: noon(23, month: 12))
		#expect(file.marked.isEmpty && file.booked.isEmpty)
		#expect(file.added.map(\.review) == [nil])
	}

	@Test("A pending row on a day of the refresh is dropped and marks no later booking, and a booking within seven days replaces a row from before the refresh")
	func lateRuleLeavesOtherPairs() {
		let pending = hold(e2e: "RES-4711")
		for from in [day(1), day(13), nil] {
			let r = late([booking(e2e: "RES-4711")], stored: [pending], from: from)
			#expect(r.dropped == [pending.id])
			#expect(r.booked.isEmpty && r.marked.isEmpty)
			#expect(r.added.map(\.review) == [nil])
		}
		let near = hold(20)
		let r = late([booking(25, month: 11), booking(22)], stored: [near])
		#expect(r.booked.map(\.id) == [near.id])
		#expect(r.booked.map(\.bookingDate) == [day(25)])
		#expect(r.added.map(\.review) == [nil])
	}
}

extension MovedBookingTests {
	@Test("A moved booking stays one transaction beside a pending row of its amount from before the refresh")
	func movedBeforeLateBooking() {
		let streaming = stored(row(8))
		let old = stored(Transaction(accountID: card.id, bookingDate: Day(year: 2024, month: 2, day: 8), amountMinor: -1_990, name: "Streaming Beispiel",
			purpose: "Streaming Beispiel / Musterstadt", isPending: true))
		let r = merge([row(10)], stored: [streaming, old])
		#expect(r.updated.map(\.id) == [streaming.id])
		#expect(r.added.isEmpty && r.marked.isEmpty && r.dropped.isEmpty)
	}

	@Test("A full history that covers the days from its oldest booking on moves a booking and drops a pending row from before the days that the bank offers")
	func fullHistoryFromOldestBooking() {
		let streaming = stored(row(3))
		let hotel = stored(row(2, -50_000, "Hotel Beispiel", purpose: "Hotel Beispiel / Musterstadt", pending: true))
		let r = merge([row(5)], stored: [streaming, hotel], from: 1)
		#expect(r.updated.map(\.id) == [streaming.id])
		#expect(r.dropped == [hotel.id])
		#expect(r.added.isEmpty)
	}
}
