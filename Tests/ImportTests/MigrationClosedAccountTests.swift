import Domain
import Foundation
import Testing
@testable import Import

/// The source leaves a closed account out of the balance of its group, and its export has no key that marks an
/// account as closed. All names and amounts are made up.
@Suite("Closed accounts of a migrated group")
struct MigrationClosedAccountTests {
	var calendar: Calendar {
		var c = Calendar(identifier: .gregorian)
		c.timeZone = TimeZone(identifier: "Europe/Berlin")!
		return c
	}

	func groupEntry(_ uuid: String, _ name: String, _ balance: [[Any]], depth indentation: Int = 0) -> [String: Any] {
		["uuid": uuid, "name": name, "group": true, "indentation": indentation, "type": "Account group", "balance": balance]
	}

	func accountEntry(_ uuid: String, _ name: String, _ balance: [[Any]], depth indentation: Int = 1) -> [String: Any] {
		["uuid": uuid, "name": name, "group": false, "indentation": indentation, "type": "Giro account", "currency": "EUR",
			"portfolio": false, "balance": balance]
	}

	func plan(_ accounts: [[String: Any]], into ledger: Ledger = Ledger()) throws -> MoneyMoneyMigration.Plan {
		func plist(_ object: Any) throws -> Data { try PropertyListSerialization.data(fromPropertyList: object, format: .xml, options: 0) }
		return try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist([[String: Any]]()),
			transactions: try plist(["transactions": [Any]()]), into: ledger)
	}

	func closed(_ p: MoneyMoneyMigration.Plan) -> [String] {
		p.accounts.filter(\.isClosed).map(\.name)
	}

	func groupNotes(_ p: MoneyMoneyMigration.Plan) -> [String] {
		p.notes.filter { $0.contains("group") }
	}

	@Test("The one account whose balance is the difference of its group is marked as closed and named, and reopening it changes nothing else")
	func uniqueClosedAccount() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[1734.56, "EUR"]]),
			accountEntry("A1", "Giro", [[1234.56, "EUR"]]),
			accountEntry("A2", "Savings", [[500.0, "EUR"]]),
			accountEntry("A3", "Giro (alt)", [[80.0, "EUR"]]),
			accountEntry("A4", "Empty", [[0.0, "EUR"]]),
		])
		#expect(closed(p) == ["Giro (alt)"])
		#expect(groupNotes(p) == ["MoneyMoney leaves \"Giro (alt)\" out of the balance of the group \"Private\", as it does with a closed account, so Moneten marked \"Giro (alt)\" as closed. If it is open, turn off \"The account has been closed\" in its settings."])
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let old = try #require(p.accounts.first { $0.name == "Giro (alt)" })
		#expect(ledger.balance(of: old).minorUnits == 8_000)
		let reopened = try ledger.reopening(old, calendar: calendar)
		#expect(!reopened.account.isClosed)
		#expect(reopened.removedEntry == nil)
		#expect(reopened.account.initialBalanceMinor == old.initialBalanceMinor)
	}

	@Test("Two accounts that together are the difference are both marked, also with a negative balance and a second currency")
	func uniqueClosedAccounts() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[10.0, "USD"], [1234.56, "EUR"]]),
			accountEntry("A1", "Giro", [[1234.56, "EUR"]]),
			accountEntry("A2", "Card (alt)", [[-50.0, "EUR"]]),
			accountEntry("A3", "Dollar", [[10.0, "USD"]]),
			accountEntry("A4", "Giro (alt)", [[130.0, "EUR"]]),
			accountEntry("A5", "Dollar (alt)", [[7.25, "USD"]]),
		])
		#expect(closed(p) == ["Card (alt)", "Giro (alt)", "Dollar (alt)"])
		#expect(groupNotes(p) == ["MoneyMoney leaves \"Card (alt)\", \"Giro (alt)\", and \"Dollar (alt)\" out of the balance of the group \"Private\", as it does with closed accounts, so Moneten marked them as closed. If one of them is open, turn off \"The account has been closed\" in its settings."])
	}

	@Test("When several sets of accounts explain the difference, no account is marked and the note names each account of them")
	func severalCandidates() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[1280.0, "EUR"]]),
			accountEntry("A1", "Giro", [[1000.0, "EUR"]]),
			accountEntry("A2", "Old 1", [[30.0, "EUR"]]),
			accountEntry("A3", "Old 2", [[50.0, "EUR"]]),
			accountEntry("A4", "Old 3", [[80.0, "EUR"]]),
			accountEntry("A5", "Savings", [[200.0, "EUR"]]),
		])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p) == ["The group \"Private\" has a different balance in MoneyMoney than the sum of its accounts, because MoneyMoney leaves closed accounts out. \"Old 1\", \"Old 2\", or \"Old 3\" can explain the difference, so Moneten left them open. Turn on \"The account has been closed\" in the settings of each one that is closed."])
	}

	@Test("A closed account in a nested group is named for that group only")
	func nestedGroup() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[1300.0, "EUR"]]),
			accountEntry("A1", "Giro", [[1000.0, "EUR"]]),
			groupEntry("G2", "Old", [[300.0, "EUR"]], depth: 1),
			accountEntry("A2", "Savings", [[300.0, "EUR"]], depth: 2),
			accountEntry("A3", "Giro (alt)", [[80.0, "EUR"]], depth: 2),
		])
		#expect(closed(p) == ["Giro (alt)"])
		#expect(groupNotes(p) == ["MoneyMoney leaves \"Giro (alt)\" out of the balance of the group \"Old\", as it does with a closed account, so Moneten marked \"Giro (alt)\" as closed. If it is open, turn off \"The account has been closed\" in its settings."])
	}

	@Test("A difference that no set of accounts gives is named without a guess")
	func unexplained() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[1000.02, "EUR"]]),
			accountEntry("A1", "Giro", [[1000.0, "EUR"]]),
			accountEntry("A2", "Savings", [[0.01, "EUR"]]),
		])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p) == [Self.unexplainedNote])
	}

	@Test("A group with 20 accounts with a balance is searched")
	func largestSearchedGroup() throws {
		let accounts = (1...19).map { accountEntry("A\($0)", "Account \($0)", [[Double(1 << $0) / 100, "EUR"]]) }
			+ [accountEntry("A20", "Giro (alt)", [[0.21, "EUR"]])]
		let total = (1...19).reduce(0) { $0 + (1 << $1) }
		let p = try plan([groupEntry("G1", "Private", [[Double(total) / 100, "EUR"]])] + accounts)
		#expect(closed(p) == ["Giro (alt)"])
	}

	@Test("A group with more than 20 accounts with a balance is not searched")
	func tooManyAccounts() throws {
		let p = try plan([groupEntry("G1", "Private", [[20.0, "EUR"]])] + (1...21).map { accountEntry("A\($0)", "Account \($0)", [[1.0, "EUR"]]) })
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p) == ["The group \"Private\" has a different balance in MoneyMoney than the sum of its accounts. MoneyMoney leaves closed accounts out of the sum, and its export does not say which accounts are closed. Turn on \"The account has been closed\" in the settings of each closed account of this group."])
	}

	@Test("A later run never closes an account of an earlier run, names it while it is open, and is silent once it is closed")
	func repeatedRun() throws {
		let source = [
			groupEntry("G1", "Private", [[1234.56, "EUR"]]),
			accountEntry("A1", "Giro", [[1234.56, "EUR"]]),
			accountEntry("A3", "Giro (alt)", [[80.0, "EUR"]]),
		]
		let first = try plan(source)
		var accounts = first.accounts
		let index = try #require(accounts.firstIndex { $0.name == "Giro (alt)" })
		accounts[index].isClosed = false
		let open = Ledger(groups: first.groups, accounts: accounts, categories: first.categories, transactions: first.transactions)
		let second = try plan(source, into: open)
		#expect(second.accounts.isEmpty)
		#expect(!second.updatedAccounts.contains { $0.isClosed })
		#expect(groupNotes(second) == ["MoneyMoney leaves \"Giro (alt)\" out of the balance of the group \"Private\", as it does with a closed account, but \"Giro (alt)\" is open in Moneten. If it is closed, turn on \"The account has been closed\" in its settings."])
		let closedLedger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		#expect(groupNotes(try plan(source, into: closedLedger)).isEmpty)
	}

	@Test("A currency text reads as the account import reads it, so \" eur \" and \"EUR\" are one currency")
	func normalizedCurrency() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[100.0, "USD"]]),
			accountEntry("A1", "Giro", [[100.0, " eur "]]),
			accountEntry("A2", "Card", [[-100.0, "EUR"]]),
			accountEntry("A3", "Dollar", [[100.0, "USD"]]),
		])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p).isEmpty)
	}

	@Test("A balance whose currency cannot be read closes no account of its group, and the report names the group")
	func unreadableCurrency() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[100.0, "EUR"]]),
			accountEntry("A1", "Giro", [[100.0, "EUR"]]),
			accountEntry("A2", "Giro (alt)", [[80.0, "EUR"]]),
			accountEntry("A3", "Cash", [[5.0, "€"]]),
		])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p) == [Self.unexplainedNote])
	}

	@Test("A group without a balance closes none of its accounts and gives no note")
	func groupWithoutBalance() throws {
		var group = groupEntry("G1", "Private", [])
		group["balance"] = nil
		let p = try plan([group, accountEntry("A1", "Giro", [[100.0, "EUR"]]), accountEntry("A2", "Savings", [[200.0, "EUR"]])])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p).isEmpty)
	}

	@Test("A difference no larger than the rounding of the balances closes no account and names the accounts that fit")
	func roundingDifference() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[3.022, "EUR"]]),
			accountEntry("A1", "Fund A", [[1.006, "EUR"]]),
			accountEntry("A2", "Fund B", [[2.006, "EUR"]]),
			accountEntry("A3", "Small", [[0.01, "EUR"]]),
		])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p) == ["The group \"Private\" has a different balance in MoneyMoney than the sum of its accounts, because MoneyMoney leaves closed accounts out. \"Small\" can explain the difference, so Moneten left them open. Turn on \"The account has been closed\" in the settings of each one that is closed."])
	}

	@Test("When only accounts that were not migrated explain the difference, the report still names the group")
	func onlyLeftOutAccounts() throws {
		var foreign = accountEntry("A2", "Giro (alt)", [[80.0, "EUR"]])
		foreign["currency"] = "€"
		let p = try plan([groupEntry("G1", "Private", [[100.0, "EUR"]]), accountEntry("A1", "Giro", [[100.0, "EUR"]]), foreign])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p) == ["The difference in the balance of the group \"Private\" in MoneyMoney comes from accounts that Moneten did not migrate, so it marked no account of the group as closed."])
	}

	@Test("The search of a large group stops when the migration is canceled")
	func canceledSearch() throws {
		let raw = [groupEntry("G1", "Private", [[1.0, "EUR"]])] + (1...20).map { accountEntry("A\($0)", "Account \($0)", [[Double($0), "EUR"]]) }
		var calls = 0
		#expect(throws: CancellationError.self) {
			_ = try MoneyMoneyMigration.closedAccounts(raw) { calls += 1; return calls > 1 }
		}
	}

	static let unexplainedNote = "The group \"Private\" has a different balance in MoneyMoney than the sum of its accounts, and Moneten cannot tell which of its accounts are closed, so it marked none of them. Compare the accounts of this group with MoneyMoney."

	@Test("A group whose balance is the sum of its accounts gives no note and closes nothing")
	func matchingGroup() throws {
		let p = try plan([
			groupEntry("G1", "Private", [[1734.56, "EUR"]]),
			accountEntry("A1", "Giro", [[1234.56, "EUR"]]),
			accountEntry("A2", "Savings", [[500.0, "EUR"]]),
		])
		#expect(closed(p).isEmpty)
		#expect(groupNotes(p).isEmpty)
	}
}
