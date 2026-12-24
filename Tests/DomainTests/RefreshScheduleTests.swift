import Foundation
import Testing
@testable import Domain

/// When the automatic refresh may log in to an access (add-account-refresh, "At most four automatic refreshes a day
/// for each bank access"). `run` plays the app: it asks once a minute what is due and refreshes it at once.
@Suite("Refresh schedule")
struct RefreshScheduleTests {
	static let bank = Access(source: .fints(bankCode: "12030000", url: URL(string: "https://fints.musterbank.example/")!), bankName: "Musterbank", loginName: "erika77")
	static let service = Access(source: .extension(id: "Wallet"), bankName: "Wallet", loginName: "erika77")
	static let midnight = Date(timeIntervalSince1970: 1_798_070_400)  // 2026-12-24 00:00 UTC

	static func at(_ hour: Double) -> Date { midnight.addingTimeInterval(hour * 3600) }

	static func account(_ name: String, _ interval: RefreshInterval = .fourTimesADay, of access: Access = bank) -> Account {
		Account(position: 0, name: name, kind: .giro, source: .bank, accessID: access.id, remoteID: name, refreshInterval: interval)
	}

	struct App {
		var ledger: Ledger
		var schedule = RefreshSchedule()
		let access: Access
		/// The hour and the accounts of each automatic login.
		var logins: [String] = []

		init(_ accounts: [Account], of access: Access = bank) {
			ledger = Ledger(accounts: accounts)
			self.access = access
		}

		func due(at hour: Double) -> [String] {
			(ledger.dueAccounts(at: RefreshScheduleTests.at(hour), schedule: schedule)[access.id] ?? []).map(\.name)
		}

		mutating func end(_ names: [String], at hour: Double, _ failure: SyncFailure? = nil, attended: Bool = false) {
			let ids = ledger.accounts.filter { names.contains($0.name) }.map(\.id)
			let date = RefreshScheduleTests.at(hour)
			let end = failure.map(SyncState.failed) ?? .finished(SyncSummary(finishedAt: date, fetched: Set(ids), failures: [:]))
			let results = end.accountRefreshes(of: ids, notices: [], at: date)
			schedule.record(results, of: access.id, automatic: !attended)
			for a in ledger.recorded(results, of: access.id, attended: attended) { ledger.upsert(a) }
		}

		mutating func automatic(_ names: [String], at hour: Double, _ failure: SyncFailure? = nil) {
			schedule.startLogin(of: access, at: RefreshScheduleTests.at(hour))
			end(names, at: hour, failure)
		}

		/// Every minute after `start` up to `end`.
		mutating func run(from start: Double, through end: Double) {
			for minute in Int(start * 60) + 1...Int(end * 60) {
				let hour = Double(minute) / 60
				let names = due(at: hour)
				guard !names.isEmpty else { continue }
				logins.append(String(format: "%02d:%02d ", minute / 60 % 24, minute % 60) + names.joined(separator: " "))
				automatic(names, at: hour)
			}
		}
	}

	@Test("Two accounts of one bank access that are due at different times log in at most four times a day")
	func limitPerAccess() {
		var app = App([Self.account("Giro"), Self.account("Card")])
		app.automatic(["Giro"], at: 8)
		app.end(["Card"], at: 10, attended: true)
		app.run(from: 10, through: 32)
		#expect(app.logins == ["14:00 Giro", "20:00 Giro Card", "02:00 Giro Card", "08:00 Giro Card"])
	}

	@Test("Refreshing one account by hand again and again never holds back the other accounts of the access")
	func refreshesByHand() {
		var app = App([Self.account("Giro"), Self.account("Card")])
		app.automatic(["Giro", "Card"], at: 8)
		for hour in [10, 12, 13, 13.9] { app.end(["Card"], at: hour, attended: true) }
		app.run(from: 13.9, through: 21)
		#expect(app.logins == ["14:00 Giro", "20:00 Giro Card"])
	}

	@Test("Accounts of one access keep their own intervals, and the shared login fetches only those that are due")
	func differentIntervals() {
		var app = App([Self.account("Giro"), Self.account("Savings", .onceADay), Self.account("Depot", .onlyManually), Self.account("Old card", .never)])
		app.automatic(["Giro", "Savings"], at: 8)
		app.run(from: 8, through: 32)
		#expect(app.logins == ["14:00 Giro", "20:00 Giro", "02:00 Giro", "08:00 Giro Savings"])
	}

	@Test("An access that has never logged in by itself is due at once, and 5.9 hours after its login no account of it is due")
	func sixHoursPerAccess() {
		var app = App([Self.account("Giro"), Self.account("Card")])
		#expect(app.due(at: 8) == ["Giro", "Card"])
		app.automatic(["Giro"], at: 8)
		#expect(app.due(at: 13.9).isEmpty)
		#expect(app.due(at: 14) == ["Giro", "Card"])
	}

	@Test("The next login waits for the accounts of the last one, whose refresh ended some seconds after its login")
	func countsFromTheEnd() {
		let second = 1.0 / 3600
		var app = App([Self.account("Giro"), Self.account("Card")])
		app.end(["Card"], at: 10, attended: true)
		app.schedule.startLogin(of: Self.bank, at: Self.at(14))
		app.end(["Giro"], at: 14 + 30 * second)
		// Without it, a run at 20:00:10 would fetch only "Card", and "Giro" would wait until 02:00.
		#expect(app.due(at: 20 + 10 * second).isEmpty)
		#expect(app.due(at: 20 + 30 * second) == ["Giro", "Card"])
		// The end of a refresh by hand never moves the login.
		app.end(["Card"], at: 15, attended: true)
		#expect(app.due(at: 20 + 30 * second) == ["Giro"])
	}

	@Test("An access of an extension keeps only the interval of each account")
	func extensionAccess() {
		var app = App([Self.account("Wallet", of: Self.service), Self.account("Depot", of: Self.service)], of: Self.service)
		app.automatic(["Wallet"], at: 8)
		app.end(["Depot"], at: 10, attended: true)
		app.run(from: 10, through: 16)
		#expect(app.logins == ["14:00 Wallet", "16:00 Depot"])
	}

	@Test("Closing and reopening an account clears its error and keeps the time of its failed try")
	func closeAndReopen() throws {
		var app = App([Self.account("Giro")])
		app.end(["Giro"], at: -16)
		app.end(["Giro"], at: 8, .network("timeout"))
		app.ledger.upsert(try app.ledger.closing(app.ledger.accounts[0], today: Day(year: 2026, month: 12, day: 24), now: Self.at(9)).account)
		app.ledger.upsert(try app.ledger.reopening(app.ledger.accounts[0]).account)
		#expect(app.ledger.accounts[0].refreshError == nil)
		#expect(app.due(at: 9 + 1.0 / 60).isEmpty)
		#expect(app.due(at: 13.9).isEmpty)
		#expect(app.due(at: 14) == ["Giro"])
	}

	@Test("When the lock of ING goes, it goes from every account of the access, and the time of their failed try stays")
	func lockOfINGGoes() {
		var app = App([Self.account("Giro"), Self.account("Visa")])
		app.end(["Giro", "Visa"], at: 8, LockedLoginTests.locked)
		app.end(["Giro"], at: 9, attended: true)
		#expect(app.ledger.accounts.map(\.refreshError) == [nil, nil])
		#expect(app.due(at: 9.1).isEmpty)
		#expect(app.due(at: 13.9).isEmpty)
		#expect(app.due(at: 14) == ["Visa"])
	}

	@Test("The unlock continues only the accounts that were not complete, and the next automatic login comes six hours after it")
	func lockDuringRefresh() {
		var app = App([Self.account("Giro"), Self.account("Card")])
		app.schedule.startLogin(of: Self.bank, at: Self.at(14))
		app.end(["Giro"], at: 14.01)
		#expect(app.due(at: 14.1).isEmpty)
		app.schedule.takeBackLogins(of: [Self.bank.id])
		#expect(app.due(at: 14.1) == ["Card"])
		app.automatic(["Card"], at: 14.1)
		#expect(app.due(at: 20.05).isEmpty)
		#expect(app.due(at: 20.1) == ["Giro", "Card"])
	}

	@Test("After the clock was set back, the last refresh and the last login count as now, so the automatic refresh waits one interval and no longer")
	func clockSetBack() {
		var app = App([Self.account("Giro")])
		app.automatic(["Giro"], at: 34)
		app.schedule.correct(to: Self.at(11))
		app.schedule.correct(to: Self.at(12))
		#expect(app.schedule.ended.values.map(\.self) == [Self.at(11)])
		#expect(app.schedule.logins == [Self.bank.id: Self.at(11)])
		#expect(app.due(at: 16.9).isEmpty)
		#expect(app.due(at: 17) == ["Giro"])
	}

	@Test("After the clock was set back, a request asks from 14 days before now and not from a day in the future")
	func requestAfterClockSetBack() throws {
		var giro = Self.account("Giro")
		giro.refreshedAt = Self.at(24 * 40)
		let plan = Ledger(accounts: [giro]).dueAccounts(at: Self.at(12), schedule: RefreshSchedule())
		let request = try #require(plan[Self.bank.id]?.first)
		#expect(request.since == Day(Self.at(12)).adding(days: -14))
		#expect(request.lastFetched == Day(Self.at(12)))
		#expect(request.refreshedAt == Self.at(12))
	}

	@Test("Accounts from a source without a schedule count their last refresh as the automatic login of a bank access")
	func derived() {
		var giro = Self.account("Giro"), card = Self.account("Card"), wallet = Self.account("Wallet", of: Self.service)
		giro.refreshedAt = Self.at(8)
		card.refreshedAt = Self.at(3)
		card.refreshError = RefreshError(failure: .network("timeout"), date: Self.at(10))
		wallet.refreshedAt = Self.at(9)
		let schedule = RefreshSchedule(accounts: [giro, card, wallet, Self.account("New")], accesses: [Self.bank, Self.service])
		#expect(schedule.ended == [giro.id: Self.at(8), card.id: Self.at(10), wallet.id: Self.at(9)])
		#expect(schedule.logins == [Self.bank.id: Self.at(10)])
	}

	@Test("Accounts that come with the end of a refresh are not due at once, also a failed one, and a later try that is known stays")
	func addedAccounts() {
		var wallet = Self.account("Wallet", of: Self.service), depot = Self.account("Depot", of: Self.service), old = Self.account("Old", of: Self.service)
		wallet.refreshedAt = Self.at(8)
		depot.refreshError = RefreshError(failure: .network("timeout"), date: Self.at(8))
		old.refreshedAt = Self.at(1)
		var app = App([wallet, depot, old, Self.account("Listed", of: Self.service)], of: Self.service)
		app.schedule.end([old.id], at: Self.at(7))
		app.schedule.add(app.ledger.accounts)
		#expect(app.due(at: 8 + 1.0 / 60) == ["Listed"])
		#expect(app.due(at: 13) == ["Old", "Listed"])
		#expect(app.due(at: 14) == ["Wallet", "Depot", "Old", "Listed"])
	}

	@Test("An account that the setup of an extension connects takes how its fetch ended, and one of a bank keeps its last refresh")
	func connectedAccount() throws {
		var migrated = Account(position: 0, name: "Giro", kind: .giro, source: .migrated, iban: "DE02120300000000202051")
		migrated.refreshedAt = Self.at(-24)
		var listed = Self.account("1", of: Self.service)
		listed.iban = "DE02120300000000202051"
		let ledger = Ledger(accounts: [migrated])
		#expect(try #require(ledger.accountsToAdd([listed], listed: [listed]).first).refreshedAt == Self.at(-24))
		listed.refreshedAt = Self.at(8)
		let connected = try #require(ledger.accountsToAdd([listed], listed: [listed]).first)
		#expect(connected.id == migrated.id)
		#expect(connected.refreshedAt == Self.at(8))
		listed.refreshedAt = nil
		listed.refreshError = RefreshError(failure: .network("timeout"), date: Self.at(8))
		let failed = try #require(ledger.accountsToAdd([listed], listed: [listed]).first)
		#expect(failed.refreshedAt == Self.at(-24))
		#expect(failed.refreshError == listed.refreshError)
	}

	@Test("A complete account takes its time and loses its error before the refresh ends, and the lock of ING stays until the end")
	func complete() {
		var giro = Self.account("Giro")
		giro.refreshError = RefreshError(failure: .network("timeout"), date: Self.at(8))
		giro.recordComplete(at: Self.at(14))
		#expect(giro.refreshedAt == Self.at(14))
		#expect(giro.refreshError == nil)
		let lock = RefreshError(failure: LockedLoginTests.locked, date: Self.at(14), lockedLogins: 1)
		giro.refreshError = lock
		giro.recordComplete(at: Self.at(20))
		#expect(giro.refreshedAt == Self.at(20))
		#expect(giro.refreshError == lock)
	}
}
