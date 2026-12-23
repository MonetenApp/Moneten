import Foundation
import Testing
import TestSupport
@testable import Domain

/// "Keep the day of a pending transaction without a date" (issue #684): the bank sends a pending row without a day, so each
/// refresh delivers it with its own day.
extension ReconcileTests {
	func undatedRow(_ d: Int, _ name: String = "Hotel Beispiel", _ minor: Int64 = -50_000, purpose: String = "Reservierung", month: Int = 11, e2e: String? = nil) -> Transaction {
		row(d, minor, name, purpose, month: month, pending: true, e2e: e2e)
	}

	/// The refresh on `d`, whose answer has `undated` with that day and `others` with days of the bank.
	func refresh(undated: [Transaction], others: [Transaction] = [], from: Day? = Day(year: 2026, month: 11, day: 1)) -> Delivery {
		.refresh(RefreshResult(balance: nil, transactions: FetchedTransactions(rows: others + undated, from: from, undated: Set(undated.map(\.id)))))
	}

	@Test("A pending row without a date keeps the day of the first refresh, the comment, the category, and the checkmark, also after more than 7 days")
	func undatedKeepsItsDay() throws {
		let travel = Domain.Category(position: 0, name: "Travel")
		let first = merge(refresh(undated: [undatedRow(10)]), at: noon(10, month: 11))
		var row = try #require(first.added.first)
		#expect(row.bookingDate == day(10))
		row.comment = "Trip"
		row.categoryID = travel.id
		row.categorizedBy = .manual
		row.isChecked = true
		for d in [10, 11, 17, 18, 30] {
			let r = merge(refresh(undated: [undatedRow(d)]), stored: [row], categories: [travel], at: noon(d, month: 11))
			#expect(r.added.isEmpty && r.dropped.isEmpty && r.marked.isEmpty && r.updated.isEmpty, "refresh on \(d) November")
			#expect(history([row], after: r) == [row])
		}
	}

	@Test("An undated pending row whose name alone, purpose alone, or reference is known keeps its day, for up to 7 days when its purpose changes",
		arguments: [("", "Reservierung", nil), ("Hotel Beispiel", "", nil), ("", "", nil), ("Hotel Beispiel", "Neu", nil), ("", "Neu", "RES-4711")] as [(String, String, String?)])
	func undatedWithFewFields(name: String, purpose: String, reference: String?) {
		let stored = stored(undatedRow(10, name, purpose: purpose == "Neu" ? "Alt" : purpose, e2e: reference))
		for d in [17, 24] where purpose != "Neu" || d == 17 {
			let r = merge(refresh(undated: [undatedRow(d, name, purpose: purpose, e2e: reference)]), stored: [stored], at: noon(d, month: 11))
			#expect(r.added.isEmpty && r.dropped.isEmpty)
			#expect(history([stored], after: r).map(\.id) == [stored.id])
			#expect(history([stored], after: r).map(\.bookingDate) == [day(10)])
		}
	}

	@Test("The booking of an undated pending row replaces it and keeps the comment, within 7 days of the first refresh")
	func undatedIsBooked() {
		var pending = stored(undatedRow(10))
		pending.comment = "Trip"
		let r = merge(refresh(undated: [], others: [row(14, -50_000, "Hotel Beispiel", "Aufenthalt")]), stored: [pending], at: noon(15, month: 11))
		#expect(r.booked.map(\.id) == [pending.id])
		#expect(r.booked.map(\.comment) == ["Trip"])
		#expect(r.added.isEmpty && r.dropped.isEmpty)
		#expect(sum(history([pending], after: r)) == -50_000)
	}

	@Test("A late booking of an undated pending row from before the refresh replaces it by the reference, or is marked, and the amount counts once",
		arguments: ["RES-4711", nil])
	func undatedIsBookedLate(reference: String?) {
		var pending = stored(undatedRow(13, e2e: reference))
		pending.comment = "Trip"
		let waiting = merge(refresh(undated: [undatedRow(20, month: 12, e2e: reference)], from: day(20)), stored: [pending], at: noon(20, month: 12))
		#expect(waiting.added.isEmpty && waiting.dropped.isEmpty && waiting.updated.isEmpty)
		let r = late([booking(e2e: reference)], stored: [pending])
		let after = history([pending], after: r)
		#expect(sum(after) == -50_000)
		if reference == nil {
			#expect(r.marked.map(\.id) == [pending.id])
		} else {
			#expect(r.booked.map(\.id) == [pending.id])
			#expect(r.booked.map(\.comment) == ["Trip"])
		}
	}

	@Test("Two equal undated pending rows of one refresh stay two in every later refresh, and a third one gets the new day")
	func equalUndatedRows() {
		var all = history([], after: merge(refresh(undated: [undatedRow(10), undatedRow(10)]), at: noon(10, month: 11)))
		#expect(all.count == 2)
		all[0].comment = "Mine"
		for d in [11, 25] {
			let r = merge(refresh(undated: [undatedRow(d), undatedRow(d)]), stored: all, at: noon(d, month: 11))
			#expect(history(all, after: r) == all)
		}
		let r = merge(refresh(undated: [undatedRow(25), undatedRow(25), undatedRow(25)]), stored: all, at: noon(25, month: 11))
		#expect(r.added.map(\.bookingDate) == [day(25)])
		#expect(r.dropped.isEmpty)
		// The bank dropped one of them.
		let one = merge(refresh(undated: [undatedRow(26)]), stored: all, at: noon(26, month: 11))
		#expect(one.dropped.count == 1 && one.added.isEmpty)
	}

	@Test("Undated pending rows of one amount with different names each keep their own day, in either order")
	func undatedNamesStayApart() {
		let hotel = stored(undatedRow(10)), train = stored(undatedRow(12, "Bahn Beispiel"))
		for rows in permutations([undatedRow(24), undatedRow(24, "Bahn Beispiel")]) {
			let r = merge(refresh(undated: rows), stored: [hotel, train], at: noon(24, month: 11))
			#expect(r.added.isEmpty && r.dropped.isEmpty && r.updated.isEmpty)
		}
	}

	@Test("An undated pending row does not take the day of an equal pending row that the bank sends with its day")
	func undatedBesideDated() {
		let dated = stored(row(9, -50_000, "Hotel Beispiel", "Reservierung", pending: true)), undated = stored(undatedRow(10))
		for all in permutations([dated, undated]) {
			let r = merge(refresh(undated: [undatedRow(24)], others: [fresh(dated)]), stored: all, at: noon(24, month: 11))
			#expect(r.added.isEmpty && r.dropped.isEmpty && r.updated.isEmpty)
		}
		let alone = merge(refresh(undated: [undatedRow(24)], others: [fresh(dated)]), stored: [dated], at: noon(24, month: 11))
		#expect(alone.added.map(\.bookingDate) == [day(24)])
		#expect(alone.dropped.isEmpty && alone.updated.isEmpty)
	}

	@Test("A pending row with a date of the bank does not reserve the stored row of another counterparty, in either order of the stored rows")
	func undatedBesideDatedOfAnotherName() {
		var hotel = stored(undatedRow(10))
		hotel.comment = "Trip"
		let railway = stored(undatedRow(10, "Bahn Beispiel"))
		for all in permutations([hotel, railway]) {
			let dated = row(10, -50_000, "Bahn Beispiel", "Reservierung", pending: true)
			let r = merge(refresh(undated: [undatedRow(24)], others: [dated]), stored: all, at: noon(24, month: 11))
			#expect(r.added.isEmpty && r.dropped.isEmpty && r.updated.isEmpty)
		}
	}

	@Test("An undated pending row with another purpose does not take the day and the comment of an old row that the bank booked in the same answer")
	func undatedBesideBookingOfAnother() {
		var first = stored(undatedRow(1, "Café Beispiel", -320, purpose: "Kartenzahlung 1"))
		first.comment = "with Max"
		let r = merge(refresh(undated: [undatedRow(28, "Café Beispiel", -320, purpose: "Kartenzahlung 2")], others: [row(3, -320, "Café Beispiel", "Kartenzahlung 1")]),
			stored: [first], at: noon(28, month: 11))
		#expect(r.booked.map(\.id) == [first.id])
		#expect(r.booked.map(\.comment) == ["with Max"])
		#expect(r.added.map(\.bookingDate) == [day(28)])
	}

	@Test("Many undated pending rows of one amount get their days within the budget, equal ones and ones with other names",
		arguments: ["equal", "own names", "changed names"])
	func manyUndatedRows(kind: String) {
		let count = 1_000
		func name(_ i: Int, _ prefix: String) -> String { kind == "equal" ? "Shop" : "\(prefix)\(i) Beispiel" }
		let old = (0..<count).map { stored(undatedRow(1, name($0, "Shop"))) }
		let new = (0..<count).map { undatedRow(24, name($0, kind == "changed names" ? "Markt" : "Shop")) }
		let delivery = refresh(undated: new)
		var rows: [Transaction] = []
		let elapsed = ContinuousClock().measure { rows = UndatedPending.keepingDays(new, of: delivery, stored: old, deleted: []) }
		#expect(rows.count(where: { $0.bookingDate == day(1) }) == (kind == "changed names" ? 0 : count))
		print("undated pending rows, \(kind), \(count): \(elapsed), budget \(budget(.milliseconds(200)))")
		#if !DEBUG
		#expect(elapsed < budget(.milliseconds(200)))
		#endif
	}

	@Test("A pending row without a date that the user deleted stays deleted, and one of a new amount is new")
	func undatedDeleted() {
		let deleted = DeletedTransaction(stored(undatedRow(10)), deletedAt: noon(10, month: 11))
		let r = merge(refresh(undated: [undatedRow(24), undatedRow(24, "Hotel Beispiel", -50_100)]), deleted: [deleted], at: noon(24, month: 11))
		#expect(r.added.map(\.amountMinor) == [-50_100])
	}

	@Test("An undated pending row whose day or name the user edited keeps the edit")
	func undatedEdited() throws {
		var pending = stored(undatedRow(10))
		pending.original = OriginalValues(pending)
		pending.bookingDate = day(3)
		pending.name = "My hotel"
		let r = merge(refresh(undated: [undatedRow(24)]), stored: [pending], at: noon(24, month: 11))
		#expect(history([pending], after: r) == [pending])
	}
}
