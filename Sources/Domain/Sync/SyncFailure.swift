import Foundation

/// A message of the bank: its code and its text. The app shows the text in the words of the bank.
/// Logs and diagnostics mask it, because it can contain names and amounts.
public struct BankMessage: Sendable, Hashable {
	/// The return code, for example "9942" in FinTS. Nil when the source has none.
	public let code: String?
	public let text: String
	/// The name of the account in the app that the message is about, such as a balance request that failed
	/// beside transactions that worked. Nil for a message about the whole access.
	public let accountName: String?

	public init(code: String? = nil, text: String, accountName: String? = nil) {
		self.code = code
		self.text = text
		self.accountName = accountName
	}
}

/// Why a refresh of an access or of one account failed. Each case names what the user can do.
public enum SyncFailure: Error, Sendable, Hashable {
	/// An automatic refresh needed a PIN or a second factor.
	case needsUser(UserRequest.Kind)
	/// The bank rejected the PIN. The app does not send it again in this refresh.
	case pinRejected(BankMessage)
	/// An extension service rejected the login data. Automatic refreshes skip the access until the user enters it again.
	case loginRejected
	case accessBlocked(BankMessage)
	/// A savings bank answered that the user blocked this app under "Kontozugriffe" in its online banking. Only the
	/// user can unblock it there, so it acts like a blocked access.
	case appBlocked(BankMessage)
	/// Deutsche Bank, Postbank, or norisbank answered that a new login replaced the login of the access (#231). Only
	/// "Edit Login Data..." with the new login resolves it. The PIN may still be right, so the app keeps it.
	case loginReplaced(BankMessage)
	/// ING refuses the FinTS login until the user logged in to its website, which it asks for at least every 90 days.
	/// The PIN is right, so it stays, and no PIN sheet opens. The automatic refresh goes on, so the access works again
	/// by itself once ING lets it log in.
	case websiteLoginNeeded(BankMessage)
	/// The bank did not accept the TAN that the user typed.
	case tanRejected(BankMessage)
	/// The user declined the approval in the app of the bank, or did not answer there in time.
	case approvalDeclined(BankMessage?)
	/// The user did not answer the dialog within the validity of the challenge.
	case challengeExpired
	/// The bank sent challenge data that the app cannot show, for example a flicker code that does not read.
	case invalidChallenge
	/// FinTS 9078: the bank does not know the product number of Moneten yet.
	case notRegistered
	/// The bank allows the user no TAN method for its FinTS server, so no login can succeed until the user
	/// sets one up on the website of the bank. The message is the answer of the bank that showed it.
	case noTANMethod(BankMessage?)
	/// Like `noTANMethod`, at a bank whose method to set up the app knows, such as DKB. `nextStep` names that method
	/// and "Edit Login Data...", in place of the general next step.
	case noTANMethodOfBank(BankMessage?, nextStep: NextStep)
	/// The account was not fetched, because an earlier request of the same session failed.
	case notFetched
	/// Any other answer of the bank.
	case bank(BankMessage)
	/// The FinTS answer for the account held no balance, no transactions, and no error.
	case nothingSent
	/// The bank did not send the IBAN of the account, and the app knows none that fits, but the FinTS server needs it.
	case ibanNotSent
	/// The app could not build an order for the account from the data of the bank, so the bank never got it.
	case orderNotBuilt
	/// An earlier build may have added the account with the IBAN of another subaccount, so it gets no data by this IBAN.
	case ibanNotConfirmed
	/// The bank answered an order for the account, but the app could not read the answer, so it stored nothing of it.
	case answerNotRead
	/// The connection ended before the app asked the bank for the account, so the next refresh asks for it.
	case notAsked
	/// The approval in the app of the bank did not come within the number of questions for it that the bank allows.
	case approvalExpired
	/// The login of an extension returned neither nothing, a message, nor a challenge.
	case invalidLogin(extensionName: String)
	/// ListAccounts of an extension returned something other than a list or a message.
	case noAccountList(extensionName: String)
	/// An extension listed two accounts with the same number and currency, so the app cannot tell them apart.
	case accountListedTwice(extensionName: String, accountNumber: String, currency: String)
	/// The user denied the login page of an extension, or denied its host earlier.
	case hostNotAllowed(String)
	/// No Internet connection. Shown only for a manual refresh.
	case offline
	case network(String)
	/// The bank does not offer what the account needs, for example transactions of a portfolio.
	case unsupported(String)
	/// The app could not store what the bank delivered for the account. Nothing of the account changed,
	/// and the next refresh delivers the same rows again.
	case notSaved(String)

	/// The next step of `noTANMethodOfBank`. A value, not a sentence, so a stored error shows it in the language of
	/// the app at the time it shows it.
	public enum NextStep: String, Sendable, Hashable, Codable {
		/// The approval in the DKB app, which DKB asks for at every login and every download.
		case dkbApp

		var text: String {
			switch self {
			case .dkbApp: String(localized: "Set up the DKB app as the approval method on the website of DKB first, then choose “Edit Login Data...”.")
			}
		}
	}

	/// The bank rejected the PIN or blocked the access or the app, or an extension service rejected the login data,
	/// so the PIN or the login data must never be sent again.
	public var rejectsPIN: Bool {
		switch self {
		case .pinRejected, .accessBlocked, .appBlocked, .loginRejected: true
		default: false
		}
	}

	/// Only the user can resolve the failure, so the automatic refresh leaves the account out until a
	/// manual refresh ends without it ("An automatic refresh never asks the user").
	public var waitsForUser: Bool {
		switch self {
		case .needsUser, .pinRejected, .loginRejected, .accessBlocked, .appBlocked, .loginReplaced, .noTANMethod: true
		case .noTANMethodOfBank: true
		default: false
		}
	}

	/// The bank ended the refresh of the whole access with a message of its own, or the authentication did
	/// not finish. Such an answer can mean that the bank wants the access set up again, for example after the
	/// user chose a new TAN method on its website or aborted an authentication, so the error of the account
	/// names "Edit Login Data..." ("Reinitialize an access after an aborted authentication"). The codes of the
	/// banks for it differ, and a message of the bank can also end the dialog after the login, so the app
	/// cannot tell it apart from other messages.
	public var mayAskForNewSetup: Bool {
		switch self {
		case .bank, .approvalDeclined, .approvalExpired, .challengeExpired, .invalidChallenge, .loginReplaced: true
		// The connectors stored these sentences as answers of the bank before #462, so they keep the answer of `bank`.
		case .nothingSent, .invalidLogin, .noAccountList, .accountListedTwice, .hostNotAllowed: true
		default: false
		}
	}

	/// ING refused the login until a login on its website, which the automatic refresh counts (`Ledger.recorded`).
	public var isWebsiteLoginNeeded: Bool {
		if case .websiteLoginNeeded = self { true } else { false }
	}

	/// No answer in a dialog resolves the failure: the bank blocked the access, or the user has no TAN
	/// method. So a command after an automatic refresh that failed with it does not run again with dialogs.
	public var dialogResolves: Bool {
		switch self {
		case .accessBlocked, .appBlocked, .loginReplaced, .noTANMethod: false
		case .noTANMethodOfBank: false
		default: waitsForUser
		}
	}

	/// The answer of the bank in this failure, for its code in the error popover.
	public var bankMessage: BankMessage? {
		switch self {
		case let .pinRejected(m), let .accessBlocked(m), let .appBlocked(m), let .loginReplaced(m), let .websiteLoginNeeded(m), let .tanRejected(m), let .bank(m): m
		case let .approvalDeclined(m), let .noTANMethod(m): m
		case let .noTANMethodOfBank(m, _): m
		case .needsUser, .loginRejected, .challengeExpired, .invalidChallenge, .notRegistered, .notFetched, .offline, .network, .unsupported, .notSaved: nil
		case .answerNotRead, .notAsked, .approvalExpired: nil
		case .nothingSent, .ibanNotSent, .orderNotBuilt, .ibanNotConfirmed, .invalidLogin, .noAccountList, .accountListedTwice, .hostNotAllowed: nil
		}
	}

	/// The text in the login step of "Add Account". Many banks answer an unknown user ID with a PIN
	/// error, so at the first login a rejected PIN also points to the user ID and to `userIDHelp`, the
	/// hint of the bank for it.
	public func messageAtFirstLogin(userIDHelp: String?) -> String {
		guard case let .pinRejected(m) = self else { return message }
		return String(localized: "The bank did not accept the PIN or the user ID: \(m.text)\nMany banks give this answer also for a wrong user ID, so check the user ID as well.")
			+ (userIDHelp.map { " \($0)" } ?? "") + "\n" + String(localized: "More wrong attempts can block the access.")
	}

	/// The text that the app shows on the account and in the error popover.
	public var message: String {
		switch self {
		case .needsUser(.pin):
			String(localized: "The PIN is needed. Choose “Refresh Account” to enter it.")
		case .needsUser(.secondFactor):
			String(localized: "An authorization is needed. Choose “Refresh Account” to give it.")
		case .needsUser(.allowHost):
			String(localized: "An extension asks to contact a new host. Choose “Refresh Account” to answer.")
		case .needsUser(.login):
			String(localized: "The login data is needed. Choose “Refresh Account” to enter it.")
		case .loginRejected:
			String(localized: "The login failed. The service did not accept the login data. Choose “Refresh Account” to enter it again.")
		case let .pinRejected(m):
			String(localized: "The bank did not accept the PIN: \(m.text)\nMore wrong attempts can block the access.")
		case let .accessBlocked(m):
			String(localized: "The bank blocked the access: \(m.text)\nAsk the bank to unblock it.")
		case let .appBlocked(m):
			String(localized: "Moneten is blocked in the online banking of the Sparkasse: \(m.text)\nUnblock Moneten there under “Service > Persönliche Einstellungen > Kontozugriffe”, then refresh the account.")
		case let .loginReplaced(m):
			String(localized: "The bank no longer accepts this login: \(m.text)\nChoose “Edit Login Data...” and enter the new login that the bank gave you.")
		case let .websiteLoginNeeded(m):
			String(localized: "ING asks for a login on its website first: \(m.text)\nLog in once at https://www.ing.de/ with the user name and the password, not with the QR code. About 24 hours later, the login of Moneten works again.")
		case let .tanRejected(m):
			String(localized: "The bank did not accept the entered TAN: \(m.text)")
		case let .approvalDeclined(m):
			String(localized: "The required authorization was not carried out.") + (m.map { " \($0.text)" } ?? "")
		case .challengeExpired:
			String(localized: "The two-factor authentication timed out.")
		case .invalidChallenge:
			String(localized: "The bank responded with an invalid challenge.")
		case .notRegistered:
			String(localized: "The bank does not know Moneten yet. Banks take some weeks to accept a new app. Try again later.")
		case let .noTANMethod(m):
			Self.noTANMethods(m) + "\n" + String(localized: "Set up a TAN method on the website of the bank, then choose “Edit Login Data...”.")
		case let .noTANMethodOfBank(m, nextStep):
			Self.noTANMethods(m) + "\n" + nextStep.text
		case .notFetched:
			String(localized: "Canceled because of the previous error.")
		case let .bank(m):
			m.text
		case .nothingSent:
			String(localized: "The bank sent nothing for this account.")
		case .ibanNotSent:
			String(localized: "The bank did not send the IBAN of this account, and its FinTS server needs the IBAN for this request.")
		case .orderNotBuilt:
			String(localized: "Moneten could not build the request for this account from the data that the bank sent.")
		case .ibanNotConfirmed:
			String(localized: "The bank does not confirm that this account has this IBAN. Choose “Look for New Accounts...” to see the accounts that the bank lists.")
		case .answerNotRead:
			String(localized: "Moneten could not read the answer of the bank.")
		case .notAsked:
			String(localized: "Moneten did not ask the bank for this account, because the connection ended before.")
		case .approvalExpired:
			String(localized: "The approval in the banking app took longer than the bank allows.")
		case let .invalidLogin(name):
			String(localized: "The login of \(name) returned a value that is not valid.")
		case let .noAccountList(name):
			String(localized: "ListAccounts of \(name) returned no list of accounts.")
		case let .accountListedTwice(name, number, currency):
			String(localized: "\(name) lists the account \(number) in \(currency) twice, so Moneten cannot tell the two apart.")
		case let .hostNotAllowed(host):
			String(localized: "The login page \(host) is not a host that the extension may contact.")
		case .offline:
			String(localized: "There is no Internet connection.")
		case let .network(text):
			String(localized: "The bank could not be reached: \(text)")
		case let .unsupported(text):
			text
		case let .notSaved(text):
			String(localized: "The fetched transactions could not be saved: \(text)")
		}
	}

	/// The first line of a failure without a TAN method, with the answer of the bank that showed it.
	private static func noTANMethods(_ m: BankMessage?) -> String {
		m.map { String(localized: "There are no available TAN methods: \($0.text)") } ?? String(localized: "There are no available TAN methods.")
	}
}

/// The stored form of a failure in the error of a refresh: the name of its case and its values, never a text of the
/// app, so the app words it in the language that it has when it shows it. The answer of the bank stays as the bank
/// sent it. Renaming a case changes the stored form.
extension SyncFailure: Codable {
	private enum CodingKeys: String, CodingKey {
		case reason, code, text, accountName, request, detail, nextStep, extensionName, accountNumber, currency, host
	}

	private enum Reason: String, Codable {
		case needsUser, pinRejected, loginRejected, accessBlocked, appBlocked, loginReplaced, websiteLoginNeeded, tanRejected
		case approvalDeclined, challengeExpired, invalidChallenge, notRegistered, noTANMethod, noTANMethodOfBank, notFetched, bank
		case offline, network, unsupported, notSaved
		case nothingSent, ibanNotSent, orderNotBuilt, ibanNotConfirmed, invalidLogin, noAccountList, accountListedTwice, hostNotAllowed
		case answerNotRead, notAsked, approvalExpired
	}

	private var reason: Reason {
		switch self {
		case .needsUser: .needsUser
		case .pinRejected: .pinRejected
		case .loginRejected: .loginRejected
		case .accessBlocked: .accessBlocked
		case .appBlocked: .appBlocked
		case .loginReplaced: .loginReplaced
		case .websiteLoginNeeded: .websiteLoginNeeded
		case .tanRejected: .tanRejected
		case .approvalDeclined: .approvalDeclined
		case .challengeExpired: .challengeExpired
		case .invalidChallenge: .invalidChallenge
		case .notRegistered: .notRegistered
		case .noTANMethod: .noTANMethod
		case .noTANMethodOfBank: .noTANMethodOfBank
		case .notFetched: .notFetched
		case .bank: .bank
		case .offline: .offline
		case .network: .network
		case .unsupported: .unsupported
		case .notSaved: .notSaved
		case .nothingSent: .nothingSent
		case .ibanNotSent: .ibanNotSent
		case .orderNotBuilt: .orderNotBuilt
		case .ibanNotConfirmed: .ibanNotConfirmed
		case .answerNotRead: .answerNotRead
		case .notAsked: .notAsked
		case .approvalExpired: .approvalExpired
		case .invalidLogin: .invalidLogin
		case .noAccountList: .noAccountList
		case .accountListedTwice: .accountListedTwice
		case .hostNotAllowed: .hostNotAllowed
		}
	}

	public func encode(to encoder: Encoder) throws {
		var c = encoder.container(keyedBy: CodingKeys.self)
		try c.encode(reason, forKey: .reason)
		if let m = bankMessage {
			try c.encodeIfPresent(m.code, forKey: .code)
			try c.encode(m.text, forKey: .text)
			try c.encodeIfPresent(m.accountName, forKey: .accountName)
		}
		switch self {
		case let .needsUser(kind): try c.encode(kind, forKey: .request)
		case let .network(text), let .unsupported(text), let .notSaved(text): try c.encode(text, forKey: .detail)
		case let .noTANMethodOfBank(_, nextStep): try c.encode(nextStep, forKey: .nextStep)
		case let .invalidLogin(name), let .noAccountList(name): try c.encode(name, forKey: .extensionName)
		case let .accountListedTwice(name, number, currency):
			try c.encode(name, forKey: .extensionName)
			try c.encode(number, forKey: .accountNumber)
			try c.encode(currency, forKey: .currency)
		case let .hostNotAllowed(host): try c.encode(host, forKey: .host)
		default: break
		}
	}

	public init(from decoder: Decoder) throws {
		let c = try decoder.container(keyedBy: CodingKeys.self)
		let message = try c.decodeIfPresent(String.self, forKey: .text).map {
			BankMessage(code: try c.decodeIfPresent(String.self, forKey: .code), text: $0, accountName: try c.decodeIfPresent(String.self, forKey: .accountName))
		}
		// The answer of the bank, which most cases must have.
		func answer() throws -> BankMessage {
			guard let message else { throw DecodingError.keyNotFound(CodingKeys.text, .init(codingPath: c.codingPath, debugDescription: "The failure has no answer of the bank.")) }
			return message
		}
		func detail() throws -> String { try c.decode(String.self, forKey: .detail) }
		func extensionName() throws -> String { try c.decode(String.self, forKey: .extensionName) }
		self = switch try c.decode(Reason.self, forKey: .reason) {
		case .needsUser: .needsUser(try c.decode(UserRequest.Kind.self, forKey: .request))
		case .pinRejected: .pinRejected(try answer())
		case .loginRejected: .loginRejected
		case .accessBlocked: .accessBlocked(try answer())
		case .appBlocked: .appBlocked(try answer())
		case .loginReplaced: .loginReplaced(try answer())
		case .websiteLoginNeeded: .websiteLoginNeeded(try answer())
		case .tanRejected: .tanRejected(try answer())
		case .approvalDeclined: .approvalDeclined(message)
		case .challengeExpired: .challengeExpired
		case .invalidChallenge: .invalidChallenge
		case .notRegistered: .notRegistered
		case .noTANMethod: .noTANMethod(message)
		case .noTANMethodOfBank: .noTANMethodOfBank(message, nextStep: try c.decode(NextStep.self, forKey: .nextStep))
		case .notFetched: .notFetched
		case .bank: .bank(try answer())
		case .offline: .offline
		case .network: .network(try detail())
		case .unsupported: .unsupported(try detail())
		case .notSaved: .notSaved(try detail())
		case .nothingSent: .nothingSent
		case .ibanNotSent: .ibanNotSent
		case .orderNotBuilt: .orderNotBuilt
		case .ibanNotConfirmed: .ibanNotConfirmed
		case .answerNotRead: .answerNotRead
		case .notAsked: .notAsked
		case .approvalExpired: .approvalExpired
		case .invalidLogin: .invalidLogin(extensionName: try extensionName())
		case .noAccountList: .noAccountList(extensionName: try extensionName())
		case .accountListedTwice: .accountListedTwice(extensionName: try extensionName(), accountNumber: try c.decode(String.self, forKey: .accountNumber),
			currency: try c.decode(String.self, forKey: .currency))
		case .hostNotAllowed: .hostNotAllowed(try c.decode(String.self, forKey: .host))
		}
	}
}
