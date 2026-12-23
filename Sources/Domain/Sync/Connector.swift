import Foundation

/// One login at one source: a FinTS user ID at one bank, an extension with its credentials, or one
/// finAPI connection. All accounts of an access are refreshed in one session.
public struct Access: Identifiable, Hashable, Sendable {
	public let id: UUID
	public let source: AccessSource
	/// The bank or service, for example "Musterbank". Dialogs and errors name it.
	public let bankName: String
	/// The user ID of the login, for example "erika77".
	public let loginName: String

	public init(id: UUID = UUID(), source: AccessSource, bankName: String, loginName: String) {
		self.id = id
		self.source = source
		self.bankName = bankName
		self.loginName = loginName
	}
}

/// Where an access gets its data. The database keeps it as JSON, so a new case needs no migration.
public enum AccessSource: Hashable, Sendable, Codable {
	/// `url` is the address at the setup. Each dialog takes the address that the bank directory holds then,
	/// and fails when the directory has none for the bank.
	case fints(bankCode: String, url: URL)
	case `extension`(id: String)
	case finAPI(connection: String)
}

/// Data that a connector keeps between refreshes of an access, for example the bank parameters and
/// the system ID of FinTS. Only its connector reads it. It never holds a PIN.
public struct AccessState: Hashable, Sendable {
	public let data: Data

	public init(_ data: Data) {
		self.data = data
	}
}

/// Where the app keeps the PINs and the login data of extensions that the user asked to save: the encrypted
/// database, and nowhere else ("Saved PINs live in the encrypted database").
public protocol SavedPINStore: Sendable {
	func savedPINs() throws -> [UUID: Secret]
	func savePIN(_ pin: Secret, for access: UUID) throws
	/// The saved login data of extension accesses, with the fields that it answered.
	func savedLogins() throws -> [UUID: SavedLogin]
	func saveLogin(_ login: SavedLogin, for access: UUID) throws
	/// Deletes the saved PIN or the saved login data of the access, so that "Remove saved PIN" and a rejection take
	/// one path for every access kind. Returns whether a saved secret was there and is deleted now.
	@discardableResult func removeSavedPIN(of access: UUID) throws -> Bool
}

/// A refresh that failed after its connector changed the state of the access, for example an extension
/// whose script stored a new token in `LocalStorage` before a later call failed. The coordinator keeps
/// `state`, and the refresh ends with `failure`.
public struct FailureWithState: Error {
	public let failure: any Error
	public let state: AccessState

	public init(_ failure: any Error, state: AccessState) {
		self.failure = failure
		self.state = state
	}
}

/// A refresh that failed after the bank sent notices, for example a login that fails during the maintenance
/// that a notice announced. The coordinator hands on `notices`, and the refresh ends with `failure`.
public struct FailureWithNotices: Error {
	public let failure: any Error
	public let notices: [BankMessage]

	public init(_ failure: any Error, notices: [BankMessage]) {
		self.failure = failure
		self.notices = notices
	}

	/// The failure inside `error` and the notices of the bank before it, or `error` itself and no notices.
	public static func split(_ error: any Error) -> (failure: any Error, notices: [BankMessage]) {
		guard let error = error as? FailureWithNotices else { return (error, []) }
		return (error.failure, error.notices)
	}
}

/// Every source of bank data implements this protocol: FinTS, extensions, and finAPI.
public protocol BankConnector: Sendable {
	/// Fetches the balances and transactions of the requested accounts of one access, in one session.
	/// Throws a `SyncFailure` when the whole access fails, and `CancellationError` when the refresh is canceled.
	func refresh(_ request: RefreshRequest, _ session: SyncSession) async throws -> ConnectorReport
}

public struct RefreshRequest: Sendable {
	public let access: Access
	/// What the connector returned last time.
	public let state: AccessState?
	public let accounts: [AccountRequest]

	/// `enforced` is the "enforced refresh": it asks for the full history of each account, as an account
	/// without a first day does. Each account keeps what it asks for when requests join.
	public init(access: Access, state: AccessState? = nil, accounts: [AccountRequest], enforced: Bool = false) {
		self.access = access
		self.state = state
		self.accounts = enforced
			? accounts.map { AccountRequest(accountID: $0.accountID, name: $0.name, remoteID: $0.remoteID, iban: $0.iban, lastFetched: $0.lastFetched, currency: $0.currency,
				balance: $0.balance, refreshedAt: $0.refreshedAt, comment: $0.comment) }
			: accounts
	}
}

/// One account of a refresh: the account in the app, its number at the bank, and the first day to fetch.
public struct AccountRequest: Sendable, Equatable {
	public let accountID: UUID
	/// The name of the account in the app, for the PIN sheet.
	public let name: String
	/// The account number or IBAN that the source knows the account by.
	public let remoteID: String
	/// The IBAN of the account in the app, for a bank that does not send it. A source can know the account by another ID.
	public let iban: IBAN?
	/// The first day to fetch. Nil asks for everything the bank has.
	public let since: Day?
	/// The day of the last successful fetch, nil before the first. An answer that starts after it may miss
	/// older transactions. `since` is no measure for that, because it reaches 14 days or a pending row back.
	public let lastFetched: Day?
	/// The currency of the account in the app, for a row that the source sends without one.
	public let currency: String
	/// The stored balance and the end of the last successful refresh, which an extension reads in its account table.
	public let balance: Money?
	public let refreshedAt: Date?
	/// The notes of the account, which an extension reads in its account table.
	public let comment: String?

	public init(accountID: UUID, name: String, remoteID: String, iban: IBAN? = nil, since: Day? = nil, lastFetched: Day? = nil, currency: String,
		balance: Money? = nil, refreshedAt: Date? = nil, comment: String? = nil) {
		self.accountID = accountID
		self.name = name
		self.remoteID = remoteID
		self.iban = iban
		self.since = since
		self.lastFetched = lastFetched
		self.currency = currency
		self.balance = balance
		self.refreshedAt = refreshedAt
		self.comment = comment
	}
}

/// What a connector returns: the outcome of each requested account, the new state of the access,
/// and the notices of the bank.
public struct ConnectorReport: Sendable {
	/// The outcome of each account, by the ID of the account in the app. A requested account that is
	/// missing was not fetched because of an earlier error in the session.
	public let outcomes: [UUID: AccountOutcome]
	/// The new state to store, also after a failure of single accounts.
	public let state: AccessState?
	public let notices: [BankMessage]

	public init(outcomes: [UUID: AccountOutcome], state: AccessState? = nil, notices: [BankMessage] = []) {
		self.outcomes = outcomes
		self.state = state
		self.notices = notices
	}
}

public enum AccountOutcome: Sendable {
	case fetched(RefreshResult)
	case failed(SyncFailure)
}

/// What a connector fetched for one account.
public struct RefreshResult: Sendable {
	public let balance: Money?
	/// When the balance applied, as the bank reported it. Nil when the bank said nothing. The merge
	/// then takes the time of the refresh.
	public let balanceDate: Date?
	/// Nil when the connector fetched only the balance. A merge then removes no pending transaction.
	public var transactions: FetchedTransactions?
	/// The bank has no transactions before the first one returned.
	public let isComplete: Bool
	/// The error of a transaction request that failed beside a balance that worked ("Fetch the balance
	/// separately"). The balance is stored, and the account fails with this error, so that its last
	/// refresh time stays and the next refresh asks again for the days that were missed.
	public let transactionFailure: SyncFailure?
	/// The balance is the value of a securities account, so the account is a portfolio. A merge makes an
	/// account of another kind a portfolio, such as a depot whose bank gave no account type at the setup.
	public let isPortfolio: Bool
	/// The positions of a portfolio, which replace the stored ones. Nil when the source sent none, so the
	/// stored positions stay.
	public let holdings: [Holding]?
	/// This answer may miss older transactions of the account: it starts after the last successful fetch, because a
	/// normal refresh asks for no more than 90 days or the bank offers fewer, or because the user canceled the second
	/// factor for older transactions. The merge turns it into `Account.missesOlderTransactions`, which stays until a full history.
	public let missesOlder: Bool
	/// The refreshes of the account before this one brought only the balance. A merge then sets a derived initial balance
	/// again, because the value from the balance alone left out these transactions.
	public let bringsFirstTransactions: Bool
	/// The balances in other currencies than `balance`, one per currency in the order of the source, without a zero, such
	/// as the dollars of a wallet in euros.
	public let otherBalances: [Money]
	/// The bonus points of the account, or nil when the source reported none.
	public let bonusPoints: Int64?

	/// The bank sent the balance without a transaction list, because it provides none for the account. A
	/// portfolio has positions in place of transactions, and a failed request is an error of its own.
	public func providesNoTransactions(for kind: AccountKind) -> Bool {
		transactions == nil && transactionFailure == nil && !isPortfolio && kind != .portfolio
	}

	/// After a fetch of the full history, the day of the oldest transaction: the bank keeps none before it.
	public var historyStart: Day? {
		guard isComplete else { return nil }
		return transactions?.rows.map(\.bookingDate).min()
	}

	/// What the account view says about the history at the bank after this refresh, given what it said
	/// before. A refresh that is neither balance-only nor a full history keeps the start of the history.
	public func bankHistory(after previous: BankHistory?, of kind: AccountKind) -> BankHistory? {
		if providesNoTransactions(for: kind) { return .noTransactions }
		if let historyStart { return .startsAt(historyStart) }
		return previous == .noTransactions ? nil : previous
	}

	/// Whether older transactions of the account may be missing after this refresh, given `previous`, the mark
	/// before it. Only a full history ends the mark, and an answer without transactions keeps it.
	public func missesOlder(after previous: Bool) -> Bool {
		guard transactions != nil else { return previous }
		return isComplete ? false : previous || missesOlder
	}

	public init(balance: Money?, balanceDate: Date? = nil, transactions: FetchedTransactions?, isComplete: Bool = false,
		transactionFailure: SyncFailure? = nil, isPortfolio: Bool = false, holdings: [Holding]? = nil, missesOlder: Bool = false,
		bringsFirstTransactions: Bool = false, otherBalances: [Money] = [], bonusPoints: Int64? = nil) {
		self.missesOlder = missesOlder
		self.bringsFirstTransactions = bringsFirstTransactions
		// One entry per currency, so the sidebar row lists each currency once and the sum of a group counts it once.
		// The sums run in Int128 and stop at the bounds of Int64 only at the end, so amounts that cancel out
		// give their exact sum in any order.
		var main = balance.map { Int128($0.minorUnits) }
		var sums: [(currency: String, minorUnits: Int128)] = []
		for money in otherBalances {
			if let current = balance, money.currency == current.currency {
				main = (main ?? 0) + Int128(money.minorUnits)
			} else if let index = sums.firstIndex(where: { $0.currency == money.currency }) {
				sums[index].minorUnits += Int128(money.minorUnits)
			} else {
				sums.append((money.currency, Int128(money.minorUnits)))
			}
		}
		let combined = sums.map { Money(minorUnits: Self.clamped($0.minorUnits), currency: $0.currency) }
		self.balance = balance.map { Money(minorUnits: Self.clamped(main ?? 0), currency: $0.currency) }
		self.balanceDate = balanceDate
		self.transactions = transactions
		self.isComplete = isComplete
		self.transactionFailure = transactionFailure
		self.isPortfolio = isPortfolio
		self.holdings = holdings
		self.otherBalances = combined.filter { $0.minorUnits != 0 }
		self.bonusPoints = bonusPoints
	}

	/// A sum within the bounds of `Int64`, which a connector keeps each amount far below.
	private static func clamped(_ sum: Int128) -> Int64 {
		Int64(clamping: sum)
	}
}

/// What the bank keeps of the history of an account, as the last refreshes while the app runs showed.
public enum BankHistory: Equatable, Sendable {
	/// "The bank provides no transactions for this account."
	case noTransactions
	/// "The bank provides no transactions before" this day.
	case startsAt(Day)
}

/// The transactions of one account as the bank answered, and the days that the answer covers.
public struct FetchedTransactions: Sendable {
	/// Booking and value dates are calendar days. A connector converts the dates of the bank
	/// without a time zone, so a booking on 9 November stays on 9 November.
	public let rows: [Transaction]
	/// The first day that the answer covers, which can be later than the day the app asked for. Nil
	/// when the answer covers every day. An answer with everything that the bank keeps (`RefreshResult.isComplete`)
	/// has a first day too when the bank offers only the last days. A stored pending transaction of a covered
	/// day that the answer lacks was dropped by the bank.
	public let from: Day?
	/// The most days by which the source may move a booked transaction to another day between two refreshes, in either
	/// direction, as a DKB card may move a payment between the day of the purchase and the day of the settlement. Zero for
	/// a source that never moves one ("Keep a moved card booking as one transaction").
	public var maxBookingShift: Int
	/// The IDs of the pending rows in `rows` that the bank sent without any date. Their booking date is the day of this
	/// refresh, so a stored row keeps the day of the first one ("Keep the day of a pending transaction without a date").
	public var undated: Set<UUID>

	public init(rows: [Transaction], from: Day?, maxBookingShift: Int = 0, undated: Set<UUID> = []) {
		self.rows = rows
		self.from = from
		self.maxBookingShift = maxBookingShift
		self.undated = undated
	}
}
