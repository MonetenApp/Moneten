/// The day of a pending row that the bank sent without any date (`FetchedTransactions.undated`, issue #684). The row carries
/// the day of its refresh, which is another one each time and says nothing about the transaction. So the merge gives it the
/// day of the stored pending row that it belongs to, before any step compares two days.
enum UndatedPending {
	/// A row as the steps of the merge compare it, with one day for all, so that the days never decide whether two rows fit.
	private struct Row {
		let match: PendingMatch
		let day: Int

		init(_ t: Transaction) {
			day = t.sourceBookingDate.daysSince1970
			var t = t
			if t.original == nil { t.bookingDate = Self.oneDay } else { t.original?.bookingDate = Self.oneDay }
			match = PendingMatch(t)
		}

		init(_ d: DeletedTransaction) {
			day = d.bookingDate.daysSince1970
			var d = d
			d.bookingDate = Self.oneDay
			match = PendingMatch(d)
		}

		private static let oneDay = Day(year: 2000, month: 1, day: 1)

		var fields: Fields { Fields(key: match.identity.key, counterparty: match.identity.counterparty, endToEnd: match.identity.endToEnd, words: match.words) }

		/// How well a stored row fits, the best one first, or nil. A changed purpose needs the 7 days of `PendingMatch`, because
		/// a name proves nothing over a longer time.
		func rank(_ stored: Row) -> Int? {
			guard !match.counterpartyConflicts(with: stored.match) else { return nil }
			return switch match.identity.fit(stored.match.identity) {
			case .exact: 0
			case .entryText, .compatible: 1
			case nil: abs(day - stored.day) <= PendingMatch.maxDaysApart && match.fits(stored.match) ? 2 : nil
			}
		}
	}

	/// Equal rows find each other without a comparison of every pair.
	private struct Fields: Hashable {
		// The synthesized Hashable conformance reads these properties, which Periphery cannot see.
		// periphery:ignore
		let key: Identity.Key
		// periphery:ignore
		let counterparty: String?
		// periphery:ignore
		let endToEnd: String?
		// periphery:ignore
		let words: [Substring]
	}

	/// `rows` of `delivery`, each undated one with the day of its stored or deleted row. Each stored row gives its day once,
	/// and none that a pending row with a date of the bank equals gives it, so equal rows stay apart.
	static func keepingDays(_ rows: [Transaction], of delivery: Delivery, stored: [Transaction], deleted: [DeletedTransaction]) -> [Transaction] {
		guard case let .refresh(result) = delivery, let undated = result.transactions?.undated, !undated.isEmpty else { return rows }
		// In the order in which they give their day: a live row first, and first one without a value date, as a row that got its
		// day from a refresh has none.
		let live = stored.filter { $0.isPending && $0.isFetched }.sorted {
			($0.sourceValues.valueDate == nil ? 0 : 1, $0.sourceBookingDate) < ($1.sourceValues.valueDate == nil ? 0 : 1, $1.sourceBookingDate)
		}
		let dead = deleted.filter { $0.isPending && $0.wasFetched }.sorted { $0.bookingDate < $1.bookingDate }
		let sources = live.map(Row.init) + dead.map(Row.init)
		let days = live.map(\.sourceBookingDate) + dead.map(\.bookingDate)
		let byFields = Dictionary(grouping: sources.indices, by: { sources[$0].fields })
		let byAmount = Dictionary(grouping: sources.indices, by: { sources[$0].match.amount })
		var taken = Set<Int>()

		/// The stored row of each of `wanted`, the better fits first.
		func pair(_ wanted: [Int], where allowed: (Row, Row) -> Bool) -> [Int: Int] {
			var pairs: [Int: Int] = [:]
			var rest: [(index: Int, sources: [(index: Int, rank: Int)])] = []
			let delivered = wanted.map { ($0, Row(rows[$0])) }
			for (i, row) in delivered {
				guard let same = byFields[row.fields]?.first(where: { !taken.contains($0) && allowed(row, sources[$0]) }) else { continue }
				taken.insert(same)
				pairs[i] = same
			}
			for (i, row) in delivered where pairs[i] == nil {
				let fits = (byAmount[row.match.amount] ?? []).compactMap { s in
					taken.contains(s) || !allowed(row, sources[s]) ? nil : row.rank(sources[s]).map { (index: s, rank: $0) }
				}
				if !fits.isEmpty { rest.append((i, fits)) }
			}
			for rank in 0...2 {
				for (i, fits) in rest where pairs[i] == nil {
					guard let source = fits.first(where: { $0.rank == rank && !taken.contains($0.index) }) else { continue }
					taken.insert(source.index)
					pairs[i] = source.index
				}
			}
			return pairs
		}

		_ = pair(rows.indices.filter { rows[$0].isPending && !undated.contains(rows[$0].id) }) { $0.day == $1.day }
		var dated = rows
		for (i, source) in pair(rows.indices.filter { undated.contains(rows[$0].id) }, where: { _, _ in true }) { dated[i].bookingDate = days[source] }
		return dated
	}
}
