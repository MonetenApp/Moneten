import Foundation

public enum AccountKind: String, Codable, Sendable, CaseIterable {
	case giro, savings, fixedTermDeposit, loan, creditCard, portfolio, cash, other

	public var title: String {
		switch self {
		case .giro: String(localized: "Giro account")
		case .savings: String(localized: "Savings account")
		case .fixedTermDeposit: String(localized: "Fixed term deposit")
		case .loan: String(localized: "Loan account")
		case .creditCard: String(localized: "Credit card")
		case .portfolio: String(localized: "Portfolio")
		case .cash: String(localized: "Cash")
		case .other: String(localized: "Other")
		}
	}

	/// The types that a user can choose for an account, in the order of the menu "Account type". "Portfolio"
	/// decides that an account shows securities, so the user never chooses it. "Cash" is a type of an account
	/// without a bank access, so an account of a bank access does not offer it. The account settings and the
	/// setup of an offline account both take this list, so the two menus cannot drift apart.
	public static func choices(hasBankAccess: Bool) -> [AccountKind] {
		allCases.filter { $0 != .portfolio && !(hasBankAccess && $0 == .cash) }
	}
}

/// Where an account gets its data from.
public enum AccountSource: String, Codable, Sendable {
	/// An offline account. The user enters every transaction.
	case offline
	/// Taken over from MoneyMoney. The account has no bank access yet.
	case migrated
	/// Refreshed through its bank access, `Account.accessID`.
	case bank
}

public struct AccountGroup: Identifiable, Hashable, Sendable, Codable {
	public var id: UUID
	public var name: String
	public var parentID: UUID?
	public var position: Int
	public var showSum: Bool
	public var isExpanded: Bool
	/// "Group transactions by account": the list of the group shows the transactions of each account
	/// under a heading with its name.
	public var groupsByAccount: Bool

	public init(id: UUID = UUID(), name: String, parentID: UUID? = nil, position: Int, showSum: Bool = true, isExpanded: Bool = true,
		groupsByAccount: Bool = false) {
		self.id = id
		self.name = name
		self.parentID = parentID
		self.position = position
		self.showSum = showSum
		self.isExpanded = isExpanded
		self.groupsByAccount = groupsByAccount
	}
}

public struct Account: Identifiable, Hashable, Sendable, Codable {
	public var id: UUID
	public var groupID: UUID?
	public var position: Int
	public var name: String
	public var kind: AccountKind
	public var source: AccountSource
	public var currency: String
	public var iban: IBAN?
	public var bic: String?
	public var accountNumber: String?
	public var bankCode: String?
	public var bankName: String?
	public var owner: String?
	/// The balance that the bank or the migration source reported. `reportedBalance` says which accounts show it.
	public var bankBalanceMinor: Int64?
	public var bankBalanceDate: Date?
	/// The balances in other currencies that the source reported with `bankBalanceMinor`, in its order and
	/// without a zero, such as the dollars of a wallet in euros. Each refresh that stores a balance replaces them.
	public var otherBankBalances: [Money]
	/// The bonus points that the source reported with the balance, or nil. Each refresh that stores a balance replaces them.
	public var bonusPoints: Int64?
	/// The balance before the oldest transaction. Charts start from it.
	public var initialBalanceMinor: Int64
	/// The first refresh with a bank balance and the full history, or the user, set the initial balance, so no
	/// later refresh derives it from scratch. A derived value still follows manual rows (`initialBalanceIsDerived`).
	/// The user changes it with "Calibrate" or by hand.
	public var initialBalanceIsSet: Bool
	/// A refresh derived the initial balance, and the user has not entered one since. Only then does a manual row in the
	/// bank balance move it. A value that the user enters stays as the user entered it.
	public var initialBalanceIsDerived: Bool
	public var isClosed: Bool
	/// The clearing entry that the last close inserted, until the user reopens the account.
	public var clearingEntry: ClearingEntryMark?
	public var comment: String?
	/// The identifier of the account in the program it came from.
	public var sourceID: String?
	/// The color of the account's icon as "#RRGGBB", chosen by the user.
	public var color: String?
	/// The bank access that refreshes the account. Nil for an offline or a migrated account.
	public var accessID: UUID?
	/// The ID that the access knows the account by, such as the IBAN.
	public var remoteID: String?
	/// The end of the last successful refresh. The next refresh asks for the transactions from 14 days before it.
	public var refreshedAt: Date?
	/// The error of the last refresh, until a refresh of the account succeeds.
	public var refreshError: RefreshError?
	/// "Refresh" in the account settings: how often the automatic refresh fetches the account.
	public var refreshInterval: RefreshInterval
	/// Older transactions of the account may be missing in the app, because a refresh fetched
	/// less than the time since its last successful fetch, such as after a canceled TAN for older transactions.
	/// It goes with the account, so a lock, a restart, and an export and import keep it, and `Store.merge` writes it
	/// in the same transaction as the rows of the refresh. While it is set, each refresh derives the initial balance
	/// again, and the refresh that brings the full history clears it.
	public var missesOlderTransactions: Bool
	/// A refresh without a balance changed the booked rows up to the day of the bank balance. The day alone does not
	/// tell whether the bank balance holds them, so it proposes no calibration (`Ledger.proposedCalibration`) until a
	/// refresh stores a new balance, which clears the mark.
	public var bankBalanceIsOutdated: Bool

	public init(id: UUID = UUID(), groupID: UUID? = nil, position: Int, name: String, kind: AccountKind, source: AccountSource, currency: String = "EUR",
		iban: IBAN? = nil, bic: String? = nil, accountNumber: String? = nil, bankCode: String? = nil, bankName: String? = nil, owner: String? = nil,
		bankBalanceMinor: Int64? = nil, bankBalanceDate: Date? = nil, initialBalanceMinor: Int64 = 0, initialBalanceIsSet: Bool = false, initialBalanceIsDerived: Bool = false, isClosed: Bool = false, comment: String? = nil, sourceID: String? = nil,
		color: String? = nil, accessID: UUID? = nil, remoteID: String? = nil, refreshedAt: Date? = nil, refreshError: RefreshError? = nil,
		refreshInterval: RefreshInterval = .fourTimesADay, missesOlderTransactions: Bool = false, bankBalanceIsOutdated: Bool = false, otherBankBalances: [Money] = [], bonusPoints: Int64? = nil, clearingEntry: ClearingEntryMark? = nil) {
		self.id = id
		self.groupID = groupID
		self.position = position
		self.name = name
		self.kind = kind
		self.source = source
		self.currency = currency
		self.iban = iban
		self.bic = bic
		self.accountNumber = accountNumber
		self.bankCode = bankCode
		self.bankName = bankName
		self.owner = owner
		self.bankBalanceMinor = bankBalanceMinor
		self.bankBalanceDate = bankBalanceDate
		self.otherBankBalances = otherBankBalances
		self.bonusPoints = bonusPoints
		self.initialBalanceMinor = initialBalanceMinor
		self.initialBalanceIsSet = initialBalanceIsSet
		self.initialBalanceIsDerived = initialBalanceIsDerived
		self.isClosed = isClosed
		self.clearingEntry = clearingEntry
		self.comment = comment
		self.sourceID = sourceID
		self.color = color
		self.accessID = accessID
		self.remoteID = remoteID
		self.refreshedAt = refreshedAt
		self.refreshError = refreshError
		self.refreshInterval = refreshInterval
		self.missesOlderTransactions = missesOlderTransactions
		self.bankBalanceIsOutdated = bankBalanceIsOutdated
	}

	public var isOffline: Bool { source == .offline }

	/// The types that the menu "Account type" offers for this account, or nil for a portfolio, which the user can
	/// neither choose nor leave. The menu always holds the current type, so a cash account that a bank access
	/// connected later keeps "Cash".
	public var kindChoices: [AccountKind]? {
		guard kind != .portfolio else { return nil }
		let offered = AccountKind.choices(hasBankAccess: source == .bank)
		return AccountKind.allCases.filter { offered.contains($0) || $0 == kind }
	}

	/// "Add Transaction..." works in every account except a portfolio, whose value comes from its positions.
	/// In an account with bank access, a manual row covers what the bank does not deliver.
	public var takesManualTransactions: Bool { kind != .portfolio }

	/// "Import Transactions..." works in the same accounts. A file holds transactions, and a portfolio has positions.
	public var takesImportedTransactions: Bool { kind != .portfolio }

	/// An open account that came from the source app and has no bank access yet: "Connect..." in its header, the
	/// offer of a refresh command, and the mark in the sidebar are for it. An offline account is offline on purpose,
	/// and the assistant leaves a closed account as it is.
	public var needsConnecting: Bool { source == .migrated && accessID == nil && !isClosed }

	/// The bank entry with which "Connect..." of a migrated account starts the assistant: the IBAN, else the
	/// Bankleitzahl, else nothing, so that the user types the bank. A migrated account can hold the BIC of the
	/// source as its bank code, which the bank step does not take.
	public var setupEntry: String {
		if let iban { return iban.electronic }
		guard let bankCode, bankCode.count == 8, bankCode.allSatisfy({ $0.isASCII && $0.isNumber }) else { return "" }
		return bankCode
	}

	/// The balance that a portfolio or an open account of a bank access shows. A portfolio gets its value from the
	/// bank, not from transactions. Every other account computes its balance, also a migrated one that keeps
	/// the balance of the source, and a closed one, whose clearing entry brings the computed balance to zero.
	/// The bank balance stays stored, so a reopened account shows it again.
	public var reportedBalance: Money? {
		guard kind == .portfolio || (source == .bank && !isClosed), let bankBalanceMinor else { return nil }
		return Money(minorUnits: bankBalanceMinor, currency: currency)
	}

	/// The reported balance and then the balances in other currencies, or nothing for an account that computes its balance.
	public var reportedBalances: [Money] {
		reportedBalance.map { [$0] + otherBankBalances } ?? []
	}

	/// The record of a portfolio with a bank balance: that balance on the day the bank reported it,
	/// or today when the day is unknown. Other accounts get their balance from transactions.
	public func portfolioValue(calendar: Calendar = .current) -> PortfolioValue? {
		guard kind == .portfolio, let bankBalanceMinor else { return nil }
		return PortfolioValue(accountID: id, day: Day(bankBalanceDate ?? Date(), calendar: calendar), minorUnits: bankBalanceMinor)
	}

	/// A row that the balance counts. A row in another currency stays in the account and its list.
	public func isInBalance(_ t: Transaction) -> Bool {
		t.isInSum(of: currency)
	}

	/// A bank refreshes the account and nothing set its initial balance yet. A portfolio gets its
	/// history from its recorded values instead.
	var derivesInitialBalance: Bool { source == .bank && kind != .portfolio && !initialBalanceIsSet }

	/// A refresh derived the initial balance and the user entered none since, so a manual row in the bank balance
	/// moves it by its own change, and a refresh whose new day passes a manual row sets it by the rule of the first refresh.
	/// While the account is closed, its clearing entry stays out of this rule (`Ledger.followingBankBalance`), so the entry
	/// brings the computed balance to zero. A kept entry moves the value at the reopen (`Ledger.reopening(_:)`).
	public var followsBankBalance: Bool { source == .bank && kind != .portfolio && initialBalanceIsDerived }

	/// The rows that a bank balance for the end of `day` holds: booked rows in the account currency up to that
	/// day. Pending rows are not in it, with or without review, because a bank reports its booked balance.
	func bookedSum(of rows: some Sequence<Transaction>, through day: Day) -> Int128 {
		rows.reduce(0) { sum, t in bankBalance(through: day, holds: t) ? sum + Int128(t.amountMinor) : sum }
	}

	/// The row is in a bank balance for the end of `day`, as `bookedSum(of:through:)` counts it.
	func bankBalance(through day: Day, holds t: Transaction) -> Bool {
		!t.isPending && t.currency == currency && t.bookingDate <= day
	}

	/// How far a derived initial balance moves when manual rows change from `old` to `new`, so the computed balance
	/// keeps ending at a bank balance for the end of `day`: by the booked amount that each manual row of the account
	/// had in that balance before, less what it has after. Only the row's own change counts, so a difference that a
	/// bank row left stays for the calibration proposal. A row keeps `isManual` when a file matches it, so its later
	/// deletion still moves the value back. A nil side is a row that is added or deleted. The move is exact, so that
	/// the caller can refuse an initial balance above `Money.maxMinorUnits` instead of storing a wrapped one.
	func moveForManualRows(_ changes: some Sequence<(old: Transaction?, new: Transaction?)>, through day: Day) -> Int128 {
		func share(_ t: Transaction?) -> Int128 {
			guard let t, t.isManual, t.accountID == id, bankBalance(through: day, holds: t) else { return 0 }
			return Int128(t.amountMinor)
		}
		return changes.reduce(0) { $0 + share($1.old) - share($1.new) }
	}

	/// The initial balance at which the booked rows up to the end of the day of the bank balance add up to
	/// the bank balance. `rows` are all live rows of the account. The pending rows then count on top. Nil without a bank
	/// balance. The value is exact, so that the caller refuses one above `Money.maxMinorUnits` instead of clamping it.
	func exactInitialBalanceMeetingBankBalance(of rows: some Sequence<Transaction>, calendar: Calendar = .current) -> Int128? {
		bankBalanceMinor.map { Int128($0) - bookedSum(of: rows, through: Day(bankBalanceDate ?? Date(), calendar: calendar)) }
	}

	/// The initial balance that the user enters in the account settings or with "Calibrate". It stays, so no refresh
	/// and no change of the rows derives it again.
	public mutating func enterInitialBalance(_ minor: Int64) {
		initialBalanceMinor = minor
		initialBalanceIsSet = true
		initialBalanceIsDerived = false
	}

	/// Sets the initial balance, so that the computed balance meets the bank balance: at the first refresh with a
	/// bank balance, and again when a refresh passes a manual row of a derived value. `rows` are all live rows of the
	/// account. It is set for good unless `missesOlderTransactions`: then the next refresh derives it again, and the
	/// one that brings the full history sets it.
	/// False, with the account unchanged, when the initial balance would be above `Money.maxMinorUnits`.
	mutating func deriveInitialBalance(from rows: some Sequence<Transaction>, calendar: Calendar = .current) -> Bool {
		guard derivesInitialBalance || followsBankBalance, let exact = exactInitialBalanceMeetingBankBalance(of: rows, calendar: calendar) else { return true }
		guard let value = Int64(limitedAmount: exact) else { return false }
		initialBalanceMinor = value
		initialBalanceIsSet = !missesOlderTransactions
		initialBalanceIsDerived = true
		return true
	}
}

/// The value of a portfolio at the end of one day. A portfolio gets its value from the bank and not
/// from transactions, so the app records it once a day and draws its history from these records.
/// An account has at most one record per day.
public struct PortfolioValue: Hashable, Sendable, Codable {
	public var accountID: UUID
	public var day: Day
	public var minorUnits: Int64

	public init(accountID: UUID, day: Day, minorUnits: Int64) {
		self.accountID = accountID
		self.day = day
		self.minorUnits = minorUnits
	}
}

/// The amount that a category shows next to its name in the sidebar.
public enum SidebarAmount: String, Codable, Sendable, CaseIterable {
	case none, currentMonth, currentQuarter, currentYear, totalSum

	public var title: String {
		switch self {
		case .none: String(localized: "No amount")
		case .currentMonth: String(localized: "Current month")
		case .currentQuarter: String(localized: "Current quarter")
		case .currentYear: String(localized: "Current year")
		case .totalSum: String(localized: "Total sum")
		}
	}
}

public struct Category: Identifiable, Hashable, Sendable, Codable {
	public var id: UUID
	public var parentID: UUID?
	public var position: Int
	public var name: String
	public var isGroup: Bool
	/// The one category that holds every transaction without another category. The sidebar shows it last.
	public var isDefault: Bool
	/// A color as "#RRGGBB".
	public var color: String?
	/// The name of an SF Symbol, such as "cart.fill". Nil shows a dot, or a folder for a group.
	public var symbol: String?
	public var currency: String
	public var showInDiagrams: Bool
	public var sidebarAmount: SidebarAmount
	/// An account or account group. The rule applies only to its transactions.
	public var restrictedToID: UUID?
	/// The categorization rule in the rule language. Empty for no rule.
	public var rule: String
	public var isExpanded: Bool
	public var sourceID: String?
	/// The place of the category in the starter set, such as "living.rent", for a category that the starter set made and
	/// that the user has neither renamed nor moved to another group. Nil for every other category, and for a starter
	/// category of a database created before the record existed.
	public var starterKey: String?

	public init(id: UUID = UUID(), parentID: UUID? = nil, position: Int, name: String, isGroup: Bool = false, isDefault: Bool = false, color: String? = nil, symbol: String? = nil, currency: String = "EUR",
		showInDiagrams: Bool = true, sidebarAmount: SidebarAmount = .totalSum, restrictedToID: UUID? = nil, rule: String = "", isExpanded: Bool = true, sourceID: String? = nil,
		starterKey: String? = nil) {
		self.id = id
		self.parentID = parentID
		self.position = position
		self.name = name
		self.isGroup = isGroup
		self.isDefault = isDefault
		self.color = color
		self.symbol = symbol
		self.currency = currency
		self.showInDiagrams = showInDiagrams
		self.sidebarAmount = sidebarAmount
		self.restrictedToID = restrictedToID
		self.rule = rule
		self.isExpanded = isExpanded
		self.sourceID = sourceID
		self.starterKey = starterKey
	}
}

/// How a transaction got its category.
public enum Categorization: String, Codable, Sendable {
	case none, rule, manual
}

public enum ReviewReason: String, Codable, Sendable {
	case unclearBooking, splitUndone

	public var note: String {
		switch self {
		case .unclearBooking: String(localized: "Several transactions could belong together. Check the rows and delete the ones you don't need.")
		case .splitUndone: String(localized: "The bank changed the amount; the split was undone.")
		}
	}
}

/// The fields of a transaction that the user writes and an import can bring.
public struct ImportedFields: OptionSet, Hashable, Sendable, Codable {
	public let rawValue: Int
	public init(rawValue: Int) { self.rawValue = rawValue }

	public static let comment = Self(rawValue: 1)
	public static let checkmark = Self(rawValue: 2)
	public static let category = Self(rawValue: 4)
	public static let all: Self = [.comment, .checkmark, .category]
}

public struct Transaction: Identifiable, Hashable, Sendable, Codable {
	public var id: UUID
	public var accountID: UUID
	public var bookingDate: Day
	public var valueDate: Day?
	public var amountMinor: Int64
	public var currency: String
	/// The counterparty: payee of a withdrawal, payer of a deposit.
	public var name: String
	public var purpose: String
	public var counterpartyIBAN: String?
	public var counterpartyBIC: String?
	public var bookingText: String?
	public var endToEndReference: String?
	public var mandateReference: String?
	public var creditorID: String?
	/// The ISO 20022 code with which the bank returned the payment, for example "AC04" for a closed account.
	public var returnReason: String?
	/// The amount in another currency that the bank converted into `amountMinor`, in the minor units of `originalCurrency`.
	/// Both are nil or both are set: `Transaction.original(_:booked:)` decides at the edge.
	public var originalAmountMinor: Int64?
	public var originalCurrency: String?
	/// The deviating originator of a credit or the deviating recipient of a debit, such as the shop behind a payment
	/// service. `name` stays the counterparty that the bank booked.
	public var deviatingParty: String?
	public var comment: String?
	public var isChecked: Bool
	public var isPending: Bool
	public var categoryID: UUID?
	public var categorizedBy: Categorization
	/// What a file or a migration gave the row. Each field comes from an import only once, so that a later import does
	/// not bring back what the user cleared: an empty comment alone does not tell whether the row never had one.
	public var importedFields: ImportedFields
	/// True from the moment the transaction arrives until the user has seen it.
	public var isNew: Bool
	/// Why a merge marked this row for review. The list shows a
	/// mark until the user checks a booked row or deletes the row. A merge drops a pending row that has it only
	/// after the user checked it, and a new review clears that checkmark.
	public var review: ReviewReason?
	/// A refresh delivered this row. Once the user deletes it, a file import does not add it again.
	public var isFetched: Bool
	public var sourceID: String?
	public var fileIdentity: String?
	public var createdAt: Date
	/// The user added the row with "Add Transaction...". It keeps the mark when a file or a migration matches it.
	public var isManual: Bool

	/// A manual row that no file and no migration matched. No source has it, so a refresh never pairs a delivered
	/// row with it, and deleting it keeps no record. A manual row that a source matched is a row of that source.
	public var isOnlyManual: Bool { isManual && sourceID == nil && fileIdentity == nil }
	/// The fields that "Edit Transaction..." changes, as the source delivered them. Nil until the user changes one
	/// of them. A merge finds the row by these values and updates them, and the fields keep what the user wrote.
	public var original: OriginalValues?

	public init(id: UUID = UUID(), accountID: UUID, bookingDate: Day, valueDate: Day? = nil, amountMinor: Int64, currency: String = "EUR", name: String, purpose: String = "",
		counterpartyIBAN: String? = nil, counterpartyBIC: String? = nil, bookingText: String? = nil, endToEndReference: String? = nil, mandateReference: String? = nil,
		creditorID: String? = nil, comment: String? = nil, isChecked: Bool = false, isPending: Bool = false, categoryID: UUID? = nil, categorizedBy: Categorization = .none,
		isNew: Bool = false, review: ReviewReason? = nil, isFetched: Bool = false, sourceID: String? = nil, createdAt: Date = Date(), returnReason: String? = nil, fileIdentity: String? = nil, isManual: Bool = false,
		originalAmount: Money? = nil, deviatingParty: String? = nil, importedFields: ImportedFields = []) {
		self.id = id
		self.accountID = accountID
		self.bookingDate = bookingDate
		self.valueDate = valueDate
		self.amountMinor = amountMinor
		self.currency = currency
		self.name = name
		self.purpose = purpose
		self.counterpartyIBAN = counterpartyIBAN
		self.counterpartyBIC = counterpartyBIC
		self.bookingText = bookingText
		self.endToEndReference = endToEndReference
		self.mandateReference = mandateReference
		self.creditorID = creditorID
		self.returnReason = returnReason
		originalAmountMinor = originalAmount?.minorUnits
		originalCurrency = originalAmount?.currency
		self.deviatingParty = deviatingParty
		self.comment = comment
		self.isChecked = isChecked
		self.isPending = isPending
		self.categoryID = categoryID
		self.categorizedBy = categorizedBy
		self.isNew = isNew
		self.review = review
		self.isFetched = isFetched
		self.sourceID = sourceID
		self.fileIdentity = fileIdentity
		self.createdAt = createdAt
		self.isManual = isManual
		self.importedFields = importedFields
	}

	public var amount: Money { Money(minorUnits: amountMinor, currency: currency) }

	/// The amount before the bank converted it, see `originalAmountMinor`.
	public var originalAmount: Money? {
		get { originalAmountMinor.flatMap { minor in originalCurrency.map { Money(minorUnits: minor, currency: $0) } } }
		set {
			originalAmountMinor = newValue?.minorUnits
			originalCurrency = newValue?.currency
		}
	}

	/// The original amount that a bank or a file reports, as the app stores it. An amount in the currency of the booked amount
	/// is no conversion and is dropped, and so is one whose currency is not three capital letters or that is beyond
	/// `Money.maxMinorUnits`, which a complete export could not hold. The bank reports the original amount of a debit mostly
	/// without a sign, so a positive one takes the minus of the booked amount, and one that the bank sends with a minus keeps it.
	public static func original(_ reported: Money?, booked: Money) -> Money? {
		guard let reported, reported.currency != booked.currency, reported.currency.wholeMatch(of: /[A-Z]{3}/) != nil,
			reported.minorUnits.magnitude <= Money.maxMinorUnits.magnitude else { return nil }
		return booked.minorUnits < 0 && reported.minorUnits > 0 ? Money(minorUnits: -reported.minorUnits, currency: reported.currency) : reported
	}

	/// The editable fields as the source delivered them: `original` after an edit, otherwise the fields themselves.
	public var sourceValues: OriginalValues { original ?? OriginalValues(self) }
	/// The day and the amount that the source delivered, without building `sourceValues`, which copies the name and
	/// the purpose: the merge reads them for every stored row of an account.
	public var sourceBookingDate: Day { original?.bookingDate ?? bookingDate }
	public var sourceAmountMinor: Int64 { original?.amountMinor ?? amountMinor }

	/// What "Edit Transaction..." writes. The first change of a row from a source keeps the delivered values in
	/// `original`, so that a later refresh still finds the row and does not add it again. Values equal to the
	/// delivered ones clear it. A row that the user typed in has no source, so a correction replaces its values,
	/// and a file finds the row by the corrected ones.
	public mutating func edit(_ values: OriginalValues) {
		let delivered = sourceValues
		bookingDate = values.bookingDate
		valueDate = values.valueDate
		amountMinor = values.amountMinor
		name = values.name
		purpose = values.purpose
		original = !hasSource || values == delivered ? nil : delivered
	}

	/// Whether a bank, a file, or a migration delivered the row. A row that the user typed in has none.
	var hasSource: Bool { isFetched || sourceID != nil || fileIdentity != nil }

	/// The rule for every sum, such as a balance, a bar of a chart, or the amount of a category. A pending row
	/// counts like a booked one, except while it waits for review: then the booked row stands for the money.
	var countsInSums: Bool { !isPending || review == nil }

	/// The rule for every sum in one currency. The minor units of another currency are not those of the sum,
	/// and a sum never converts.
	public func isInSum(of currency: String) -> Bool {
		countsInSums && self.currency == currency
	}

	/// The prefix of the IDs that the MoneyMoney migration gives. Such an ID says where a row came from,
	/// not which source delivers it, so a source with IDs of its own takes the row over.
	public static let migrationIDPrefix = "moneymoney:"

	/// The user checked the row: it is no longer new, and a booked row needs no more review. A pending row keeps
	/// its mark, so it still counts in no sum while the booked row stands for its money.
	public mutating func markChecked() {
		isChecked = true
		isNew = false
		if !isPending { review = nil }
	}

	/// Checking the row changes it, so "Mark All Transactions as Checked" counts it.
	public var changesWhenChecked: Bool { !isChecked || isNew || (review != nil && !isPending) }
}

/// The fields of a transaction that the user can change with "Edit Transaction...".
public struct OriginalValues: Hashable, Sendable, Codable {
	public var bookingDate: Day
	public var valueDate: Day?
	public var amountMinor: Int64
	public var name: String
	public var purpose: String

	public init(bookingDate: Day, valueDate: Day?, amountMinor: Int64, name: String, purpose: String) {
		self.bookingDate = bookingDate
		self.valueDate = valueDate
		self.amountMinor = amountMinor
		self.name = name
		self.purpose = purpose
	}

	public init(_ t: Transaction) {
		self.init(bookingDate: t.bookingDate, valueDate: t.valueDate, amountMinor: t.amountMinor, name: t.name, purpose: t.purpose)
	}
}
