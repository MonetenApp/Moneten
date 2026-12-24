import Domain
import Foundation
import GRDB
import Testing
@testable import Storage
import StorageTestSupport

/// Bank accesses in the encrypted database: the access with its connector state, and the accounts
/// that it refreshes.
@Suite("Bank accesses in the database")
struct AccessStoreTests {
	let folder = DataFolder(root: FileManager.default.temporaryDirectory.appendingPathComponent("MonetenTests-\(UUID().uuidString)"))
	static let password = "korrekt-pferd-batterie-heftklammer"
	static let access = Access(source: .fints(bankCode: "12030000", url: URL(string: "https://fints.musterbank.example/fints")!), bankName: "Musterbank",
		loginName: "erika77")

	func giro(_ access: Access = access) -> Account {
		Account(position: 0, name: "Girokonto", kind: .giro, source: .bank, iban: "DE02120300000000202051", accessID: access.id, remoteID: "DE02120300000000202051")
	}

	@Test("An access and its state come back after the database opens again")
	func roundTrip() throws {
		let vault = Vault(testing: folder)
		let store = try vault.create(password: Self.password, starterCategories: [])
		let giro = giro()
		try store.add(Self.access, state: AccessState(Data([1, 2, 3])), accounts: [giro])
		try store.close()

		let reopened = try vault.open(password: Self.password)
		#expect(try reopened.accesses() == [Self.access])
		#expect(try reopened.state(of: Self.access.id) == AccessState(Data([1, 2, 3])))
		#expect(try reopened.loadLedger().accounts == [giro])
	}

	@Test("A refresh stores the new state and the status of its accounts, and keeps the last state when the connector returned none")
	func recordRefresh() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		var giro = giro()
		try store.add(Self.access, state: AccessState(Data([1])), accounts: [giro])

		giro.record(.refreshed(Date(timeIntervalSince1970: 1_793_534_400)))
		try store.recordRefresh(of: Self.access.id, state: AccessState(Data([2])), accounts: [giro])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([2])))
		#expect(try store.loadLedger().account(giro.id)?.refreshedAt == Date(timeIntervalSince1970: 1_793_534_400))

		giro.record(.failed(RefreshError(failure: .bank(BankMessage(text: "Zugang vorübergehend gesperrt")), date: Date(timeIntervalSince1970: 1_793_538_000))))
		try store.recordRefresh(of: Self.access.id, state: nil, accounts: [giro])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([2])))
		#expect(try store.loadLedger().account(giro.id)?.refreshError?.message == "Zugang vorübergehend gesperrt")
	}

	@Test("A refresh error stores the failure and the answer of the bank, so it shows in the language of the app after the database opens again")
	func errorWithoutLanguage() throws {
		let vault = Vault(testing: folder)
		let store = try vault.create(password: Self.password, starterCategories: [])
		var giro = giro()
		try store.add(Self.access, state: nil, accounts: [giro])
		let failure = SyncFailure.pinRejected(BankMessage(code: "9931", text: "PIN falsch"))
		giro.record(.failed(RefreshError(failure: failure, date: Date(timeIntervalSince1970: 1_793_538_000), waitsForUser: true)))
		try store.recordRefresh(of: Self.access.id, state: nil, accounts: [giro])
		let stored = try #require(try store.queue.read { try String.fetchOne($0, sql: "SELECT refreshError FROM account WHERE id = ?", arguments: [giro.id]) })
		#expect(stored.contains("PIN falsch"))
		#expect(!stored.contains(failure.message))
		try store.close()

		let error = try #require(try vault.open(password: Self.password).loadLedger().account(giro.id)?.refreshError)
		#expect(error.failure == failure)
		#expect(error.code == "9931")
		#expect(error.shownMessage == failure.message)
	}

	@Test("Edit Login Data stores the new login name, the state of the new login, and the saved PIN at once, and the accounts keep their access")
	func updateLogin() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let giro = giro()
		try store.add(Self.access, state: AccessState(Data([1])), accounts: [giro])
		try store.savePIN(Secret("11111"), for: Self.access.id)
		try store.updateLogin(of: Self.access.id, loginName: "erika78", state: AccessState(Data([2])), savedPIN: Secret("22222"))
		#expect(try store.accesses() == [Access(id: Self.access.id, source: Self.access.source, bankName: "Musterbank", loginName: "erika78")])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([2])))
		#expect(try store.savedPINs() == [Self.access.id: Secret("22222")])
		#expect(try store.loadLedger().accounts.map(\.accessID) == [Self.access.id])

		try store.updateLogin(of: Self.access.id, loginName: "erika78", state: AccessState(Data([3])), savedPIN: nil)
		#expect(try store.savedPINs().isEmpty)
		#expect(try store.state(of: Self.access.id) == AccessState(Data([3])))
	}

	@Test("Adding an access stores nothing when one of its accounts cannot be written")
	func addIsAtomic() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		var broken = giro()
		broken.groupID = UUID()  // no such group
		#expect(throws: (any Error).self) { try store.add(Self.access, state: nil, accounts: [broken]) }
		#expect(try store.accesses().isEmpty)
		#expect(try store.loadLedger().accounts.isEmpty)
	}

	@Test("A second setup of a VR-Kennung that the first stored in lower case joins that access and stores the login name in capitals")
	func sameVRKennungTwice() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let source = AccessSource.fints(bankCode: "51090000", url: URL(string: "https://fints2.atruvia.de/cgi-bin/hbciservlet")!)
		let first = Access(source: source, bankName: "Wiesbadener Volksbank", loginName: "vrk12345678")
		try store.add(first, state: AccessState(Data([1])), accounts: [])
		let again = Access(source: source, bankName: "Wiesbadener Volksbank", loginName: "VRK12345678")
		let stored = try store.add(again, state: AccessState(Data([2])), accounts: [])
		#expect(stored.access.id == first.id)
		#expect(try store.accesses().map(\.loginName) == ["VRK12345678"])
	}

	@Test("A second setup with 16 digits at a savings bank whose access stored 17 joins that access and stores the 16 digits")
	func savingsBankLoginOf17DigitsTwice() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let source = AccessSource.fints(bankCode: "50850049", url: URL(string: "https://banking-hs6.s-fints-pt-hs.de/fints30")!)
		let first = Access(source: source, bankName: "Sparkasse Musterstadt", loginName: "12345678901234567")
		try store.add(first, state: AccessState(Data([1])), accounts: [])
		let again = Access(source: source, bankName: "Sparkasse Musterstadt", loginName: "1234567890123456")
		let stored = try store.add(again, state: AccessState(Data([2])), accounts: [])
		#expect(stored.access.id == first.id)
		#expect(try store.accesses().map(\.loginName) == ["1234567890123456"])
	}

	@Test("A second setup of the same login adds its accounts to the access that exists and keeps the state of that access")
	func sameLoginTwice() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		try store.add(Self.access, state: AccessState(Data([1])), accounts: [giro()])

		let again = Access(source: .fints(bankCode: "12030000", url: URL(string: "https://banking.musterbank.example/fints")!), bankName: "Musterbank",
			loginName: "erika77")
		let savings = Account(position: 1, name: "Tagesgeld", kind: .savings, source: .bank, iban: "DE89370400440532013000", accessID: again.id,
			remoteID: "DE89370400440532013000")
		let stored = try store.add(again, state: AccessState(Data([2])), accounts: [savings])

		#expect(stored.access.id == Self.access.id)
		#expect(stored.access.source == again.source)
		#expect(try store.accesses().map(\.id) == [Self.access.id])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([1])))
		#expect(try store.loadLedger().accounts.map(\.accessID) == [Self.access.id, Self.access.id])
		#expect(stored.accounts.map(\.accessID) == [Self.access.id])

		let otherLogin = Access(source: Self.access.source, bankName: "Musterbank", loginName: "max88")
		try store.add(otherLogin, state: nil, accounts: [])
		let otherBank = Access(source: .fints(bankCode: "10010010", url: URL(string: "https://fints.beispielbank.example/")!), bankName: "Beispielbank",
			loginName: "erika77")
		try store.add(otherBank, state: nil, accounts: [])
		#expect(try store.accesses().count == 3)
	}

	@Test("A setup of a known login never rolls back the state of a refresh, whether the refresh ends before or after Done")
	func setupKeepsRefreshState() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		try store.add(Self.access, state: AccessState(Data([0])), accounts: [giro()])
		let again = Access(source: Self.access.source, bankName: "Musterbank", loginName: "erika77")

		// (a) The refresh that waited for the login ends first, then the user clicks "Done" with the state of the login.
		try store.recordRefresh(of: Self.access.id, state: AccessState(Data([2])), accounts: [])
		try store.add(again, state: AccessState(Data([1])), accounts: [])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([2])))

		// (b) "Done" comes first, then the refresh ends with the state that grew from the stored one.
		try store.add(again, state: AccessState(Data([3])), accounts: [])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([2])))
		try store.recordRefresh(of: Self.access.id, state: AccessState(Data([4])), accounts: [])
		#expect(try store.state(of: Self.access.id) == AccessState(Data([4])))
	}

	@Test("An access and its state go with its last account")
	func lastAccountRemoved() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let giro = giro()
		let savings = Account(position: 1, name: "Tagesgeld", kind: .savings, source: .bank, accessID: Self.access.id, remoteID: "1234567890")
		let cash = Account(position: 2, name: "Bargeld", kind: .cash, source: .offline)
		try store.add(Self.access, state: AccessState(Data([1])), accounts: [giro, savings])
		try store.save(cash)

		#expect(try store.deleteAccount(cash.id) == nil)
		#expect(try store.deleteAccount(giro.id) == nil)
		#expect(try store.accesses() == [Self.access])
		#expect(try store.deleteAccount(savings.id) == Self.access.id)
		#expect(try store.accesses().isEmpty)
		#expect(try store.state(of: Self.access.id) == nil)
	}

	@Test("The accounts of a v11 database get the interval four times a day and keep the error of their last refresh")
	func refreshInterval() throws {
		let queue = try DatabaseQueue()
		try Schema.migrator.migrate(queue, upTo: "v11")
		let giroID = UUID()
		try queue.write { db in
			try db.execute(sql: """
				INSERT INTO account (id, position, name, kind, source, currency, initialBalanceMinor, isClosed, refreshError)
				VALUES (?, 0, 'Giro', 'giro', 'bank', 'EUR', 0, 0, ?)
				""", arguments: [giroID, #"{"message":"Zugang vorübergehend gesperrt","code":"9010","date":0,"notices":[]}"#])
		}
		try Schema.migrator.migrate(queue)
		let store = Store(queue: queue)
		var giro = try #require(try store.loadLedger().account(giroID))
		#expect(giro.refreshInterval == .fourTimesADay)
		#expect(giro.refreshError?.code == "9010")
		#expect(giro.refreshError?.waitsForUser == false)

		giro.refreshInterval = .onlyManually
		giro.refreshError = RefreshError(failure: .needsUser(.pin), date: Date(timeIntervalSince1970: 1_793_534_400), waitsForUser: true)
		try store.save(giro)
		#expect(try store.loadLedger().account(giroID) == giro)
	}

	@Test("v39 turns every two hours into four times a day, keeps the other intervals and columns, and no later row can get the old value")
	func fourTimesADay() throws {
		let queue = try DatabaseQueue()
		try Schema.migrator.migrate(queue, upTo: "v38")
		let insert = "INSERT INTO account (id, position, name, kind, source, currency, initialBalanceMinor, isClosed) VALUES (?, ?, ?, 'giro', 'bank', 'EUR', 700, 0)"
		let stored = ["everyTwoHours", "fourTimesADay", "onceADay", "onceAWeek", "onlyManually", "never"]
		try queue.write { db in
			for (i, value) in stored.enumerated() {
				try db.execute(sql: insert, arguments: [UUID(), i, value])
				try db.execute(sql: "UPDATE account SET refreshInterval = ?, comment = 'Note' WHERE name = ?", arguments: [value, value])
			}
			// The default of the column in this version.
			try db.execute(sql: insert, arguments: [UUID(), stored.count, "left out"])
		}
		let intervals = { try queue.read { db in try String.fetchAll(db, sql: "SELECT refreshInterval FROM account ORDER BY position") } }
		#expect(try intervals() == stored + ["everyTwoHours"])

		try Schema.migrator.migrate(queue)
		#expect(try intervals() == ["fourTimesADay", "fourTimesADay", "onceADay", "onceAWeek", "onlyManually", "never", "fourTimesADay"])
		let accounts = try Store(queue: queue).loadLedger().accounts.sorted { $0.position < $1.position }
		#expect(accounts.map(\.refreshInterval) == [.fourTimesADay, .fourTimesADay, .onceADay, .onceAWeek, .onlyManually, .never, .fourTimesADay])
		#expect(accounts.map(\.name) == stored + ["left out"])
		#expect(accounts.map(\.comment) == Array(repeating: "Note", count: 6) + [nil])
		#expect(accounts.allSatisfy { $0.initialBalanceMinor == 700 })

		let new = UUID()
		try queue.write { db in try db.execute(sql: insert, arguments: [new, 7, "Later"]) }
		#expect(try Store(queue: queue).loadLedger().account(new)?.refreshInterval == .fourTimesADay)
	}

	@Test("The schedule of the automatic refresh survives a restart, and no other write of an account or an access changes it")
	func refreshSchedule() throws {
		let vault = Vault(testing: folder)
		let store = try vault.create(password: Self.password, starterCategories: [])
		let giro = giro()
		try store.add(Self.access, state: nil, accounts: [giro])
		let two = Date(timeIntervalSince1970: 1_798_120_800)
		var schedule = try store.refreshSchedule()
		#expect(schedule == RefreshSchedule())
		let empty = schedule
		schedule.startLogin(of: Self.access, at: two)
		schedule.end([giro.id], at: two + 60)
		try store.save(schedule, replacing: empty)
		try store.save(giro)
		try store.recordRefresh(of: Self.access.id, state: AccessState(Data([1])), accounts: [giro])
		try store.add(Self.access, state: nil, accounts: [])
		try store.updateLogin(of: Self.access.id, loginName: "erika78", state: nil, savedPIN: nil)
		try store.close()

		let reopened = try vault.open(password: Self.password)
		#expect(try reopened.refreshSchedule() == RefreshSchedule(ended: [giro.id: two + 60], logins: [Self.access.id: two]))
		var after = schedule
		after.takeBackLogins(of: [Self.access.id])
		try reopened.save(after, replacing: schedule)
		#expect(try reopened.refreshSchedule() == RefreshSchedule(ended: [giro.id: two + 60]))
	}

	@Test("The accounts of a setup that bring the end of a refresh are in the schedule with it, also a failed one, and a later try that is stored stays")
	func scheduleOfSetup() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let now = Date(timeIntervalSince1970: 1_798_120_800)
		let access = Access(source: .extension(id: "Wallet"), bankName: "Wallet", loginName: "erika77")
		func account(_ remoteID: String, _ refreshedAt: Date?, _ error: RefreshError? = nil) -> Account {
			Account(position: 0, name: remoteID, kind: .giro, source: .bank, accessID: access.id, remoteID: remoteID, refreshedAt: refreshedAt, refreshError: error)
		}
		let wallet = account("Wallet", now), depot = account("Depot", nil, RefreshError(failure: .network("timeout"), date: now)), listed = account("Listed", nil)
		let accounts = try store.add(access, state: nil, accounts: [wallet, depot, listed]).accounts
		let schedule = try store.refreshSchedule()
		#expect(schedule == RefreshSchedule(ended: [wallet.id: now, depot.id: now]))
		#expect(Ledger(accounts: accounts).dueAccounts(at: now + 60, schedule: schedule).mapValues { $0.map(\.name) } == [access.id: ["Listed"]])

		// The failed try of "Depot" stays known after its error went, and the account is connected again.
		var again = depot
		again.refreshError = nil
		again.refreshedAt = now - 86_400
		try store.add(access, state: nil, accounts: [again])
		#expect(try store.refreshSchedule().ended[depot.id] == now)
	}

	@Test("A refresh stores a row that it only updates, such as one of a file with its comment, in the same transaction as the account")
	func refreshUpdatesAnImportedRow() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let giro = giro()
		try store.add(Self.access, state: nil, accounts: [giro])
		var row = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 12, day: 23), amountMinor: -1_250, currency: "EUR", name: "Kaffeehaus", purpose: "Coffee")
		var imported = row
		imported.comment = "With Max"
		try store.merge(.file([imported]), into: giro.id)
		row.id = UUID()
		row.sourceID = "bank-1"
		let now = Date(timeIntervalSince1970: 1_798_120_800)
		let (merged, complete) = try store.merge(refresh: RefreshResult(balance: nil, transactions: FetchedTransactions(rows: [row], from: nil)), into: giro.id, now: now)
		#expect(merged.added.isEmpty)
		#expect(merged.updated.map(\.comment) == ["With Max"])
		#expect(merged.updated.map(\.importedFields) == [.comment])
		let ledger = try store.loadLedger()
		#expect(ledger.transactions == merged.updated)
		#expect(ledger.account(giro.id) == complete)
		#expect(try store.refreshSchedule().ended == [giro.id: now])
	}

	@Test("A change of the schedule that the database refused is stored with the next change, also with one that changes nothing", arguments: [false, true])
	func refusedSchedule(changes: Bool) throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let giro = giro()
		try store.add(Self.access, state: nil, accounts: [giro])
		let now = Date(timeIntervalSince1970: 1_798_120_800)
		var kept = KeptRefreshSchedule(stored: try store.refreshSchedule())
		try store.queue.write { db in
			try db.execute(sql: "CREATE TRIGGER refuse BEFORE UPDATE ON account BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END")
		}
		#expect(throws: DatabaseError.self) { try kept.change(in: store) { $0.end([giro.id], at: now) } }
		#expect(kept.current.ended == [giro.id: now])
		#expect(try store.refreshSchedule() == RefreshSchedule())
		try store.queue.write { db in try db.execute(sql: "DROP TRIGGER refuse") }
		try kept.change(in: store) { if changes { $0.startLogin(of: Self.access, at: now) } }
		#expect(try store.refreshSchedule() == RefreshSchedule(ended: [giro.id: now], logins: changes ? [Self.access.id: now] : [:]))
	}

	@Test("A refresh stores its rows, the time of the account, and its place in the schedule together or not at all")
	func refreshOfAnAccount() throws {
		let store = try Vault(testing: folder).create(password: Self.password, starterCategories: [])
		let giro = giro()
		try store.add(Self.access, state: nil, accounts: [giro])
		let now = Date(timeIntervalSince1970: 1_798_120_800)
		func result(_ failure: SyncFailure? = nil) -> RefreshResult {
			let row = Transaction(accountID: giro.id, bookingDate: Day(year: 2026, month: 12, day: 23), amountMinor: -1_250, currency: "EUR", name: "Kaffeehaus", purpose: "Coffee")
			return RefreshResult(balance: nil, transactions: failure == nil ? FetchedTransactions(rows: [row], from: nil) : nil, transactionFailure: failure)
		}
		try store.queue.write { db in
			try db.execute(sql: "CREATE TRIGGER refuse BEFORE UPDATE OF refreshEndedAt ON account BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END")
		}
		#expect(throws: DatabaseError.self) { try store.merge(refresh: result(), into: giro.id, now: now) }
		#expect(try store.loadLedger().transactions.isEmpty)
		#expect(try store.loadLedger().account(giro.id)?.refreshedAt == nil)
		try store.queue.write { db in try db.execute(sql: "DROP TRIGGER refuse") }

		#expect(try store.merge(refresh: result(.network("timeout")), into: giro.id, now: now).complete == nil)
		#expect(try store.refreshSchedule() == RefreshSchedule())
		let (_, complete) = try store.merge(refresh: result(), into: giro.id, now: now)
		#expect(complete?.refreshedAt == now)
		#expect(try store.loadLedger().account(giro.id) == complete)
		#expect(try store.loadLedger().transactions.count == 1)
		#expect(try store.refreshSchedule() == RefreshSchedule(ended: [giro.id: now]))
	}

	@Test("v41 takes the last refresh of each account from its success and its error, and counts it as the automatic login of a bank access",
		arguments: ["v39", "v40"])
	func scheduleOfEarlierVersion(version: String) throws {
		let queue = try DatabaseQueue()
		try Schema.migrator.migrate(queue, upTo: version)
		let store = Store(queue: queue)
		let eight = Date(timeIntervalSince1970: 1_798_099_200.123)
		let wallet = Access(source: .extension(id: "Wallet"), bankName: "Wallet", loginName: "erika77")
		let other = Access(source: .fints(bankCode: "10010010", url: URL(string: "https://fints.beispielbank.example/")!), bankName: "Beispielbank", loginName: "max88")
		let failed = RefreshError(failure: .network("timeout"), date: eight + 7200)
		func account(_ position: Int, _ access: Access, _ refreshedAt: Date?, _ error: RefreshError? = nil) -> Account {
			Account(position: position, name: "Account \(position)", kind: .giro, source: .bank, accessID: access.id, remoteID: "\(position)", refreshedAt: refreshedAt,
				refreshError: error)
		}
		let accounts = [account(0, Self.access, eight), account(1, Self.access, eight - 86_400, failed), account(2, Self.access, eight + 10_800, failed),
			account(3, wallet, eight), account(4, other, nil), account(5, wallet, nil, failed)]
		try queue.write { db in
			for access in [Self.access, wallet, other] {
				let source = String(decoding: try JSONEncoder().encode(access.source), as: UTF8.self)
				try db.execute(sql: "INSERT INTO access (id, source, bankName, loginName) VALUES (?, ?, ?, ?)", arguments: [access.id, source, access.bankName, access.loginName])
			}
			for a in accounts { try a.insert(db) }
		}

		try Schema.migrator.migrate(queue)
		#expect(try queue.read { try Schema.migrator.appliedIdentifiers($0) }.isSuperset(of: ["v40", "v41"]))
		let schedule = try store.refreshSchedule()
		// The database keeps milliseconds.
		func seconds(_ dates: [UUID: Date]) -> [UUID: Double] { dates.mapValues { ($0.timeIntervalSince(eight) * 100).rounded() / 100 } }
		#expect(seconds(schedule.ended) == [accounts[0].id: 0, accounts[1].id: 7200, accounts[2].id: 10_800, accounts[3].id: 0, accounts[5].id: 7200])
		#expect(seconds(schedule.logins) == [Self.access.id: 10_800])
		#expect(seconds(RefreshSchedule(accounts: accounts, accesses: [Self.access, wallet, other]).ended) == seconds(schedule.ended))
		#expect(try store.loadLedger().accounts.sorted { $0.position < $1.position }.map(\.refreshError) == accounts.map(\.refreshError))
		// Six hours after the first refresh no account of the bank is due, because the last one was three hours later.
		let due = try store.loadLedger().dueAccounts(at: eight + 6 * 3600 + 1, schedule: schedule)
		#expect(due.mapValues { $0.map(\.name) } == [wallet.id: ["Account 3"], other.id: ["Account 4"]])
	}
}
