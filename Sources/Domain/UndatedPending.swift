/// The day of a pending row that the bank sent without any date (`FetchedTransactions.undated`, issue #684). The row carries
/// the day of its refresh, which is another one each time and says nothing about the transaction. So the merge gives it the
/// day of the stored pending row that it agrees with in everything else, before any step compares two days.
enum UndatedPending {
	private struct Source {
		let match: PendingMatch
		let day: Day
		let isDeleted: Bool
		/// A row that got its day from a refresh has no value date, so it comes first.
		let hasValueDate: Bool
	}

	/// `rows` of `delivery`, each undated one with the day of its stored or deleted row. Each stored row gives its day once,
	/// and none that a pending row with a date of the bank equals gives it, so equal rows stay apart.
	static func keepingDays(_ rows: [Transaction], of delivery: Delivery, stored: [Transaction], deleted: [DeletedTransaction]) -> [Transaction] {
		guard case let .refresh(result) = delivery, let undated = result.transactions?.undated, !undated.isEmpty else { return rows }
		let sources = stored.filter { $0.isPending && $0.isFetched }.map {
			Source(match: PendingMatch($0), day: $0.sourceBookingDate, isDeleted: false, hasValueDate: $0.sourceValues.valueDate != nil)
		} + deleted.filter { $0.isPending && $0.wasFetched }.map {
			Source(match: PendingMatch($0), day: $0.bookingDate, isDeleted: true, hasValueDate: false)
		}
		let byAmount = Dictionary(grouping: sources.indices, by: { sources[$0].match.amount })
		var taken = Set<Int>()
		for t in rows where t.isPending && !undated.contains(t.id) {
			let match = PendingMatch(t)
			if let same = byAmount[match.amount]?.first(where: { !taken.contains($0) && match.identity.fit(sources[$0].match.identity) != nil }) { taken.insert(same) }
		}
		var pairs: [(row: Int, source: Int, rank: Int)] = []
		for (i, t) in rows.enumerated() where undated.contains(t.id) {
			for s in byAmount[PendingMatch(t).amount] ?? [] where !taken.contains(s) {
				if let rank = rank(t, sources[s]) { pairs.append((i, s, rank)) }
			}
		}
		func order(_ pair: (row: Int, source: Int, rank: Int)) -> (Int, Int, Int, Int, Int, Int) {
			let source = sources[pair.source]
			return (pair.rank, source.isDeleted ? 1 : 0, source.hasValueDate ? 1 : 0, source.day.daysSince1970, pair.source, pair.row)
		}
		var dated = rows
		var paired = Set<Int>()
		for pair in pairs.sorted(by: { order($0) < order($1) }) where !paired.contains(pair.row) && !taken.contains(pair.source) {
			paired.insert(pair.row)
			taken.insert(pair.source)
			dated[pair.row].bookingDate = sources[pair.source].day
		}
		return dated
	}

	/// How well `t` agrees with a stored row when both have its day, the best one first, or nil.
	private static func rank(_ t: Transaction, _ source: Source) -> Int? {
		var t = t
		t.bookingDate = source.day
		let match = PendingMatch(t)
		guard !match.counterpartyConflicts(with: source.match) else { return nil }
		return switch match.identity.fit(source.match.identity) {
		case .exact: 0
		case .compatible: 1
		case nil: match.fits(source.match) ? 2 : nil
		}
	}
}
