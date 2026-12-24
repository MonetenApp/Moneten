import Domain

/// The refresh schedule of the running app, together with the one that the database holds. A change that the database
/// could not store stays in the running app, and the next change stores it too. Otherwise a restart would forget the try,
/// and the app would log in to the bank too early.
public struct KeptRefreshSchedule: Sendable {
	public private(set) var current: RefreshSchedule
	private var stored: RefreshSchedule

	public init(stored: RefreshSchedule = RefreshSchedule()) {
		current = stored
		self.stored = stored
	}

	/// Changes the schedule and stores everything that the database does not have yet, also when `change` changes nothing.
	public mutating func change(in store: Store, _ change: (inout RefreshSchedule) -> Void) throws {
		change(&current)
		guard current != stored else { return }
		try store.save(current, replacing: stored)
		stored = current
	}

	/// Takes a change that the store wrote already, in one transaction with the accounts.
	public mutating func take(_ change: (inout RefreshSchedule) -> Void) {
		change(&current)
		change(&stored)
	}
}
