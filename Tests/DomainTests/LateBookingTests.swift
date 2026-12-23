import Foundation
import Testing
@testable import Domain

/// "Replace a pending transaction from before the refresh by its booking" and "Mark a possible booking of a pending
/// transaction from before the refresh": on 23 December 2026 the bank offers 30 days, so the answer covers the days from
/// 23 November on, and a pending row from 13 November stays in the list although the bank does not send it. A file or a
/// migration can bring the booking first (issue #676).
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

	@Test("Another counterparty, amount, or currency, and an earlier day mark no pending row from before the refresh")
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
	}

	/// What a source other than a refresh delivers on 23 December. The rows of a migration carry the ID of their source.
	func imported(_ rows: [Transaction], migrated: Bool, stored: [Transaction], deleted: [DeletedTransaction] = []) -> Reconciliation {
		guard migrated else { return merge(.file(rows), stored: stored, deleted: deleted, at: noon(23, month: 12)) }
		let sourced = rows.enumerated().map { i, t in var t = t; t.sourceID = Transaction.migrationIDPrefix + "\(i)"; return t }
		return merge(.migration(sourced), stored: stored, deleted: deleted, at: noon(23, month: 12))
	}

	func changesNothing(_ r: Reconciliation) -> Bool {
		r.added.isEmpty && r.booked.isEmpty && r.marked.isEmpty && r.dropped.isEmpty && r.updated.allSatisfy { $0.review == nil || !$0.isPending }
	}

	@Test("A booking that a file or a migration brings first is marked with the old pending row, and the amount counts once after the import, the next refresh, and a repeat of both",
		arguments: [false, true])
	func importedBookingMarksOldPendingRow(migrated: Bool) {
		let pending = hold()
		let r = imported([booking()], migrated: migrated, stored: [pending])
		#expect(r.booked.isEmpty && r.dropped.isEmpty)
		#expect(r.marked.map(\.id) == [pending.id])
		#expect(r.added.map(\.review) == [.unclearBooking])
		var rows = history([pending], after: r)
		for _ in 1...2 {
			#expect(rows.count == 2)
			#expect(sum(rows) == -50_000)
			let refreshed = late([booking()], stored: rows)
			#expect(changesNothing(refreshed))
			rows = history(rows, after: refreshed)
			let again = imported([booking()], migrated: migrated, stored: rows)
			#expect(changesNothing(again))
			rows = history(rows, after: again)
		}
		#expect(rows.map(\.review) == [.unclearBooking, .unclearBooking])
	}

	@Test("A booking of a file with the only equal reference replaces the old pending row, and keeps the comment, the category, the checkmark, and the split")
	func importedBookingWithReference() throws {
		let travel = Domain.Category(position: 0, name: "Travel")
		var pending = hold(e2e: "RES-4711")
		pending.comment = "Trip"
		pending.categoryID = travel.id
		pending.categorizedBy = .manual
		pending.isChecked = true
		var ledger = Ledger(accounts: [giro], categories: [travel], transactions: [pending], parts: [
			SplitPart(transactionID: pending.id, position: 0, amountMinor: -20_000), SplitPart(transactionID: pending.id, position: 1, amountMinor: -30_000)])
		let r = imported([booking(e2e: "RES-4711")], migrated: false, stored: [pending])
		#expect(r.booked.map(\.id) == [pending.id])
		#expect(r.added.isEmpty && r.marked.isEmpty && r.unsplit.isEmpty)
		ledger.apply(r)
		let row = try #require(ledger.transactions(ofAccount: giro.id).first)
		#expect(row.bookingDate == day(22, month: 12))
		#expect(!row.isPending && row.review == nil)
		#expect(row.comment == "Trip")
		#expect(row.categoryID == travel.id)
		#expect(row.isChecked)
		#expect(ledger.parts(of: row.id).map(\.amountMinor) == [-20_000, -30_000])

		let refreshed = late([booking(e2e: "RES-4711")], stored: [row])
		#expect(changesNothing(refreshed))
		#expect(changesNothing(imported([booking(e2e: "RES-4711")], migrated: false, stored: history([row], after: refreshed))))
	}

	@Test("An import marks nothing for another counterparty, an earlier booking, a pending rent that has its booking, or an account without pending rows")
	func importedBookingOfAnotherPayment() {
		for other in [booking(22, "Bahn Beispiel"), booking(22, "Hotel Beispiel", -49_900), booking(2, month: 11)] {
			let r = imported([other], migrated: false, stored: [hold()])
			#expect(r.booked.isEmpty && r.marked.isEmpty && r.dropped.isEmpty)
			#expect(r.added.map(\.review) == [nil])
		}
		let november = stored(row(2, -80_000, "Hausverwaltung Beispiel", "Miete", pending: true))
		let rents = [row(4, -80_000, "Hausverwaltung Beispiel", "Miete"), row(1, -80_000, "Hausverwaltung Beispiel", "Miete", month: 12)]
		let first = merge(refresh([rents[0]]), stored: [november])
		#expect(first.booked.map(\.id) == [november.id])
		let december = imported([rents[1]], migrated: false, stored: history([november], after: first))
		#expect(december.marked.isEmpty)
		#expect(december.added.map(\.review) == [nil])
		// One import with both bookings pairs the near one and leaves the later one alone.
		let both = imported(rents, migrated: false, stored: [november])
		#expect(both.booked.map(\.bookingDate) == [day(4)])
		#expect(both.marked.isEmpty)
		#expect(both.added.map(\.review) == [nil])

		let alone = imported([booking(), booking(1)], migrated: false, stored: [stored(row(13, -50_000, "Hotel Beispiel"))])
		#expect(alone.marked.isEmpty)
		#expect(alone.added.map(\.review) == [nil, nil])
	}

	@Test("An import decides a pending row of 31 days ago, and leaves one of 30 days ago to the next refresh", arguments: [false, true])
	func importLimitOfThirtyDays(migrated: Bool) {
		// 22 November is 31 days before 23 December, and 23 November is 30 days before it.
		for reference in [nil, "RES-4711"] {
			let old = hold(22, e2e: reference)
			let decided = imported([booking(e2e: reference)], migrated: migrated, stored: [old])
			#expect(decided.marked.map(\.id) == (reference == nil ? [old.id] : []))
			#expect(decided.booked.map(\.id) == (reference == nil ? [] : [old.id]))

			let young = hold(23, e2e: reference)
			let left = imported([booking(e2e: reference)], migrated: migrated, stored: [young])
			#expect(left.marked.isEmpty && left.booked.isEmpty && left.dropped.isEmpty)
			#expect(left.added.map(\.review) == [nil])
		}
	}

	@Test("An import marks no fuel hold of 22 days ago, and the next refresh drops the hold, so each payment counts once", arguments: [false, true])
	func importLeavesYoungHoldToRefresh(migrated: Bool) {
		let fuelHold = stored(row(1, -10_000, "Tankstelle Beispiel", "Reservierung", month: 12, pending: true))
		let payments = [12, 16, 20].map { row($0, -10_000, "Tankstelle Beispiel", "Kartenzahlung", month: 12) }
		let r = imported(payments, migrated: migrated, stored: [fuelHold])
		#expect(r.marked.isEmpty)
		#expect(r.added.map(\.review) == [nil, nil, nil])
		// The bank offers 90 days and no longer sends the hold.
		let after = history([fuelHold], after: r)
		let refreshed = late(payments.map(fresh), stored: after, from: Day(year: 2026, month: 9, day: 24))
		#expect(refreshed.dropped == [fuelHold.id])
		let rows = history(after, after: refreshed)
		#expect(rows.map(\.review) == [nil, nil, nil])
		#expect(sum(rows) == -30_000)
	}

	@Test("An open hold of 13 days ago and another payment of its amount in a file both count")
	func importBesideOpenHold() {
		let open = hold(10, month: 12)
		let after = history([open], after: imported([booking()], migrated: false, stored: [open]))
		#expect(after.map(\.review) == [nil, nil])
		#expect(sum(after) == -100_000)
	}

	@Test("A reference that a deleted booking of the account has too replaces no old pending row, for a refresh and for a file", arguments: [false, true])
	func referenceOfDeletedBooking(refreshed: Bool) {
		// A standing order sends one reference every month. The user deleted the booking of October.
		let october = stored(booking(1, month: 10, e2e: "MIETE"))
		let november = hold(2, e2e: "MIETE")
		let december = booking(1, e2e: "MIETE")
		let r = merge(refreshed ? refresh([december], from: day(23)) : .file([december]), stored: [november],
			deleted: [DeletedTransaction(october, deletedAt: now)], at: noon(23, month: 12))
		#expect(r.booked.isEmpty && r.dropped.isEmpty)
		#expect(r.marked.map(\.id) == [november.id])
		#expect(r.added.map(\.review) == [.unclearBooking])
	}

	@Test("A mark of an import that the user resolved does not come back with a repeat of the import or a refresh", arguments: [false, true])
	func resolvedImportMarkStaysResolved(migrated: Bool) throws {
		let pending = hold()
		let marked = history([pending], after: imported([booking()], migrated: migrated, stored: [pending]))
		var booked = try #require(marked.first { !$0.isPending })

		// The user deletes the pending row and checks the booked one.
		booked.markChecked()
		#expect(booked.review == nil)
		let deleted = [DeletedTransaction(pending, deletedAt: now)]
		for r in [imported([booking()], migrated: migrated, stored: [booked], deleted: deleted),
			merge(refresh([booking()], from: day(23)), stored: [booked], deleted: deleted, at: noon(23, month: 12))] {
			#expect(changesNothing(r))
			#expect(history([booked], after: r).map(\.review) == [nil])
		}

		// The user only checks the booked row. The pending row keeps its mark and counts in no sum.
		let checked = marked.map { $0.isPending ? $0 : booked }
		for r in [imported([booking()], migrated: migrated, stored: checked), late([booking()], stored: checked)] {
			#expect(changesNothing(r))
			let after = history(checked, after: r)
			#expect(after.first { !$0.isPending }?.review == nil)
			#expect(sum(after) == -50_000)
		}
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
