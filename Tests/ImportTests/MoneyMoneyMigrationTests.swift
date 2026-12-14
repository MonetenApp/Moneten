import Domain
import CoreGraphics
import Foundation
import ImageIO
import Testing
@testable import Import

/// Synthetic exports with the structure of a real MoneyMoney export, checked on 2026-11-10:
/// accounts carry the IBAN in `accountNumber` and the BIC in `bankCode` and have no `iban` key,
/// groups carry their balance, and categories carry their rules. All names and numbers are made up.
@Suite("MoneyMoney migration")
struct MoneyMoneyMigrationTests {
	var calendar: Calendar {
		var c = Calendar(identifier: .gregorian)
		c.timeZone = TimeZone(identifier: "Europe/Berlin")!
		return c
	}

	func plist(_ object: Any) throws -> Data {
		try PropertyListSerialization.data(fromPropertyList: object, format: .xml, options: 0)
	}

	func date(_ y: Int, _ m: Int, _ d: Int) -> Date {
		// MoneyMoney stores a booking date as local midnight.
		calendar.date(from: DateComponents(year: y, month: m, day: d))!
	}

	var accounts: [[String: Any]] {
		[
			["uuid": "G1", "name": "Private", "group": true, "indentation": 0, "type": "Account group", "balance": [[1734.56, "EUR"]], "attributes": [String: String]()],
			["uuid": "A1", "name": "Giro", "group": false, "indentation": 1, "type": "Giro account",
				"accountNumber": "DE02120300000000202051", "bankCode": "BYLADEM1001", "attributes": [String: String](), "currency": "EUR", "owner": "Erika Mustermann", "portfolio": false,
				"balance": [[1234.56, "EUR"]]],
			["uuid": "A2", "name": "Savings", "group": false, "indentation": 1, "type": "Savings account", "currency": "EUR", "portfolio": false,
				"balance": [[500.0, "EUR"]]],
			["uuid": "A3", "name": "Depot", "group": false, "indentation": 0, "type": "Portfolio", "currency": "EUR", "portfolio": true,
				"balance": [[10000.0, "EUR"]]],
		]
	}

	var categories: [[String: Any]] {
		[
			["uuid": "C1", "name": "Household", "group": true, "default": false, "indentation": 0, "currency": "EUR", "rules": ""],
			["uuid": "C2", "name": "Food", "group": false, "default": false, "indentation": 1, "currency": "EUR", "rules": "REWE OR \"Bäckerei*\""],
			["uuid": "C3", "name": "Pets", "group": false, "default": false, "indentation": 1, "currency": "EUR", "rules": ""],
			["uuid": "C9", "name": "Sonstiges", "group": false, "default": true, "indentation": 0, "currency": "EUR", "rules": ""],
		]
	}

	var transactions: [String: Any] {
		["creator": "MoneyMoney", "transactions": [
			["id": 1, "accountUuid": "A1", "bookingDate": date(2026, 11, 2), "valueDate": date(2026, 11, 2), "amount": -45.9, "currency": "EUR",
				"name": "REWE Markt", "purpose": "KARTENZAHLUNG", "booked": true, "categoryUuid": "C2", "checkmark": true, "comment": "Wocheneinkauf"],
			["id": 2, "accountUuid": "A1", "bookingDate": date(2026, 11, 3), "amount": -89.0, "currency": "EUR",
				"name": "Stadtwerke Musterstadt", "purpose": "Abschlag", "accountNumber": "DE02120300000000202051", "bankCode": "BYLADEM1001",
				"endToEndReference": "E2E-1", "mandateReference": "M-1", "creditorId": "DE98ZZZ09999999999", "booked": true, "categoryUuid": "C9", "checkmark": false],
			["id": 3, "accountUuid": "A1", "bookingDate": date(2026, 11, 4), "amount": -10.0, "currency": "EUR",
				"name": "Kiosk", "purpose": "", "booked": false, "categoryUuid": "C9", "checkmark": false],
			["id": 4, "accountUuid": "A2", "bookingDate": date(2026, 1, 1), "amount": 0.01, "currency": "EUR",
				"name": "Zinsen", "purpose": "", "booked": true, "categoryUuid": "C9", "checkmark": false],
		] as [Any]]
	}

	func plan(into ledger: Ledger = Ledger()) throws -> MoneyMoneyMigration.Plan {
		try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories), transactions: try plist(transactions), into: ledger)
	}

	/// The scenario "Empty name in a migration" of "Account name" in openspec/changes/add-account-management/specs/account-management/spec.md.
	@Test("An account whose name is empty or only white space is named after its type", arguments: ["", " "])
	func emptyAccountName(name: String) throws {
		var raw = accounts
		raw[1]["name"] = name
		raw[2]["name"] = "  Tagesgeld "
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(raw), categories: try plist(categories), transactions: try plist(transactions), into: Ledger())
		#expect(p.accounts.map(\.name) == ["Giro account", "  Tagesgeld ", "Depot"])
		#expect(p.sources.first { $0.sourceID == "A1" }?.name == "Giro account")
	}

	@Test("A transaction without a currency takes the currency of its account, and codes in lower case read in upper case", arguments: [false, true])
	func currencyOfAccount(bankFirst: Bool) throws {
		let usd: [[String: Any]] = [
			["uuid": "U1", "name": "Dollar", "group": false, "indentation": 0, "type": "Giro account", "accountNumber": "DE02120300000000202051",
				"attributes": [String: String](), "currency": "usd", "portfolio": false, "balance": [[-89.0, "usd"]]],
		]
		let rows: [String: Any] = ["creator": "MoneyMoney", "transactions": [
			["id": 7, "accountUuid": "U1", "bookingDate": date(2026, 11, 3), "amount": -89.0, "name": "Stadtwerke Musterstadt", "purpose": "Abschlag November",
				"booked": true, "checkmark": false],
		] as [Any]]
		// The account of a bank access with the same IBAN already holds the booking in USD.
		let bank = Account(position: 0, name: "Dollar", kind: .giro, source: .bank, currency: "USD", iban: "DE02120300000000202051")
		let stored = Transaction(accountID: bank.id, bookingDate: Day(year: 2026, month: 11, day: 3), amountMinor: -8_900, currency: "USD",
			name: "Stadtwerke Musterstadt", purpose: "Abschlag November", isFetched: true)
		let ledger = bankFirst ? Ledger(accounts: [bank], transactions: [stored]) : Ledger()
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(usd), categories: try plist(categories), transactions: try plist(rows), into: ledger)
		if bankFirst {
			#expect(p.transactions == [])
			#expect(p.skippedTransactions == 1)
		} else {
			#expect(p.accounts.map(\.currency) == ["USD"])
			#expect(p.transactions.map(\.currency) == ["USD"])
			#expect(p.sources.first?.balance?.currency == "USD")
		}
	}

	@Test("A transaction without a currency takes the currency of its account in the source, also when that account goes into one of another currency")
	func currencyOfSourceAccount() throws {
		let usd: [[String: Any]] = [
			["uuid": "U1", "name": "Dollar", "group": false, "indentation": 0, "type": "Giro account", "accountNumber": "DE02120300000000202051",
				"attributes": [String: String](), "currency": "USD", "portfolio": false, "balance": [[-89.0, "USD"]]],
		]
		let rows: [String: Any] = ["creator": "MoneyMoney", "transactions": [
			["id": 7, "accountUuid": "U1", "bookingDate": date(2026, 11, 3), "amount": -89.0, "name": "Stadtwerke Musterstadt", "purpose": "Abschlag November",
				"booked": true, "checkmark": false],
		] as [Any]]
		// The account here is in EUR and holds the booking in USD, which its bank delivered.
		let bank = Account(position: 0, name: "Giro", kind: .giro, source: .bank, currency: "EUR", iban: "DE02120300000000202051")
		let stored = Transaction(accountID: bank.id, bookingDate: Day(year: 2026, month: 11, day: 3), amountMinor: -8_900, currency: "USD",
			name: "Stadtwerke Musterstadt", purpose: "Abschlag November", isFetched: true)
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(usd), categories: try plist(categories), transactions: try plist(rows),
			into: Ledger(accounts: [bank], transactions: [stored]))
		#expect(p.accounts == [])
		#expect(p.transactions == [])
		#expect(p.skippedTransactions == 1)
	}

	@Test("A migrated account keeps a valid IBAN, and an invalid one becomes the account number of an account without one")
	func accountIBANs() throws {
		let raw: [[String: Any]] = [
			["uuid": "A1", "name": "Giro", "group": false, "indentation": 0, "type": "Giro account", "iban": "de02 1203 0000 0000 2020 51", "currency": "EUR"],
			["uuid": "A2", "name": "Old Giro", "group": false, "indentation": 0, "type": "Giro account", "iban": "DE03120300000000202051", "currency": "EUR"],
			["uuid": "A3", "name": "Card", "group": false, "indentation": 0, "type": "Credit card", "iban": "DE03120300000000202051", "accountNumber": "4711",
				"currency": "EUR"],
		]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(raw), categories: try plist(categories),
			transactions: try plist(["creator": "MoneyMoney", "transactions": [Any]()]), into: Ledger())
		let accounts = Dictionary(uniqueKeysWithValues: p.accounts.map { ($0.name, $0) })
		#expect(accounts["Giro"]?.iban == "DE02120300000000202051")
		#expect(accounts["Old Giro"]?.iban == nil && accounts["Old Giro"]?.accountNumber == "DE03120300000000202051")
		#expect(accounts["Card"]?.iban == nil && accounts["Card"]?.accountNumber == "4711")
	}

	@Test("Group tree with order and balances")
	func groups() throws {
		let p = try plan()
		#expect(p.groups.map(\.name) == ["Private"])
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		let savings = try #require(p.accounts.first { $0.name == "Savings" })
		#expect(giro.groupID == p.groups[0].id && savings.groupID == p.groups[0].id)
		#expect(giro.position < savings.position)
		#expect(giro.kind == .giro && savings.kind == .savings)
		#expect(giro.bankBalanceMinor == 123_456)
		#expect(giro.iban == "DE02120300000000202051" && giro.bic == "BYLADEM1001")
		#expect(giro.accountNumber == "DE02120300000000202051")
		#expect(p.accounts.first { $0.name == "Savings" }?.iban == nil)
		#expect(p.portfolios.map(\.name) == ["Depot"])
	}

	@Test("Without an export of the positions, a portfolio keeps its balance and history and is named on first and repeated runs")
	func missingPortfolioPositions() throws {
		let first = try plan()
		let note = "The positions of \"Depot\" were not migrated, because MoneyMoney did not export them. Connect the portfolio to its bank to fetch its positions."
		#expect(first.notes.contains(note))
		let depot = try #require(first.accounts.first { $0.kind == .portfolio })
		#expect(depot.bankBalanceMinor == 1_000_000)
		#expect(depot.portfolioValue()?.minorUnits == 1_000_000)
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let second = try plan(into: ledger)
		#expect(second.notes.contains(note))
		#expect(second.portfolios.map(\.name) == ["Depot"])
		#expect(second.accounts.isEmpty)
	}

	@Test("A connected portfolio gets no note on its positions, which its bank access fetches")
	func connectedPortfolioNote() throws {
		let first = try plan()
		var accounts = first.accounts
		let index = try #require(accounts.firstIndex { $0.kind == .portfolio })
		accounts[index].source = .bank
		accounts[index].accessID = UUID()
		let ledger = Ledger(groups: first.groups, accounts: accounts, categories: first.categories, transactions: first.transactions)
		let second = try plan(into: ledger)
		#expect(!second.notes.contains { $0.contains("\"Depot\"") })
		#expect(second.portfolios.map(\.name) == ["Depot"])
	}

	@Test("The computed balance ends at the balance of the source plus its pending rows")
	func initialBalance() throws {
		let p = try plan()
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		#expect(ledger.computedBalance(of: giro).minorUnits == 122_456)
	}

	@Test("Pending rows of the source stay out of the initial balance and count on top of it")
	func pendingOnTopOfSourceBalance() throws {
		let source: [[String: Any]] = [["uuid": "A1", "name": "Giro", "group": false, "indentation": 0, "type": "Giro account", "currency": "EUR",
			"portfolio": false, "balance": [[1000.0, "EUR"]]]]
		let rows: [Any] = [
			["id": 1, "accountUuid": "A1", "bookingDate": date(2026, 11, 2), "amount": 400.0, "currency": "EUR", "name": "Beispiel GmbH", "purpose": "", "booked": true],
			["id": 2, "accountUuid": "A1", "bookingDate": date(2026, 11, 3), "amount": -150.0, "currency": "EUR", "name": "Stadtwerke Musterstadt", "purpose": "", "booked": true],
			["id": 3, "accountUuid": "A1", "bookingDate": date(2026, 11, 4), "amount": -30.0, "currency": "EUR", "name": "Kiosk", "purpose": "", "booked": false],
		]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(source), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: Ledger())
		let giro = try #require(p.accounts.first)
		#expect(giro.initialBalanceMinor == 75_000)
		#expect(Ledger(accounts: p.accounts, transactions: p.transactions).computedBalance(of: giro).minorUnits == 97_000)
	}

	@Test("An amount whose minor units do not fit stops the migration instead of turning into another amount")
	func amountTooLarge() throws {
		let rows: [Any] = [["id": 1, "accountUuid": "A1", "bookingDate": date(2026, 11, 2), "amount": -1e20, "currency": "EUR", "name": "Vermieter A", "purpose": "", "booked": true]]
		#expect(throws: MoneyMoneyMigration.Failure.self) {
			try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
				transactions: try plist(["transactions": rows]), into: Ledger())
		}
	}

	@Test("Rows in another currency do not count toward the initial balance")
	func initialBalanceInAccountCurrency() throws {
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 6, "accountUuid": "A1", "bookingDate": date(2026, 11, 5), "amount": -20.0, "currency": "USD", "name": "Diner New York", "purpose": "", "booked": true])
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: Ledger())
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		#expect(giro.initialBalanceMinor == 136_946)
	}

	/// A 32-point icon like those of MoneyMoney: a band in one color with a dark outline and a white
	/// highlight on a transparent background.
	func icon(_ r: UInt8, _ g: UInt8, _ b: UInt8) throws -> Data {
		let space = try #require(CGColorSpace(name: CGColorSpace.sRGB))
		let context = try #require(CGContext(data: nil, width: 32, height: 32, bitsPerComponent: 8, bytesPerRow: 0, space: space,
			bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
		context.setFillColor(CGColor(srgbRed: 0.1, green: 0.1, blue: 0.1, alpha: 1))
		context.fill(CGRect(x: 7, y: 3, width: 18, height: 26))
		context.setFillColor(CGColor(srgbRed: CGFloat(r) / 255, green: CGFloat(g) / 255, blue: CGFloat(b) / 255, alpha: 1))
		context.fill(CGRect(x: 8, y: 4, width: 16, height: 24))
		context.setFillColor(CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1))
		context.fill(CGRect(x: 10, y: 24, width: 4, height: 2))
		let image = try #require(context.makeImage())
		let data = NSMutableData()
		let destination = try #require(CGImageDestinationCreateWithData(data, "public.png" as CFString, 1, nil))
		CGImageDestinationAddImage(destination, image, nil)
		#expect(CGImageDestinationFinalize(destination))
		return data as Data
	}

	@Test("The color of a category comes from its icon, without outline and highlight")
	func iconColor() throws {
		#expect(MoneyMoneyMigration.iconColor(try icon(0x34, 0x78, 0xF6)) == "#3478F6")
		#expect(MoneyMoneyMigration.iconColor(try icon(0xE8, 0x8A, 0x2E)) == "#E88A2E")
		// A gray icon keeps its gray, darkened a little by the outline.
		let gray = try #require(MoneyMoneyMigration.iconColor(try icon(0x90, 0x90, 0x90)))
		#expect(gray.dropFirst(1).prefix(2) == gray.dropFirst(3).prefix(2))
		#expect(MoneyMoneyMigration.iconColor(Data("not an image".utf8)) == nil)
	}

	@Test("Categories take the color of MoneyMoney, and a later run fills in colors the user did not set")
	func categoryColors() throws {
		var withIcons = categories
		withIcons[1]["icon"] = try icon(0x34, 0x78, 0xF6)
		withIcons[2]["icon"] = try icon(0xE8, 0x8A, 0x2E)
		let first = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(withIcons), transactions: try plist(transactions), into: Ledger())
		#expect(first.categories.map(\.color) == [nil, "#3478F6", "#E88A2E"])
		#expect(first.updatedCategories.isEmpty)
		// An earlier run without colors, and the user gave "Pets" a color of their own.
		var earlier = try plan().categories
		earlier[2].color = "#00FF00"
		let ledger = Ledger(categories: earlier)
		let later = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(withIcons), transactions: try plist(transactions), into: ledger)
		#expect(later.categories.isEmpty)
		#expect(later.updatedCategories.map(\.name) == ["Food"])
		#expect(later.updatedCategories.first?.color == "#3478F6")
	}

	@Test("Accounts take the color of their MoneyMoney icon, and a later run fills in colors the user did not set")
	func accountColors() throws {
		var withIcons = accounts
		withIcons[1]["icon"] = try icon(0x34, 0x78, 0xF6)
		withIcons[2]["icon"] = try icon(0xE8, 0x8A, 0x2E)
		let first = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(withIcons), categories: try plist(categories), transactions: try plist(transactions), into: Ledger())
		#expect(first.accounts.map(\.color) == ["#3478F6", "#E88A2E", nil])
		// An earlier run without colors, and the user gave "Savings" a color of their own.
		let earlierRun = try plan()
		var earlier = earlierRun.accounts
		earlier[1].color = "#00FF00"
		let ledger = Ledger(accounts: earlier, transactions: earlierRun.transactions)
		let later = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(withIcons), categories: try plist(categories), transactions: try plist(transactions), into: ledger)
		#expect(later.accounts.isEmpty)
		#expect(later.updatedAccounts.map(\.name) == ["Giro"])
		#expect(later.updatedAccounts.first?.color == "#3478F6")
	}

	@Test("Categories keep their tree and the default maps to Uncategorized")
	func categoryTree() throws {
		let p = try plan()
		#expect(p.categories.map(\.name) == ["Household", "Food", "Pets"])
		let household = p.categories[0]
		#expect(p.categories[1].parentID == household.id && p.categories[2].parentID == household.id)
		let rewe = try #require(p.transactions.first { $0.name == "REWE Markt" })
		#expect(rewe.categoryID == p.categories[1].id)
		#expect(rewe.categorizedBy == .manual)
		#expect(rewe.isChecked && rewe.comment == "Wocheneinkauf")
		let stadtwerke = try #require(p.transactions.first { $0.name == "Stadtwerke Musterstadt" })
		#expect(stadtwerke.categoryID == nil)
	}

	@Test("Transaction fields and dates")
	func fields() throws {
		let p = try plan()
		let t = try #require(p.transactions.first { $0.name == "Stadtwerke Musterstadt" })
		#expect(t.bookingDate == Day(year: 2026, month: 11, day: 3))
		#expect(t.amountMinor == -8_900)
		#expect(t.counterpartyIBAN == "DE02120300000000202051" && t.counterpartyBIC == "BYLADEM1001")
		#expect(t.endToEndReference == "E2E-1" && t.mandateReference == "M-1" && t.creditorID == "DE98ZZZ09999999999")
		#expect(p.transactions.first { $0.name == "Kiosk" }?.isPending == true)
		#expect(p.transactions.first { $0.name == "REWE Markt" }?.amountMinor == -4_590)
	}

	@Test("The plan names the days of the oldest and the newest transaction that the import adds, and what cannot be migrated")
	func summaryDaysAndNotes() throws {
		let first = try plan()
		#expect(first.transactionDays == Day(year: 2026, month: 1, day: 1)...Day(year: 2026, month: 11, day: 4))
		#expect(MoneyMoneyMigration.notMigratedNotes.allSatisfy(first.notes.contains))
		let ledger = applying(first, to: Ledger())
		let row: [String: Any] = ["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 11, 9), "amount": -3.5, "currency": "EUR",
			"name": "Bäckerei", "purpose": "", "booked": true, "checkmark": false]
		let second = try secondPlan(into: ledger, balance: 1231.06, rows: [row])
		#expect(second.transactionDays == Day(year: 2026, month: 11, day: 9)...Day(year: 2026, month: 11, day: 9))
		#expect(try secondPlan(into: ledger, balance: 1234.56, rows: []).transactionDays == nil)
	}

	@Test("A second run adds only what is new")
	func repeated() throws {
		let first = try plan()
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let second = try plan(into: ledger)
		#expect(second.accounts.isEmpty && second.groups.isEmpty && second.categories.isEmpty && second.transactions.isEmpty)
		#expect(second.skippedTransactions == 4)
	}

	@Test("A later run updates the bank balance and books what was pending")
	func laterRun() throws {
		let first = try plan()
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		var newerAccounts = accounts
		newerAccounts[1]["balance"] = [[1524.56, "EUR"]]
		var rows = transactions["transactions"] as! [[String: Any]]
		rows[2]["booked"] = true
		rows.append(["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 11, 9), "amount": 300.0, "currency": "EUR", "name": "Erika Mustermann", "purpose": "Rückzahlung", "booked": true])
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(newerAccounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: ledger)
		#expect(second.accounts.isEmpty && second.transactions.map(\.name) == ["Erika Mustermann"])
		let giro = try #require(second.updatedAccounts.first)
		#expect(second.updatedAccounts.count == 1 && giro.name == "Giro" && giro.bankBalanceMinor == 152_456)
		#expect(second.updatedTransactions.map(\.sourceID) == ["moneymoney:3"] && second.updatedTransactions[0].isPending == false)

		var after = ledger
		after.replace(accounts: [giro] + ledger.accounts.filter { $0.id != giro.id })
		after.update(second.transactions + second.updatedTransactions)
		#expect(after.balance(of: giro).minorUnits == 152_456)
	}

	@Test("A migrated account shows the balance of the source plus its pending rows, follows an imported transaction, and keeps it through a second run")
	func balanceFollowsTransactions() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let depot = try #require(first.accounts.first { $0.name == "Depot" })
		#expect(ledger.balance(of: giro).minorUnits == 122_456)
		#expect(ledger.balance(of: depot).minorUnits == 1_000_000)

		ledger.update([Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -480, name: "Bäckerei Gutbrot")])
		#expect(ledger.balance(of: giro).minorUnits == 121_976)

		// The source fetched a transfer of 300,00 € since the first run, so its balance is 1.534,56 €.
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 11, 9), "amount": 300.0, "currency": "EUR", "name": "Erika Mustermann", "purpose": "Rückzahlung", "booked": true])
		let after = try secondRun(into: ledger, balance: 1534.56, rows: rows)
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 151_976)
	}

	/// The ledger after a second run with the newer `balance` of the giro account and `rows`.
	func secondRun(into ledger: Ledger, balance: Double, rows: [[String: Any]], deleted: [DeletedTransaction] = []) throws -> Ledger {
		applying(try secondPlan(into: ledger, balance: balance, rows: rows, deleted: deleted), to: ledger)
	}

	func secondPlan(into ledger: Ledger, balance: Double, rows: [[String: Any]], deleted: [DeletedTransaction] = []) throws -> MoneyMoneyMigration.Plan {
		var newerAccounts = accounts
		newerAccounts[1]["balance"] = [[balance, "EUR"]]
		return try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(newerAccounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: ledger, deleted: deleted)
	}

	/// The deleted rows that the store keeps after `plan`.
	func relinked(_ deleted: [DeletedTransaction], by plan: MoneyMoneyMigration.Plan) -> [DeletedTransaction] {
		deleted.map { d in
			var d = d
			if let r = plan.relinkedDeletedRows.first(where: { $0.row == d }) { d.sourceID = r.sourceID }
			return d
		}
	}

	func applying(_ plan: MoneyMoneyMigration.Plan, to ledger: Ledger) -> Ledger {
		var after = ledger
		after.replace(accounts: ledger.accounts.map { a in plan.updatedAccounts.first { $0.id == a.id } ?? a })
		after.update(plan.transactions + plan.updatedTransactions)
		return after
	}

	@Test("A second run keeps the initial balance of a portfolio")
	func portfolioKeepsInitialBalance() throws {
		let first = try plan()
		let depot = try #require(first.accounts.first { $0.name == "Depot" })
		var newerAccounts = accounts
		newerAccounts[3]["balance"] = [[12000.0, "EUR"]]
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(newerAccounts), categories: try plist(categories),
			transactions: try plist(transactions), into: Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions))
		let updated = try #require(second.updatedAccounts.first { $0.id == depot.id })
		#expect(updated.bankBalanceMinor == 1_200_000 && updated.initialBalanceMinor == depot.initialBalanceMinor)
	}

	@Test("A second run moves the balance by a correction of the source and keeps an imported transaction and a typed initial balance")
	func correctedSource() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		ledger.update([Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -480, name: "Bäckerei Gutbrot")])

		// The source corrected its balance from 1.234,56 € to 1.254,56 € without a new transaction.
		let after = try secondRun(into: ledger, balance: 1254.56, rows: transactions["transactions"] as! [[String: Any]])
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 123_976)
		// The user raises the initial balance by 10,00 €, and the same export runs again.
		var typed = after
		var account = try #require(after.account(giro.id))
		account.initialBalanceMinor += 1_000
		typed.replace(accounts: typed.accounts.map { $0.id == account.id ? account : $0 })
		let again = try secondRun(into: typed, balance: 1254.56, rows: transactions["transactions"] as! [[String: Any]])
		#expect(again.balance(of: try #require(again.account(giro.id))).minorUnits == 124_976)
	}

	@Test("A second run that delivers an imported transaction counts it once")
	func sourceDeliversImport() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		ledger.update([Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -480, name: "Bäckerei Gutbrot",
			purpose: "KARTENZAHLUNG")])
		#expect(ledger.balance(of: giro).minorUnits == 121_976)

		// The source fetched the same payment, so its balance is 1.229,76 €.
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 7, "accountUuid": "A1", "bookingDate": date(2026, 11, 12), "amount": -4.8, "currency": "EUR", "name": "Bäckerei Gutbrot",
			"purpose": "KARTENZAHLUNG", "booked": true])
		let after = try secondRun(into: ledger, balance: 1229.76, rows: rows)
		#expect(after.transactions(ofAccount: giro.id).count == 4)
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 121_976)
	}

	@Test("A pending transaction that a file books counts as imported, so a second run that books it too counts it once")
	func fileBooksPending() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let file = reconcile(.file([Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 4), amountMinor: -1_000, name: "Kiosk")]),
			into: giro, stored: ledger.transactions(ofAccount: giro.id), deleted: [], rules: Categorizer(ledger: ledger), now: Date())
		#expect(file.booked.map(\.sourceID) == ["moneymoney-booked:3"])
		ledger.apply(file)
		#expect(ledger.balance(of: giro).minorUnits == 122_456)

		// The source booked the same payment, so its balance is 1.224,56 €.
		var rows = transactions["transactions"] as! [[String: Any]]
		rows[2]["booked"] = true
		let after = try secondRun(into: ledger, balance: 1224.56, rows: rows)
		#expect(after.transactions(ofAccount: giro.id).count == 3)
		#expect(after.transactions(ofAccount: giro.id).first { $0.name == "Kiosk" }?.sourceID == "moneymoney:3")
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 122_456)
	}

	/// The ledger after the first run, in which a file booked the pending Kiosk row of -10,00 € on `day` with `purpose`.
	func kioskBookedByFile(on day: Int, purpose: String) throws -> (ledger: Ledger, giro: Account) {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		ledger.apply(reconcile(.file([Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: day), amountMinor: -1_000, name: "Kiosk",
			purpose: purpose)]), into: giro, stored: ledger.transactions(ofAccount: giro.id), deleted: [], rules: Categorizer(ledger: ledger), now: Date()))
		#expect(ledger.balance(of: giro).minorUnits == 122_456)
		return (ledger, giro)
	}

	/// The export with the Kiosk row booked by the source on `day` with `purpose`.
	func kioskBookedBySource(on day: Int, purpose: String) -> [[String: Any]] {
		var rows = transactions["transactions"] as! [[String: Any]]
		rows[2]["booked"] = true
		rows[2]["bookingDate"] = date(2026, 11, day)
		rows[2]["purpose"] = purpose
		return rows
	}

	@Test("A second run that books a pending transaction that a file booked adds no copy, also with another date or purpose", arguments: [
		(5, "Kiosk Karte 1234", 5, "KARTENZAHLUNG Kiosk"),
		(5, "", 6, ""),
	])
	func sourceBooksAfterFile(fileDay: Int, filePurpose: String, sourceDay: Int, sourcePurpose: String) throws {
		let (ledger, giro) = try kioskBookedByFile(on: fileDay, purpose: filePurpose)
		let after = try secondRun(into: ledger, balance: 1224.56, rows: kioskBookedBySource(on: sourceDay, purpose: sourcePurpose))
		#expect(after.transactions(ofAccount: giro.id).count == 3)
		#expect(after.transactions(ofAccount: giro.id).first { $0.name == "Kiosk" }?.sourceID == "moneymoney:3")
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 122_456)
	}

	@Test("A pending transaction that a file booked and the user deleted stays deleted when the source books it")
	func fileBookedThenDeleted() throws {
		var (ledger, giro) = try kioskBookedByFile(on: 5, purpose: "Kiosk Karte 1234")
		let kiosk = try #require(ledger.transactions(ofAccount: giro.id).first { $0.name == "Kiosk" })
		ledger.remove(transactionIDs: [kiosk.id])
		#expect(ledger.balance(of: giro).minorUnits == 123_456)
		let tombstone = DeletedTransaction(kiosk, deletedAt: Date())

		// The source booked the payment, so its balance is 1.224,56 €. The deletion still counts.
		let second = try secondPlan(into: ledger, balance: 1224.56, rows: kioskBookedBySource(on: 5, purpose: "KARTENZAHLUNG Kiosk"),
			deleted: [tombstone])
		#expect(second.transactions.isEmpty)
		let after = applying(second, to: ledger)
		let travel = try #require(after.account(giro.id))
		#expect(after.balance(of: travel).minorUnits == 123_456)

		// The deleted row takes the plain ID, and the same export runs again.
		let deleted = relinked([tombstone], by: second)
		#expect(deleted.map(\.sourceID) == ["moneymoney:3"])
		let again = try secondPlan(into: after, balance: 1224.56, rows: kioskBookedBySource(on: 5, purpose: "KARTENZAHLUNG Kiosk"), deleted: deleted)
		#expect(again.transactions.isEmpty && again.relinkedDeletedRows.isEmpty)
		let ran = applying(again, to: after)
		#expect(ran.balance(of: try #require(ran.account(giro.id))).minorUnits == 123_456)
	}

	@Test("A pending transaction that a file booked counts as imported while the source keeps it pending")
	func sourceKeepsPendingAfterFile() throws {
		let (ledger, giro) = try kioskBookedByFile(on: 4, purpose: "")
		let after = try secondRun(into: ledger, balance: 1234.56, rows: transactions["transactions"] as! [[String: Any]])
		#expect(after.transactions(ofAccount: giro.id).first { $0.name == "Kiosk" }?.sourceID == "moneymoney-booked:3")
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 122_456)
	}

	@Test("A transaction that the user imported counts as imported when the source delivers it as pending")
	func sourceDeliversImportAsPending() throws {
		let rows = transactions["transactions"] as! [[String: Any]]
		let first = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows.filter { $0["id"] as? Int != 3 }]), into: Ledger())
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		ledger.update([Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 4), amountMinor: -1_000, name: "Kiosk")])
		#expect(ledger.balance(of: giro).minorUnits == 122_456)

		let after = try secondRun(into: ledger, balance: 1234.56, rows: rows)
		#expect(after.transactions(ofAccount: giro.id).count == 3)
		#expect(after.transactions(ofAccount: giro.id).first { $0.name == "Kiosk" }?.sourceID == "moneymoney-booked:3")
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 122_456)
	}

	@Test("A transaction that the source restores after a delete in both apps keeps its deletion in the balance")
	func restoredAfterDeleteInBoth() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let fee = try #require(ledger.transactions(ofAccount: giro.id).first { $0.sourceID == "moneymoney:2" })
		ledger.remove(transactionIDs: [fee.id])
		let rows = transactions["transactions"] as! [[String: Any]]
		let deleted = DeletedTransaction(fee, deletedAt: Date())
		let second = applying(try secondPlan(into: ledger, balance: 1323.56, rows: rows.filter { $0["id"] as? Int != 2 }, deleted: [deleted]), to: ledger)

		// The store forgot the source ID, and the source has the transaction again, so its balance is 1.234,56 €.
		var forgotten = deleted
		forgotten.sourceID = nil
		let third = try secondPlan(into: second, balance: 1234.56, rows: rows, deleted: [forgotten])
		#expect(third.transactions.isEmpty)
		let after = applying(third, to: second)
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 131_356)

		// The deleted row took the ID back by its fingerprint, and the same export runs again.
		let deletedAfter = relinked([forgotten], by: third)
		#expect(deletedAfter.map(\.sourceID) == ["moneymoney:2"])
		let again = try secondPlan(into: after, balance: 1234.56, rows: rows, deleted: deletedAfter)
		#expect(again.relinkedDeletedRows.isEmpty)
		let ran = applying(again, to: after)
		#expect(ran.balance(of: try #require(ran.account(giro.id))).minorUnits == 131_356)
	}

	@Test("A transaction deleted in both apps moves the balance once, and the next run keeps it")
	func deletedInBoth() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let fee = try #require(ledger.transactions(ofAccount: giro.id).first { $0.sourceID == "moneymoney:2" })
		ledger.remove(transactionIDs: [fee.id])
		#expect(ledger.balance(of: giro).minorUnits == 131_356)

		// The source deleted the same transaction, so its balance is 1.323,56 €.
		let rows = (transactions["transactions"] as! [[String: Any]]).filter { $0["id"] as? Int != 2 }
		let deleted = DeletedTransaction(fee, deletedAt: Date())
		let second = try secondPlan(into: ledger, balance: 1323.56, rows: rows, deleted: [deleted])
		#expect(second.relinkedDeletedRows == [DeletedTransaction.Relink(row: deleted, sourceID: nil)])
		let after = applying(second, to: ledger)
		#expect(after.balance(of: try #require(after.account(giro.id))).minorUnits == 131_356)

		// The store keeps the deleted row without its source ID, and the same export runs again.
		var forgotten = deleted
		forgotten.sourceID = nil
		let again = try secondPlan(into: after, balance: 1323.56, rows: rows, deleted: [forgotten])
		#expect(again.relinkedDeletedRows.isEmpty)
		let ran = applying(again, to: after)
		#expect(ran.balance(of: try #require(ran.account(giro.id))).minorUnits == 131_356)
	}

	@Test("A transaction deleted only in Moneten keeps moving the balance through a second run")
	func deletedInMoneten() throws {
		let first = try plan()
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let fee = try #require(ledger.transactions(ofAccount: giro.id).first { $0.sourceID == "moneymoney:2" })
		ledger.remove(transactionIDs: [fee.id])

		let second = try secondPlan(into: ledger, balance: 1234.56, rows: transactions["transactions"] as! [[String: Any]],
			deleted: [DeletedTransaction(fee, deletedAt: Date())])
		#expect(second.relinkedDeletedRows.isEmpty)
		let ran = applying(second, to: ledger)
		#expect(ran.balance(of: try #require(ran.account(giro.id))).minorUnits == 131_356)
	}

	@Test("A deleted row in another currency that leaves the source does not move the balance")
	func deletedInOtherCurrency() throws {
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 6, "accountUuid": "A1", "bookingDate": date(2026, 11, 5), "amount": -20.0, "currency": "USD", "name": "Diner New York", "purpose": "", "booked": true])
		let first = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: Ledger())
		var ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let diner = try #require(ledger.transactions(ofAccount: giro.id).first { $0.sourceID == "moneymoney:6" })
		ledger.remove(transactionIDs: [diner.id])
		#expect(ledger.balance(of: giro).minorUnits == 122_456)

		let second = try secondPlan(into: ledger, balance: 1234.56, rows: rows.filter { $0["id"] as? Int != 6 },
			deleted: [DeletedTransaction(diner, deletedAt: Date())])
		let after = applying(second, to: ledger)
		let travel = try #require(after.account(giro.id))
		#expect(after.balance(of: travel).minorUnits == 122_456)
	}

	@Test("A second run after a refresh stored some of the same transactions adds only the new ones")
	func afterRefresh() throws {
		let first = try plan()
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		// A refresh stored the transfer before MoneyMoney fetched it too. FinTS delivers no source ID.
		let fetched = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 9), amountMinor: 30_000,
			name: "Erika Mustermann", purpose: "Rückzahlung", isFetched: true)
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions + [fetched])
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 11, 9), "amount": 300.0, "currency": "EUR", "name": "Erika Mustermann", "purpose": "Rückzahlung", "booked": true])
		rows.append(["id": 6, "accountUuid": "A1", "bookingDate": date(2026, 11, 10), "amount": -4.2, "currency": "EUR", "name": "Bäckerei", "purpose": "KARTENZAHLUNG", "booked": true])
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: ledger)
		#expect(second.transactions.map(\.name) == ["Bäckerei"])
		#expect(second.skippedTransactions == 5)
	}

	@Test("A second run adds nothing after an extension took over the ID of a migrated transaction")
	func afterIDTakeover() throws {
		let first = try plan()
		var migrated = first.transactions
		let rewe = try #require(migrated.firstIndex { $0.name == "REWE Markt" })
		migrated[rewe].sourceID = "bank-4711"
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: migrated)
		let second = try plan(into: ledger)
		#expect(second.transactions.isEmpty && second.updatedTransactions.isEmpty)
		#expect(second.skippedTransactions == 4)
	}

	@Test("A transaction the user deleted after the first run stays deleted")
	func deletedStaysDeleted() throws {
		let first = try plan()
		let stadtwerke = try #require(first.transactions.first { $0.name == "Stadtwerke Musterstadt" })
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories,
			transactions: first.transactions.filter { $0.id != stadtwerke.id })
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(transactions), into: ledger, deleted: [DeletedTransaction(stadtwerke, deletedAt: date(2026, 11, 12))])
		#expect(second.transactions.isEmpty)
		#expect(second.skippedTransactions == 4)
	}

	@Test("A later run never undoes a booking or an edit made in the app")
	func laterRunKeepsAppChanges() throws {
		let first = try plan()
		var rows = first.transactions
		// A file import booked the pending row, which now carries the booked form of its migration ID.
		let kiosk = try #require(rows.firstIndex { $0.sourceID == "moneymoney:3" })
		rows[kiosk].sourceID = "moneymoney-booked:3"
		rows[kiosk].isPending = false
		rows[kiosk].bookingDate = Day(year: 2026, month: 11, day: 5)
		// The user changed an amount, as in an offline account that the migration matched by IBAN.
		let rewe = try #require(rows.firstIndex { $0.sourceID == "moneymoney:1" })
		rows[rewe].amountMinor = -5_000
		let second = try plan(into: Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: rows))
		#expect(second.transactions.isEmpty && second.updatedTransactions.isEmpty)
		#expect(second.skippedTransactions == 4)
	}

	@Test("A deleted pending transaction does not keep out its booked version with the same ID")
	func deletedPendingThenBooked() throws {
		let first = try plan()
		let kiosk = try #require(first.transactions.first { $0.sourceID == "moneymoney:3" })
		var rows = transactions["transactions"] as! [[String: Any]]
		rows[2]["booked"] = true
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]),
			into: Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions.filter { $0.id != kiosk.id }),
			deleted: [DeletedTransaction(kiosk, deletedAt: date(2026, 11, 12))])
		#expect(second.transactions.map(\.sourceID) == ["moneymoney:3"] && second.transactions[0].isPending == false)
	}

	@Test("The booked version of a deleted pending transaction uses up its deleted row, so a new pending look-alike still arrives")
	func deletedPendingUsedUp() throws {
		let first = try plan()
		let kiosk = try #require(first.transactions.first { $0.sourceID == "moneymoney:3" })
		var rows = transactions["transactions"] as! [[String: Any]]
		rows[2]["booked"] = true
		rows.append(["id": 7, "accountUuid": "A1", "bookingDate": date(2026, 11, 4), "amount": -10.0, "currency": "EUR", "name": "Kiosk", "purpose": "", "booked": false])
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]),
			into: Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions.filter { $0.id != kiosk.id }),
			deleted: [DeletedTransaction(kiosk, deletedAt: date(2026, 11, 12))])
		#expect(second.transactions.map(\.sourceID) == ["moneymoney:3", "moneymoney:7"])
	}

	@Test("A later run books a pending transaction and keeps its user fields and the ID of an extension")
	func laterRunBooksTakenOverRow() throws {
		let first = try plan()
		var rows = first.transactions
		let kiosk = try #require(rows.firstIndex { $0.sourceID == "moneymoney:3" })
		let pets = try #require(first.categories.first { $0.name == "Pets" })
		rows[kiosk].sourceID = "bank-4711"
		rows[kiosk].categoryID = pets.id
		rows[kiosk].categorizedBy = .manual
		rows[kiosk].comment = "Zeitung"
		rows[kiosk].isChecked = true
		var export = transactions["transactions"] as! [[String: Any]]
		export[2]["booked"] = true
		export[2]["bookingDate"] = date(2026, 11, 6)
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": export]),
			into: Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: rows))
		#expect(second.transactions.isEmpty)
		let booked = try #require(second.updatedTransactions.first)
		#expect(second.updatedTransactions.count == 1 && !booked.isPending && booked.bookingDate == Day(year: 2026, month: 11, day: 6))
		#expect(booked.sourceID == "bank-4711")
		#expect(booked.categoryID == pets.id && booked.comment == "Zeitung" && booked.isChecked)
	}

	@Test("Accounts with the same IBAN stay apart on a later run")
	func sameIBAN() throws {
		var twins = accounts
		twins[2]["accountNumber"] = "DE02120300000000202051"
		twins[2]["bankCode"] = "BYLADEM1001"
		let first = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(twins), categories: try plist(categories), transactions: try plist(transactions), into: Ledger())
		#expect(first.accounts.count == 3)
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories)
		let second = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(twins), categories: try plist(categories), transactions: try plist(transactions), into: ledger)
		let savings = try #require(first.accounts.first { $0.name == "Savings" })
		#expect(second.transactions.filter { $0.accountID == savings.id }.map(\.name) == ["Zinsen"])

		// An account added in MoneyMoney later with the same IBAN is a new account too.
		let onlyGiro = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(Array(twins.prefix(2))), categories: try plist(categories),
			transactions: try plist(["transactions": [] as [Any]]), into: Ledger())
		let later = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(twins), categories: try plist(categories),
			transactions: try plist(transactions), into: Ledger(groups: onlyGiro.groups, accounts: onlyGiro.accounts))
		#expect(later.accounts.contains { $0.name == "Savings" } && later.updatedAccounts.allSatisfy { $0.name == "Giro" })
	}

	@Test("An account is matched by IBAN")
	func matchByIBAN() throws {
		let existing = Account(position: 0, name: "Mein Giro", kind: .giro, source: .offline, iban: "DE02 1203 0000 0000 2020 51")
		let p = try plan(into: Ledger(accounts: [existing]))
		#expect(!p.accounts.contains { $0.name == "Giro" })
		#expect(p.transactions.filter { $0.accountID == existing.id }.count == 3)
	}

	@Test("An account that keeps an invalid IBAN of its bank as its account number is matched by that text",
		arguments: [["iban": "DE03 1203 0000 0000 2020 51"], ["accountNumber": "DE03120300000000202051", "bankCode": "BYLADEM1001"]])
	func matchByInvalidIBAN(fields: [String: String]) throws {
		var bank = Account(position: 0, name: "Mein Giro", kind: .giro, source: .bank, bankCode: "12030000")
		bank.takeIBAN("DE03120300000000202051")
		#expect(bank.iban == nil && bank.accountNumber == "DE03120300000000202051")
		var item: [String: Any] = ["uuid": "A1", "name": "Giro", "group": false, "indentation": 0, "type": "Giro account", "currency": "EUR"]
		item.merge(fields) { $1 }
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist([item]), categories: try plist(categories),
			transactions: try plist(["creator": "MoneyMoney", "transactions": [Any]()]), into: Ledger(accounts: [bank]))
		#expect(p.accounts.isEmpty)
		#expect(p.sources.map(\.accountID) == [bank.id])
	}

	/// Only text in the shape of an IBAN whose check digits fail matches without a bank code. Text that merely starts with
	/// the country code of an IBAN country, such as "DE4711", is an account number of its bank. So is text of the length
	/// of a German IBAN without digits after the country code, or with a character other than a letter or a digit.
	@Test("An account number that is not shaped like an IBAN matches only with its bank code",
		arguments: ["4711", "DE4711", "Depot 4711", "FR-4711", "de.max@example.com", "DEPOT00000000000004711", "DE02-12030000000020205"])
	func plainNumberNeedsBankCode(number: String) throws {
		let other = Account(position: 0, name: "Other", kind: .giro, source: .offline, accountNumber: number, bankCode: "10010010")
		let item: [String: Any] = ["uuid": "A1", "name": "Giro", "group": false, "indentation": 0, "type": "Giro account", "currency": "EUR",
			"accountNumber": number, "bankCode": "12030000"]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist([item]), categories: try plist(categories),
			transactions: try plist(["creator": "MoneyMoney", "transactions": [Any]()]), into: Ledger(accounts: [other]))
		let giro = try #require(p.accounts.first)
		#expect(p.accounts.map(\.name) == ["Giro"])
		#expect(p.sources.map(\.accountID) == [giro.id])
	}

	@Test("Rules come over with the categories, and the report mentions rules only when the export has none")
	func rules() throws {
		let p = try plan()
		#expect(p.categories.first { $0.name == "Food" }?.rule == "REWE OR \"Bäckerei*\"")
		#expect(!p.notes.contains { $0.contains("rules") })
		var noRules = categories
		for i in noRules.indices { noRules[i]["rules"] = "" }
		let q = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(noRules), transactions: try plist(transactions), into: Ledger())
		#expect(q.notes.contains { $0.contains("no categorization rules") })
	}

	@Test("A group rule is named in the report, with or without a rule on its child")
	func groupRules() throws {
		var noRules = categories
		for i in noRules.indices { noRules[i]["rules"] = "" }
		let housing: [[String: Any]] = [
			["uuid": "C4", "name": "Wohnen", "group": true, "default": false, "indentation": 0, "currency": "EUR", "rules": "amount<-1000"],
			["uuid": "C5", "name": "Miete", "group": false, "default": false, "indentation": 1, "currency": "EUR", "rules": "\"Miete\""],
		]
		let r = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(noRules + housing), transactions: try plist(transactions), into: Ledger())
		#expect(r.categories.first { $0.name == "Wohnen" }?.rule == "")
		#expect(r.categories.first { $0.name == "Miete" }?.rule == "\"Miete\"")
		#expect(r.categories.filter { !$0.rule.isEmpty }.count == 1)
		#expect(r.notes.filter { $0.contains("The rule of the group") } == ["The rule of the group \"Wohnen\" was not taken over, because a group holds no transactions. Move it to a category below the group."])
		#expect(!r.notes.contains { $0.contains("no categorization rules") })

		let s = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(noRules + [housing[0]]), transactions: try plist(transactions), into: Ledger())
		#expect(s.categories.first { $0.name == "Wohnen" }?.rule == "")
		#expect(s.categories.filter { !$0.rule.isEmpty }.count == 0)
		#expect(s.notes.filter { $0.contains("The rule of the group") } == ["The rule of the group \"Wohnen\" was not taken over, because a group holds no transactions. Move it to a category below the group."])
		#expect(!s.notes.contains { $0.contains("no categorization rules") })

		let repeated = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(noRules + housing), transactions: try plist(transactions), into: Ledger(categories: r.categories))
		#expect(repeated.notes.filter { $0.contains("The rule of the group") } == ["The rule of the group \"Wohnen\" was not taken over, because a group holds no transactions. Move it to a category below the group."])
	}

	@Test("An unchanged repeat migration offers the report of a stored group rule")
	func unchangedGroupRuleReport() throws {
		var exported = categories
		exported[0]["rules"] = "amount<-1000"
		let first = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(exported), transactions: try plist(transactions), into: Ledger())
		#expect(first.review(in: Ledger()) == .importChanges)
		var stored = first.categories
		stored[0].rule = "amount<-1000"
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: stored, transactions: first.transactions)
		let repeated = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(exported), transactions: try plist(transactions), into: ledger)
		let notice = "The rule of the group \"Household\" was not taken over, because a group holds no transactions. Move it to a category below the group."
		#expect(repeated.isEmpty)
		#expect(repeated.notes.contains(notice))
		guard case let .report(report) = repeated.review(in: ledger) else {
			Issue.record("An unchanged migration with notes must offer the report")
			return
		}
		#expect(report.notes.contains(notice))
		#expect(report.text().contains(notice))
		#expect(report.rows.map(\.sourceTransactions) == [3, 1, 0])
		#expect(report.rows.allSatisfy { $0.matches })
		var withoutNotes = repeated
		withoutNotes.notes = []
		#expect(withoutNotes.review(in: ledger) == .nothingNew)
	}

	@Test("A rule of the default category does not count as an exported categorization rule")
	func defaultCategoryRule() throws {
		var onlyDefault = categories
		for i in onlyDefault.indices { onlyDefault[i]["rules"] = (onlyDefault[i]["default"] as? Bool) == true ? "amount<-1000" : "" }
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(onlyDefault), transactions: try plist(transactions), into: Ledger())
		#expect(p.categories.filter { !$0.rule.isEmpty }.count == 0)
		#expect(p.notes.contains("The export contains no categorization rules. Copy them from the category settings of MoneyMoney into the category settings of Moneten."))
		#expect(!p.notes.contains { $0.contains("The rule of the group") })
	}

	func plan(rules: [String: String]) throws -> MoneyMoneyMigration.Plan {
		var items: [[String: Any]] = rules.keys.sorted().enumerated().map { i, name in
			["uuid": "R\(i)", "name": name, "group": false, "default": false, "indentation": 0, "currency": "EUR", "rules": rules[name]!]
		}
		items.append(["uuid": "C9", "name": "Sonstiges", "group": false, "default": true, "indentation": 0, "currency": "EUR", "rules": ""])
		return try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(items), transactions: try plist(transactions), into: Ledger())
	}

	@Test("A rule with a missing parenthesis is stored unchanged and named in the report")
	func unreadableRule() throws {
		let p = try plan(rules: ["Salary": "(\"Lohn\" OR \"Gehalt\""])
		#expect(p.categories.first { $0.name == "Salary" }?.rule == "(\"Lohn\" OR \"Gehalt\"")
		#expect(p.notes.contains("The rule of \"Salary\" cannot be read at position 20: A closing parenthesis is missing at the end of the rule. \"Salary\" receives no transaction through its rule until you correct the rule in its settings."))
	}

	@Test("A rule with one part that cannot be read is named with the position of that part, and its category receives nothing")
	func partlyUnreadableRule() throws {
		let p = try plan(rules: ["Fees": "\"Gebühr\" OR purpose:/GA NR[0-9/"])
		#expect(p.categories.first { $0.name == "Fees" }?.rule == "\"Gebühr\" OR purpose:/GA NR[0-9/")
		#expect(p.notes.contains("The rule of \"Fees\" cannot be read at position 21: The regular expression is not valid. \"Fees\" receives no transaction through its rule until you correct the rule in its settings."))
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		let imported = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -250, name: "Musterbank", purpose: "Gebühr Oktober")
		#expect(Categorizer(ledger: ledger).category(for: imported) == nil)
	}

	@Test("A rule that the app reads gives no note and fills its category")
	func readableRule() throws {
		let p = try plan(rules: ["Salary": "\"Lohn\" OR \"Gehalt\""])
		#expect(p.notes.allSatisfy { !$0.contains("cannot be read") })
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		let imported = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: 250_000, name: "Beispiel GmbH", purpose: "Gehalt Oktober")
		#expect(Categorizer(ledger: ledger).category(for: imported) == p.categories.first { $0.name == "Salary" }?.id)
	}

	@Test("An unqualified IBAN is stored unchanged and named with its position and field form", arguments: [
		("DE02120300000000202051", 1, "DE02120300000000202051"),
		("\"Miete\" AND DE02120300000000202051", 13, "DE02120300000000202051"),
		("\"de02 1203 0000 0000 2020 51\"", 1, "DE02120300000000202051"),
		("\"DE02120300000000202051\"", 1, "DE02120300000000202051"),
		("AT180000000000000000", 1, "AT180000000000000000"),
		("\"at18 0000 0000 0000 0000\"", 1, "AT180000000000000000"),
		("NL96TEST0000000000", 1, "NL96TEST0000000000"),
		("\"nl96 test 0000 0000 00\"", 1, "NL96TEST0000000000"),
	])
	func accountRuleNotes(rule: String, position: Int, number: String) throws {
		let p = try plan(rules: ["Rent": rule])
		#expect(p.categories.first { $0.name == "Rent" }?.rule == rule)
		#expect(p.notes.contains("The rule of \"Rent\" has an account term at position \(position) that does not search account fields. Use remote_account:\(number) to search the account of the counterparty."))
		#expect(try !Rule(parsing: rule).matches(RuleSubject(purpose: "Miete", remoteAccounts: ["DE02120300000000202051"])))
	}

	@Test("A digit term gets a note only for an exported own account or counterparty", arguments: [false, true])
	func knownAccountRuleNotes(counterparty: Bool) throws {
		var exportedAccounts = accounts
		var exportedRows = transactions["transactions"] as! [[String: Any]]
		if counterparty {
			exportedRows[1]["accountNumber"] = "202051"
			exportedRows[1]["bankCode"] = "12030000"
		} else {
			exportedAccounts[2]["accountNumber"] = "202051"
			exportedAccounts[2]["bankCode"] = "12030000"
		}
		let exportedCategories: [[String: Any]] = [["uuid": "R1", "name": "Rent", "rules": "\"Miete\" OR 202051"]]
		let migration = MoneyMoneyMigration(calendar: calendar)
		let p = try migration.plan(accounts: try plist(exportedAccounts), categories: try plist(exportedCategories),
			transactions: try plist(["transactions": exportedRows]), into: Ledger())
		#expect(p.categories.first { $0.name == "Rent" }?.rule == "\"Miete\" OR 202051")
		#expect(p.notes.contains("The rule of \"Rent\" has an account term at position 12 that does not search account fields. Use remote_account:202051 to search the account of the counterparty."))
		let ledger = Ledger(accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let repeated = try migration.plan(accounts: try plist(exportedAccounts), categories: try plist(exportedCategories),
			transactions: try plist(["transactions": exportedRows]), into: ledger)
		#expect(repeated.notes.contains("The rule of \"Rent\" has an account term at position 12 that does not search account fields. Use remote_account:202051 to search the account of the counterparty."))
	}

	@Test("Customer numbers, short IBAN shapes, and qualified or quoted words give no rule note", arguments: [
		"\"67890\"", "202051", "\"Lohn\" AND KW45", "DE021203000000", "DE02120300000000202051X12345678901234",
		"local_account:DE02120300000000202051 OR remote_account:\"202051\"", "amount=202051", "name:DE02120300000000202051",
		"\"Lohn\" OR \"Gehalt\"", "\"Krieg\" \"and\" \"Frieden\"", "\"true\" \"fruits\"", "\"false\"",
		"name:true OR purpose:false OR comment:and", "name:or purpose:not", "/true or DE02120300000000202051/",
		"\"Lohn\" +\"Gehalt\" -\"Erstattung\"", "!\"Gehalt\"", "„true“ „or“",
		"DE98ZZZ09999999999", "RF18539007547034", "\"Ab 01 Januar Miete\"", "\"EG 12 Hausverwaltung\"",
		"\"EG 16 Hausverwaltung\"", "\"AB 50 Januar Miete\"", "\"Ab 30 November Miete\"", "DE9800009999999999",
		"DE0212030000000020205", "DE021203000000002020510", "DE4512030000000020205", "DE841203000000002020510",
		"AB38120300000000202051", "DE03120300000000202051",
	])
	func unchangedRuleWithoutNote(rule: String) throws {
		let p = try plan(rules: ["Plain": rule])
		#expect(p.categories.first { $0.name == "Plain" }?.rule == rule)
		#expect(!p.notes.contains { $0.hasPrefix("The rule of \"Plain\"") })
		_ = try Rule(parsing: rule)
	}

	@Test("Quoted rent phrases are not IBANs for any two-digit number", arguments: 0...99)
	func nonIBANPhraseNumbers(number: Int) throws {
		let digits = String(format: "%02d", number)
		for rule in ["\"EG \(digits) Hausverwaltung\"", "\"AB \(digits) Januar Miete\""] {
			try unchangedRuleWithoutNote(rule: rule)
		}
	}

	@Test("An IBAN note requires single spaces between complete groups of four")
	func invalidIBANSpacing() throws {
		let iban = "DE02120300000000202051"
		for offset in 0...iban.count {
			var term = iban
			term.insert(" ", at: term.index(term.startIndex, offsetBy: offset))
			try unchangedRuleWithoutNote(rule: "\"\(term)\"")
		}
		for term in ["DE02  1203 0000 0000 2020 51", " DE02 1203 0000 0000 2020 51", "DE02 1203 0000 0000 2020 51 ",
			"DE0 2120 3000 0000 0202 051", "DE02 1203 0000 0000 202 051", "DE02\t1203 0000 0000 2020 51"] {
			try unchangedRuleWithoutNote(rule: "\"\(term)\"")
		}
	}

	@Test("Operators in any letter case keep the meaning of the source, so the report names no rule for them", arguments: [
		("\"Lohn\" or \"Gehalt\"", "Gehalt Oktober", true),
		("\"Lohn\" and \"Gehalt\"", "Gehalt Oktober", false),
		("not \"Gehalt\"", "Gehalt Oktober", false),
		("\"Lohn\" AnD \"Gehalt\"", "Lohn Gehalt Oktober", true),
		("\"Krieg\" \"and\" \"Frieden\"", "Krieg and Frieden", true),
		("\"Krieg\" \"and\" \"Frieden\"", "Krieg Frieden", false),
	])
	func operatorRulesWithoutNote(rule: String, purpose: String, matches: Bool) throws {
		let p = try plan(rules: ["Salary": rule])
		#expect(p.categories.first { $0.name == "Salary" }?.rule == rule)
		#expect(!p.notes.contains { $0.hasPrefix("The rule of \"Salary\"") })
		#expect(try Rule(parsing: rule).matches(RuleSubject(purpose: purpose)) == matches)
	}

	@Test("An unchanged repeat offers each migrated rule note in the report and saved text", arguments: [
		("true OR \"Smoothie\"", "The rule of \"Review\" reads \"true\" at position 1 as a constant that matches every transaction. Write \"true\" in quotation marks to search the word itself."),
		("DE02120300000000202051", "The rule of \"Review\" has an account term at position 1 that does not search account fields. Use remote_account:DE02120300000000202051 to search the account of the counterparty."),
	])
	func unchangedRuleReport(rule: String, notice: String) throws {
		let exported: [[String: Any]] = [["uuid": "R0", "name": "Review", "rules": rule]]
		let migration = MoneyMoneyMigration(calendar: calendar)
		let first = try migration.plan(accounts: try plist(accounts), categories: try plist(exported), transactions: try plist(transactions), into: Ledger())
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let repeated = try migration.plan(accounts: try plist(accounts), categories: try plist(exported), transactions: try plist(transactions), into: ledger)
		#expect(repeated.isEmpty)
		#expect(ledger.categories.first?.rule == rule)
		#expect(repeated.notes.filter { $0.hasPrefix("The rule of \"Review\"") } == [notice])
		guard case let .report(report) = repeated.review(in: ledger) else {
			Issue.record("An unchanged migration with rule notes must offer the report")
			return
		}
		#expect(report.notes.contains(notice))
		#expect(report.text().contains(notice))
	}

	@Test("A repeat does not warn about an edited rule or a category matched only by name", arguments: ["stored", "exported", "sourceID"])
	func changedRuleWithoutRepeatNote(change: String) throws {
		var exported: [[String: Any]] = [["uuid": "R0", "name": "Review", "rules": "true OR \"Smoothie\""]]
		let migration = MoneyMoneyMigration(calendar: calendar)
		let first = try migration.plan(accounts: try plist(accounts), categories: try plist(exported), transactions: try plist(transactions), into: Ledger())
		var stored = first.categories
		if change == "stored" { stored[0].rule = "\"true\" \"fruits\"" }
		if change == "exported" { exported[0]["rules"] = "FALSE" }
		if change == "sourceID" { stored[0].sourceID = nil }
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: stored, transactions: first.transactions)
		let repeated = try migration.plan(accounts: try plist(accounts), categories: try plist(exported), transactions: try plist(transactions), into: ledger)
		#expect(repeated.isEmpty)
		#expect(!repeated.notes.contains { $0.hasPrefix("The rule of \"Review\"") })
	}

	@Test("True and false constants are named in their original case without changing the rule", arguments: [
		("true OR \"Smoothie\"", "true", 1, "every transaction"),
		("FALSE", "FALSE", 1, "no transaction"),
		("\"Smoothie\" OR TrUe", "TrUe", 15, "every transaction"),
	])
	func constantRuleNotes(rule: String, word: String, position: Int, matches: String) throws {
		let p = try plan(rules: ["Drinks": rule])
		#expect(p.categories.first { $0.name == "Drinks" }?.rule == rule)
		#expect(p.notes.contains("The rule of \"Drinks\" reads \"\(word)\" at position \(position) as a constant that matches \(matches). Write \"\(word)\" in quotation marks to search the word itself."))
		#expect(try Rule(parsing: rule).matches(RuleSubject(purpose: "Water")) == (word != "FALSE"))
	}

	@Test("The report names login data, templates, standing orders, and statements as not migrated")
	func notMigrated() throws {
		let notes = try plan().notes
		#expect(notes.contains("Login data was not migrated, because the AppleScript export of MoneyMoney does not contain it. Connect each migrated account to its bank with \"Connect...\" in the header of the account, and enter the login data there."))
		#expect(notes.contains("Transfer templates were not migrated, because the AppleScript export of MoneyMoney does not contain them. Use \"Export Transfer Templates...\" in MoneyMoney to keep them."))
		#expect(notes.contains("Standing orders were not migrated, because the AppleScript export of MoneyMoney does not contain them. Your bank keeps them, so they continue as before."))
		#expect(notes.contains("Statements were not migrated, because the AppleScript export of MoneyMoney does not contain them. Use \"Show in Finder...\" on \"Statements\" in MoneyMoney to find the statement files and copy them to keep them."))
	}

	@Test("The report counts the categories with a budget and says that the budgets were not taken over")
	func budgets() throws {
		var withBudgets = categories
		withBudgets[1]["budget"] = ["amount": 200.0, "available": 120.0, "period": "monthly"]
		withBudgets[2]["budget"] = ["amount": 0.0, "available": -45.2, "rollover": true, "period": "monthly"]
		withBudgets.insert(["uuid": "C4", "name": "Leisure", "group": false, "default": false, "indentation": 0, "currency": "EUR", "rules": "",
			"budget": ["amount": 50.0, "available": 50.0, "period": "monthly"]], at: 3)
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(withBudgets), transactions: try plist(transactions), into: Ledger())
		#expect(p.notes.contains("2 categories have a budget in MoneyMoney. Moneten did not take the budgets over."))

		withBudgets[3]["budget"] = 1.0
		withBudgets[1]["budget"] = ["value": 200.0, "interval": "monthly"]
		let otherLayouts = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(withBudgets), transactions: try plist(transactions), into: Ledger())
		#expect(otherLayouts.notes.contains("2 categories have a budget in MoneyMoney. Moneten did not take the budgets over."))

		withBudgets[1]["budget"] = ["amount": [[200.0, "EUR"]], "available": 120.0, "period": "monthly"]
		withBudgets[3]["budget"] = ["rollover": true, "period": "monthly"]
		let one = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(withBudgets), transactions: try plist(transactions), into: Ledger())
		#expect(one.notes.contains("1 category has a budget in MoneyMoney. Moneten did not take the budget over."))
		#expect(try plan().notes.allSatisfy { !$0.contains("budget") })
	}

	@Test("The report says that the app takes the color of each icon and draws its own icons")
	func icons() throws {
		var withIcons = categories
		withIcons[1]["icon"] = try icon(0x34, 0x78, 0xF6)
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(withIcons), transactions: try plist(transactions), into: Ledger())
		#expect(p.notes.contains("Moneten takes the color of each icon of MoneyMoney and shows its own icons instead of the pictures."))
		#expect(try plan().notes.allSatisfy { !$0.contains("icon") })
	}

	@Test("The report shows each account next to the source, and a pending transaction is no mismatch")
	func reportMatches() throws {
		let p = try plan()
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let report = p.report(after: ledger)
		#expect(report.rows.map(\.name) == ["Giro", "Savings", "Depot"])
		#expect(report.rows.map(\.transactions) == [3, 1, 0])
		#expect(report.rows.map(\.sourceTransactions) == [3, 1, 0])
		#expect(report.rows.map(\.balance) == [Money(minorUnits: 123_456, currency: "EUR"), Money(minorUnits: 50_000, currency: "EUR"),
			Money(minorUnits: 1_000_000, currency: "EUR")])
		#expect(report.rows.map(\.sourceBalance) == [Money(minorUnits: 123_456, currency: "EUR"), Money(minorUnits: 50_000, currency: "EUR"),
			Money(minorUnits: 1_000_000, currency: "EUR")])
		#expect(report.rows.map(\.matches) == [true, true, true])
	}

	@Test("The report tells accounts with the same name apart by their group, else by the end of their account number")
	func reportOfSameNames() throws {
		let raw: [[String: Any]] = [
			["uuid": "G1", "name": "Private", "group": true, "indentation": 0, "balance": [[300.0, "EUR"]]],
			["uuid": "A1", "name": "Giro", "group": false, "indentation": 1, "type": "Giro account", "currency": "EUR",
				"accountNumber": "DE02120300000000202051", "balance": [[100.0, "EUR"]]],
			["uuid": "A2", "name": "Giro", "group": false, "indentation": 1, "type": "Giro account", "currency": "EUR",
				"accountNumber": "1234567890", "balance": [[200.0, "EUR"]]],
			["uuid": "G2", "name": "Business", "group": true, "indentation": 0, "balance": [[50.0, "EUR"]]],
			["uuid": "A3", "name": "Giro", "group": false, "indentation": 1, "type": "Giro account", "currency": "EUR", "balance": [[50.0, "EUR"]]],
			["uuid": "A4", "name": "Savings", "group": false, "indentation": 0, "type": "Savings account", "currency": "EUR", "balance": [[10.0, "EUR"]]],
		]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(raw), categories: try plist(categories),
			transactions: try plist(["transactions": [Any]()]), into: Ledger())
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		#expect(p.report(after: ledger).rows.map(\.name) == ["Giro (Private, …2051)", "Giro (Private, …7890)", "Giro (Business)", "Savings"])
		#expect(p.accounts.map(\.name) == ["Giro", "Giro", "Giro", "Savings"])
	}

	@Test("The report numbers accounts with the same name in one group that no account number tells apart")
	func reportOfSameNamesWithoutNumbers() throws {
		let raw: [[String: Any]] = [
			["uuid": "G1", "name": "Private", "group": true, "indentation": 0, "balance": [[30.0, "EUR"]]],
			["uuid": "A1", "name": "Savings", "group": false, "indentation": 1, "type": "Savings account", "currency": "EUR", "balance": [[10.0, "EUR"]]],
			["uuid": "A2", "name": "Savings", "group": false, "indentation": 1, "type": "Savings account", "currency": "EUR", "balance": [[20.0, "EUR"]]],
			["uuid": "A3", "name": "Cash", "group": false, "indentation": 0, "type": "Cash account", "currency": "EUR", "balance": [[1.0, "EUR"]]],
			["uuid": "A4", "name": "Cash", "group": false, "indentation": 0, "type": "Cash account", "currency": "EUR", "balance": [[2.0, "EUR"]]],
		]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(raw), categories: try plist(categories),
			transactions: try plist(["transactions": [Any]()]), into: Ledger())
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		#expect(p.report(after: ledger).rows.map(\.name) == ["Savings (Private)", "Savings (Private, 2)", "Cash", "Cash (2)"])
	}

	@Test("The report keeps each source when two accounts merge into one existing account")
	func reportOfSharedTarget() throws {
		var source = accounts
		source[2]["accountNumber"] = "DE02120300000000202051"
		let existing = Account(position: 0, name: "Mein Giro", kind: .giro, source: .offline, iban: "DE02120300000000202051", initialBalanceMinor: 99)
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(source), categories: try plist(categories),
			transactions: try plist(transactions), into: Ledger(accounts: [existing]))
		#expect(p.sources.map { $0.rows.count } == [3, 1, 0])
		let ledger = Ledger(groups: p.groups, accounts: [existing] + p.accounts, categories: p.categories, transactions: p.transactions)
		#expect(ledger.transactions(ofAccount: existing.id).count == 4)
		let report = p.report(after: ledger)
		#expect(report.rows.map(\.name) == ["Giro", "Savings", "Depot"])
		#expect(report.rows.map(\.transactions) == [3, 1, 0])
		#expect(report.rows.map(\.sourceTransactions) == [3, 1, 0])
		#expect(report.rows.map { $0.balance.minorUnits } == [123_456, 50_000, 1_000_000])
		#expect(report.rows.map { $0.sourceBalance?.minorUnits } == [123_456, 50_000, 1_000_000])
		#expect(report.rows.map(\.matches) == [true, true, true])
		let note = "2 source accounts, \"Giro\", \"Savings\", were merged into \"Mein Giro\". Each line shows the source balance; only transactions are compared."
		#expect(report.notes.filter { $0 == note }.count == 1)
		#expect(report.text(locale: Locale(identifier: "en_US")).contains(note))
		var missing = ledger
		missing.remove(transactionIDs: Set(ledger.transactions.filter { $0.name == "REWE Markt" }.map(\.id)))
		#expect(p.report(after: missing).rows.map(\.transactions) == [2, 1, 0])
		#expect(p.report(after: missing).rows.map(\.matches) == [false, true, true])
	}

	@Test("Shared sources cannot count one stored transaction twice and report rows no longer exported")
	func reportOfSharedTwins() throws {
		var source = accounts
		source[2]["accountNumber"] = "DE02120300000000202051"
		let rows: [[String: Any]] = [
			["id": 1, "accountUuid": "A1", "bookingDate": date(2026, 11, 1), "amount": -5.0, "currency": "EUR", "name": "Shop", "purpose": "Card", "booked": true],
			["id": 2, "accountUuid": "A2", "bookingDate": date(2026, 11, 1), "amount": -5.0, "currency": "EUR", "name": "Shop", "purpose": "Card", "booked": true],
		]
		let existing = Account(position: 0, name: "Mein Giro", kind: .giro, source: .offline, iban: "DE02120300000000202051")
		let migration = MoneyMoneyMigration(calendar: calendar)
		let p = try migration.plan(accounts: try plist(source), categories: try plist(categories), transactions: try plist(["transactions": rows]), into: Ledger(accounts: [existing]))
		let missing = Ledger(accounts: [existing] + p.accounts, transactions: p.transactions.filter { $0.sourceID != "moneymoney:1" })
		#expect(p.report(after: missing).rows.map(\.transactions) == [0, 1, 0])
		#expect(p.report(after: missing).rows.map(\.matches) == [false, true, true])
		let full = Ledger(accounts: [existing] + p.accounts, transactions: p.transactions)
		let second = try migration.plan(accounts: try plist(source), categories: try plist(categories), transactions: try plist(["transactions": Array(rows.dropFirst())]), into: full)
		#expect(second.report(after: full).notes.first == "2 source accounts, \"Giro\", \"Savings\", were merged into \"Mein Giro\". Each line shows the source balance; only transactions are compared. The target also holds 1 migrated transaction no longer in the source export.")
	}

	@Test("A USD source row does not change the report balance of a EUR account")
	func reportWithOtherCurrency() throws {
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 11, 5), "amount": -5.0, "currency": "USD", "name": "Diner", "booked": true])
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories),
			transactions: try plist(["transactions": rows]), into: Ledger())
		let row = try #require(p.report(after: Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)).rows.first)
		#expect(row.transactions == 4 && row.sourceTransactions == 4)
		#expect(row.balance == Money(minorUnits: 123_456, currency: "EUR"))
		#expect(row.matches)
	}

	@Test("The report shows a difference when an account misses a transaction of the source")
	func reportDiffers() throws {
		let p = try plan()
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions.filter { $0.name != "REWE Markt" })
		let report = p.report(after: ledger)
		let giro = try #require(report.rows.first)
		#expect(giro.transactions == 2 && giro.sourceTransactions == 3)
		#expect(giro.balance == Money(minorUnits: 128_046, currency: "EUR"))
		#expect(report.rows.map(\.matches) == [false, true, true])
	}

	@Test("A transaction that a file added to a migrated account counts neither in the number nor in the balance of the report")
	func reportCountsOnlySourceRows() throws {
		let p = try plan()
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		let imported = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -480, name: "Bäckerei Gutbrot")
		let report = p.report(after: Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions + [imported]))
		let row = try #require(report.rows.first)
		#expect(row.transactions == 3 && row.sourceTransactions == 3)
		#expect(row.balance == Money(minorUnits: 123_456, currency: "EUR"))
		#expect(row.matches)
	}

	@Test("The report of a second run counts the rows of the source in an account of the first run")
	func reportOfSecondRun() throws {
		let first = try plan()
		let giro = try #require(first.accounts.first { $0.name == "Giro" })
		let imported = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -480, name: "Bäckerei Gutbrot")
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions + [imported])
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 11, 10), "amount": -20.0, "currency": "EUR", "name": "Tankstelle", "purpose": "", "booked": true])
		let second = try secondPlan(into: ledger, balance: 1214.56, rows: rows)
		let row = try #require(second.report(after: applying(second, to: ledger)).rows.first)
		#expect(row.name == "Giro" && row.transactions == 4 && row.sourceTransactions == 4)
		#expect(row.balance == Money(minorUnits: 121_456, currency: "EUR") && row.matches)
	}

	@Test("The report of a second run shows a difference when the source deleted a migrated transaction")
	func reportAfterDeleteInSource() throws {
		let first = try plan()
		let ledger = Ledger(groups: first.groups, accounts: first.accounts, categories: first.categories, transactions: first.transactions)
		let rows = (transactions["transactions"] as! [[String: Any]]).filter { $0["id"] as? Int != 1 }
		let second = try secondPlan(into: ledger, balance: 1280.46, rows: rows)
		let row = try #require(second.report(after: applying(second, to: ledger)).rows.first)
		#expect(row.transactions == 3 && row.sourceTransactions == 2)
		#expect(!row.matches)
	}

	@Test("A row of the source whose ID a bank took over still counts in the balance of the report")
	func reportAfterIDTakeover() throws {
		let p = try plan()
		var rows = p.transactions
		let rewe = try #require(rows.firstIndex { $0.name == "REWE Markt" })
		rows[rewe].sourceID = "bank-4711"
		let row = try #require(p.report(after: Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: rows)).rows.first)
		#expect(row.transactions == 3 && row.balance == Money(minorUnits: 123_456, currency: "EUR") && row.matches)
	}

	@Test("A second file row like a row of the source, and a booked file row like a pending one, stay out of the report balance")
	func reportLeavesOutLookAlikes() throws {
		let p = try plan()
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		let twin = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 2), amountMinor: -4_590, name: "REWE Markt", purpose: "KARTENZAHLUNG")
		let kiosk = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 11, day: 6), amountMinor: -1_000, name: "Kiosk")
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions + [twin, kiosk])
		let row = try #require(p.report(after: ledger).rows.first)
		#expect(row.balance == Money(minorUnits: 123_456, currency: "EUR") && row.matches)
	}

	@Test("A portfolio that the app had before compares only its transactions")
	func reportOfExistingPortfolio() throws {
		let depot = Account(position: 0, name: "Depot", kind: .portfolio, source: .bank, bankBalanceMinor: 1_234_500, sourceID: "A3")
		let p = try plan(into: Ledger(accounts: [depot]))
		let row = try #require(p.report(after: Ledger(groups: p.groups, accounts: [depot] + p.accounts, categories: p.categories, transactions: p.transactions))
			.rows.first { $0.name == "Depot" })
		#expect(!row.comparesBalance && row.matches)
	}

	@Test("An account that the app had before the migration compares its transactions, not its balance")
	func reportOfExistingAccount() throws {
		let existing = Account(position: 0, name: "Mein Giro", kind: .giro, source: .offline, iban: "DE02120300000000202051", initialBalanceMinor: 99)
		let p = try plan(into: Ledger(accounts: [existing]))
		let row = try #require(p.report(after: Ledger(groups: p.groups, accounts: [existing] + p.accounts, categories: p.categories, transactions: p.transactions)).rows.first)
		#expect(row.name == "Giro" && row.transactions == 3 && !row.comparesBalance && row.matches)
		#expect(row.balance == Money(minorUnits: 99 - 4_590 - 8_900, currency: "EUR"))
	}

	@Test("The text of the report lists the accounts and the notes")
	func reportText() throws {
		let p = try plan()
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions.filter { $0.name != "REWE Markt" })
		let text = p.report(after: ledger).text(locale: Locale(identifier: "en_US"))
		#expect(text.hasPrefix("""
			Report of the migration from MoneyMoney

			Accounts
			Balances count only the transactions from MoneyMoney and leave out pending ones, as MoneyMoney shows them. An account that Moneten had before keeps its own balance, and only its transactions are compared.
			Giro: 2 transactions, balance 1,280.46 EUR. MoneyMoney: 3 transactions, balance 1,234.56 EUR. Differs.
			Savings: 1 transaction, balance 500.00 EUR. MoneyMoney: 1 transaction, balance 500.00 EUR. Matches.
			Depot: 0 transactions, balance 10,000.00 EUR. MoneyMoney: 0 transactions, balance 10,000.00 EUR. Matches.

			Notes
			The positions of "Depot" were not migrated, because MoneyMoney did not export them.
			"""))
		#expect(text.hasSuffix("Statements were not migrated, because the AppleScript export of MoneyMoney does not contain them. Use \"Show in Finder...\" on \"Statements\" in MoneyMoney to find the statement files and copy them to keep them.\n"))
	}

	@Test("A migrated account that the setup connects keeps its history, and its first refresh adds only new transactions")
	func connectedAccountFirstRefresh() throws {
		let p = try plan()
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let migrated = try #require(p.accounts.first { $0.name == "Giro" })
		let listed = Account(position: 0, name: "Girokonto", kind: .giro, source: .bank, iban: "DE02120300000000202051", accountNumber: "202051",
			bankCode: "12030000", accessID: UUID(), remoteID: "DE02120300000000202051")
		let connected = try #require(ledger.accountsToAdd([listed], listed: [listed]).first)
		#expect(connected.id == migrated.id && connected.name == "Giro" && connected.source == .bank && connected.groupID == migrated.groupID)

		let stored = ledger.transactions(ofAccount: migrated.id)
		let rewe = try #require(stored.first { $0.name == "REWE Markt" })
		// The bank delivers the two booked rows of the source without their source IDs, the pending row, and one new row.
		let delivered = [
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 2), amountMinor: -4_590, name: "REWE Markt", purpose: "KARTENZAHLUNG"),
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 3), amountMinor: -8_900, name: "Stadtwerke Musterstadt", purpose: "Abschlag",
				counterpartyIBAN: "DE02120300000000202051", endToEndReference: "E2E-1"),
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 4), amountMinor: -1_000, name: "Kiosk", isPending: true),
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -2_500, name: "Tankstelle", purpose: "KARTENZAHLUNG"),
		]
		let r = reconcile(.refresh(RefreshResult(balance: nil, balanceDate: nil, transactions: FetchedTransactions(rows: delivered, from: Day(year: 2026, month: 11, day: 1)))),
			into: connected, stored: stored, deleted: [], rules: Categorizer(ledger: ledger), now: Date())
		#expect(r.added.map(\.name) == ["Tankstelle"])
		#expect(r.dropped.isEmpty)
		let kept = (r.updated + r.booked).first { $0.id == rewe.id } ?? rewe
		#expect(kept.comment == "Wocheneinkauf" && kept.isChecked && kept.categorizedBy == .manual && kept.categoryID == rewe.categoryID)
	}

	@Test("The first full-history refresh keeps the old salary, books Kiosk, and honors a tombstone")
	func connectedAccountFullHistoryRefresh() throws {
		var rows = transactions["transactions"] as! [[String: Any]]
		rows.append(["id": 5, "accountUuid": "A1", "bookingDate": date(2026, 10, 30), "amount": 3200.0, "currency": "EUR", "name": "Beispiel GmbH", "purpose": "Gehalt Oktober", "booked": true])
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(accounts), categories: try plist(categories), transactions: try plist(["transactions": rows]), into: Ledger())
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let migrated = try #require(p.accounts.first { $0.name == "Giro" })
		let listed = Account(position: 0, name: "Girokonto", kind: .giro, source: .bank, iban: "DE02120300000000202051", accountNumber: "202051",
			bankCode: "12030000", accessID: UUID(), remoteID: "DE02120300000000202051")
		let connected = try #require(ledger.accountsToAdd([listed], listed: [listed]).first)
		#expect(connected.id == migrated.id)
		let history = ledger.transactions(ofAccount: migrated.id)
		let stadtwerke = try #require(history.first { $0.name == "Stadtwerke Musterstadt" })
		let delivered = [
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 10, day: 30), amountMinor: 320_000, name: "Beispiel GmbH", purpose: "Gehalt Oktober"),
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 3), amountMinor: -8_900, name: "Stadtwerke Musterstadt", purpose: "Abschlag",
				counterpartyIBAN: "DE02120300000000202051", endToEndReference: "E2E-1"),
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 6), amountMinor: -1_000, name: "Kiosk"),
			Transaction(accountID: migrated.id, bookingDate: Day(year: 2026, month: 11, day: 12), amountMinor: -2_500, name: "Tankstelle", purpose: "KARTENZAHLUNG"),
		]
		let r = reconcile(.refresh(RefreshResult(balance: nil, transactions: FetchedTransactions(rows: delivered, from: nil))), into: connected,
			stored: history.filter { $0.id != stadtwerke.id }, deleted: [DeletedTransaction(stadtwerke, deletedAt: Date())], rules: Categorizer(ledger: ledger), now: Date())
		#expect(r.added.map(\.name) == ["Tankstelle"])
		#expect(r.booked.map(\.name) == ["Kiosk"])
		#expect(r.skipped == 2)
		#expect(r.dropped.count == 0)
	}

	func bankAccount(_ name: String, iban: IBAN? = nil, number: String, remoteID: String) -> Account {
		Account(position: 0, name: name, kind: .giro, source: .bank, iban: iban, accountNumber: number, bankCode: "12030000", accessID: UUID(), remoteID: remoteID)
	}

	@Test("Two migrated accounts with the IBAN of a bank account are a choice, and only the chosen one is connected")
	func connectChoiceByIBAN() throws {
		var twins = accounts
		twins[2]["name"] = "Haushalt"
		twins[2]["accountNumber"] = "DE02120300000000202051"
		twins[2]["bankCode"] = "BYLADEM1001"
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(twins), categories: try plist(categories), transactions: try plist(transactions), into: Ledger())
		let ledger = Ledger(groups: p.groups, accounts: p.accounts, categories: p.categories, transactions: p.transactions)
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		let household = try #require(p.accounts.first { $0.name == "Haushalt" })
		let listed = bankAccount("Girokonto", iban: "DE02120300000000202051", number: "202051", remoteID: "DE02120300000000202051")
		#expect(ledger.setupMatch(for: listed, listed: [listed]) == .choice([giro, household]))
		#expect(ledger.accountsToAdd([listed], listed: [listed]).map(\.id) == [listed.id])
		#expect(ledger.accountsToAdd([listed], listed: [listed], connecting: [listed.id: household.id]).map(\.id) == [household.id])
	}

	@Test("A migrated account without an IBAN is a choice in each row of its subaccounts, and connects only where it is chosen")
	func connectChoiceByAccountNumber() throws {
		let source: [[String: Any]] = [["uuid": "S1", "name": "Sparen", "group": false, "indentation": 0, "type": "Savings account",
			"accountNumber": "9", "bankCode": "12030000", "currency": "EUR", "portfolio": false, "balance": [[100.0, "EUR"]]]]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(source), categories: try plist(categories),
			transactions: try plist(["transactions": [] as [Any]]), into: Ledger())
		let ledger = Ledger(accounts: p.accounts)
		let sparen = try #require(p.accounts.first)
		#expect(sparen.iban == nil && sparen.accountNumber == "9" && sparen.bankCode == "12030000")
		let first = bankAccount("Sparkonto 01", number: "9", remoteID: "9/01")
		let second = bankAccount("Sparkonto 02", number: "9", remoteID: "9/02")
		#expect(ledger.setupMatch(for: first, listed: [first, second]) == .choice([sparen]))
		#expect(ledger.setupMatch(for: second, listed: [first, second]) == .choice([sparen]))
		#expect(ledger.accountsToAdd([first, second], listed: [first, second]).map(\.id) == [first.id, second.id])
		#expect(ledger.accountsToAdd([first, second], listed: [first, second], connecting: [first.id: sparen.id]).map(\.id) == [sparen.id, second.id])
	}

	@Test("A giro account, a savings account, and a portfolio of the export connect to the accounts that the bank lists without an IBAN")
	func connectWithoutListedIBAN() throws {
		let source: [[String: Any]] = [
			["uuid": "A1", "name": "Giro", "group": false, "indentation": 0, "type": "Giro account", "accountNumber": "DE02120300000000202051",
				"bankCode": "BYLADEM1001", "currency": "EUR", "portfolio": false, "balance": [[1234.56, "EUR"]]],
			["uuid": "T1", "name": "Tagesgeld", "group": false, "indentation": 0, "type": "Savings account", "accountNumber": "7654321",
				"bankCode": "BYLADEM1001", "currency": "EUR", "portfolio": false, "balance": [[100.0, "EUR"]]],
			["uuid": "D1", "name": "Depot", "group": false, "indentation": 0, "type": "Portfolio", "accountNumber": "7654322",
				"bankCode": "BYLADEM1001", "currency": "EUR", "portfolio": true, "balance": [[10000.0, "EUR"]]],
		]
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist(source), categories: try plist(categories),
			transactions: try plist(["transactions": [] as [Any]]), into: Ledger())
		let ledger = Ledger(accounts: p.accounts)
		let giro = try #require(p.accounts.first { $0.name == "Giro" })
		#expect(giro.accountNumber == "DE02120300000000202051" && giro.bankCode == "BYLADEM1001" && giro.iban == "DE02120300000000202051")
		let listed = [("Girokonto", AccountKind.giro, "0000202051"), ("Tagesgeld", .savings, "7654321"), ("Depot", .portfolio, "7654322")].map { name, kind, number in
			Account(position: 0, name: name, kind: kind, source: .bank, bic: "BYLADEM1001", accountNumber: number, bankCode: "12030000", accessID: UUID(), remoteID: number)
		}
		#expect(listed.map { ledger.setupMatch(for: $0, listed: listed) } == p.accounts.map { .connects($0) })
		#expect(ledger.accountsToAdd(listed, listed: listed).map(\.id) == p.accounts.map(\.id))
	}

	@Test("An account of the export with its IBAN as account number goes into the FinTS account that has no IBAN")
	func migrateIntoAccountWithoutIBAN() throws {
		let fints = Account(position: 0, name: "Girokonto", kind: .giro, source: .bank, bic: "BYLADEM1001", accountNumber: "202051", bankCode: "12030000",
			accessID: UUID(), remoteID: "202051")
		let p = try plan(into: Ledger(accounts: [fints]))
		#expect(!p.accounts.contains { $0.name == "Giro" })
		#expect(p.sources.first { $0.sourceID == "A1" }?.accountID == fints.id)
		#expect(p.transactions.filter { $0.accountID == fints.id }.count == 3)
		// Another account number at the same bank stays apart.
		var other = fints
		other.accountNumber = "202052"
		#expect(try plan(into: Ledger(accounts: [other])).accounts.contains { $0.name == "Giro" })
	}

	/// Whether the one account of `source` goes into an account of `existing` instead of a new account.
	func merges(_ source: [String: Any], into existing: [Account]) throws -> Bool {
		var item: [String: Any] = ["uuid": "X1", "name": "Konto", "group": false, "indentation": 0, "type": "Giro account", "currency": "EUR", "portfolio": false,
			"balance": [[1.0, "EUR"]]]
		item.merge(source) { $1 }
		let p = try MoneyMoneyMigration(calendar: calendar).plan(accounts: try plist([item]), categories: try plist(categories),
			transactions: try plist(["transactions": [] as [Any]]), into: Ledger(accounts: existing))
		return p.accounts.isEmpty
	}

	func fints(_ name: String, kind: AccountKind = .giro, currency: String = "EUR", iban: IBAN? = nil, number: String, remoteID: String? = nil,
		bankCode: String = "12030000", bic: String = "BYLADEM1001") -> Account {
		Account(position: 0, name: name, kind: kind, source: .bank, currency: currency, iban: iban, bic: bic, accountNumber: number, bankCode: bankCode,
			accessID: UUID(), remoteID: remoteID ?? iban?.electronic ?? number)
	}

	@Test("By bank and number, an account of the export goes only into an account of the same type and currency")
	func bankAndNumberTypeAndCurrency() throws {
		let giro = fints("Girokonto", number: "1234567")
		#expect(try merges(["accountNumber": "1234567", "bankCode": "12030000"], into: [giro]))
		#expect(try !merges(["name": "Depot", "type": "Portfolio", "portfolio": true, "accountNumber": "1234567", "bankCode": "12030000"], into: [giro]))
		#expect(try !merges(["name": "Giro USD", "currency": "USD", "balance": [[1.0, "USD"]], "accountNumber": "1234567", "bankCode": "12030000"], into: [giro]))
	}

	@Test("By bank and number, an account of the export without a subnumber never goes into a subaccount, in either order")
	func bankAndNumberSubaccount() throws {
		let first = fints("Sparkonto 01", kind: .savings, number: "9", remoteID: "9/01")
		let second = fints("Sparkonto 02", kind: .savings, number: "9", remoteID: "9/02")
		let spar: [String: Any] = ["name": "Spar", "type": "Savings account", "accountNumber": "9", "bankCode": "12030000"]
		#expect(try !merges(spar, into: [first, second]))
		#expect(try !merges(spar, into: [second, first]))
		#expect(try !merges(spar, into: [second]))
	}

	@Test("By bank and number, an account of the export goes in only when exactly one account matches")
	func bankAndNumberUnique() throws {
		let source: [String: Any] = ["accountNumber": "1234567", "bankCode": "12030000"]
		#expect(try !merges(source, into: [fints("Girokonto", number: "1234567"), fints("Girokonto", number: "1234567")]))
	}

	@Test("Two different IBANs never meet by the plain number that one of them holds")
	func bankAndNumberDifferentIBANs() throws {
		let giro = fints("Girokonto", iban: "DE91120300000123456700", number: "1234567")
		#expect(try !merges(["accountNumber": "DE64120300000001234567", "bankCode": "BYLADEM1001"], into: [giro]))
	}

	@Test("A savings account of the export never goes into the same number at a Sparkasse whose BIC starts with the same 8 characters")
	func bankAndNumberBICGroup() throws {
		let sparkasse = fints("Sparkonto", kind: .savings, number: "7654321", bankCode: "76350000", bic: "BYLADEM1ERH")
		#expect(try !merges(["name": "DKB TG", "type": "Savings account", "accountNumber": "7654321", "bankCode": "BYLADEM1001"], into: [sparkasse]))
	}

	@Test("Export errors name a refused permission, a lock, a stopped process, or another failure")
	func exporterFailures() {
		#expect(MoneyMoneyExporter.Failure.of(code: -1743, message: "Not authorized") == .notAllowed)
		#expect(MoneyMoneyExporter.Failure.of(code: -2720, message: "Database is locked") == .locked)
		#expect(MoneyMoneyExporter.Failure.of(code: -600, message: "Process not found") == .notRunning)
		#expect(MoneyMoneyExporter.Failure.of(code: -609, message: "Connection is invalid") == .notRunning)
		#expect(MoneyMoneyExporter.Failure.of(code: -1, message: " Unknown failure \n") == .failed("Unknown failure"))
	}


	@Test("A BIC is recognized")
	func bic() {
		#expect(MoneyMoneyMigration.isBIC("BYLADEM1001") && MoneyMoneyMigration.isBIC("BYLADEM1"))
		#expect(!MoneyMoneyMigration.isBIC("12030000"))
	}
}

extension Categorizer {
	/// The category that `categorize` gives a row without a category of its own.
	func category(for t: Transaction) -> UUID? {
		var row = t
		row.categoryID = nil
		row.categorizedBy = .none
		categorize(&row)
		return row.categoryID
	}
}
