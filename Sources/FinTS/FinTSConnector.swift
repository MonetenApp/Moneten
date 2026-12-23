import Domain
import Foundation
import Security
import Synchronization

/// A bank of the bank directory of hbci4java.
public struct FinTSBank: Sendable, Equatable {
	public let name: String
	public let bic: String?
	/// The PIN/TAN address. Nil when the bank has none. The connector refuses any address that is
	/// not https.
	public let url: URL?

	public init(name: String, bic: String?, url: URL?) {
		self.name = name
		self.bic = bic
		self.url = url
	}
}

/// An account of a login, as the bank lists it.
public struct FinTSAccount: Sendable, Equatable {
	public let number: String
	public let subnumber: String?
	public let iban: String?
	public let bic: String?
	/// The name of the product at the bank, for example "Girokonto".
	public let productName: String?
	public let kind: AccountKind
	public let owner: String?
	public let currency: String

	/// The ID that a refresh asks for the account with. Accounts without an IBAN can share a number
	/// and differ in the subnumber.
	public var remoteID: String { iban ?? (subnumber.map { "\(number)/\($0)" } ?? number) }

	/// The account as the setup adds it to the app, in `group` and linked to `access`, under the bank name of the access.
	/// Without a product name, or with one of only white space, it is named after its type.
	public func account(access: Access, bank: FinTSBank, group: UUID?) -> Account {
		let bankCode: String? = if case let .fints(code, _) = access.source { code } else { nil }
		var account = Account(groupID: group, position: 0, name: productName.flatMap(Account.acceptedName) ?? kind.title, kind: kind, source: .bank, currency: currency,
			bic: CooperativeBanks.bic(bic ?? bank.bic, bankCode: bankCode), accountNumber: number, bankCode: bankCode, bankName: access.bankName, owner: owner, accessID: access.id, remoteID: remoteID)
		account.takeIBAN(iban)
		return account
	}

	/// The FinTS account types are ranges: 1 to 9 giro accounts, 10 to 19 savings, 20 to 29 fixed
	/// term deposits, 30 to 39 portfolios, 40 to 49 loans, 50 to 59 credit cards, and 60 to 69 funds.
	static func kind(of code: String?) -> AccountKind {
		switch code.flatMap({ Int($0) }) ?? 0 {
		case 1...9: .giro
		case 10...19: .savings
		case 20...29: .fixedTermDeposit
		case 30...39, 60...69: .portfolio
		case 40...49: .loan
		case 50...59: .creditCard
		default: .other
		}
	}
}

/// Fetches accounts, balances, and transactions through FinTS. It runs hbci4java in a helper
/// process (ADR 0014) and asks the user through the session. The PIN and the TANs go only through
/// the pipe of the helper. `AccessState` holds the passport of hbci4java: bank parameters, user
/// parameters, system ID, and the chosen TAN method.
public struct FinTSConnector: BankConnector {
	/// How to start the helper.
	struct Helper: Sendable {
		let executable: URL
		let arguments: [String]
		/// The seal that `run` checks before each start, or nil for a helper outside the app bundle.
		var seal: HelperSeal? = nil

		/// The helper that scripts/build-app.sh puts into the app. A crash of the JVM writes no file,
		/// because the file would hold the memory of the helper with the PIN. No other process may
		/// attach to the JVM, which could load an agent or dump the memory, and the JVM leaves the
		/// signals alone, so a SIGQUIT writes no thread dump into the lines of the protocol. The java
		/// sits at the top of the folder, because its app sandbox lets it read only that folder (ADR 0018).
		/// Without `--connect` the helper refuses every connection to a bank (issue #668).
		static var bundled: Helper {
			let folder = (Bundle.main.resourceURL ?? Bundle.main.bundleURL).appending(path: "FinTSHelper")
			return Helper(executable: folder.appending(path: "java"),
				arguments: ["-Djava.awt.headless=true", "-Djava.net.useSystemProxies=true", "-XX:ErrorFile=/dev/null",
					"-XX:+DisableAttachMechanism", "-Xrs",
					"-cp", folder.appending(path: "lib").path + "/*", "FinTSHelper", "--connect"],
				seal: HelperSeal(bundle: Bundle.main.bundleURL, requirement: nil))
		}
	}

	let helper: Helper
	let productID: String?
	let version: String
	/// How long the helper may stay silent while no request waits for the user. The helper sends a
	/// line when it sends a message to the bank and when the answer arrives, so this is the time the
	/// bank may take to answer.
	let inactivity: TimeInterval
	/// How long the helper may take to end after a cancel before it is terminated.
	let grace: TimeInterval
	/// How long a terminated helper may take to end before it is killed.
	let killAfter: TimeInterval
	/// Judges the certificate chain of the bank's server: `verdict`, unless a test holds the check.
	let trust: @Sendable (_ host: String, _ chain: [Data]) -> String
	/// The bank list that `BankDataUpdater` installed, checked again before each start of the helper, or
	/// nil for the list in the jar of hbci4java.
	let bankList: @Sendable () -> Data?

	/// The connector of the app, with the product ID that scripts/build-app.sh puts into Info.plist, and
	/// the bank list of `BankDataUpdater.bankList()`.
	public init(bankList: @escaping @Sendable () -> Data?) {
		self.init(helper: .bundled, productID: Bundle.main.object(forInfoDictionaryKey: "MonetenFinTSProductID") as? String,
			version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "", bankList: bankList)
	}

	#if DEBUG
	/// A connector whose helper is the program at `path`, with a made-up product ID. A debug build of
	/// the app takes it from the environment variable `MONETEN_FINTS_HELPER`, so that the setup and the
	/// refresh run against `scripts/fake-fints-helper.sh` without a bank.
	public init(debugHelper path: String, bankList: @escaping @Sendable () -> Data?) {
		self.init(helper: Helper(executable: URL(filePath: path), arguments: []), productID: "MONETENDEBUG", version: "0.0.0", bankList: bankList)
	}
	#endif

	init(helper: Helper, productID: String?, version: String, inactivity: TimeInterval = 30, grace: TimeInterval = 5, killAfter: TimeInterval = 2,
		trust: @escaping @Sendable (_ host: String, _ chain: [Data]) -> String = FinTSConnector.verdict, bankList: @escaping @Sendable () -> Data? = { nil }) {
		self.helper = helper
		self.productID = productID
		self.version = version
		self.inactivity = inactivity
		self.grace = grace
		self.killAfter = killAfter
		self.trust = trust
		self.bankList = bankList
	}

	/// The bank directory of hbci4java, for the search of the first step of "Add Account".
	public func bankDirectory() async throws -> BankDirectory {
		var banks: [BankDirectory.Entry]?
		try await run(Command(type: "banks"), session: nil) { message in
			switch message {
			case let .banks(list): banks = list
			case let .failed(error): throw error.failure
			default: throw HelperFailure.unreadable
			}
		}
		guard let banks else { throw HelperFailure.noAnswer }
		return BankDirectory(banks)
	}

	/// The accounts of the login of `access`, the new state of the access, and the notices of the bank.
	/// A login that fails after notices throws `FailureWithNotices`, as a refresh does, so that the assistant
	/// "Add Account" shows the notice of a maintenance next to the error that the maintenance causes.
	public func listAccounts(of access: Access, state: AccessState?, session: SyncSession) async throws
		-> (accounts: [FinTSAccount], state: AccessState?, notices: [BankMessage]) {
		var accounts: [FinTSAccount]?
		var newState: AccessState?
		var notices: [BankMessage] = []
		do {
			try await run(try command("accounts", access, state), session: session) { message in
				switch message {
				case let .accounts(list, leftOut):
					accounts = list
					notices += leftOut
				case let .state(data): newState = AccessState(data)
				case let .notice(text): notices.append(BankMessage(text: text))
				case let .failed(error): throw error.failure
				default: throw HelperFailure.unreadable
				}
			}
			guard let accounts else { throw HelperFailure.noAnswer }
			return (accounts, newState, notices)
		} catch where !notices.isEmpty {
			throw FailureWithNotices(error, notices: notices)
		}
	}

	/// Fetches all requested accounts in one dialog with the bank. Each result says whether its transactions may
	/// miss older ones, and the merge keeps that mark with the account.
	public func refresh(_ request: RefreshRequest, _ session: SyncSession) async throws -> ConnectorReport {
		let today = Day.today()
		var command = try command("refresh", request.access, request.state)
		var outcomes: [UUID: AccountOutcome] = [:]
		let shared = Dictionary(grouping: request.accounts, by: \.remoteID).filter { $0.value.count > 1 }
		for clash in shared.values.joined() { outcomes[clash.accountID] = .failed(HelperFailure.clash) }
		let accounts = request.accounts.filter { shared[$0.remoteID] == nil }
		command.attended = session.isAttended
		command.accounts = accounts.map { Command.Period(id: $0.remoteID, iban: $0.iban?.electronic, currency: $0.currency, from: Self.firstDay($0.since, today: today)?.description,
			refreshed: $0.since == nil && $0.lastFetched != nil ? true : nil) }
		let byRemoteID = Dictionary(uniqueKeysWithValues: accounts.map { ($0.remoteID, $0) })
		let server = command.url.flatMap(URL.init(string:))
		var state: AccessState?
		var notices: [BankMessage] = []
		func handle(_ message: HelperMessage) async throws {
			switch message {
			case let .progress(done, of): await session.report(.fetching(done: done, of: of))
			case let .notice(text): notices.append(BankMessage(text: text))
			case let .result(remoteID, result):
				guard let account = byRemoteID[remoteID] else { throw HelperFailure.unreadable }
				do {
					let (outcome, errors) = try result.get().outcome(of: account, server: server)
					outcomes[account.accountID] = Targobank.outcome(DKB.outcome(outcome, account: remoteID, bankCode: command.bankCode, server: server),
						account: remoteID, bankCode: command.bankCode, server: server)
					notices += errors
				} catch {
					outcomes[account.accountID] = .failed(error as? SyncFailure ?? HelperFailure.unreadable)
				}
			case let .accountFailed(remoteID, error):
				guard let account = byRemoteID[remoteID] else { throw HelperFailure.unreadable }
				outcomes[account.accountID] = .failed(DKB.failure(of: error, account: remoteID, bankCode: command.bankCode, server: server)
					?? error.failure)
			case let .state(data): state = AccessState(data)
			case let .failed(error): throw error.failure
			default: throw HelperFailure.unreadable
			}
		}
		do {
			try await run(command, session: session, handle)
		} catch {
			let failure = notices.isEmpty ? error : FailureWithNotices(error, notices: notices)
			// The helper sends the state before the failure when the bank gave a new system ID.
			guard let state else { throw failure }
			throw FailureWithState(failure, state: state)
		}
		return ConnectorReport(outcomes: outcomes, state: state, notices: notices)
	}

	/// The first day to ask the bank for. A first and an enforced refresh ask for the full history.
	/// Any other asks for no more than 90 days, so that the bank needs no TAN for older transactions. The
	/// helper asks for the same 90 days when the user cancels a challenge for older transactions.
	static func firstDay(_ since: Day?, today: Day) -> Day? {
		since.map { max($0, today.adding(days: -90)) }
	}

	private func command(_ type: String, _ access: Access, _ state: AccessState?) throws -> Command {
		guard case let .fints(bankCode, url) = access.source else { throw SyncFailure.unsupported(String(localized: "The access does not use FinTS.")) }
		guard url.scheme?.lowercased() == "https", url.host() != nil else { throw HelperFailure.insecure }
		guard let productID, !productID.isEmpty else { throw HelperFailure.noProductID }
		return Command(type: type, bankCode: bankCode, url: url.absoluteString, user: FinTSServer.loginName(access.loginName, server: url),
			product: productID, version: version, state: state?.data.base64EncodedString())
	}

	/// Runs one command. Requests of the helper go to the session, and every other message to `handle`.
	/// A decoupled approval stays open while hbci4java checks it, until the helper withdraws it.
	/// When the refresh is canceled or fails, or the helper closes its output but keeps running, the
	/// helper gets a cancel and at most `grace` to end.
	/// When the helper ends, its open requests end too. A helper that stays silent for `inactivity`
	/// while no request is open fails the run with a timeout, and so does a certificate check that takes longer.
	private func run(_ command: Command, session: SyncSession?, _ handle: (HelperMessage) async throws -> Void) async throws {
		let watchdog = Watchdog(after: inactivity)
		let asks = OpenAsks(watchdog: watchdog)
		let rejections = Rejections(session: session)
		try await helper.seal?.check()
		let process = try HelperProcess(executable: helper.executable, arguments: helper.arguments, grace: grace, killAfter: killAfter, onLine: { line in
			watchdog.received()
			rejections.read(line)
		},
			onEnd: { asks.close(); watchdog.stop() })
		watchdog.onExpiry { process.fail(HelperFailure.timeout) }
		var approvals: [Int: Task<UserAnswer, any Error>] = [:]
		var helperLeft = false
		// A certificate check can wait for the network, for example to fetch an intermediate certificate
		// that the server left out. A serial queue of its own runs on the overcommitting root queue of
		// Dispatch, so the wait holds no thread of Swift concurrency, where the other refreshes run. The run
		// waits for a check no longer than `inactivity`, and a cancel ends the wait at once.
		let checks = DispatchQueue(label: "io.github.moneten.fints.trust")
		// The timer runs from the first write, so a helper that never reads its command times out. The
		// command goes out before the cancellation handler, so a cancel always follows it.
		watchdog.restart()
		var sent = command
		sent.bankList = bankList().map { String(decoding: $0, as: UTF8.self) }
		process.send(sent)
		await withTaskCancellationHandler {
			do {
				reading: for await line in process.lines {
					defer { watchdog.handled() }
					guard let message = try? JSONDecoder().decode(HelperMessage.self, from: Data(line.utf8)) else { throw HelperFailure.unreadable }
					switch message {
					case let .ask(id, ask):
						guard let session else { throw HelperFailure.unreadable }
						let request = try ask.request(server: command.url.flatMap { URL(string: $0) }, bankCode: command.bankCode)
						let task = await asks.start(request, session)
						guard ask.kind != "approve" else {
							approvals[id] = task
							Task {
								do {
									// The user changed the TAN method while the dialog waited for the approval.
									if case let .tanMethod(method) = try await task.value { process.send(Answer(id: id, method: method)) }
								} catch is OlderTransactionsSkipped {
									process.send(Answer(id: id, skip: true))
								} catch where !task.isCancelled { process.fail(error) } catch {}
							}
							continue
						}
						let answer: UserAnswer
						do {
							answer = try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
						} catch is CancellationError where asks.closed && !Task.isCancelled {
							helperLeft = true
							break reading
						} catch is OlderTransactionsSkipped {
							process.send(Answer(id: id, skip: true))
							continue
						}
						if ask.kind != "tanMethod", case let .tanMethod(method) = answer {
							process.send(Answer(id: id, method: method))
						} else {
							process.send(Answer(id: id, value: answer.value))
						}
					case .alive:
						continue
					case let .trust(id, host, chain):
						// A check cannot be stopped, so its verdict can come after the end of the wait. The end
						// of the helper and a cancel end the wait through `asks`.
						let wait = TrustWait()
						asks.track(wait)
						let verdict = await withCheckedContinuation { continuation in
							guard wait.start(continuation) else { return }
							checks.async { [trust] in wait.end(trust(host, chain)) }
							// The timer fails the run from the queue of the timers, as the watchdog does, and before
							// the run resumes, so the run reports the timeout.
							HelperProcess.timers.asyncAfter(deadline: .now() + inactivity) { [weak process] in
								wait.end(nil) { process?.fail(HelperFailure.timeout) }
							}
						}
						// A timeout and a cancel report themselves after the loop, and so does a helper that
						// ended with an error. A helper that ended without one left without an answer.
						guard let verdict else {
							helperLeft = true
							break reading
						}
						process.send(Answer(id: id, value: verdict))
					case let .withdraw(id):
						guard let approval = approvals.removeValue(forKey: id) else { continue }
						approval.cancel()
						_ = await approval.result
					default:
						try await handle(message)
					}
				}
			} catch {
				process.fail(error)
			}
		} onCancel: {
			process.cancel()
			asks.close()
		}
		// A helper that closed its output but still runs already got the cancel and the grace from
		// `HelperProcess`, so the run never waits for its end without a limit.
		watchdog.stop()
		for approval in approvals.values {
			approval.cancel()
			_ = await approval.result
		}
		var stopped: (any Error)?
		do { try await process.ended() } catch { stopped = error }
		await rejections.reported()
		try Task.checkCancellation()
		// A helper that ends in the middle of a line, killed or crashed, leaves a cut-off line that does
		// not read. How it stopped says more, unless the app ended it.
		if let stopped, process.firstFailure as? SyncFailure == HelperFailure.unreadable, !process.wasSignaled { throw stopped }
		if let error = process.firstFailure ?? stopped ?? (helperLeft ? HelperFailure.noAnswer : nil) {
			throw DKB.failure(error, bankCode: command.bankCode, server: command.url.flatMap(URL.init(string:)))
		}
	}
}

extension FinTSConnector {
	/// "trusted" when macOS trusts the chain for the host with the SSL policy, as for any connection
	/// of the app (add-connection-security "Certificate validation"), or else the reason. The helper
	/// takes this verdict instead of the root certificates of the Java runtime.
	static func verdict(host: String, chain: [Data]) -> String {
		let certificates = chain.compactMap { SecCertificateCreateWithData(nil, $0 as CFData) }
		var trust: SecTrust?
		var error: CFError?
		if !certificates.isEmpty, certificates.count == chain.count,
			SecTrustCreateWithCertificates(certificates as CFArray, SecPolicyCreateSSL(true, host as CFString), &trust) == errSecSuccess,
			let trust, SecTrustEvaluateWithError(trust, &error) {
			return "trusted"
		}
		let reason = error.map { CFErrorCopyDescription($0) as String } ?? String(localized: "The server sent a certificate that does not read.")
		return String(localized: "The certificate of the bank's server \(host) is not valid: \(reason)")
	}
}

/// The requests of one run that wait for the user, and the certificate check that waits for macOS. No
/// answer reaches a helper that ended, so the end of the helper closes them, and so does a canceled
/// refresh. While a request to the user is open, the timeout pauses.
private final class OpenAsks: Sendable {
	private let state = Mutex<(tasks: [Task<UserAnswer, any Error>], check: TrustWait?, closed: Bool)>(([], nil, false))
	private let watchdog: Watchdog

	init(watchdog: Watchdog) {
		self.watchdog = watchdog
	}

	var closed: Bool { state.withLock { $0.closed } }

	/// Hands the request to the session in a task of its own, and returns once that task runs. A
	/// withdraw that follows at once then closes a dialog that was requested, instead of skipping it.
	func start(_ request: UserRequest, _ session: SyncSession) async -> Task<UserAnswer, any Error> {
		let (started, signal) = AsyncStream.makeStream(of: Never.self)
		watchdog.pause()
		let task = Task { [watchdog] in
			defer { watchdog.resume() }
			signal.finish()
			return try await session.ask(request)
		}
		if state.withLock({ $0.tasks.append(task); return $0.closed }) { task.cancel() }
		for await _ in started {}
		return task
	}

	/// Lets the close end the wait for a certificate check, at once when the requests are closed already.
	func track(_ check: TrustWait) {
		if state.withLock({ $0.check = check; return $0.closed }) { check.end(nil) }
	}

	@Sendable func close() {
		let (tasks, check) = state.withLock { state in
			state.closed = true
			return (state.tasks, state.check)
		}
		for task in tasks { task.cancel() }
		check?.end(nil)
	}
}

/// The wait of a run for one certificate check. The verdict, the timeout, the end of the helper, and a
/// cancel each end it, and only the first of them resumes the run, so a verdict that comes later is dropped.
private final class TrustWait: Sendable {
	private let state = Mutex<(waiter: CheckedContinuation<String?, Never>?, ended: Bool)>((nil, false))

	/// Keeps the run waiting, or resumes it at once with nil and returns false when the wait ended already.
	func start(_ waiter: CheckedContinuation<String?, Never>) -> Bool {
		let ended = state.withLock { state in
			if !state.ended { state.waiter = waiter }
			return state.ended
		}
		if ended { waiter.resume(returning: nil) }
		return !ended
	}

	/// Resumes the run with the verdict, or with nil for the other ends. Only when this call ends the wait,
	/// `before` runs before the run resumes.
	func end(_ verdict: String?, before: () -> Void = {}) {
		// After the end the waiter is gone, so a later call resumes nothing.
		let (first, waiter) = state.withLock { state in
			defer { state.ended = true; state.waiter = nil }
			return (!state.ended, state.waiter)
		}
		guard first else { return }
		before()
		waiter?.resume(returning: verdict)
	}
}

/// Fails a run whose helper sends nothing for a while (add-connection-security "Timeouts"). It
/// pauses while a request waits for the user. A line counts when it arrives, and the timer does not
/// run out while the run has not handled it, so an app that is busy never makes a helper look silent.
/// It stops when the output of the helper ends.
private final class Watchdog: Sendable {
	private let state = Mutex<(generation: Int, paused: Int, unread: Int, expiry: (@Sendable () -> Void)?)>((0, 0, 0, nil))
	private let seconds: TimeInterval

	init(after seconds: TimeInterval) {
		self.seconds = seconds
	}

	func onExpiry(_ expiry: @escaping @Sendable () -> Void) {
		state.withLock { $0.expiry = expiry }
	}

	func restart() {
		arm(state.withLock { $0.generation += 1; return $0.paused == 0 ? $0.generation : nil })
	}

	/// The helper sent a line.
	@Sendable func received() {
		arm(state.withLock { $0.generation += 1; $0.unread += 1; return $0.paused == 0 ? $0.generation : nil })
	}

	/// The run handled a line.
	func handled() {
		arm(state.withLock { $0.generation += 1; $0.unread -= 1; return $0.paused == 0 ? $0.generation : nil })
	}

	func pause() {
		state.withLock { $0.generation += 1; $0.paused += 1 }
	}

	func resume() {
		arm(state.withLock { $0.generation += 1; $0.paused -= 1; return $0.paused == 0 ? $0.generation : nil })
	}

	/// Ends the timer for good, when the helper ends and when the run ends. Dropping `expiry` breaks the
	/// cycle through the helper process, so the process, its pipes, and the answers of the user are
	/// released when the run ends.
	func stop() {
		state.withLock { $0.generation += 1; $0.paused += 1; $0.expiry = nil }
	}

	private func arm(_ generation: Int?) {
		guard let generation else { return }
		HelperProcess.timers.asyncAfter(deadline: .now() + seconds) { [self] in
			state.withLock { $0.generation == generation && $0.unread == 0 ? $0.expiry : nil }?()
		}
	}
}

private extension UserAnswer {
	var value: String {
		switch self {
		case let .pin(secret, _), let .tan(secret): secret.value
		case let .tanMethod(id): id
		case let .tanMedium(name): name
		case let .host(decision): decision.rawValue
		case let .login(fields, _): fields.first?.value ?? ""
		}
	}
}

/// Hands each rejection of the PIN or block of the access to the session the moment its line arrives,
/// also when a cancel already ended the reading of the lines, so that neither a cancel nor the end of
/// the helper can hide the answer of the bank.
private final class Rejections: Sendable {
	private let session: SyncSession?
	private let reports = Mutex<[Task<Void, Never>]>([])

	init(session: SyncSession?) {
		self.session = session
	}

	func read(_ line: String) {
		guard let session, let rejection = (try? JSONDecoder().decode(HelperMessage.self, from: Data(line.utf8)))?.rejection else { return }
		let report = Task { await session.rejected(rejection) }
		reports.withLock { $0.append(report) }
	}

	/// Returns when the session has every rejection.
	func reported() async {
		for report in reports.withLock({ $0 }) { await report.value }
	}
}
