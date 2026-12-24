import Foundation

/// What one source delivered for one account.
public enum Delivery: Sendable {
	case refresh(RefreshResult)
	/// The rows of a file that the user imported. A file never removes a pending row and carries no balance.
	case file([Transaction])
	/// The rows of a MoneyMoney migration. Like a file, but every row the user deleted stays deleted, except
	/// the booked version of a deleted pending row.
	case migration([Transaction])
}

/// What the app keeps of a transaction that the user deleted: the fields that its identity comes from.
/// A later refresh that delivers the transaction again does not add it ("Deleted transactions stay
/// deleted"). A file import adds it again unless a refresh had delivered it. A MoneyMoney migration never adds it again. A deleted pending row never keeps out its booked version.
///
/// One record per deleted row. Deleting one of two identical rows absorbs one delivered copy, and the
/// stored row absorbs the other. The records go with their account.
public struct DeletedTransaction: Hashable, Sendable, Codable {
	public var accountID: UUID
	public var sourceID: String?
	public var fileIdentity: String?
	public var bookingDate: Day
	public var amountMinor: Int64
	public var currency: String
	public var isPending: Bool
	public var purpose: String
	public var counterpartyIBAN: String?
	public var endToEndReference: String?
	/// A refresh had delivered the row. Only then does the record keep a file import from adding it.
	public var wasFetched: Bool
	public var deletedAt: Date

	/// A deleted row with the source ID that it takes. The store finds the row by its other fields.
	public struct Relink: Hashable, Sendable {
		public var row: DeletedTransaction
		public var sourceID: String?

		public init(row: DeletedTransaction, sourceID: String?) {
			self.row = row
			self.sourceID = sourceID
		}
	}

	/// An edited row keeps the values of its source, so that the source cannot bring it back.
	public init(_ t: Transaction, deletedAt: Date) {
		let delivered = t.sourceValues
		accountID = t.accountID
		sourceID = t.sourceID
		fileIdentity = t.fileIdentity
		bookingDate = delivered.bookingDate
		amountMinor = delivered.amountMinor
		currency = t.currency
		isPending = t.isPending
		purpose = delivered.purpose
		counterpartyIBAN = t.counterpartyIBAN
		endToEndReference = t.endToEndReference
		wasFetched = t.isFetched
		self.deletedAt = deletedAt
	}
}

/// What a merge changes. Every row belongs to the merged account. Only `unsplit` overlaps `updated`.
/// `Store.merge` writes it in one transaction, and `Ledger.apply` takes it over.
public struct Reconciliation: Sendable, Equatable {
	/// New rows, in the order of the delivery: marked new, categorized by the rules, without a checkmark.
	/// A booked row whose pending version is unclear also carries `review`.
	public internal(set) var added: [Transaction] = []
	/// Stored pending rows that took the bank fields of their booked version. Each keeps its ID,
	/// comment, checkmark, hand-set category, and new mark. The rules ran again on it. The booking of an import
	/// adds its own comment, checkmark, and hand-set category (`Transaction.takeImportedFields`).
	public internal(set) var booked: [Transaction] = []
	/// Stored rows that a source with IDs delivered with changed bank fields, that took over the source
	/// ID of the delivered row, that a refresh delivered for the first time, or that took the comment, the checkmark,
	/// or the category of an import. User fields kept.
	public internal(set) var updated: [Transaction] = []
	/// Stored pending rows that now carry `review` and no checkmark, because more than one row could be their
	/// booked version. A row that had the mark already and the checkmark of the user loses the checkmark.
	public internal(set) var marked: [Transaction] = []
	/// Stored pending rows that the bank dropped. Never a booked row.
	public internal(set) var dropped: [UUID] = []
	/// Corrected originals in `updated` whose split parts must be removed.
	public internal(set) var unsplit: [UUID] = []
	/// Delivered rows that were stored already, or that the user deleted. A stored row that such a delivered
	/// row changed is in `updated` as well.
	public internal(set) var skipped = 0
	/// Deleted rows that keep out a row of a migration and take its source ID, so the balance of a migrated account
	/// counts them as rows of the source while the source has them. Only a migration fills it.
	public internal(set) var relinked: [DeletedTransaction.Relink] = []
	/// The account with the balance and the date of this refresh, and the mark of missing older transactions. On its
	/// first refresh with a balance, or when the day of the balance passes a manual row of a derived value, it also
	/// has the initial balance that follows from them. A file gives it only when a manual row that it matches moves a
	/// derived initial balance. Nil when nothing of the account changed.
	public internal(set) var account: Account?
	/// The positions that replace those of the account, with the IDs of the stored positions of the same
	/// securities. Nil when the delivery brought none.
	public internal(set) var holdings: Holdings?
	/// Set when the balance of a refresh, or a manual row that a refresh passes or a file matches, gives an initial balance
	/// above `Money.maxMinorUnits`. `account` then keeps the old initial balance, and the store refuses the whole
	/// delivery, so the account keeps its last state and shows why.
	public internal(set) var refusal: InitialBalanceTooLarge?

	public init() {}

	/// All positions of one portfolio after a refresh.
	public struct Holdings: Sendable, Equatable {
		public let accountID: UUID
		public let holdings: [Holding]
	}
}

/// Merges what a source delivered for one account into the stored history of that account.
///
/// Pure: the same input gives the same result, and merging the same delivery into the result gives
/// nothing to write except the balance. `stored` must be all live rows of `account`, and `deleted` all
/// its deleted rows, and `holdings` all its stored positions. Delivered rows are read for their bank fields
/// and a category set by hand, which a refresh never sends. The comment and the checkmark count only from a file or a migration.
public func reconcile(_ delivery: Delivery, into account: Account, stored: [Transaction], deleted: [DeletedTransaction],
	holdings: [Holding] = [], split: Set<UUID> = [], rules: Categorizer, now: Date) -> Reconciliation {
	reconcile(delivery, into: account, stored: stored, deleted: deleted, holdings: holdings, split: split, rules: rules, now: now, checkpoint: { _ in })
}

/// `checkpoint` receives the number of delivered rows compared so far and may throw to stop the comparison, as a
/// canceled migration does.
public func reconcile(_ delivery: Delivery, into account: Account, stored all: [Transaction], deleted: [DeletedTransaction],
	holdings: [Holding] = [], split: Set<UUID> = [], rules: Categorizer, now: Date, checkpoint: (Int) throws -> Void) rethrows -> Reconciliation {
	try checkpoint(0)
	// A closed account is left out of every refresh. A refresh that was already running when the user closed the account
	// still delivers, and its rows, its balance, and its pending rows must not undo the clearing entry. The check runs in the
	// write of the merge, so no delivery passes it after the close was stored.
	if delivery.isFetched, account.isClosed { return Reconciliation() }
	// No bank delivers a row that the user added by hand, so a refresh never pairs one: a delivered row with its
	// day, amount, and purpose is another booking. A file still pairs it, so the same cash rows from a file add no copies,
	// and from then on the row is a booking of that file, which the refresh pairs.
	// The scan comes first, because a copy of 50,000 rows on each refresh costs more than it.
	let stored = delivery.isFetched && all.contains(where: \.isOnlyManual) ? all.filter { !$0.isOnlyManual } : all
	let fetched = delivery.isFetched
	let honored = deleted.filter(delivery.honors)
	let rows = UndatedPending.keepingDays(delivery.rows, of: delivery, stored: stored, deleted: honored)
	let today = Day(now)
	// A source that moves bookings pairs on a fixed order of the rows, so that no order decides a move (`MovedBookings`).
	let partners = delivery.maxBookingShift > 0
		? try canonicalPartners(of: rows, stored: stored, deleted: honored, delivery: delivery, today: today, checkpoint: { try checkpoint(0) })
		: try partners(of: rows, stored: stored, deleted: honored, delivery: delivery, today: today, checkpoint: { try checkpoint(0) })
	let taken = Set(partners.compactMap { partner -> Int? in
		if case let .live(j) = partner?.slot { j } else { nil }
	})
	let released = stored.indices.filter { stored[$0].isPending && !taken.contains($0) }
	let fresh = rows.indices.filter { partners[$0] == nil && !rows[$0].isPending }
	var bookings = try Bookings(pending: released.map { ($0, stored[$0]) }, booked: fresh.map { ($0, rows[$0]) }, checkpoint: { try checkpoint(0) })
	let moved = MovedBookings(delivery, rows: rows, stored: stored, partners: partners, fresh: Set(fresh.filter { bookings.ofBooked[$0] == nil }))
	// The next refresh finds the booking of a file or a migration stored, so only this merge can see that it is new.
	bookings.addLate(pending: released.filter { stored[$0].isFetched && delivery.decidesLate(stored[$0].sourceBookingDate, today: today) },
		booked: fresh.filter { moved.ofDelivered[$0] == nil }, stored: stored, deleted: deleted, rows: rows)
	// An edited row counts by the day of its source, as the pairing and the drop below read it.
	let future = Set(released.filter { !stored[$0].isFetched && stored[$0].sourceBookingDate >= today && stored[$0].review == nil })

	var r = Reconciliation()
	for (i, delivered) in rows.enumerated() {
		try checkpoint(i)
		if let partner = partners[i] {
			guard case let .live(j) = partner.slot else {
				if case let .deleted(k) = partner.slot, delivery.isMigration, let id = delivered.sourceID,
					partner.evidence == .sourceID || Identity.remote(honored[k].sourceID) == nil {
					let row = honored[k]
					let linked = Transaction.linkedID(id, pending: row.isPending, sourcePending: delivered.isPending)
					if linked != row.sourceID { r.relinked.append(DeletedTransaction.Relink(row: row, sourceID: linked)) }
				}
				r.skipped += 1
				continue
			}
			let live = stored[j]
			var next = live
			switch partner.evidence {
			case .sourceID:
				// A migration only books a pending row. Any other change could undo a booking or an edit
				// that the app made since the earlier run. Only the link follows the source.
				if delivery.isMigration, !(live.isPending && !delivered.isPending) {
					next.sourceID = delivered.sourceID.map { Transaction.linkedID($0, pending: live.isPending, sourcePending: delivered.isPending) }
					break
				}
				if delivered.isPending && !live.isPending { break }
				next = live.takingBankFields(of: delivered)
				if split.contains(live.id) {
					// An edited amount stays, so the amount that the source delivered tells whether the bank changed it.
					if next.amount != live.amount || next.sourceAmountMinor != live.sourceAmountMinor {
						next.review = .splitUndone
						r.unsplit.append(live.id)
						rules.categorize(&next)
					}
				} else if next != live { rules.categorize(&next) }
			case .pending:
				next = live.takingBankFields(of: delivered)
				if next != live { rules.categorize(&next) }
				fallthrough
			case .fingerprint, .relaxedFile:
				if let id = delivered.sourceID, Identity.remote(next.sourceID) == nil {
					next.sourceID = Transaction.linkedID(id, pending: live.isPending, sourcePending: delivered.isPending)
				}
				// A row that an earlier version stored lacks these, and the source reports them now. The row keeps its other fields.
				if next.originalAmount == nil { next.originalAmount = delivered.originalAmount }
				if next.deviatingParty == nil { next.deviatingParty = delivered.deviatingParty }
			}
			if fetched { next.isFetched = true }
			// A manual row that a file matched is a booking of that file from now on, so its deletion keeps a record.
			if case .file = delivery, next.fileIdentity == nil, live.isPending || delivered.isPending || live.isManual { next.fileIdentity = delivered.fileIdentity }
			if case .file = delivery, delivered.isPending, Identity(next).endToEnd == nil {
				next.endToEndReference = Identity(delivered).endToEnd
			}
			// A row that an earlier migration linked keeps its fields, as it keeps every other change since that run.
			if !fetched, !(delivery.isMigration && partner.evidence == .sourceID) { next.takeImportedFields(of: delivered) }
			if live.isPending && !next.isPending {
				if !delivery.isMigration, let id = next.sourceID { next.sourceID = Transaction.linkedID(id, pending: false, sourcePending: true) }
				r.booked.append(next)
			} else {
				r.skipped += 1
				if next != live { r.updated.append(next) }
			}
		} else if case let .pair(j) = bookings.ofBooked[i] {
			var next = stored[j].takingBankFields(of: delivered)
			if case .file = delivery, next.fileIdentity == nil { next.fileIdentity = delivered.fileIdentity }
			// A row of the source that a file or a bank books counts as imported until the source books it too.
			if !delivery.isMigration, let id = next.sourceID { next.sourceID = Transaction.linkedID(id, pending: false, sourcePending: true) }
			// Only an import brings these fields. A rule can search the comment, so it comes before the rules.
			if !fetched { next.takeImportedFields(of: delivered, booking: true) }
			rules.categorize(&next)
			if fetched { next.isFetched = true }
			r.booked.append(next)
		} else if let j = moved.ofDelivered[i] {
			// The source moved a booked row to another day: the stored row takes its day and texts and keeps the user fields.
			// The amount stays, so a split stays, and so does the category of its original.
			var next = stored[j].takingBankFields(of: delivered)
			if next != stored[j], !split.contains(stored[j].id) { rules.categorize(&next) }
			r.skipped += 1
			if next != stored[j] { r.updated.append(next) }
		} else {
			var t = Transaction(arriving: delivered, in: account.id, fetched: fetched)
			t.review = bookings.ofBooked[i] == .review ? .unclearBooking : nil
			rules.categorize(&t)
			r.added.append(t)
		}
	}
	for j in released {
		try checkpoint(rows.count)
		let pending = stored[j]
		switch bookings.ofPending[j] {
		case .pair: break
		case .review:
			if pending.review == nil || pending.isChecked {
				var t = pending
				t.review = .unclearBooking
				t.isChecked = false
				r.marked.append(t)
			}
		case nil where future.contains(j): break
		case nil:
			if delivery.covers(pending.sourceBookingDate), pending.review == nil || pending.isChecked { r.dropped.append(pending.id) }
		}
	}
	// A balance whose transactions failed would set the value without the rows that the next refresh brings.
	var rowsFailed = false
	var balanceArrived = false
	var bringsFirst = false
	var a = account
	if case let .refresh(result) = delivery {
		rowsFailed = result.transactionFailure != nil
		bringsFirst = result.bringsFirstTransactions
		// The mark goes into the same write as the rows, so a failed merge changes neither.
		a.missesOlderTransactions = result.missesOlder(after: account.missesOlderTransactions)
		if let balance = result.balance, balance.currency == account.currency {
			var fresh = a
			fresh.bankBalanceMinor = balance.minorUnits
			fresh.bankBalanceDate = result.balanceDate ?? now
			fresh.bankBalanceIsOutdated = false
			if result.isPortfolio { fresh.kind = .portfolio }
			// A portfolio shows only its value. Every other account takes what this refresh reports, so a currency or
			// bonus points that the source no longer reports disappear.
			fresh.otherBankBalances = fresh.kind == .portfolio ? [] : result.otherBalances
			fresh.bonusPoints = fresh.kind == .portfolio ? nil : result.bonusPoints
			// A new day that passes a manual row sets a derived value with the rows up to that day. Without them the
			// crossing would be used up, and the refresh that brings them would leave the value: a planned -50,00 €
			// and its booking would both count. So the account keeps its balance until a refresh brings the rows.
			if !(rowsFailed && account.followsBankBalance && passesManualRow(of: all, from: account, to: fresh)) {
				a = fresh
				balanceArrived = true
			}
		}
		if !balanceArrived, a.bankBalanceMinor != nil {
			// The bank may have booked these rows before or after it reported the old balance, also on the same day.
			let day = Day(a.bankBalanceDate ?? now)
			func share(_ t: Transaction) -> Int64 { a.bankBalance(through: day, holds: t) ? t.amountMinor : 0 }
			let changed = r.booked + r.updated
			let ids = Set(changed.map(\.id))
			let before = Dictionary(uniqueKeysWithValues: all.lazy.filter { ids.contains($0.id) }.map { ($0.id, share($0)) })
			if (r.added + changed).contains(where: { share($0) != before[$0.id] ?? 0 }) { a.bankBalanceIsOutdated = true }
		}
		if balanceArrived || a != account { r.account = a }
	}
	if !rowsFailed, (a.derivesInitialBalance && balanceArrived) || a.followsBankBalance && (bringsFirst || passesManualRow(of: all, from: account, to: a)) {
		// The first refresh with a balance derives the initial balance. A new day of the bank balance that passes a
		// manual row sets a derived one by the same rule, whether the bank booked the row or not: the fresh bank
		// balance is the truth, so this also takes in a difference that an older bank row left. The first transactions after
		// refreshes with the balance alone set a derived one too, because it stands for all of them until then. A row of the bank
		// alone leaves the value for the calibration proposal. Dropped and marked rows are pending and do not count.
		let changed = Dictionary(uniqueKeysWithValues: (r.booked + r.updated).map { ($0.id, $0) })
		if !a.deriveInitialBalance(from: all.map { changed[$0.id] ?? $0 } + r.added) { r.refusal = InitialBalanceTooLarge(accountName: account.name) }
		r.account = a
	} else if case .file = delivery, a.followsBankBalance, let date = a.bankBalanceDate {
		// A manual row that the file matched moves the value only by its own change, as an edit does.
		let manual = Dictionary(uniqueKeysWithValues: all.lazy.filter(\.isManual).map { ($0.id, $0) })
		let move = a.moveForManualRows((r.updated + r.booked).compactMap { new in manual[new.id].map { (old: $0, new: new) } }, through: Day(date))
		if move != 0 {
			// The move is exact, so an initial balance beyond the limit is refused and the account keeps the old one.
			if let value = Int64(limitedAmount: Int128(a.initialBalanceMinor) + move) { a.initialBalanceMinor = value } else { r.refusal = InitialBalanceTooLarge(accountName: account.name) }
			r.account = a
		}
	}
	if case let .refresh(result) = delivery, let delivered = result.holdings {
		// A connector need not know the account, as a setup fetches the positions before their account exists.
		let owned = delivered.map { var holding = $0; holding.accountID = account.id; return holding }
		r.holdings = Reconciliation.Holdings(accountID: account.id, holdings: Holding.identify(owned, stored: holdings))
	}
	try checkpoint(rows.count)
	return r
}

extension Delivery {
	var rows: [Transaction] {
		switch self {
		case let .refresh(result): (result.transactions?.rows ?? []).map { var t = $0; t.fileIdentity = nil; return t }
		case let .file(rows): rows.map { var t = $0; t.fileIdentity = t.originalFileIdentity; return t }
		case let .migration(rows): rows.map { var t = $0; t.fileIdentity = nil; return t }
		}
	}

	var isFetched: Bool {
		if case .refresh = self { true } else { false }
	}

	var isMigration: Bool {
		if case .migration = self { true } else { false }
	}

	func covers(_ day: Day) -> Bool {
		guard case let .refresh(result) = self, let answer = result.transactions else { return false }
		return answer.from.map { day >= $0 } ?? true
	}

	/// Whether `Bookings.addLate` decides a fetched pending row of `day`. An import does not know which days the bank offers.
	/// It leaves the last 30 days to the next refresh, which drops a row that the bank no longer sends. A mark would keep it.
	func decidesLate(_ day: Day, today: Day) -> Bool {
		isFetched ? !covers(day) : today.daysSince1970 - day.daysSince1970 > 30
	}

	func honors(_ deleted: DeletedTransaction) -> Bool {
		switch self {
		case .file: deleted.wasFetched
		case .refresh, .migration: true
		}
	}
}

enum Slot: Hashable {
	case live(Int)
	case deleted(Int)
}

struct Partner {
	enum Evidence { case sourceID, fingerprint, pending, relaxedFile }

	let slot: Slot
	let evidence: Evidence
}

/// Each step takes rows out of the pool, so a weaker rule never takes a row that a stronger one claimed.
/// At each step a stored row comes before a deleted one.
func partners(of rows: [Transaction], stored: [Transaction], deleted: [DeletedTransaction], checkpoint: () throws -> Void) rethrows -> [Partner?] {
	var result = [Partner?](repeating: nil, count: rows.count)
	var taken = Set<Slot>()
	let ids = Set(rows.compactMap(\.sourceID))
	if !ids.isEmpty {
		var byID: [String: [Slot]] = [:]
		for (j, t) in stored.enumerated() {
			try checkpoint()
			if let id = t.sourceID.map(Transaction.matchingID), ids.contains(id) { byID[id, default: []].append(.live(j)) }
		}
		for (k, d) in deleted.enumerated() {
			try checkpoint()
			if let id = d.sourceID.map(Transaction.matchingID), ids.contains(id) { byID[id, default: []].append(.deleted(k)) }
		}
		func isDeletedPending(_ slot: Slot) -> Bool {
			if case let .deleted(k) = slot { deleted[k].isPending } else { false }
		}
		for (i, t) in rows.enumerated() {
			try checkpoint()
			guard let id = t.sourceID, let slots = byID[id] else { continue }
			let free = slots.filter { !taken.contains($0) }
			if let slot = free.first(where: { t.isPending || !isDeletedPending($0) }) {
				taken.insert(slot)
				result[i] = Partner(slot: slot, evidence: .sourceID)
			} else if let used = free.first {
				// A deleted pending row does not block its booked version, also when both carry the same ID.
				// The booked version uses it up, so it cannot absorb another pending row later.
				taken.insert(used)
			}
		}
	}
	let days = Set(rows.map(\.bookingDate))
	var candidates: [Identity.Key: [(slot: Slot, identity: Identity)]] = [:]
	for (j, t) in stored.enumerated() where days.contains(t.sourceBookingDate) && !taken.contains(.live(j)) {
		try checkpoint()
		let identity = Identity(t)
		for key in identity.storedKeys { candidates[key, default: []].append((.live(j), identity)) }
	}
	for (k, d) in deleted.enumerated() where days.contains(d.bookingDate) && !taken.contains(.deleted(k)) {
		try checkpoint()
		let identity = Identity(d)
		for key in identity.storedKeys { candidates[key, default: []].append((.deleted(k), identity)) }
	}
	let identities = rows.map(Identity.init)
	for step in Identity.steps {
		for i in rows.indices where result[i] == nil {
			try checkpoint()
			let delivered = identities[i]
			let matches = delivered.keys(for: step.fit).compactMap { key in
				candidates[key]?.first { !taken.contains($0.slot) && step.accepts(delivered, $0.identity) }
			}
			guard let match = matches.first(where: { if case .live = $0.slot { true } else { false } }) ?? matches.first else { continue }
			taken.insert(match.slot)
			result[i] = Partner(slot: match.slot, evidence: .fingerprint)
		}
	}
	return result
}

func partners(of rows: [Transaction], stored: [Transaction], deleted: [DeletedTransaction], delivery: Delivery, today: Day, checkpoint: () throws -> Void) rethrows -> [Partner?] {
	let days = Set(rows.flatMap { t in
		let day = t.bookingDate.daysSince1970
		return (-PendingMatch.maxDaysApart...PendingMatch.maxDaysApart).map { day + $0 }
	})
	let amounts = Set(rows.map(\.amountMinor))
	let ids = Set(rows.compactMap(\.sourceID))
	let fileIDs = Set(rows.compactMap(\.fileIdentity))
	let references = Set(rows.filter(\.isPending).compactMap(\.endToEndReference).filter { !$0.isEmpty && $0 != "NOTPROVIDED" })
	func relevant(day: Day, amount: Int64, sourceID: String?, fileIdentity: String?, reference: String?) -> Bool {
		(days.contains(day.daysSince1970) && amounts.contains(amount)) || sourceID.map { ids.contains(Transaction.matchingID($0)) } == true
			|| fileIdentity.map { fileIDs.contains($0) } == true
			|| reference.map { references.contains($0) } == true
	}
	// An edited row is found by the values of its source.
	let live = stored.indices.filter { relevant(day: stored[$0].sourceBookingDate, amount: stored[$0].sourceAmountMinor, sourceID: stored[$0].sourceID, fileIdentity: stored[$0].fileIdentity, reference: stored[$0].endToEndReference) }
	let dead = deleted.indices.filter { relevant(day: deleted[$0].bookingDate, amount: deleted[$0].amountMinor, sourceID: deleted[$0].sourceID, fileIdentity: deleted[$0].fileIdentity, reference: deleted[$0].endToEndReference) }
	if rows.allSatisfy({ !$0.isPending }), stored.allSatisfy({ !$0.isPending }), deleted.allSatisfy({ !$0.isPending }),
		live.allSatisfy({ stored[$0].fileIdentity == nil }), dead.allSatisfy({ deleted[$0].fileIdentity == nil }) {
		return try partners(of: rows, stored: stored, deleted: deleted, checkpoint: checkpoint)
	}

	enum Priority: Int { case identity, bookedFingerprint, reference, fetchedPending, filePending }
	struct Candidate {
		let delivered: Int
		let slot: Slot
		let priority: Priority
		let historical: Int
		let identityTombstone: Int
		let fit: Int
		let distance: Int
		let evidence: Partner.Evidence
		var legacy = false
	}
	let matches: [PendingMatch] = rows.map(PendingMatch.init)
	let liveMatches = Dictionary(uniqueKeysWithValues: live.map { ($0, PendingMatch(stored[$0])) })
	let deadMatches = Dictionary(uniqueKeysWithValues: dead.map { ($0, PendingMatch(deleted[$0])) })
	let incoming: [Identity] = matches.map(\.identity)
	let identifiedBookings: [Int] = rows.indices.filter { (i: Int) -> Bool in
		!rows[i].isPending && incoming[i].sourceID != nil
	}
	let bookedByID: [String: [Int]] = Dictionary(grouping: identifiedBookings, by: { (i: Int) -> String in incoming[i].sourceID! })
	var byDay: [Int: [Slot]] = [:]
	var byKey: [Identity.Key: [Slot]] = [:]
	var byReference: [String: [Slot]] = [:]
	var byFileIdentity: [String: [Slot]] = [:]
	var byID: [String: [Slot]] = [:]
	for j in live {
		try checkpoint()
		let t = stored[j]
		byDay[liveMatches[j]!.day, default: []].append(.live(j))
		for key in liveMatches[j]!.identity.storedKeys { byKey[key, default: []].append(.live(j)) }
		if let reference = liveMatches[j]!.identity.endToEnd { byReference[reference, default: []].append(.live(j)) }
		if let id = t.fileIdentity { byFileIdentity[id, default: []].append(.live(j)) }
		if let id = t.sourceID { byID[Transaction.matchingID(id), default: []].append(.live(j)) }
	}
	for k in dead {
		try checkpoint()
		let d = deleted[k]
		byDay[deadMatches[k]!.day, default: []].append(.deleted(k))
		for key in deadMatches[k]!.identity.storedKeys { byKey[key, default: []].append(.deleted(k)) }
		if let reference = deadMatches[k]!.identity.endToEnd { byReference[reference, default: []].append(.deleted(k)) }
		if let id = d.fileIdentity { byFileIdentity[id, default: []].append(.deleted(k)) }
		if let id = d.sourceID { byID[Transaction.matchingID(id), default: []].append(.deleted(k)) }
	}
	var candidates: [Candidate] = []

	for (i, t) in rows.enumerated() {
		try checkpoint()
		let initialSlots: [Slot] = (t.isPending ? byDay[matches[i].day] : byKey[incoming[i].key]) ?? []
		var slots: Set<Slot> = Set(initialSlots)
		if !t.isPending { for key in incoming[i].keys(for: .entryText) { slots.formUnion(byKey[key] ?? []) } }
		if let id = t.sourceID { slots.formUnion(byID[id] ?? []) }
		if let id = t.fileIdentity { slots.formUnion(byFileIdentity[id] ?? []) }
		if t.isPending, let reference = incoming[i].endToEnd { slots.formUnion(byReference[reference] ?? []) }
		if t.isPending && !delivery.isMigration {
			for offset in -PendingMatch.maxDaysApart...PendingMatch.maxDaysApart where offset != 0 {
				slots.formUnion(byDay[matches[i].day + offset] ?? [])
			}
		}
		for slot in slots {
			let identity: Identity
			let match: PendingMatch
			let fetched: Bool
			let future: Bool
			switch slot {
			case let .live(j):
				identity = liveMatches[j]!.identity
				match = liveMatches[j]!
				fetched = stored[j].isFetched
				let day = stored[j].sourceBookingDate
				future = !stored[j].isFetched && stored[j].review == nil && day >= today && delivery.covers(day)
			case let .deleted(k):
				identity = deadMatches[k]!.identity
				match = deadMatches[k]!
				fetched = true
				future = false
			}
			let distance = abs(matches[i].day - match.day)
			if !t.isPending && !identity.isPending && identity.fileIdentity == nil {
				let legacy: Partner? = switch slot {
				case let .live(j): partners(of: [t], stored: [stored[j]], deleted: [], checkpoint: {})[0]
				case let .deleted(k): partners(of: [t], stored: [], deleted: [deleted[k]], checkpoint: {})[0]
				}
				guard let legacy else { continue }
				let source = legacy.evidence == .sourceID
				let tombstone = if case .deleted = slot { 1 } else { 0 }
				let fit = incoming[i].fit(identity)?.rawValue ?? 3
				candidates.append(Candidate(delivered: i, slot: slot, priority: source ? .identity : .bookedFingerprint,
					historical: 0, identityTombstone: source ? tombstone : 0, fit: source ? 0 : fit,
					distance: distance, evidence: legacy.evidence, legacy: true))
				continue
			}
			if case .deleted = slot, identity.isPending {
				if !t.isPending { continue }
				if let id = identity.sourceID, incoming[i].sourceID != id,
					(bookedByID[id] ?? []).contains(where: { incoming[$0].agrees(with: identity) }) { continue }
			}
			guard incoming[i].agrees(with: identity) else { continue }
			let sourceAgrees = t.sourceID != nil && t.sourceID == identity.sourceID
			if !t.isPending && identity.isPending && !sourceAgrees { continue }
			let sameDay = t.bookingDate == identity.key.day
			let historical = t.isPending && !identity.isPending ? 1 : 0
			let tombstone = if case .deleted = slot { 1 } else { 0 }
			if case .file = delivery, t.isPending, identity.isPending, distance > PendingMatch.maxDaysApart { continue }
			if t.isPending, identity.isPending, let fileID = incoming[i].fileIdentity, let storedID = identity.fileIdentity, fileID != storedID { continue }
			let fileAgrees = incoming[i].fileIdentity != nil && incoming[i].fileIdentity == identity.fileIdentity
			if fileAgrees || sourceAgrees {
				candidates.append(Candidate(delivered: i, slot: slot, priority: .identity, historical: historical,
					identityTombstone: tombstone, fit: 0, distance: distance,
					evidence: (!fileAgrees && sourceAgrees) || (!t.isPending && identity.isPending) ? .sourceID : .fingerprint))
				continue
			}
			if t.isPending && !identity.isPending && t.bookingDate > identity.key.day { continue }
			guard matches[i].amount == match.amount else { continue }
			let sameReference = incoming[i].endToEnd != nil && incoming[i].endToEnd == identity.endToEnd
			let step: Int? = Identity.steps.firstIndex { (step: Identity.Step) -> Bool in step.accepts(incoming[i], identity) }
			if (t.isPending || identity.isPending || step == nil) && matches[i].counterpartyConflicts(with: match) { continue }
			let fit = step.map { Identity.steps[$0].fit.rawValue } ?? 3
			let rankedFit = t.isPending && matches[i].nameConflicts(with: match) ? 4 : fit
			if let fileID = incoming[i].fileIdentity, let storedID = identity.fileIdentity, fileID != storedID,
				!(t.isPending && !identity.isPending && sameReference),
				!(!t.isPending && !identity.isPending && step != nil) { continue }
			if step != nil && !identity.isPending {
				candidates.append(Candidate(delivered: i, slot: slot, priority: .bookedFingerprint, historical: historical,
					identityTombstone: 0, fit: rankedFit, distance: distance, evidence: .fingerprint))
				continue
			}
			if sameReference && t.isPending, step != nil || (!delivery.isMigration && (identity.isPending || !delivery.isFetched)) {
				candidates.append(Candidate(delivered: i, slot: slot, priority: .reference, historical: historical,
					identityTombstone: 0, fit: rankedFit, distance: distance, evidence: step == nil && delivery.isFetched ? .pending : .fingerprint))
				continue
			}
			guard t.isPending, identity.isPending else { continue }
			let pendingFits = !delivery.isMigration && matches[i].fits(match)
			guard step != nil || pendingFits else { continue }
			guard step != nil || !delivery.isFetched || fetched || future else { continue }
			let priority: Priority = fetched && (delivery.isFetched || sameDay) ? .fetchedPending : .filePending
			let evidence: Partner.Evidence = step != nil ? .fingerprint : (delivery.isFetched ? .pending : .relaxedFile)
			candidates.append(Candidate(delivered: i, slot: slot, priority: priority, historical: 0,
				identityTombstone: 0, fit: rankedFit, distance: distance, evidence: evidence))
		}
	}
	let hasLegacy = candidates.contains(where: \.legacy)
	func ranks(_ sorted: [Int], count: Int, precedes: (Int, Int) -> Bool) -> [Int: Int] {
		guard !sorted.isEmpty else { return [:] }
		if !hasLegacy { return Dictionary(uniqueKeysWithValues: sorted.enumerated().map { ($0.element, $0.offset) }) }
		// Legacy edges use raw indices, so scoped candidates keep their full-history rank in a mixed pool.
		var buckets = [Int](repeating: 0, count: sorted.count)
		for i in 0..<count {
			var low = 0
			var high = sorted.count
			while low < high {
				let middle = (low + high) / 2
				if precedes(i, sorted[middle]) { high = middle } else { low = middle + 1 }
			}
			if low < sorted.count { buckets[low] += 1 }
		}
		var rank = 0
		return Dictionary(uniqueKeysWithValues: sorted.enumerated().map { entry in
			rank += buckets[entry.offset]
			return (entry.element, rank)
		})
	}
	// The order of a `Set` changes with each launch, so every sort of one ends at the index, which no two entries share.
	func stableKey(_ ts: [Transaction], _ i: Int) -> (Day, Date, String, Int) {
		(ts[i].sourceBookingDate, ts[i].createdAt, ts[i].id.uuidString, i)
	}
	func positions(_ ts: [Transaction], indices: Set<Int>) -> [Int: Int] {
		let keys = Dictionary(uniqueKeysWithValues: indices.map { ($0, stableKey(ts, $0)) })
		let sorted = indices.sorted { keys[$0]! < keys[$1]! }
		return ranks(sorted, count: ts.count) { i, j in
			let key = keys[j]!
			let day = ts[i].sourceBookingDate
			if day != key.0 { return day < key.0 }
			if ts[i].createdAt != key.1 { return ts[i].createdAt < key.1 }
			return ts[i].id.uuidString < key.2
		}
	}
	let deliveredPositions: [Int: Int] = positions(rows, indices: Set(candidates.filter { !$0.legacy }.map(\.delivered)))
	let livePositions: [Int: Int] = positions(stored, indices: Set(candidates.compactMap { c in
		if !c.legacy, case let .live(j) = c.slot { j } else { nil }
	}))
	typealias DeadIdentityKey = (Day, String, String, String, String, Int64)
	typealias DeadFieldsKey = (String, String, Int, Int, Date)
	typealias DeadKey = (DeadIdentityKey, DeadFieldsKey)
	let deadCandidates = Set(candidates.compactMap { c -> Int? in
		if !c.legacy, case let .deleted(k) = c.slot { k } else { nil }
	})
	func deadKey(_ d: DeletedTransaction) -> DeadKey {
		let fileIdentity: String = d.fileIdentity.map { "1" + $0 } ?? "0"
		let sourceID: String = d.sourceID.map { "1" + $0 } ?? "0"
		let reference: String = d.endToEndReference.map { "1" + $0 } ?? "0"
		let iban: String = d.counterpartyIBAN.map { "1" + $0 } ?? "0"
		let pending: Int = d.isPending ? 1 : 0
		let fetched: Int = d.wasFetched ? 1 : 0
		let identity: DeadIdentityKey = (d.bookingDate, fileIdentity, sourceID, reference, d.currency, d.amountMinor)
		let fields: DeadFieldsKey = (d.purpose, iban, pending, fetched, d.deletedAt)
		return (identity, fields)
	}
	let deadKeys = Dictionary(uniqueKeysWithValues: deadCandidates.map { ($0, deadKey(deleted[$0])) })
	func deadPrecedes(_ left: Int, _ right: Int) -> Bool {
		let lhs: DeadKey = deadKeys[left] ?? deadKey(deleted[left])
		let rhs: DeadKey = deadKeys[right] ?? deadKey(deleted[right])
		if lhs.0 != rhs.0 { return lhs.0 < rhs.0 }
		return lhs.1 == rhs.1 ? left < right : lhs.1 < rhs.1
	}
	let deadOrder: [Int] = deadCandidates.sorted(by: deadPrecedes)
	let deadPositions = ranks(deadOrder, count: deleted.count) { i, j in
		if deleted[i].bookingDate != deleted[j].bookingDate { return deleted[i].bookingDate < deleted[j].bookingDate }
		let lhs = deadKeys[i] ?? deadKey(deleted[i])
		let rhs = deadKeys[j]!
		return lhs.0 == rhs.0 ? lhs.1 < rhs.1 : lhs.0 < rhs.0
	}.mapValues { $0 + stored.count }
	func position(_ slot: Slot, legacy: Bool = false) -> Int {
		switch slot {
		case let .live(j): legacy ? j : livePositions[j]!
		case let .deleted(k): legacy ? stored.count + k : deadPositions[k]!
		}
	}
	/// Whether the stable position of a stored or deleted row comes first. A legacy position is an index and any other one a
	/// rank, so two rows can have the same number, and then this decides.
	func precedes(_ left: Slot, _ right: Slot) -> Bool {
		switch (left, right) {
		case let (.live(i), .live(j)): stableKey(stored, i) < stableKey(stored, j)
		case let (.deleted(i), .deleted(j)): deadPrecedes(i, j)
		case (.live, .deleted): true
		case (.deleted, .live): false
		}
	}
	candidates.sort { (left: Candidate, right: Candidate) -> Bool in
		let leftHistory: Int = left.historical * 2 + left.identityTombstone
		let rightHistory: Int = right.historical * 2 + right.identityTombstone
		let leftDelivered: Int = left.legacy ? left.delivered : deliveredPositions[left.delivered]!
		let rightDelivered: Int = right.legacy ? right.delivered : deliveredPositions[right.delivered]!
		let leftStored: Int = position(left.slot, legacy: left.legacy)
		let rightStored: Int = position(right.slot, legacy: right.legacy)
		let lhs: (Int, Int, Int, Int, Int, Int) = (left.priority.rawValue, leftHistory, left.fit, left.distance, leftDelivered, leftStored)
		let rhs: (Int, Int, Int, Int, Int, Int) = (right.priority.rawValue, rightHistory, right.fit, right.distance, rightDelivered, rightStored)
		return lhs == rhs ? precedes(left.slot, right.slot) : lhs < rhs
	}
	var result = [Partner?](repeating: nil, count: rows.count)
	var taken = Set<Slot>()
	for candidate in candidates where result[candidate.delivered] == nil && !taken.contains(candidate.slot) {
		taken.insert(candidate.slot)
		result[candidate.delivered] = Partner(slot: candidate.slot, evidence: candidate.evidence)
	}
	return result
}

struct Identity {
	let fileIdentity: String?
	let sourceID: String?
	let remoteID: String?
	let key: Key
	let isPending: Bool
	let counterparty: String?
	let endToEnd: String?
	let entryText: EntryText
	let referenceAlone: ReferenceAlone?

	/// The booking text of a row without a name and an IBAN. A CAMT entry without details is such a row. A refresh reads the
	/// purpose and the reference out of its text, and a file does not, so the two rows are the same booking although their
	/// purposes differ (issues #698 and #702).
	enum EntryText {
		/// The row has a name, or it is a deleted row that nothing shows to have none.
		case none
		/// A deleted row, which keeps no booking text.
		case unknown
		/// The folded text, and what a refresh can read out of it, the more likely one first.
		case text(String, readings: [Reading])

		init(_ text: String) {
			let whole = Identity.folded(text)
			self = .text(whole, readings: [Reading(tagsOf: text), Reading(purpose: whole, endToEnd: nil)].compactMap { $0 })
		}
	}

	/// A purpose and a reference, folded.
	struct Reading: Equatable {
		private static let tags = ["EREF", "KREF", "MREF", "CRED", "DEBT", "COAM", "OAMT", "SVWZ", "ABWA", "ABWE", "IBAN", "BIC"]

		let purpose: String
		// The synthesized Equatable conformance reads it, which Periphery cannot see.
		// periphery:ignore
		let endToEnd: String?

		/// Both texts are folded already.
		init(purpose: String, endToEnd: String?) {
			self.purpose = purpose
			self.endToEnd = endToEnd
		}

		/// What `row` of `Tools/FinTSHelper/FinTSHelper.java` reads out of the SEPA tags of a text, or nil without a tag. The
		/// first of two equal tags counts, and an entry without a purpose takes its reference. FinTSConnectorTests compares the two.
		init?(tagsOf text: String) {
			// A scan of the bytes, because a regular expression takes seconds for a long history of such texts.
			guard text.utf8.contains(UInt8(ascii: "+")) else { return nil }
			let bytes = Array(text.utf8)
			var tags: [(name: String, start: Int, end: Int)] = []
			for plus in bytes.indices where bytes[plus] == UInt8(ascii: "+") {
				let before = String(decoding: bytes[..<plus].suffix(4), as: UTF8.self)
				guard let name = Self.tags.first(where: before.hasSuffix) else { continue }
				tags.append((name, plus - name.utf8.count, plus + 1))
			}
			guard !tags.isEmpty else { return nil }
			func value(_ tag: String) -> String? {
				guard let i = tags.firstIndex(where: { $0.name == tag }) else { return nil }
				let end = i + 1 < tags.count ? tags[i + 1].start : bytes.count
				// `trim` of Java removes the ASCII spaces and controls only.
				let value = bytes[tags[i].end..<end].drop { $0 <= 0x20 }
				guard let last = value.lastIndex(where: { $0 > 0x20 }) else { return nil }
				return String(decoding: value[...last], as: UTF8.self)
			}
			let reference = value("EREF").flatMap { $0 == "NOTPROVIDED" ? nil : $0 }.map(Identity.folded)
			let purpose = Identity.folded(value("SVWZ") ?? "")
			self.init(purpose: purpose.isEmpty ? reference ?? "" : purpose, endToEnd: reference)
		}
	}

	/// A row with a reference and without a purpose of its own (issue #705). A refresh gives it the reference as the purpose. A CAMT
	/// file has no purpose for it, and an MT940 file keeps the whole text when its SEPA tags name no purpose.
	struct ReferenceAlone {
		/// The folded reference, which is the purpose that a refresh gives the row.
		let purpose: String
		/// The purpose of the row is the whole text of MT940.
		let isWholeText: Bool
		/// Nil when it is unknown, which is not the same as an empty name: a deleted row keeps only what its file identity holds.
		/// The name and the mandate are folded only for a comparison, because folding them for every row slows a long history.
		private let name: String?
		private let mandate: String?

		/// `folded` is the folded `purpose`.
		init?(reference: String?, purpose: String, folded: String, name: String?, mandate: String?) {
			guard let reference = reference.map(Identity.folded), !reference.isEmpty else { return nil }
			isWholeText = !folded.isEmpty && folded != reference
			if isWholeText, Reading(tagsOf: purpose) != Reading(purpose: reference, endToEnd: reference) { return nil }
			self.purpose = reference
			self.name = name
			self.mandate = mandate
		}

		enum Names { case equal, cut, different, unknown }

		func names(_ other: ReferenceAlone) -> Names {
			guard let name, let otherName = other.name else { return .unknown }
			let mine = Self.foldedName(name), others = Self.foldedName(otherName)
			if mine == others { return .equal }
			return (Self.isCut(name) && others.hasPrefix(mine)) || (Self.isCut(otherName) && mine.hasPrefix(others)) ? .cut : .different
		}

		/// Two texts of MT940 that differ, or two mandates that differ, are two bookings.
		func contradicts(_ other: ReferenceAlone) -> Bool {
			if isWholeText && other.isWholeText { return true }
			guard let mandate, let otherMandate = other.mandate else { return false }
			return Identity.folded(mandate) != Identity.folded(otherMandate)
		}

		private static func foldedName(_ name: String) -> String { Identity.folded(TextFolding.rereadAsUTF8(name)) }

		/// Whether a name fills the first name field of MT940, the only one that a refresh gives. The field has 27 characters, and
		/// the helper trims a space at its end.
		private static func isCut(_ name: String) -> Bool { (26...27).contains(name.unicodeScalars.count) }
	}

	/// The purpose is folded without white space, so the 27-character lines of an MT940 purpose and the
	/// same text in one line have the same key.
	struct Key: Hashable {
		let day: Day
		let amount: Int64
		/// The same amount in another currency is another transaction (#225).
		let currency: String
		let purpose: String
	}

	/// The better fit first.
	enum Fit: Int {
		case exact
		/// One row has no purpose, and the other has only what a refresh reads out of the booking text of both (`EntryText`), or
		/// both say no more than the same reference, and their IBANs or, when both lack one, their names are equal (`ReferenceAlone`).
		case entryText
		/// A file often lacks the counterparty or the reference where a refresh has them.
		case compatible
	}

	enum Pending {
		case same
		/// A delivered pending row whose booked version is stored. The other way round is a booking, which
		/// `Bookings` decides, because it must check for ambiguity.
		case bookedVersion
	}

	struct Step {
		let fit: Fit
		let pending: Pending

		func accepts(_ delivered: Identity, _ candidate: Identity) -> Bool {
			let states = switch pending {
			case .same: delivered.isPending == candidate.isPending
			case .bookedVersion: delivered.isPending && !candidate.isPending
			}
			return states && (delivered.remoteID == nil || candidate.remoteID == nil) && delivered.fit(candidate) == fit
		}
	}

	static let steps = [Step(fit: .exact, pending: .same), Step(fit: .entryText, pending: .same), Step(fit: .compatible, pending: .same),
		Step(fit: .exact, pending: .bookedVersion), Step(fit: .entryText, pending: .bookedVersion), Step(fit: .compatible, pending: .bookedVersion)]

	init(fileIdentity: String?, sourceID: String?, day: Day, amount: Int64, currency: String, isPending: Bool, name: String?, purpose: String, counterparty: String?, endToEnd: String?,
		mandate: String?, entryText: EntryText) {
		self.fileIdentity = fileIdentity
		self.sourceID = sourceID.map(Transaction.matchingID)
		remoteID = Self.remote(sourceID)
		key = Key(day: day, amount: amount, currency: currency, purpose: Self.folded(purpose))
		self.isPending = isPending
		self.counterparty = counterparty.map(TextFolding.accountKey).flatMap { $0.isEmpty ? nil : $0 }
		self.endToEnd = endToEnd.flatMap { $0.isEmpty || $0 == "NOTPROVIDED" ? nil : $0 }
		self.entryText = self.counterparty == nil ? entryText : .none
		referenceAlone = ReferenceAlone(reference: self.endToEnd, purpose: purpose, folded: key.purpose, name: name, mandate: mandate)
	}

	static func folded(_ text: String) -> String {
		TextFolding.fold(text).filter { !$0.isWhitespace }
	}

	/// An edited row is found by the values of its source.
	init(_ t: Transaction) {
		let delivered = t.sourceValues
		self.init(fileIdentity: t.fileIdentity, sourceID: t.sourceID, day: delivered.bookingDate, amount: delivered.amountMinor, currency: t.currency, isPending: t.isPending, name: delivered.name, purpose: delivered.purpose,
			counterparty: t.counterpartyIBAN, endToEnd: t.endToEndReference, mandate: t.mandateReference,
			entryText: delivered.name.allSatisfy(\.isWhitespace) ? EntryText(t.bookingText ?? "") : .none)
	}

	/// A deleted row keeps neither its name, except in a file identity without an IBAN, nor its booking text and its mandate. Its purpose can come from the booking text of the other row.
	/// Without a purpose, only its file identity can show that it had no name. Without that proof the two rows stay apart, because a
	/// deleted row that returns is better than a real booking that is missing from the balance.
	init(_ d: DeletedTransaction) {
		let purpose = Self.folded(d.purpose)
		let unnamed = purpose.isEmpty && d.fileIdentity != nil && d.fileIdentity == Transaction.fileIdentity(day: d.bookingDate, amount: d.amountMinor,
			currency: d.currency, purpose: "", counterparty: "name:", sourceID: nil, endToEnd: nil)
		self.init(fileIdentity: d.fileIdentity, sourceID: d.sourceID, day: d.bookingDate, amount: d.amountMinor, currency: d.currency, isPending: d.isPending, name: d.fileIdentity.flatMap(Transaction.name(inFileIdentity:)), purpose: d.purpose,
			counterparty: d.counterpartyIBAN, endToEnd: d.endToEndReference, mandate: nil, entryText: !purpose.isEmpty || unnamed ? .unknown : .none)
	}

	static func remote(_ sourceID: String?) -> String? {
		sourceID.flatMap { Transaction.matchingID($0).hasPrefix(Transaction.migrationIDPrefix) ? nil : $0 }
	}

	func sharesIdentity(with other: Identity) -> Bool {
		(fileIdentity != nil && fileIdentity == other.fileIdentity) || (remoteID != nil && remoteID == other.remoteID) || (endToEnd != nil && endToEnd == other.endToEnd)
	}

	func agrees(with other: Identity) -> Bool {
		if let remoteID, let otherID = other.remoteID, remoteID != otherID { return false }
		if let endToEnd, let otherReference = other.endToEnd, endToEnd != otherReference { return false }
		return true
	}

	/// The keys under which a stored or deleted row is found: its own one, and the one that a refresh gives the row.
	var storedKeys: [Key] {
		guard let referenceKey, referenceKey != key else { return [key] }
		return [key, referenceKey]
	}

	/// The keys of the stored and deleted rows that can fit this one by `fit`.
	func keys(for fit: Fit) -> [Key] {
		switch fit {
		case .exact: [key]
		case .entryText: entryTextPurposes.map(key(purpose:)) + (referenceKey.map { [$0] } ?? [])
		case .compatible: storedKeys
		}
	}

	private var referenceKey: Key? { referenceAlone.map { key(purpose: $0.purpose) } }

	private var entryTextPurposes: [String] {
		guard case let .text(_, readings) = entryText else { return [] }
		return key.purpose.isEmpty ? readings.map(\.purpose).filter { !$0.isEmpty } : readings.contains(reading) ? [""] : []
	}

	private func key(purpose: String) -> Key { Key(day: key.day, amount: key.amount, currency: key.currency, purpose: purpose) }

	private var reading: Reading { Reading(purpose: key.purpose, endToEnd: endToEnd.map(Self.folded)) }

	private func sharesEntryText(with other: Identity) -> Bool {
		guard key.day == other.key.day, key.amount == other.key.amount, key.currency == other.key.currency,
			key.purpose.isEmpty != other.key.purpose.isEmpty else { return false }
		let (plain, read) = key.purpose.isEmpty ? (self, other) : (other, self)
		guard plain.endToEnd == nil else { return false }
		switch (plain.entryText, read.entryText) {
		case let (.text(text, readings), .text(other, _)): return text == other && readings.contains(read.reading)
		// The text of a deleted row is gone, so a purpose alone must be the whole text. A row that returns is better than a
		// booking that is missing.
		case let (.text(text, readings), .unknown): return readings.contains(read.reading) && (read.endToEnd != nil || read.key.purpose == text)
		// Nothing shows that the deleted row had this text, so the purpose must say no more than the text does. The file
		// identity of the deleted row says nothing about a row with an ID of its source.
		case let (.unknown, .text(text, _)): return read.remoteID == nil && read.reading == Reading(purpose: text, endToEnd: nil)
		default: return false
		}
	}

	/// How the counterparties of two rows with `ReferenceAlone` compare. The names decide when an IBAN is missing. Nil when one of the
	/// rows is no such row.
	private func names(_ other: Identity) -> ReferenceAlone.Names? {
		guard let referenceAlone, let others = other.referenceAlone else { return nil }
		if counterparty != nil && other.counterparty != nil { return counterparty == other.counterparty ? .equal : .different }
		return referenceAlone.names(others)
	}

	/// The fit of two rows with other purposes that say no more than the same reference. An unknown name is no agreement, because a
	/// deleted row that returns is better than a real booking that is missing from the balance.
	private func referenceFit(_ other: Identity) -> Fit? {
		guard let mine = referenceAlone, let others = other.referenceAlone, endToEnd == other.endToEnd,
			key.day == other.key.day, key.amount == other.key.amount, key.currency == other.key.currency, !mine.contradicts(others) else { return nil }
		return switch names(other) {
		case .equal: counterparty == other.counterparty ? .entryText : .compatible
		case .cut: .compatible
		default: nil
		}
	}

	func fit(_ other: Identity) -> Fit? {
		guard key == other.key else { return referenceFit(other) ?? (sharesEntryText(with: other) ? .entryText : nil) }
		if counterparty == other.counterparty && endToEnd == other.endToEnd {
			// Equal rows match whatever their names say, because a bank can change a name and a deleted row can have none. But a
			// row of the same name comes first.
			return switch names(other) {
			case .cut: .entryText
			case .different: .compatible
			// A refresh removes a stored pending row that it does not match, so a pending row takes that one before a deleted row.
			case .unknown where isPending && other.isPending: .entryText
			default: .exact
			}
		}
		if names(other) == .unknown { return nil }
		func agree(_ a: String?, _ b: String?) -> Bool { a == nil || b == nil || a == b }
		return agree(counterparty, other.counterparty) && agree(endToEnd, other.endToEnd) ? .compatible : nil
	}
}

struct Bookings {
	enum Outcome: Equatable {
		case pair(Int)
		case review
	}

	private(set) var ofPending: [Int: Outcome] = [:]
	private(set) var ofBooked: [Int: Outcome] = [:]

	init(pending: [(Int, Transaction)], booked: [(Int, Transaction)], checkpoint: () throws -> Void) rethrows {
		guard !pending.isEmpty, !booked.isEmpty else { return }
		let p: [PendingMatch] = pending.map { (entry: (Int, Transaction)) -> PendingMatch in PendingMatch(entry.1) }
		let b: [PendingMatch] = booked.map { (entry: (Int, Transaction)) -> PendingMatch in PendingMatch(entry.1) }
		var edgesOfPending = [[Int]](repeating: [], count: p.count)
		var edgesOfBooked = [[Int]](repeating: [], count: b.count)
		var pendingByAmount: [Money: [Int]] = [:]
		for (x, m) in p.enumerated() { pendingByAmount[m.amount, default: []].append(x) }
		for (y, m) in b.enumerated() {
			try checkpoint()
			let sameAmount: [Int] = pendingByAmount[m.amount] ?? []
			// The bank's own pending row may be booked on an earlier day, such as a salary shown for a Sunday and booked on the
			// Friday before. A file row only books on or after its own day. Rows on or before the booked day still come first.
			let window: [Int] = sameAmount.filter { (i: Int) -> Bool in pending[i].1.isFetched || p[i].day <= m.day }
			var fits: [Int] = window.filter { (i: Int) -> Bool in
				p[i].fits(m) || p[i].fitsByAmountAlone(m) && p[i].identity.sharesIdentity(with: m.identity)
			}
			if fits.isEmpty {
				// A row that fits by the amount alone, such as a pending card debit of Targobank, gives no evidence of the
				// day, so every such row stays a candidate and two of them mark the rows for review.
				fits = window.filter { (i: Int) -> Bool in p[i].fitsByAmountAlone(m) }
			} else {
				let onOrBefore: [Int] = fits.filter { (i: Int) -> Bool in p[i].day <= m.day }
				if !onOrBefore.isEmpty { fits = onOrBefore }
				let explicit: [Int] = fits.filter { (i: Int) -> Bool in p[i].identity.sharesIdentity(with: m.identity) }
				if !explicit.isEmpty { fits = explicit }
				if let nearest = fits.map({ abs(p[$0].day - m.day) }).min() {
					fits = fits.filter { abs(p[$0].day - m.day) == nearest }
				}
				let fetched = fits.filter { pending[$0].1.isFetched }
				if fetched.count == 1 { fits = fetched }
			}

			for x in fits {
				edgesOfPending[x].append(y)
				edgesOfBooked[y].append(x)
			}
		}
		var seenPending = Set<Int>()
		var seenBooked = Set<Int>()
		for start in p.indices where !edgesOfPending[start].isEmpty && !seenPending.contains(start) {
			var groupPending: [Int] = []
			var groupBooked: [Int] = []
			var stack = [start]
			seenPending.insert(start)
			while let x = stack.popLast() {
				groupPending.append(x)
				for y in edgesOfPending[x] where seenBooked.insert(y).inserted {
					groupBooked.append(y)
					for other in edgesOfBooked[y] where seenPending.insert(other).inserted { stack.append(other) }
				}
			}
			if groupPending.count == 1, groupBooked.count == 1 {
				ofPending[pending[groupPending[0]].0] = .pair(booked[groupBooked[0]].0)
				ofBooked[booked[groupBooked[0]].0] = .pair(pending[groupPending[0]].0)
			} else {
				for x in groupPending { ofPending[pending[x].0] = .review }
				for y in groupBooked { ofBooked[booked[y].0] = .review }
			}
		}
	}

	/// Decides the fetched pending rows of `Delivery.decidesLate`, which the merge does not drop, and the new booked rows of
	/// any later day, as far as neither has an outcome. Without a limit of days a name proves nothing, because a rent has the
	/// same one each month. So only a reference that no other row of the account has pairs two rows, and a deleted row counts,
	/// because it shows a repeated reference as well. All other rows that could belong together are marked, so that the amount
	/// counts once and no row disappears.
	mutating func addLate(pending: [Int], booked: [Int], stored: [Transaction], deleted: [DeletedTransaction], rows: [Transaction]) {
		let open = pending.filter { ofPending[$0] == nil }.map { (index: $0, match: PendingMatch(stored[$0])) }
		guard !open.isEmpty else { return }
		let amounts = Set(open.map(\.match.amount.minorUnits))
		let new = booked.filter { ofBooked[$0] == nil && amounts.contains(rows[$0].amountMinor) }.map { (index: $0, match: PendingMatch(rows[$0])) }
		for p in open {
			guard let reference = p.match.identity.endToEnd,
				let b = new.first(where: { $0.match.identity.endToEnd == reference && p.match.canBookLate($0.match) }),
				p.match.identity.agrees(with: b.match.identity),
				stored.count(where: { $0.endToEndReference == reference }) == 1, !deleted.contains(where: { $0.endToEndReference == reference }),
				rows.count(where: { $0.endToEndReference == reference }) == 1
			else { continue }
			ofPending[p.index] = .pair(b.index)
			ofBooked[b.index] = .pair(p.index)
		}
		// A row that is already under review counts in no sum, so it needs no second mark.
		for p in open where ofPending[p.index] == nil && stored[p.index].review == nil {
			for b in new where p.match.canBookLate(b.match) {
				if case .pair = ofBooked[b.index] { continue }
				ofPending[p.index] = .review
				ofBooked[b.index] = .review
			}
		}
	}
}

struct PendingMatch {
	static let maxDaysApart = 7

	let amount: Money
	let day: Int
	let iban: String?
	let words: [Substring]
	let identity: Identity
	/// A pending card debit of Targobank, which names no counterparty and pairs with its booking by the amount alone
	/// (`fitsByAmountAlone`).
	let isPendingCardDebit: Bool

	init(_ t: Transaction) {
		let delivered = t.sourceValues
		identity = Identity(t)
		isPendingCardDebit = t.isPendingCardDebit
		amount = Money(minorUnits: delivered.amountMinor, currency: t.currency)
		day = delivered.bookingDate.daysSince1970
		iban = t.counterpartyIBAN.map(TextFolding.accountKey).flatMap { $0.isEmpty ? nil : $0 }
		words = TextFolding.fold(TextFolding.rereadAsUTF8(delivered.name)).split { !$0.isLetter && !$0.isNumber }
	}

	init(_ d: DeletedTransaction) {
		identity = Identity(d)
		amount = Money(minorUnits: d.amountMinor, currency: d.currency)
		day = d.bookingDate.daysSince1970
		iban = d.counterpartyIBAN.map(TextFolding.accountKey).flatMap { $0.isEmpty ? nil : $0 }
		words = []
		isPendingCardDebit = false
	}

	func counterpartyConflicts(with other: PendingMatch) -> Bool {
		if let iban, let otherIBAN = other.iban { return iban != otherIBAN }
		guard !words.isEmpty, !other.words.isEmpty else { return false }
		return !words.starts(with: other.words) && !other.words.starts(with: words)
	}

	func nameConflicts(with other: PendingMatch) -> Bool {
		!words.isEmpty && !other.words.isEmpty && !words.starts(with: other.words) && !other.words.starts(with: words)
	}

	/// Whether the two rows name the same counterparty or share a reference.
	func fits(_ other: PendingMatch) -> Bool {
		guard identity.agrees(with: other.identity), amount == other.amount, abs(day - other.day) <= Self.maxDaysApart else { return false }
		// The name of a pending card debit of Targobank is no counterparty of a booked row, so only a shared reference counts.
		if namesNoCounterparty(against: other) { return identity.endToEnd != nil && identity.endToEnd == other.identity.endToEnd }
		guard !counterpartyConflicts(with: other) else { return false }
		if identity.isPending == other.identity.isPending,
			let fileID = identity.fileIdentity, let otherID = other.identity.fileIdentity, fileID != otherID { return false }
		return identity.endToEnd != nil && identity.endToEnd == other.identity.endToEnd
			|| (iban != nil && other.iban != nil) || (!words.isEmpty && !other.words.isEmpty)
	}

	/// Whether a pending card debit of Targobank and a booked row fit by the amount and the days alone. This is weaker
	/// evidence than `fits`, so `Bookings` takes it only when no pending row fits the booked row by `fits`. Two pending rows
	/// never fit this way: a named pending row of the amount is another payment.
	func fitsByAmountAlone(_ other: PendingMatch) -> Bool {
		identity.agrees(with: other.identity) && amount == other.amount && abs(day - other.day) <= Self.maxDaysApart
			&& namesNoCounterparty(against: other)
	}

	/// Whether `booked` can be the booked version of this pending row on any later day. A row without a counterparty fits
	/// every one, as the name of a pending card debit of Targobank does.
	func canBookLate(_ booked: PendingMatch) -> Bool {
		booked.day > day && amount == booked.amount && (namesNoCounterparty(against: booked) || !counterpartyConflicts(with: booked))
	}

	private func namesNoCounterparty(against other: PendingMatch) -> Bool {
		isPendingCardDebit && !other.identity.isPending || other.isPendingCardDebit && !identity.isPending
	}
}

extension Transaction {
	var originalFileIdentity: String {
		let identity = Identity(self)
		let counterparty = identity.counterparty.map { "iban:" + $0 } ?? "name:" + TextFolding.fold(name)
		return Self.fileIdentity(day: bookingDate, amount: amountMinor, currency: currency, purpose: identity.key.purpose,
			counterparty: counterparty, sourceID: identity.sourceID, endToEnd: identity.endToEnd)
	}

	/// `purpose` is folded, and `counterparty` starts with "iban:" or "name:".
	static func fileIdentity(day: Day, amount: Int64, currency: String, purpose: String, counterparty: String, sourceID: String?, endToEnd: String?) -> String {
		"file:1:" + [String(day.rawValue), String(amount), currency, purpose, counterparty, sourceID ?? "", endToEnd ?? ""]
			.map { "\($0.utf8.count):\($0)" }.joined()
	}

	/// The folded name in the counterparty of a file identity, or nil when the identity has an IBAN there.
	static func name(inFileIdentity identity: String) -> String? {
		let prefix = "file:1:"
		guard identity.hasPrefix(prefix) else { return nil }
		var rest = identity.utf8.dropFirst(prefix.utf8.count)
		var field = rest.prefix(0)
		// The counterparty is the fifth field.
		for _ in 0..<5 {
			guard let colon = rest.firstIndex(of: UInt8(ascii: ":")), let length = Int(String(decoding: rest[..<colon], as: UTF8.self)), length >= 0 else { return nil }
			let value = rest[colon...].dropFirst()
			field = value.prefix(length)
			rest = value.dropFirst(length)
		}
		let counterparty = String(decoding: field, as: UTF8.self)
		return counterparty.hasPrefix("name:") ? String(counterparty.dropFirst("name:".count)) : nil
	}

	/// The migration ID of a booked row whose row in the source is still pending, because a file or a bank booked it
	/// first. The row counts as imported, not as a row of the source, and a later migration still finds it by the ID.
	/// The prefix does not start with `migrationIDPrefix`, so a sum over the rows of the source leaves the row out.
	public static let bookedMigrationIDPrefix = "moneymoney-booked:"

	/// The ID by which a delivered row finds this one: the plain migration ID for its booked form, any other ID as it is.
	static func matchingID(_ id: String) -> String {
		id.hasPrefix(bookedMigrationIDPrefix) ? migrationIDPrefix + id.dropFirst(bookedMigrationIDPrefix.count) : id
	}

	/// The source ID that a stored row takes from a delivered row with `id`: the booked form of a migration ID when the
	/// stored row is booked and the row in the source is pending, otherwise the plain ID.
	static func linkedID(_ id: String, pending: Bool, sourcePending: Bool) -> String {
		let plain = matchingID(id)
		guard plain.hasPrefix(migrationIDPrefix), !pending, sourcePending else { return plain }
		return bookedMigrationIDPrefix + plain.dropFirst(migrationIDPrefix.count)
	}

	init(arriving delivered: Transaction, in account: UUID, fetched: Bool) {
		self.init(id: delivered.id, accountID: account, bookingDate: delivered.bookingDate, valueDate: delivered.valueDate, amountMinor: delivered.amountMinor,
			currency: delivered.currency, name: delivered.name, purpose: delivered.purpose, counterpartyIBAN: delivered.counterpartyIBAN,
			counterpartyBIC: delivered.counterpartyBIC, bookingText: delivered.bookingText, endToEndReference: delivered.endToEndReference,
			mandateReference: delivered.mandateReference, creditorID: delivered.creditorID, comment: delivered.comment, isPending: delivered.isPending,
			categoryID: delivered.categoryID, categorizedBy: delivered.categorizedBy, isNew: true, isFetched: fetched, sourceID: delivered.sourceID, createdAt: delivered.createdAt, returnReason: delivered.returnReason, fileIdentity: delivered.fileIdentity,
			originalAmount: delivered.originalAmount, deviatingParty: delivered.deviatingParty)
		if !fetched { importedFields = fieldsForImport }
	}

	/// The fields that this row of a file or a migration brings.
	public var fieldsForImport: ImportedFields {
		var fields: ImportedFields = []
		if comment?.isEmpty == false { fields.insert(.comment) }
		if isChecked { fields.insert(.checkmark) }
		if categorizedBy == .manual { fields.insert(.category) }
		return fields
	}

	/// Takes the comment, the checkmark, and the category of an import that no import gave the row yet. A category set by
	/// hand in the app wins. The booking of a pending row is another row of its source, so its comment also joins a comment
	/// that is there, but never one that the user cleared.
	///
	/// A file with the category that a rule gave, such as the CSV export of the app imported again, leaves the row to the
	/// rules. The booking takes it as set by hand, because the rules run right after it, and so does a migrated row.
	mutating func takeImportedFields(of delivered: Transaction, booking: Bool = false) {
		var fields = delivered.fieldsForImport
		// A refresh drops a pending row under review once the user checked it, and this checkmark is no such answer.
		if isPending, review != nil { fields.remove(.checkmark) }
		let new = fields.subtracting(importedFields)
		if new.contains(.comment) || (booking && comment?.isEmpty == false) { comment = Self.joinedComment(comment, imported: delivered.comment) }
		// Not `markChecked()`, which ends the review of a booked row: the user checked it in the other app and has not seen
		// why this one marked it.
		if new.contains(.checkmark) {
			isChecked = true
			isNew = false
		}
		let fileRepeatsRule = delivered.fileIdentity != nil && !booking && categoryID == delivered.categoryID
		if new.contains(.category), categorizedBy != .manual, !fileRepeatsRule {
			categoryID = delivered.categoryID
			categorizedBy = .manual
		}
		importedFields.formUnion(fields)
	}

	/// The comment in the app as it is, then each line of the import that it does not have yet. Whole lines compare, because
	/// "Tax" is another comment than "Taxi". Blank lines and spaces at the ends of a line do not count.
	static func joinedComment(_ own: String?, imported: String?) -> String? {
		guard let imported, !imported.isEmpty else { return own }
		guard let own, !own.isEmpty else { return imported }
		func lines(_ text: String) -> [String] {
			text.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
		}
		let known = Set(lines(own))
		return ([own] + lines(imported).filter { !known.contains($0) }).joined(separator: "\n")
	}

	func takingBankFields(of delivered: Transaction) -> Transaction {
		var t = self
		t.bookingDate = delivered.bookingDate
		t.valueDate = delivered.valueDate ?? valueDate
		t.amountMinor = delivered.amountMinor
		t.currency = delivered.currency
		t.name = delivered.name
		t.purpose = delivered.purpose
		t.counterpartyIBAN = delivered.counterpartyIBAN ?? counterpartyIBAN
		t.counterpartyBIC = delivered.counterpartyBIC ?? counterpartyBIC
		t.bookingText = delivered.bookingText ?? bookingText
		t.endToEndReference = delivered.endToEndReference ?? endToEndReference
		if isPending || fileIdentity != nil { t.endToEndReference = Identity(delivered).endToEnd ?? endToEndReference }
		t.mandateReference = delivered.mandateReference ?? mandateReference
		t.creditorID = delivered.creditorID ?? creditorID
		t.returnReason = delivered.returnReason ?? returnReason
		t.originalAmount = delivered.originalAmount ?? originalAmount
		t.deviatingParty = delivered.deviatingParty ?? deviatingParty
		t.isPending = delivered.isPending
		// The booked version settles which row the pending one was, so its review ends.
		if isPending && !delivered.isPending { t.review = nil }
		// A migration ID never replaces the ID of a source that took the row over.
		if Identity.remote(delivered.sourceID) != nil || Identity.remote(sourceID) == nil {
			t.sourceID = delivered.sourceID ?? sourceID
		}
		// An edited field keeps what the user wrote, and `original` follows the source.
		if let original {
			let source = OriginalValues(bookingDate: delivered.bookingDate, valueDate: delivered.valueDate ?? original.valueDate,
				amountMinor: delivered.amountMinor, name: delivered.name, purpose: delivered.purpose)
			var kept = source
			if bookingDate != original.bookingDate { kept.bookingDate = bookingDate }
			if valueDate != original.valueDate { kept.valueDate = valueDate }
			if amountMinor != original.amountMinor { kept.amountMinor = amountMinor }
			if name != original.name { kept.name = name }
			if purpose != original.purpose { kept.purpose = purpose }
			t.original = source
			t.edit(kept)
		}
		return t
	}
}

/// A refresh moved the day of the bank balance past a manual row. `before` is the account before the refresh and
/// `after` the account with its new bank balance.
private func passesManualRow(of rows: [Transaction], from before: Account, to after: Account) -> Bool {
	guard let date = before.bankBalanceDate, let newDate = after.bankBalanceDate, newDate != date else { return false }
	let day = Day(date)
	let newDay = Day(newDate)
	return rows.contains { $0.isManual && after.bankBalance(through: newDay, holds: $0) && !before.bankBalance(through: day, holds: $0) }
}
