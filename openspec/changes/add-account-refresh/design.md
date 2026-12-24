# Design

This design covers issue #6: the protocols that every bank source implements, the requests that a source sends to the user, and the states of a refresh. The connectors themselves come later: FinTS in issue #13 ([ADR 0014](../../../docs/decisions/0014-fints-through-hbci4java.md)), extensions in issue #15, finAPI in issue #36. The last decision covers the merge of fetched transactions into the history, issue #7.

## Context

The first FinTS tests on 11 November 2026 ([bank-access.md](../../../docs/research/bank-access.md)) showed four things that the model must allow:

- A bank asks for a second factor not only at the login. Consorsbank waived it at the login (3076) and then required it for the balance and the transactions (9075). A request for the user can therefore come while accounts are fetched.
- With decoupled methods the user approves in the app of the bank, and the client checks the result by itself. hbci4java does this check and calls back before each one. The dialog shows a waiting state, and the user can only cancel.
- hbci4java asks through synchronous callbacks: PIN, TAN method, TAN medium, TAN with or without an image, the start and each retry of a decoupled approval, and notices of the bank. Each callback blocks until it gets an answer.
- A FinTS access keeps data between refreshes: bank parameters, user parameters, the system ID, and the chosen TAN method and medium. Without the system ID the bank registers a new device at every refresh.

The specs of this change, `add-tan-handling`, `add-login-credentials`, and `add-fints-banking` describe the behavior. This design decides the types and the flow that carry it.

## Goals and non-goals

Goals:

- One protocol for every source, and one set of dialogs for every request that a source sends to the user.
- A refresh is one state value per access. The UI reads it and keeps no flags of its own.
- The whole flow runs in tests with a fake connector, with no bank and no network.

Non-goals:

- Payments. `PaymentConnector`, Verification of Payee, and the payment states come with v0.2. The request types below leave room for them.
- The FinTS helper process (issue #13). The schedule of the automatic refresh came later with issue #40, see its decision below.

## Decisions

### An access is the unit of a refresh

An access is one login at one source: a FinTS user ID at one bank, an extension with its credentials, or one finAPI connection. All accounts of an access are refreshed in one session, as the requirement "One session for the accounts of one login" says, and FinTS keeps them in one dialog. A failure stays inside its access ("A failure affects only its own access").

```swift
public struct Access: Identifiable, Sendable {
	public let id: UUID
	public let source: AccessSource    // fints(bankCode:url:), extension(id:), finAPI(connection:)
	public let bankName: String        // "Musterbank", shown in dialogs and errors
	public let loginName: String       // "erika77"
}
```

The connector gets the accounts of one access at once. This replaces the per-account `refresh` that [architecture.md](../../../docs/architecture.md) planned before:

```swift
public protocol BankConnector: Sendable {
	/// Fetches balances and transactions of the given accounts of one access.
	func refresh(_ request: RefreshRequest, _ session: SyncSession) async throws -> ConnectorReport
}

public struct RefreshRequest: Sendable {
	public let access: Access
	public let state: AccessState?           // what the connector returned last time
	public let accounts: [AccountRequest]    // account in the app, name, number at the bank, first day, currency
	// An account without a first day asks for the full history. The "enforced refresh" asks so for each
	// account it names, and a request that joins it keeps the first days of its own accounts.
}

public struct ConnectorReport: Sendable {
	public let outcomes: [UUID: AccountOutcome]  // by the ID of the account in the app
	public let state: AccessState?           // new state to store, also after a failure of single accounts
	public let notices: [BankMessage]        // notices of the bank for the error popover
}

public enum AccountOutcome: Sendable {
	case fetched(RefreshResult)
	case failed(SyncFailure)
}
```

A requested account without an outcome was not fetched because an earlier request of the session failed. The coordinator marks it with `SyncFailure.notFetched` ("A failure affects only its own access"). Listing the accounts of a new access comes with the FinTS connector of issue #13, which is the first code that needs it.

`AccessState` is opaque `Data` that only its connector reads, for example the passport data of hbci4java. `Storage` keeps it in the encrypted database, never in a file. It holds no PIN.

`RefreshResult` holds the balance of one account with the date the bank gave for it, the transactions, and the flag "the bank has no older transactions". The transactions are `FetchedTransactions?`: the rows and `from`, the first day that the answer covers, which can be later than the day the app asked for. Nil means the connector fetched only the balance. Holdings of a portfolio follow when a connector fetches them. Booking and value dates are `Day` values, calendar days without a time zone. The Swift probe printed FinTS dates one day early because it converted midnight in Germany to UTC.

### Requests to the user go through one asynchronous call

A connector asks the user through the session and waits for the answer:

```swift
public protocol SyncSession: Sendable {
	/// Asks the user. Throws `SyncFailure.needsUser` in an automatic refresh, `SyncFailure.challengeExpired`
	/// when the user does not answer in time, and `CancellationError` when the user cancels the dialog
	/// or the refresh is canceled.
	func ask(_ request: UserRequest) async throws -> UserAnswer

	/// Reports progress for the UI. It returns when the UI has it, so progress and requests stay in order.
	func report(_ progress: SyncProgress) async
	/// The bank rejected the PIN or blocked the access. Reported when the answer arrives, so that the
	/// PIN is forgotten before a cancel can end the refresh (add-login-credentials).
	func rejected(_ failure: SyncFailure) async
}

public enum UserRequest: Sendable {
	case pin(PINRequest)                    // the PIN sheet of add-login-credentials
	case secondFactor(SecondFactorRequest)  // the dialog "Two-Factor Authentication" of add-tan-handling
}

public struct PINRequest: Sendable {
	public let secretName: String       // "PIN" or "password"
	public let rejected: BankMessage?   // the answer of the bank to the previous PIN of this session
}

public struct SecondFactorRequest: Sendable {
	public let purpose: Purpose        // login, download, order(description)
	public let system: System          // FinTS server, website, API server
	public let loginOnly: Bool         // "Mark a TAN that covers only the login"
	public let challenge: Challenge
	public let validity: Duration      // the validity of the bank, or 5 minutes ("Expired challenge")
}

public enum Challenge: Sendable {
	case chooseTANMethod([TANMethod], current: TANMethod.ID?)
	case chooseTANMedium([String])      // empty: the bank did not deliver the list, the user types the name
	case enterTAN(prompt: String, image: ChallengeImage?)          // manual TAN, photoTAN, QR with TAN
	case flickerCode(prompt: String, code: FlickerCode)            // optical chipTAN
	case approveInApp(prompt: String, app: String?, image: ChallengeImage?, step: Step?)
	case openBrowser(URL)                                          // web forms of extensions and finAPI
}

public enum UserAnswer: Sendable {
	case pin(Secret)
	case tanMethod(TANMethod.ID)
	case tanMedium(String)
	case tan(Secret)
}
```

The request carries no access: the session belongs to one access, and the broker adds it to the dialog. `Secret` wraps a PIN or a TAN. Its `description`, `debugDescription`, and mirror show "•••", so the value can't end up in a log by accident. A TAN is never stored ("TANs are never saved"). The answer `.pin` carries the option to save the PIN, which the [design of add-login-credentials](../add-login-credentials/design.md) describes.

A canceled dialog has no answer: `ask` throws `CancellationError`, and the coordinator cancels the refresh of that access. One path then handles "Cancel" in the dialog and "Cancel Refresh".

An approval in an app has no answer from the user either. The connector starts the question and its own check at the same time. When the bank reports the approval, the connector cancels its `ask`, and the dialog closes by itself. When the user cancels, `ask` throws, and the connector stops checking:

```swift
try await withThrowingTaskGroup(of: Void.self) { group in
	group.addTask { _ = try await session.ask(.secondFactor(approval)) }   // throws when the user cancels
	group.addTask { try await bank.waitForApproval() }                    // waits 3 s first, then the interval of the bank
	try await group.next()
	group.cancelAll()                                                     // withdraws the request, and the dialog closes
}
```

This needs no separate API for "close the dialog", and every connector handles cancellation the same way.

### The app serializes the dialogs

`SessionBroker` hands each running access a `SyncSession`. It keeps one queue for all accesses: one dialog at a time ("One dialog at a time", "One PIN sheet at a time"), in the order of the requests. A request from another access waits, and its access shows "waiting for your input" in the sidebar. For an automatic refresh the broker creates the session as unattended. Every `ask` that the PIN in memory can't answer then throws `SyncFailure.needsUser` at once, and the account shows "Refresh Account to authorize" ("An automatic refresh never asks the user"). The window "Notice" of add-fints-banking is a dialog too: the notices of an automatic refresh wait until a refresh that the user started ends or the main window comes forward.

The PIN comes from the broker as well. It answers a `.pin` request with the PIN that the user entered earlier in this run, also in an automatic refresh, and it shows the sheet only when it has none ("An unsaved PIN stays in memory until the app locks or quits", "Automatic refresh skips an access without a PIN"). It keeps the PIN only when the refresh with it finishes, so a typo is never sent again without asking, and it forgets every PIN when the app locks. The saved PINs of add-login-credentials join the memory when the database opens.

When the bank rejects a PIN, the connector asks for the PIN again, with the message of the bank in `PINRequest.rejected` ("No automatic retry after a wrong PIN"). The broker never answers this request from memory. It forgets the PIN of the access first. Then:

- In a manual refresh, it shows the PIN sheet again, with an empty field, the message of the bank, and the warning that more wrong attempts can block the access ("Typing error"). The connector sends only the PIN that the user types into this sheet. The broker keeps that PIN when the refresh finishes. When the user cancels the sheet, the refresh of the access ends as canceled.
- In an automatic refresh, `ask` throws `SyncFailure.pinRejected` with the message of the bank. No sheet opens, no second login follows, and the account shows the message ("Saved PIN no longer valid"). The next manual refresh asks for the PIN, because the broker forgot it.

A connector that can't ask again in the same session throws `SyncFailure.pinRejected` itself. The coordinator forgets the PIN, because the refresh did not finish.

The validity of a challenge starts when its dialog opens, not while it waits behind another one. When it runs out, the dialog closes and `ask` throws `SyncFailure.challengeExpired`.

### A refresh is a state machine per access

```
idle ─▶ connecting ─▶ fetching ─▶ finished
          │  ▲          │  ▲
          ▼  │          ▼  │
        needsUser     needsUser       connecting, fetching, needsUser ─▶ failed / cancelled
```

```swift
public enum SyncState: Sendable, Equatable {
	case idle
	case connecting
	case fetching(done: Int, of: Int)
	case needsUser(UserRequest.Kind, waiting: Bool, during: Activity)  // waiting: the dialog of another access is open
	case finished(SyncSummary)                                          // time, fetched accounts, failure per account
	case failed(SyncFailure)                                            // failure of the whole access
	case cancelled
}
```

`Domain` has the transitions as a pure function, `SyncState.next(_ event: SyncEvent) -> SyncState?`, which returns nil for a refused event. Tests cover each allowed transition and refuse the others. `needsUser` can follow `connecting` and `fetching`, because of the Consorsbank case above, and `during` says where the refresh continues after the answer. `finished`, `failed`, and `cancelled` allow a new start. `finished` holds the result of each account, so an access can finish while single accounts failed, for example an account without a balance order.

The app keeps one `SyncState` per access in an `@Observable` `SyncCoordinator`. The sidebar shows each account from the state of its access and the outcome of the account.

### Failures name what the user can do

```swift
public enum SyncFailure: Error, Sendable, Equatable {
	case needsUser                      // automatic refresh needed a PIN or a second factor
	case pinRejected(BankMessage)       // never sent again; a manual refresh asks again first
	case accessBlocked(BankMessage)
	case tanRejected(BankMessage)       // "Wrong TAN"
	case approvalDeclined(BankMessage?) // declined, or not answered in time
	case challengeExpired
	case notRegistered                  // FinTS 9078: the bank does not know the product number yet
	case notFetched                     // an earlier request of the same session failed
	case bank(BankMessage)              // any other answer of the bank, in its own words
	case offline                        // no Internet connection: shown only for a manual refresh
	case network(String)
	case unsupported(String)            // the bank does not offer what the account needs
}
```

`SyncFailure.message` is the text that the app shows for each case. `BankMessage` keeps the code and the text of the bank. The app shows the text to the user ("Show errors in the words of the bank"). Only the logs and diagnostics mask it, as the probes do. `notRegistered` gets its own message, because the user can't fix it: the bank has not yet taken over the registration of Moneten.

### Cancel

"Cancel Refresh" in the File menu cancels the task of each running access and drops the accesses that wait for their turn. It is enabled only while a refresh runs. When the app locks, it cancels every refresh too. A connector ends its dialog with the bank when it can, within 5 seconds, and then stops. The FinTS helper ends the dialog with HKEND. When hbci4java waits for an approval, the helper stops at the next check, and when it does not answer in time the app ends the helper process. A canceled access ends in `cancelled`, without an error on its accounts.

### Several accesses at once

The coordinator refreshes up to three accesses at the same time and starts the rest when one finishes. FinTS servers often take seconds per answer, so one access after the other makes "Refresh All Accounts" slow. Dialogs stay serialized by the broker.

### How FinTS fits

The FinTS connector of issue #13 talks to the hbci4java helper process. Each blocking callback of hbci4java becomes one `ask`:

| hbci4java callback | Request |
|---|---|
| `NEED_PT_PIN` | `.pin`, with `rejected` when the bank rejected the previous PIN of the session |
| `NEED_PT_SECMECH` | `.chooseTANMethod`, unless the access remembers a method the bank still offers |
| `NEED_PT_TANMEDIA` | `.chooseTANMedium`, unless the access remembers one |
| `NEED_PT_TAN` | `.enterTAN`, or `.flickerCode` when the bank sends an HHDuc for chipTAN |
| `NEED_PT_PHOTOTAN`, `NEED_PT_QRTAN` | `.enterTAN` with the image |
| `NEED_PT_DECOUPLED`, `NEED_PT_DECOUPLED_RETRY` | `.approveInApp`; the retry only checks for cancellation |
| `HAVE_INST_MSG` | a notice in `ConnectorReport.notices` |

The connector keeps the passport data of hbci4java as its `AccessState`.

### Where the code lives

`SessionBroker` and `SyncCoordinator` are in a library `Sync` and not in the app target, because the app target has no tests and `scripts/test.sh` runs only the libraries. `ScriptedConnector` is in a second library `SyncTesting`, which the tests, the previews, and the debug harness use. The app owns one `SyncCoordinator` in `AppModel` and shows the dialog of `SessionBroker.current` as a sheet.

### A fake connector drives tests and previews

`ScriptedConnector` plays a list of steps: ask and record the answer, ask and withdraw the request like an approval, report progress, wait, fetch an account, fail an account, and fail the access. Tests drive it through every state, through cancellation in each state, through an automatic refresh that meets a request, and through two accesses that ask at the same time. SwiftUI previews and the debug command `syncdemo` use it to show each dialog.

### Fetched transactions reach the history through one merge (issue #7)

The coordinator calls `deliver` once for each requested account that the connector fetched, on the main actor, and never for a failed, missing, or canceled one. The app merges there: `Store.merge(.refresh(result), into:)` and `Ledger.apply`. A file import calls the same merge with `.file(rows)`. When the write throws, the account fails with `SyncFailure.notSaved`, the access still finishes, and the PIN stays in memory, because the bank accepted the login. Nothing of the account changed, so the next refresh delivers the same rows again and clears the error.

[architecture.md](../../../docs/architecture.md#transactions-need-an-identity-the-bank-does-not-give) describes the rules of `reconcile`. The spec leaves these points open, and MoneyMoney's behavior is not observed for any of them:

- "Within a few days" is 7 calendar days between the booking days. The counterparty is the IBAN when both rows have one, otherwise the name, where the words of one name must lead the other.
- A row marked for review shows an orange mark. Checking a booked row clears the mark and the new mark. Checking a pending row clears only the new mark, and so does "Mark All Transactions as Checked" for each pending row. A refresh drops a pending row with the mark only when the user has checked it. Whenever a merge sets the mark on a pending row, it also clears the checkmark, so only a check after the mark lets the row go. Without that way out, a leftover pending coffee would stay forever, and each later booking of the same amount would pair with it again and start a new review. The review of a pending row ends when the user deletes it, when a refresh books it, or when a refresh drops it after the check. A booking clears the mark of the row it books, because a pair of one pending and one booked row answers the review.
- A pending row with `review != nil` counts in no sum, and every booked row counts, also one with `review != nil`. The rule is per row: deleting one pending row of a group ends only the review of that row. One predicate holds the rule: `Transaction.countsInSums`, which is `!isPending || review == nil`. `Transaction.isInSum(of:)`, which #139 adds, is the same rule for one currency: `countsInSums` and the currency test. It leaves such a row out of `Ledger.computedBalance`, `dailyBalances`, and the sidebar amount of a category. `periodSums` and `categoryTotals` in `Sources/Domain/Charts.swift` sum every currency and call `countsInSums` alone. The "Pending" sum of the header and the sum of the status line call it as well. Task 3.2 of the change `add-charts` first writes the condition into these places, and task 1.30 moves it into `countsInSums`, so it stands in one place. So a review never counts one payment twice, whatever the rule for pending rows is. `Account.deriveInitialBalance` counts booked rows only, so a marked or dropped pending row cannot reach the initial balance.
- A pending card debit of Targobank (`PendingCardDebit`) names no counterparty: the connector gives it the name "Abbuchung" and a fixed purpose. `PendingMatch.fitsByAmountAlone` lets such a pending row, with no IBAN and a negative amount, pair with a booked row by the amount alone within the 7 days. Its name counts as no counterparty against a booked row. `Bookings` keeps this weaker evidence apart: a booked row first takes the pending rows that fit it by the counterparty, by a shared reference, or by a shared identity, and only without any of them the card debits of the amount. Those are not narrowed to the nearest day, so two card debits on different days and one booking mark all three rows for review. The other review rules stay: when two booked rows of the amount fit, all three rows are marked for review. The amount alone never pairs two pending rows, so a named pending row of the amount on another day is another payment. A pending row with that name and another purpose, or with an IBAN, needs a counterparty as before.
- Only rows that a merge adds are new. A booked row keeps the new mark of its pending row.
- A pending row is dropped only when the answer covers its day, so a balance-only refresh or a short answer drops nothing.
- A fetched pending row whose day the answer does not cover stays, and its booking can come more than 7 days later: at a bank that offers 30 days (#659), a pending row from 13 November stays on 23 December, and the bank books it on 22 December. `Bookings.addLate` decides such rows after `Bookings` and `MovedBookings`, so every pair within 7 days and every moved booking stays as it is. A name proves nothing over such a time, because the rent of each month has the same name and amount. So only an equal end-to-end reference that exactly one stored and one delivered row of the account have, and no deleted one, books the row. A reference that an earlier booking has too, such as one of a standing order, is no proof. In every other case the merge marks the pending row and each booked row that can be its booking with `.unclearBooking`. This includes rows with two different references, because the pending row that the bank dropped would count for good otherwise. A pending row that has the mark already counts in no sum and marks nothing more, so the rent of the next month stays unmarked. A standing order without any earlier row in the history, where the only pending row and the only delivered row share the reference, books the wrong month. This is the accepted risk of #659, and it is equal for a refresh and an import. The same step decides the new booked rows of a file and a migration in the merge that brings them (#676), but only against a fetched pending row from more than 30 days before today. The next refresh finds such a row stored, so it is not new and marks nothing. A rule at the refresh would need a stored fact for each pair that the user resolved, because the mark would come back otherwise. An import does not know which days the bank offers, and a mark keeps a pending row that the next refresh would drop, so the last 30 days stay for the refresh. This leaves one gap: when the bank no longer covers the row at the next refresh, such as a row of 29 days ago at a bank that offers 30 days and a refresh three days after the import, both rows count without a mark.
- A refresh asks from the oldest pending row that it can remove, when that row is older than the 14 days of overlap (#160). The day of a row is `sourceBookingDate`, the day that the source sent, because `reconcile` removes a row only when the answer covers that day, also after the user moved it. A row under review without a checkmark does not count, because `reconcile` keeps it anyway. Before #196 such a row made every refresh of an extension ask from its day, which could be years back, and a PSD2 service may ask for a TAN for that. A row from the migration is no such case: the migration sets no `refreshedAt`, so the first refresh asks for the full history and removes it, if the source no longer delivers it. The start also goes back no more than 90 days before the last success, for every connector (#196). The limit has a cost: a hold that the source keeps pending for more than 90 days, as an extension can, is not removed by a normal refresh once the source stops delivering it, and it counts in the balance until "Refresh Account (enforced)" asks for the full history and removes it, or the user deletes it. FinTS asks for no more than the last 90 days anyway, so the same holds for a FinTS pending row. `Ledger.canRefresh(_:)` answers whether a command has an account to fetch without reading the transactions, because the commands, the sidebar, the menu bar, and the refresh status ask it several times per update. `Ledger.dueAccounts(at:canceled:calendar:)` reads them only when an account is due.
- A bank can send a pending row without any date (#684). The connector gives it the day of the refresh and names it in `FetchedTransactions.undated`. Its day moves with each refresh, so it proves nothing, and after 7 days the steps above would drop the stored row and add the delivered one without its comment. So before the first step `UndatedPending.keepingDays` gives such a row the day of the fetched pending row, live or deleted, that it belongs to, and every later step compares two rows of one day. A stored row belongs to it when the names or the IBANs do not contradict each other and the amount, the purpose, and the reference agree, over any time. With another purpose, the rule for two pending rows decides (`PendingMatch.fits`), and only within its 7 days, because a name alone would give a new payment the day and the comment of an old one. A stored row that a delivered row with a date of the bank equals, with the same check of the name, is not free for it, and each stored row gives its day once, so two equal rows stay two. The stored row needs no mark, because its missing value date only breaks a tie. Equal rows find each other through a dictionary, because the merge runs on the main actor. A booking that comes more than 7 days after the first refresh follows the rules for every pending row. So does a row that the bank sends with a date after weeks without one: more than 7 days from the stored day it is a new row, and the old one goes when the answer covers its day and stays beside it when it does not. A rule for it would need a stored mark, because the row has a value date from then on.
- Source IDs belong to one account. A known ID wins over any fingerprint, and a delivered ID never takes a stored row that has another ID.
- A CAMT entry without details comes from hbci4java with its text as the booking text and as the purpose, and from a file with its text as the booking text alone (#698). `Identity.EntryText` pairs the two rows. The rows must agree in the day, the amount, and the currency. They are both booked or both pending, or a delivered pending row meets its stored booked version, as for every fingerprint. One has no purpose, the purpose of the other is its own booking text, both booking texts are equal, and neither has a name, an IBAN, or a reference. Case and spacing do not count. This fit ranks between an exact and a compatible one, because it needs more than a counterparty that one row lacks. The stored rows and the file identity stay as they are, so no migration is needed. A deleted row keeps no name and no booking text. Its purpose must be the booking text of the other row. A deleted row without a purpose pairs only when its `fileIdentity`, which holds the name, is the one of a row without a name, and only with a row that has no ID of its source. In every other case the deleted row returns, because a real booking that is missing from the balance is worse.
- The helper reads the SEPA tags out of the text of such an entry, so the row of a refresh has the text after `SVWZ+` as its purpose and the one after `EREF+` as its reference, and never a name or an IBAN (#702). `Identity.Reading` reads the tags of the booking text by the rule of `row` in `Tools/FinTSHelper/FinTSHelper.java`. The fit above also holds when the purpose and the reference of the one row are exactly this reading, and the whole booking texts are equal. The file import and the stored rows stay as they are. The self-test of the helper writes its rows for made-up texts into `Tests/FinTSTests/helper-lines.jsonl`, and FinTSConnectorTests compares them with the rows of a file, so the two readings cannot drift apart. A deleted row keeps no booking text, so it needs more: its purpose and its reference are the reading of the tags, or its purpose is the whole text. A deleted row without a purpose never keeps out a row with a purpose out of the tags, also when a refresh had delivered the deleted row. Nothing shows that the two are the same, so a booking that a file brought first and the user deleted returns once. A row that returns is better than a booking that is missing.
- A booking with an end-to-end reference and without a purpose has the reference as its purpose in a refresh, because the helper puts it there (#705). A CAMT file leaves the purpose empty. An MT940 file keeps the whole text as the purpose when its SEPA tags hold no `SVWZ+`. `Identity.ReferenceAlone` marks a row whose purpose is empty, is its reference, or is such a text, which `Identity.Reading` reads. Two such rows are the same booking when the day, the amount, the currency, and the reference are equal and the IBANs do not differ. When one row lacks its IBAN, the folded names must be equal, and an empty name equals only an empty one. One exception is a name that MT940 cut, because the helper sends only the first of the two name fields: it fills the 27 characters of the field, or 26 when the helper trimmed a space, and starts the other name. Two whole texts that differ stay apart, and so do two mandate references that differ. The fit ranks with the one by the booking text when the IBANs are equal, or when both are missing and the names are equal. It ranks with the compatible one when only one row has an IBAN or a name is cut. The names and the mandates are folded only when two rows are compared, because folding them for every row made the merge of a long history take twice as long. A stored row is found under its own key and under the key with the reference as the purpose (`Identity.storedKeys`). The helper, the file import, and the stored rows stay as they are, so no migration is needed. A deleted row keeps its reference, so the same rule holds for it in both directions. It keeps no name, but its file identity holds the folded name when the file gave no IBAN (`Transaction.name(inFileIdentity:)`). Otherwise the name is unknown. An unknown name is no agreement, so without an IBAN on both sides the row returns, because a deleted row that returns is better than a real booking that is missing. A deleted row that only the bank brought has no file identity. Without an IBAN it still keeps out a row that is equal in every field that it keeps, or it would return with every refresh. A deleted row keeps no mandate, so with an equal IBAN it keeps out a row with another mandate. Two rows with an equal purpose, no IBAN, and different names still match, because a bank can change a name, but only at the compatible fit, after the row of the same name. A pending row takes a deleted row of an unknown name at the fit of the booking text, so a stored row comes first. A refresh removes a stored pending row without a partner, and the payment would be gone. A deleted row without a reference holds nothing back by this rule. A row without a reference, as from a CSV file, and one with `NOTPROVIDED` or white space as the reference never match by this rule.
- A balance without a date from the bank gets the time of the merge. A balance in another currency than the account's is not stored.
- A deleted row stays deleted for every refresh, also an enforced one. A file import brings it back only when no refresh had delivered it.
- A connector sets `FetchedTransactions.maxBookingShift` for an account whose source moves a booked row to another day, today only a DKB card with 7 days (`DKB` in `Sources/FinTS`). `MovedBookings` decides the moves on a graph, so that no order of the rows decides one. The graph holds every stored and every delivered row that a step of the merge could pair, except rows that a source ID paired. A fingerprint edge joins two rows that a fingerprint step accepts, also by the booking text (#698). A move edge joins two booked rows of the same amount and currency, with no source ID or end-to-end reference that differs, a counterparty that agrees as for a pending row and its booked version, and days at most the shift apart in either direction. A stored row moves only when its connected part is that row and one delivered row, joined by a move edge, the delivered row found no partner before, and the stored row is booked, fetched, on a covered day, and inside the days of the delivered booked rows, because an answer may claim more days than it holds. Every other part keeps the result of the earlier steps, and its unpaired delivered rows are added. So two equal stored rows, rows with other names on one day, or two delivered rows that compete never move anything. For such a delivery the earlier steps pair on a fixed order of the rows (`canonicalPartners`): stored rows by their ID, deleted and delivered rows by their fields, where a missing field differs from an empty one. Each delivered row counts as created at its place in that order, so no tie falls back to the order of the bank. That order is skipped when no two rows could compete, which holds for most refreshes and keeps a history of 50,000 rows fast. The stored row takes the bank fields of the delivered row and keeps its user fields, so "Keep the history for good" still holds: no row is removed. A moved split original keeps its category, because its amount and its split stay, as a split row that a source ID finds. A deleted row that moved comes back as a new row, because a deleted row keeps out only a delivered row of its own day.

### The schedule of the automatic refresh (issue #40)

Three parts decide an automatic refresh, each in the module that owns its data:

- `Domain`: each `Account` has a `RefreshInterval`. `Ledger.dueAccounts(at:schedule:calendar:)` is the one place that decides whether an access is due. It returns the accounts whose interval passed since the end of their last refresh, grouped by access like a refresh command, and only for an access that may log in: six hours passed since its last automatic refresh ended, or since its start when it did not end, and the lock of ING does not pause it. The login at the unlock and the second dialog of the FinTS helper (`SecondDialog`), which comdirect asks for, belong to the refresh that they continue. `RefreshSchedule` holds both times apart from the accounts and their errors, so closing an account or the end of a lock of ING does not forget a try. It counts a success, a failure, and a cancel as the end of a refresh. An access of an extension has no automatic login in it, so it has no limit (#693). An account whose `RefreshError.waitsForUser` is true is never due. `SyncFailure.waitsForUser` sets it for a needed PIN, TAN, or login, a rejected PIN or login, and a blocked access, so the automatic refresh does not ask the bank again for something only the user can give.
- `Sync`: `AutoRefresh` holds the conditions: the setting, the unlock, the presence of the user (the display is awake), and the network. The timer of the app calls `tick()` once a minute. A condition that turns true calls it at once, which covers the launch, the unlock, the wake, and the return of the connection. The clock is injected, so the tests set the time.
- `App`: `AppModel` feeds the conditions from the lock, `NSWorkspace`, and `NWPathMonitor`, and starts the due accounts with `attended: false`. It keeps the `RefreshSchedule` in a `KeptRefreshSchedule` and stores each change at once: the login when the coordinator starts an automatic refresh (`startedUnattended`), the end of a refresh before anything waits for the drawing, a cancel, and the times that a clock set back left in the future. A change that the database refused stays in the running app, and each later run stores it too. `Store.merge(refresh:into:now:)` writes the rows, the time, and the schedule of a complete account in one transaction. `Store.add(_:state:accounts:)`, the one way of a setup into the database, writes the schedule of the accounts that an extension fetched while it listed them, so the automatic refresh does not fetch them again at once. The end of an automatic refresh moves its login also when a command joined it (`SyncCoordinator.isAutomatic(_:)`). Before a lock it takes back the logins of `unfinishedAutomaticRefreshes`, so the unlock continues them. The coordinator never starts a second session for an access that runs, so a tick during a long refresh adds nothing.

A command and an automatic refresh can meet at one access. The command makes attended exactly the refreshes of the access that fetch an account it names: the one in the queue, the one that waits for a run, and the running one. A refresh that fetches none of the named accounts stays unattended. A running refresh that the command made attended and that already failed because it could not ask runs again, attended. An automatic request for the same access never joins a command that waits or runs again. Its accounts stay due, and a later tick refreshes them in a session of their own.

The coordinator also reports the end of a run: `runEnded` runs when the last refresh ended that started while others ran. The notification of add-notifications-and-menu-bar comes once per run.

## Risks / Trade-offs

- An opaque `AccessState` is simple, but the app can't show or repair what is inside. When a connector can't read its state, it starts fresh, and the bank registers a new system ID.
- Three accesses at once can make one bank's dialog wait for another bank's. The sidebar says so, and the timeout of a challenge starts only when its dialog opens.
- Canceling `ask` to close an approval dialog depends on structured concurrency. A connector that keeps the task alive by mistake leaves the dialog open. The tests of the fake connector check that the dialog closes.
- The model has no request for the PIN change that a bank can require ("Handle a PIN change that the bank requires"). The access fails with a `bank` message until that change is built.

- The dialogs don't yet build every requirement of add-tan-handling. Changing the TAN method inside an open dialog needs an answer like `.changeTANMethod` and the list of methods in the request. The progress text while a challenge is requested ("Getting list of TAN media...") needs a progress value for the dialog. Both extend `Challenge`, `UserAnswer`, or `SyncProgress` when the FinTS connector of issue #13 can produce them. Tasks 4.1 to 4.6 list these and the other open parts.

- A delivered ID never takes a stored row with another ID. A `moneymoney:` ID of the migration only says where a row came from, so the first answer of an extension with IDs links the migrated rows by their fingerprint and gives them its own IDs. A second MoneyMoney migration still finds those rows, because it runs `reconcile` too, with `Delivery.migration`: the fingerprint matches where the ID does not. It honors every deleted row. Verified by MoneyMoneyMigrationTests "A second run adds nothing after an extension took over the ID of a migrated transaction".
- A purpose that FinTS and a bank's CSV export render differently breaks the match between a refresh and a file. This can't be checked before the FinTS connector of issue #13 exists.

## Open questions

- Does a refresh of a single account refresh the other accounts of its access too, when the bank asks for a second factor anyway? This design refreshes only the selected accounts, as the spec says.
