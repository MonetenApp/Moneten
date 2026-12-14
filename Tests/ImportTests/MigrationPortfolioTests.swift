import Domain
import Foundation
import Testing
@testable import Import

/// The export of the positions is a dictionary with the list `portfolio`, one dictionary per security, each with the UUID
/// of its account and its numbers as a real beside a currency of its own. All names and amounts are made up.
@Suite("Positions of a migrated portfolio")
struct MigrationPortfolioTests {
	var calendar: Calendar {
		var c = Calendar(identifier: .gregorian)
		c.timeZone = TimeZone(identifier: "Europe/Berlin")!
		return c
	}

	func plist(_ object: Any) throws -> Data {
		try PropertyListSerialization.data(fromPropertyList: object, format: .xml, options: 0)
	}

	var accounts: [[String: Any]] {
		[
			["uuid": "a1", "name": "Giro", "group": false, "indentation": 0, "type": "Giro account", "currency": "EUR", "portfolio": false,
				"accountNumber": "DE02120300000000202051", "balance": [[100.0, "EUR"]]],
			["uuid": "a3", "name": "Depot", "group": false, "indentation": 0, "type": "Portfolio", "currency": "EUR", "portfolio": true,
				"balance": [[1985.13, "EUR"]]],
		]
	}

	var fund: [String: Any] {
		["type": "share", "accountUuid": "a3", "name": "Example Fund", "isin": "DE000A0SYN01", "securityNumber": "A0SYN0",
			"quantity": 12.5, "currencyOfQuantity": "", "price": 80.25, "currencyOfPrice": "EUR", "purchasePrice": 70.10, "currencyOfPurchasePrice": "EUR",
			"amount": 1003.13, "currencyOfAmount": "EUR", "absoluteProfit": 126.88, "currencyOfProfit": "EUR", "relativeProfit": 14.48,
			"tradeTimestamp": calendar.date(from: DateComponents(year: 2026, month: 12, day: 11, hour: 17, minute: 30))!, "comment": "Savings plan", "id": 42]
	}

	var bond: [String: Any] {
		["type": "bond", "accountUuid": "a3", "name": "Example Bond 2030", "isin": "DE0007654321",
			"quantity": 1000.0, "currencyOfQuantity": "EUR", "price": 98.2, "currencyOfPrice": "%", "purchasePrice": 99.0, "currencyOfPurchasePrice": "%",
			"amount": 982.0, "currencyOfAmount": "EUR", "id": 43]
	}

	func plan(positions: [[String: Any]]?, accounts: [[String: Any]]? = nil, into ledger: Ledger = Ledger()) throws -> MoneyMoneyMigration.Plan {
		try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts ?? self.accounts), categories: try plist([[String: Any]]()),
			transactions: try plist(["transactions": [Any]()]),
			portfolio: try positions.map { try plist(["creator": "MoneyMoney 2.5.4", "portfolio": $0]) }, into: ledger)
	}

	func depot(_ p: MoneyMoneyMigration.Plan) throws -> Account {
		try #require(p.accounts.first { $0.kind == .portfolio })
	}

	func positionNotes(_ p: MoneyMoneyMigration.Plan) -> [String] {
		p.notes.filter { $0.contains("position") }
	}

	@Test("Units and a nominal amount come over with their prices, purchase prices, values, quote day, and comment, without rounding")
	func positions() throws {
		let p = try plan(positions: [fund, bond])
		let depot = try depot(p)
		let held = try #require(p.holdings[depot.id])
		#expect(held.count == 2)
		let fund = try #require(held.first { $0.security.name == "Example Fund" })
		#expect(fund.accountID == depot.id)
		#expect(fund.security == Security(name: "Example Fund", isin: "DE000A0SYN01", securityNumber: "A0SYN0"))
		#expect(fund.quantity == Decimal(string: "12.5")!)
		#expect(!fund.isNominal && fund.nominalCurrency == nil)
		#expect(fund.quote == Quote(amount: Decimal(string: "80.25")!, currency: "EUR", day: Day(year: 2026, month: 12, day: 11)))
		#expect(fund.purchasePrice == Quote(amount: Decimal(string: "70.1")!, currency: "EUR"))
		#expect(fund.marketValue == Money(minorUnits: 100_313, currency: "EUR"))
		#expect(fund.comment == "Savings plan")
		#expect(fund.sourceAssetClass == nil && fund.userAssetClass == nil)
		let bond = try #require(held.first { $0.security.name == "Example Bond 2030" })
		#expect(bond.quantity == 1000)
		#expect(bond.isNominal && bond.nominalCurrency == "EUR")
		#expect(bond.quote == Quote(amount: Decimal(string: "98.2")!, currency: nil))
		#expect(bond.purchasePrice == Quote(amount: 99, currency: nil))
		#expect(bond.marketValue == Money(minorUnits: 98_200, currency: "EUR"))
		#expect(bond.gain(in: "EUR")?.amount == Money(minorUnits: -800, currency: "EUR"))
		#expect(positionNotes(p).isEmpty)
		#expect(!p.notes.contains { $0.contains("Depot") })
	}

	@Test("A later run keeps the identity, the asset class, and the comment of the user, and changes nothing while the export is the same")
	func repeatedRun() throws {
		let first = try plan(positions: [fund, bond])
		let depot = try depot(first)
		var stored = try #require(first.holdings[depot.id])
		stored[0].userAssetClass = .etfs
		stored[0].comment = "Mine"
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions, holdings: stored)
		let same = try plan(positions: [fund, bond], into: ledger)
		#expect(same.holdings.isEmpty)
		#expect(same.isEmpty)
		var more = fund
		more["quantity"] = 20.0
		let changed = try plan(positions: [more, bond], into: ledger)
		let held = try #require(changed.holdings[depot.id])
		let fund = try #require(held.first { $0.security.isin == "DE000A0SYN01" })
		#expect(fund.id == stored[0].id)
		#expect(fund.quantity == 20)
		#expect(fund.userAssetClass == .etfs)
		#expect(fund.comment == "Mine")
		#expect(!changed.isEmpty)
	}

	@Test("A portfolio with a bank access keeps the positions of its bank, and the report names nothing")
	func connectedPortfolio() throws {
		let first = try plan(positions: [fund])
		var accounts = first.accounts
		let index = try #require(accounts.firstIndex { $0.kind == .portfolio })
		accounts[index].source = .bank
		accounts[index].accessID = UUID()
		let fetched = Holding(accountID: accounts[index].id, security: Security(name: "Bank Fund", isin: "DE000A0SYN02"), quantity: 3)
		let ledger = Ledger(groups: first.groups, accounts: accounts, categories: first.categories, transactions: first.transactions, holdings: [fetched])
		let second = try plan(positions: [fund], into: ledger)
		#expect(second.holdings.isEmpty)
		#expect(!second.notes.contains { $0.contains("Depot") })
	}

	@Test("A portfolio without positions in the export loses the positions of an earlier run")
	func emptyPortfolio() throws {
		let first = try plan(positions: [fund])
		let depot = try depot(first)
		#expect(first.holdings[depot.id]?.count == 1)
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions,
			holdings: first.holdings[depot.id] ?? [])
		let second = try plan(positions: [], into: ledger)
		#expect(second.holdings == [depot.id: []])
		#expect(positionNotes(second).isEmpty)
	}

	@Test("Without an export of the positions, each portfolio is named, and stored positions stay")
	func missingExport() throws {
		let p = try plan(positions: nil)
		#expect(p.holdings.isEmpty)
		#expect(positionNotes(p) == ["The positions of \"Depot\" were not migrated, because MoneyMoney did not export them. Connect the portfolio to its bank to fetch its positions."])
	}

	@Test("A position that cannot be read leaves its portfolio without new positions and is named", arguments: [
		"infinite quantity", "quantity as text", "amount above the limit", "currency that is no code", "currency as a number", "missing quantity",
		"ISIN as a number",
	])
	func unreadablePosition(problem: String) throws {
		var broken = bond
		switch problem {
		case "infinite quantity": broken["quantity"] = Double.infinity
		case "quantity as text": broken["quantity"] = "many"
		case "amount above the limit": broken["amount"] = 1e300
		case "currency as a number": broken["currencyOfAmount"] = 840
		case "missing quantity": broken["quantity"] = nil
		case "ISIN as a number": broken["isin"] = 4711
		default: broken["currencyOfAmount"] = "€"
		}
		let p = try plan(positions: [fund, broken])
		#expect(p.holdings.isEmpty)
		#expect(positionNotes(p) == ["The positions of \"Depot\" were not migrated, because the position \"Example Bond 2030\" cannot be read. Connect the portfolio to its bank to fetch its positions."])
	}

	@Test("A position that names no portfolio of the export is not migrated and is named, and the positions of each portfolio still come over")
	func positionOfOtherAccount() throws {
		var giro = fund
		giro["accountUuid"] = "a1"
		giro["name"] = "Giro Fund"
		var unknown = fund
		unknown["accountUuid"] = "a9"
		unknown["name"] = "Unknown Fund"
		let p = try plan(positions: [giro, unknown, bond])
		#expect(p.holdings.values.flatMap { $0 }.map(\.security.name) == ["Example Bond 2030"])
		#expect(positionNotes(p) == [
			"The position \"Giro Fund\" was not migrated, because it names no portfolio of the export.",
			"The position \"Unknown Fund\" was not migrated, because it names no portfolio of the export.",
		])
	}

	@Test("A portfolio keeps the positions of an earlier run when the export has positions that name no portfolio", arguments: [
		"missing", "number", "unknown",
	])
	func unlinkedPositionKeepsPortfolio(link: String) throws {
		let two = accounts + [["uuid": "a4", "name": "Depot 2", "group": false, "indentation": 0, "type": "Portfolio", "currency": "EUR",
			"portfolio": true, "balance": [[982.0, "EUR"]]]]
		var second = bond
		second["accountUuid"] = "a4"
		let first = try plan(positions: [fund, second], accounts: two)
		let stored = first.holdings.values.flatMap { $0 }
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions, holdings: stored)
		var lost = second
		switch link {
		case "missing": lost["accountUuid"] = nil
		case "number": lost["accountUuid"] = 4
		default: lost["accountUuid"] = "a9"
		}
		let p = try plan(positions: [fund, lost], accounts: two, into: ledger)
		let depot2 = try #require(first.accounts.first { $0.name == "Depot 2" })
		#expect(p.holdings[depot2.id] == nil)
		#expect(positionNotes(p) == [
			"The position \"Example Bond 2030\" was not migrated, because it names no portfolio of the export.",
			"The positions of \"Depot 2\" were not migrated, because the export has positions that name no portfolio. Connect the portfolio to its bank to fetch its positions.",
		])
	}

	@Test("An export whose positions name no portfolio at all cannot be read, and the stored positions stay", arguments: ["missing", "number"])
	func unlinkedExport(link: String) throws {
		let first = try plan(positions: [fund])
		let depot = try depot(first)
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions,
			holdings: first.holdings[depot.id] ?? [])
		var lost = fund
		lost["accountUuid"] = link == "missing" ? nil : 3
		let p = try plan(positions: [lost], into: ledger)
		#expect(p.holdings.isEmpty)
		#expect(positionNotes(p) == ["The positions of \"Depot\" were not migrated, because the export of the positions cannot be read. Connect the portfolio to its bank to fetch its positions."])
	}

	@Test("Asset classes of the source are named once, because the app has its own")
	func assetClasses() throws {
		var classified = fund
		classified["assetClass"] = "Funds\\Equity"
		let p = try plan(positions: [classified, bond])
		#expect(p.notes.filter { $0.contains("asset class") } == ["The asset classes of MoneyMoney were not migrated, because Moneten has its own. Each position shows under \"Others\" until you choose its asset class."])
		#expect(try plan(positions: [fund, bond]).notes.allSatisfy { !$0.contains("asset class") })
	}
}
