import Foundation

/// What the automatic refresh remembers to decide when it may ask a source again ("At most four automatic
/// refreshes a day for each bank access"). `Ledger.dueAccounts(at:schedule:calendar:)` is the one place that decides it.
///
/// It is no part of an account: closing an account and the end of a lock of ING clear the error of a failed refresh, but
/// the time of the try stays. The database keeps it, so it also survives a restart.
public struct RefreshSchedule: Equatable, Sendable {
	/// The end of the last refresh of each account: a success, a failure, or a cancel of the user.
	public private(set) var ended: [UUID: Date]
	/// The last automatic login of each bank access: its start, and the end of its refresh once that ended. An access of an
	/// extension has none, because its logins have no limit.
	public private(set) var logins: [UUID: Date]

	/// The time from one automatic login of a bank access to the next. A bank allows an access without the customer at
	/// most four times a day, and this rule belongs to the login and not to the account (#693).
	static let loginInterval: TimeInterval = 6 * 3600

	public init(ended: [UUID: Date] = [:], logins: [UUID: Date] = [:]) {
		self.ended = ended
		self.logins = logins
	}

	/// The schedule of accounts from a source that has none, such as an export. The last refresh of each bank access
	/// counts as an automatic login, because nothing says that a user started it. Migration v41 does the same in SQL.
	public init(accounts: [Account], accesses: [Access]) {
		self.init()
		add(accounts)
		let limited = Set(accesses.filter(\.source.limitsAutomaticLogins).map(\.id))
		for a in accounts {
			guard let last = ended[a.id], let access = a.accessID, limited.contains(access) else { continue }
			logins[access] = max(logins[access] ?? last, last)
		}
	}

	/// Accounts that come with the end of a refresh, such as those that the setup of an extension fetched while it listed
	/// them. A later end that the schedule has already stays, such as the failed try of an account that was closed since.
	public mutating func add(_ accounts: [Account]) {
		for a in accounts {
			guard let last = [a.refreshedAt, a.refreshError?.date].compactMap(\.self).max() else { continue }
			ended[a.id] = max(ended[a.id] ?? last, last)
		}
	}

	/// The refresh of the access ended with `results`. The six hours of an automatic login then count from this end, as the
	/// intervals of its accounts do. Otherwise the next login could come some seconds before these accounts are due, fetch
	/// only another account, and let them wait for six more hours. `automatic` says that the automatic refresh started
	/// this one, also when a command of the user joined it.
	public mutating func record(_ results: [UUID: AccountRefresh], of access: UUID, automatic: Bool) {
		for (id, result) in results {
			let date = result.date
			ended[id] = date
			if automatic, let login = logins[access] { logins[access] = max(login, date) }
		}
	}

	/// The refresh of these accounts ended before the one of their access: it stored everything of an account, or the user
	/// canceled it, which counts as a try.
	public mutating func end(_ accounts: Set<UUID>, at now: Date) {
		for id in accounts { ended[id] = now }
	}

	/// An automatic refresh of the access starts, whatever its end will be.
	public mutating func startLogin(of access: Access, at now: Date) {
		if access.source.limitsAutomaticLogins { logins[access.id] = now }
	}

	/// The lock stopped the automatic refresh of these accesses. Their logins do not count, so the unlock continues them,
	/// and the login of the unlock counts for both ("Continue an automatic refresh after the unlock").
	public mutating func takeBackLogins(of accesses: Set<UUID>) {
		for id in accesses { logins[id] = nil }
	}

	/// Takes `now` in place of each later time, which a clock that was set back leaves behind ("Refresh times after the
	/// clock was set back"). The app stores the result, so the interval starts once and not at every run.
	public mutating func correct(to now: Date) {
		ended = ended.mapValues { min($0, now) }
		logins = logins.mapValues { min($0, now) }
	}

	/// The six hours since the last automatic login of the access passed.
	func allowsLogin(of access: UUID, at now: Date) -> Bool {
		logins[access].map { now.timeIntervalSince($0) >= Self.loginInterval } ?? true
	}

	/// The time of the interval of the account passed since the end of its last refresh. An account that waits for the user
	/// is never due: only a refresh command asks the user.
	func isDue(_ account: Account, at now: Date) -> Bool {
		guard let period = account.refreshInterval.period, account.refreshError?.waitsForUser != true else { return false }
		return ended[account.id].map { now.timeIntervalSince($0) >= period } ?? true
	}
}

extension AccessSource {
	/// A bank allows an automatic login only four times a day. An extension reads any service, so its accounts keep only
	/// the interval that the user chose.
	var limitsAutomaticLogins: Bool {
		switch self {
		case .fints, .finAPI: true
		case .extension: false
		}
	}
}
