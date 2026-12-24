# Spec Delta

## Purpose

A refresh brings new balances and transactions from banks and services into the app. This capability defines when a refresh runs, how the app reports the result for each account, and how it merges what it fetched into the stored history without duplicates and without loss.

## ADDED Requirements

### Requirement: Refresh all accounts

The app SHALL refresh every account that has a bank access, is not closed, and does not have the interval "never", when the user chooses "Refresh All Accounts" in the File menu, presses ⌘R, or clicks the refresh button under the sidebar.

#### Scenario: Three banks

- **GIVEN** accounts at three banks and one offline account
- **WHEN** the user presses ⌘R
- **THEN** the app fetches the balances and transactions of the accounts at all three banks
- **AND** it contacts no bank for the offline account

### Requirement: Refresh one account or one group

The app SHALL refresh only the selected account with "Refresh Account", and all accounts of the selected group with "Refresh Accounts". Both commands are in the Account menu and the context menu and share the shortcut ⇧⌘R. The view of a single account also shows a refresh button next to the time of its last refresh.

#### Scenario: Single account

- **GIVEN** "Giro" and "Savings" belong to the same login
- **WHEN** the user selects "Giro" and presses ⇧⌘R
- **THEN** only "Giro" is refreshed

#### Scenario: Group

- **WHEN** the user selects the group "Private" and chooses "Refresh Accounts"
- **THEN** every account in "Private" and in its subgroups is refreshed

### Requirement: Cancel a refresh

The app SHALL stop a running refresh when the user chooses "Cancel Refresh". The command is enabled only while a refresh runs. Accounts that were complete keep their new data, and the other accounts keep their last state.

#### Scenario: Cancel

- **GIVEN** a refresh of ten accounts is running and four are complete
- **WHEN** the user chooses "Cancel Refresh"
- **THEN** the four accounts show their new transactions
- **AND** the six other accounts show their earlier state and no error

#### Scenario: Nothing to cancel

- **WHEN** no refresh is running
- **THEN** "Cancel Refresh" is disabled

### Requirement: Automatic refresh

The app SHALL refresh accounts by itself while it runs and is unlocked when the setting "Automatically refresh accounts" is on. The setting is on in a new installation. With the setting off, the app refreshes only on command.

#### Scenario: Setting on

- **GIVEN** the setting is on and "Giro" has the interval "four times a day"
- **WHEN** six hours passed since the last refresh of "Giro"
- **THEN** the app refreshes "Giro" without a command

#### Scenario: Setting off

- **GIVEN** the setting is off
- **WHEN** the app runs for a day
- **THEN** no account is refreshed until the user gives a refresh command

### Requirement: Refresh interval for each account

The app SHALL offer the setting "Refresh" in the account settings with the values "four times a day", "once a day", "once a week", "only manually", and "never". An account is due when the time of its interval passed since the latest of its last successful refresh, its last failed refresh, and the moment the user canceled its refresh. "four times a day" makes an account due after six hours. It is the shortest interval, and a new account starts with it.

#### Scenario: Once a day

- **GIVEN** the credit card "Card" has the interval "once a day" and was refreshed at 08:00
- **WHEN** the automatic refresh runs at 10:00 and at 12:00 on the same day
- **THEN** "Card" is not refreshed at these times
- **AND** it is refreshed by the first automatic run after 08:00 on the next day

#### Scenario: Failed refresh

- **GIVEN** "Giro" has the interval "four times a day", was refreshed at 08:00, and its refresh at 14:00 failed because the bank did not answer
- **WHEN** the automatic refresh runs at 15:00 and at 19:59
- **THEN** "Giro" is not fetched at these times
- **AND** it is fetched by the first automatic run after 20:00

#### Scenario: Canceled refresh

- **GIVEN** "Giro" has the interval "four times a day" and the user chooses "Cancel Refresh" during its refresh at 14:00
- **WHEN** the automatic refresh runs at 14:01
- **THEN** "Giro" is not fetched until the first automatic run after 20:00

#### Scenario: Cancel, then quit

- **GIVEN** "Giro" has the interval "four times a day" and was refreshed at 08:00, and the user chooses "Cancel Refresh" during its refresh at 14:00
- **WHEN** the user quits the app at 14:01, and starts and unlocks it at 14:05
- **THEN** "Giro" is not fetched until the first automatic run after 20:00

#### Scenario: Account closed and reopened after a failed refresh

- **GIVEN** "Giro" has the interval "four times a day", was refreshed yesterday at 08:00, and its refresh failed today at 08:00
- **WHEN** the user closes "Giro" at 09:00 and reopens it at 09:01
- **THEN** "Giro" shows no error
- **AND** the automatic refresh fetches "Giro" not before 14:00

#### Scenario: New accounts of an extension

- **GIVEN** the setup of an extension fetched "Wallet" and failed for "Depot" at 10:00, and both have the interval "four times a day"
- **WHEN** the automatic refresh runs at 10:01
- **THEN** it fetches neither "Wallet" nor "Depot"
- **AND** the first automatic run after 16:00 fetches both

#### Scenario: Extension that connects an account

- **GIVEN** the migrated account "Giro", which was never refreshed
- **WHEN** the setup of an extension connects "Giro" and fetches it at 10:00
- **THEN** "Giro" shows 10:00 as the time of its last refresh
- **AND** the automatic refresh does not fetch it before 16:00

#### Scenario: Automatic run at the end of a refresh

- **GIVEN** "Giro" has the interval "four times a day" and its refresh ends at 14:00:30
- **WHEN** the automatic refresh runs at 14:00:30, before the window shows the result
- **THEN** "Giro" is not fetched a second time
- **AND** it is fetched by the first automatic run after 20:00:30

#### Scenario: Account from before the shortest interval

- **GIVEN** a database, a backup, or an export of all data from an earlier version in which "Giro" has the interval "every two hours" and "Card" has "once a day"
- **WHEN** the user opens the database or the backup, or imports the export
- **THEN** "Giro" has the interval "four times a day"
- **AND** "Card" keeps "once a day"

### Requirement: At most four automatic refreshes a day for each bank access

The app SHALL start an automatic refresh of a bank access at least six hours after the end of the last one, or after the start of one that did not end. So at most four start in 24 hours, also after a restart. It fetches every account that is due then. A second login of the same refresh counts with it: after an unlock, or for a second dialog that the bank needs. A refresh by hand is always possible and moves only the accounts that it fetched. An access of an extension has no such limit.

#### Scenario: Two accounts that are due at different times

- **GIVEN** "Giro" and "Card" of one bank access have the interval "four times a day", the app refreshed "Giro" by itself at 08:00, and the user refreshed "Card" at 10:00
- **WHEN** the app runs until 08:00 on the next day
- **THEN** it logs in by itself at 14:00 for "Giro", and at 20:00, 02:00, and 08:00 for "Giro" and "Card"
- **AND** it does not log in at 16:00, when "Card" is due

#### Scenario: One account refreshed by hand again and again

- **GIVEN** "Giro" and "Card" of one bank access have the interval "four times a day", and the app refreshed both by itself at 08:00
- **WHEN** the user refreshes "Card" at 10:00, 12:00, 13:00, and 13:55
- **THEN** the app refreshes "Card" at once each time
- **AND** it logs in by itself at 14:00 and fetches only "Giro"

#### Scenario: Different intervals

- **GIVEN** one bank access with "Giro" with the interval "four times a day", "Savings" with "once a day", and "Old card" with "never", and the app refreshed "Giro" and "Savings" by itself at 08:00
- **WHEN** the app runs until 08:00 on the next day
- **THEN** its logins at 14:00, 20:00, and 02:00 fetch only "Giro"
- **AND** its login at 08:00 fetches "Giro" and "Savings"
- **AND** no login fetches "Old card"

#### Scenario: Command during an automatic refresh

- **GIVEN** the app started an automatic refresh of "Giro" and "Card" of one bank access at 14:00:00
- **WHEN** the user refreshes "Giro" by hand at 14:00:10, and the running refresh fetches both accounts until 14:00:30
- **THEN** the app logs in to this bank by itself again at the first automatic run after 20:00:30, and fetches both accounts

#### Scenario: Second dialog of comdirect

- **GIVEN** the app started an automatic refresh of "Giro" at comdirect at 14:00, and comdirect asks to send the request again
- **WHEN** the app fetches "Giro" in a second dialog, and the refresh ends at 14:01
- **THEN** both dialogs count as one automatic refresh
- **AND** the next one starts not before 20:01

#### Scenario: Quit during an automatic refresh

- **GIVEN** the app started an automatic login for "Giro" at 14:00
- **WHEN** the user quits the app at 14:00:10, before "Giro" is complete, and starts and unlocks it at 14:05
- **THEN** the app does not log in to the bank of "Giro" by itself before 20:00

#### Scenario: Two accounts of an extension

- **GIVEN** "Wallet" and "Depot" of one access of an extension have the interval "four times a day", "Wallet" was refreshed at 08:00, and "Depot" at 10:00
- **WHEN** the automatic refresh runs at 14:00 and at 16:00
- **THEN** it fetches "Wallet" at 14:00 and "Depot" at 16:00

#### Scenario: Database of an earlier version

- **GIVEN** a database of an earlier version, which does not know the last automatic login, in which "Giro" was last refreshed at 08:00 and "Card" of the same bank access at 10:00
- **WHEN** the user opens the database at 14:30
- **THEN** the app counts the refresh at 10:00 as an automatic login and does not log in by itself before 16:00

### Requirement: Refresh times after the clock was set back

The app SHALL take the present time in place of the last refresh or the last automatic login when that time lies in the future, and store it. So a clock that was set back holds the automatic refresh back for one interval at most, and it causes no early login.

#### Scenario: Clock set back by a day

- **GIVEN** "Giro" has the interval "four times a day" and was refreshed on 24 December at 10:00, and the user sets the clock back to 23 December, 11:00
- **WHEN** the automatic refresh runs at 11:01, and the user restarts the app at 12:00
- **THEN** "Giro" is not fetched before 17:01 on 23 December
- **AND** it is fetched by the first automatic run after that

### Requirement: Accounts that are refreshed only by hand

The app SHALL leave an account with the interval "only manually" out of the automatic refresh and include it in every manual refresh.

#### Scenario: Only manually

- **GIVEN** "Depot" has the interval "only manually"
- **WHEN** the automatic refresh runs
- **THEN** "Depot" is not refreshed
- **AND** "Refresh All Accounts" refreshes "Depot"

### Requirement: Accounts that are never refreshed with the others

The app SHALL leave an account with the interval "never" out of the automatic refresh and out of "Refresh All Accounts" and "Refresh Accounts". Only "Refresh Account" on that account refreshes it.

#### Scenario: Never

- **GIVEN** "Old card" has the interval "never"
- **WHEN** the user presses ⌘R
- **THEN** "Old card" is not refreshed

#### Scenario: Direct command

- **WHEN** the user selects "Old card" and chooses "Refresh Account"
- **THEN** "Old card" is refreshed

### Requirement: Refresh after launch and after wake

The app SHALL run the automatic refresh for all accounts that are due when the app was started and unlocked, and when the Mac wakes from sleep while the app is unlocked. An account whose interval has not passed is not refreshed at these moments, and also not when the user unlocks the app, when the connection comes back, or when the user turns on "Automatically refresh accounts".

#### Scenario: Start in the morning

- **GIVEN** "Giro" has the interval "four times a day" and was last refreshed yesterday at 20:00
- **WHEN** the user starts and unlocks the app at 08:00
- **THEN** the app refreshes "Giro" without a command

#### Scenario: Start before the interval passed

- **GIVEN** "Giro" has the interval "four times a day" and was refreshed at 08:00
- **WHEN** the user quits the app, and starts and unlocks it at 13:00
- **THEN** the app does not refresh "Giro" before 14:00
- **AND** "Refresh Account" refreshes "Giro" at 13:05

### Requirement: No automatic refresh while the app is locked

The app SHALL start no refresh while it is locked. Accounts that became due in that time are refreshed after the user unlocks the app.

#### Scenario: Locked over lunch

- **GIVEN** the app locked at 12:00 and "Giro" became due at 12:30
- **WHEN** the user unlocks the app at 13:00
- **THEN** no bank was contacted between 12:00 and 13:00
- **AND** the app refreshes "Giro" after the unlock

### Requirement: Continue an automatic refresh after the unlock

The app SHALL continue an automatic refresh that the lock stopped as soon as the user unlocks the app, because the user is there. It fetches only the accounts that were not complete before the lock. The two logins count as one refresh of the bank access, and the six hours until the next automatic login start at the second one.

#### Scenario: Lock during an automatic refresh

- **GIVEN** the app started an automatic refresh of "Giro" and "Card" of one bank access at 14:00, and "Giro" was complete when the app locked at 14:01
- **WHEN** the user unlocks the app at 14:10
- **THEN** the app logs in at 14:10 and fetches only "Card"
- **AND** "Giro" shows the time at which it was complete as the time of its last refresh
- **AND** the app does not log in to this bank by itself again before 20:10

#### Scenario: Lock after the end of a refresh

- **GIVEN** an automatic refresh of "Giro" and "Card" of one bank access was complete at 14:01
- **WHEN** the app locks at 14:02 and the user unlocks it at 14:10
- **THEN** the app does not log in to this bank by itself before 20:00

### Requirement: No automatic refresh during Power Nap

The app SHALL start no refresh while the Mac is in Power Nap or in another state in which the display sleeps and no user is present.

#### Scenario: Lid closed at night

- **GIVEN** a MacBook with the lid closed that wakes for Power Nap
- **WHEN** an account becomes due during that time
- **THEN** the app contacts no bank until the user wakes the Mac

### Requirement: An automatic refresh never asks the user

The app SHALL open no dialog for an automatic refresh. When a bank asks for a TAN or another confirmation, the app ends that access, marks its accounts with a text that tells the user to run "Refresh Account" to give the authorization, and continues with the other accesses. A notice of the bank from an automatic refresh waits until the user starts a refresh or brings the main window forward.

#### Scenario: Bank asks for a TAN after 90 days

- **GIVEN** the bank of "Giro" asks for a TAN at login
- **WHEN** the automatic refresh runs
- **THEN** no TAN dialog appears
- **AND** the sidebar row of "Giro" shows that an authorization is needed
- **AND** the TAN dialog appears when the user chooses "Refresh Account" on "Giro"

#### Scenario: Notice of the bank at night

- **GIVEN** the main window is closed
- **WHEN** the automatic refresh at 03:00 ends and the bank of "Giro" sent a notice about maintenance
- **THEN** no window opens
- **AND** the notice appears when the user opens the main window or chooses "Refresh Account" on "Giro"

### Requirement: One session for the accounts of one login

The app SHALL refresh all due accounts of the same access in one session with one login, so that the bank asks for at most one confirmation for the login.

#### Scenario: Giro and savings at one bank

- **GIVEN** "Giro" and "Savings" use the same access
- **WHEN** the user presses ⌘R
- **THEN** the app logs in once at that bank and fetches both accounts

### Requirement: A failure affects only its own access

The app SHALL continue with the other accesses when one access fails. Inside a failed session the accounts that were not yet fetched are marked as canceled because of the earlier error.

#### Scenario: One bank is down

- **GIVEN** accounts at "Musterbank" and "Beispielbank", and the server of "Musterbank" does not answer
- **WHEN** the user presses ⌘R
- **THEN** the accounts of "Beispielbank" are refreshed
- **AND** the accounts of "Musterbank" show the connection error

#### Scenario: Error in the middle of a session

- **GIVEN** "Giro", "Savings", and "Card" use one access and the bank answers the request for "Savings" with an error
- **WHEN** the session ends
- **THEN** "Giro" has its new data, "Savings" shows the error of the bank, and "Card" shows that it was canceled because of the previous error

### Requirement: Show progress

The app SHALL show a progress indicator on the sidebar row of each account while that account is being refreshed, and a text for the current step in the status line, for example that it is getting the balance and transactions of an account.

#### Scenario: Refresh in progress

- **WHEN** the app fetches the transactions of "Giro"
- **THEN** the row of "Giro" shows a progress indicator
- **AND** the indicator disappears when "Giro" is complete

### Requirement: Show the time of the last refresh

The app SHALL show in the view of an account the date and time of its last successful refresh, with the words "Today" and "Yesterday" for these days.

#### Scenario: Refreshed this morning

- **GIVEN** "Giro" was last refreshed today at 09:41
- **WHEN** the user selects "Giro"
- **THEN** the view shows "Last updated: Today, 09:41"

### Requirement: Show an error on the account

The app SHALL show a short error text on the sidebar row of an account whose last refresh failed, in place of the balance, and an error indicator that opens a popover. The popover says that the last refresh was aborted, quotes the message, and shows the date and time of the event and a notice of the bank when there is one. The view of an account that has never refreshed shows the error text in place of "Not refreshed yet".

#### Scenario: First refresh failed

- **GIVEN** the first refresh of "Fondsdepot" failed with "Moneten can't read this securities account at this bank yet."
- **WHEN** the user selects "Fondsdepot"
- **THEN** the view shows "Moneten can't read this securities account at this bank yet." and the error indicator, and not "Not refreshed yet"

#### Scenario: Open the popover

- **GIVEN** the refresh of "Giro" failed on 09.11.2026 at 09:41 with the bank message "Zugang vorübergehend gesperrt"
- **WHEN** the user clicks the error indicator of "Giro"
- **THEN** the popover quotes "Zugang vorübergehend gesperrt" and shows 09.11.2026, 09:41

### Requirement: An error ends with the next success

The app SHALL remove the error of an account when a later refresh of that account succeeds, and show the balance again. The earlier transactions and the last known balance stay visible while the error is shown in the account view.

#### Scenario: Bank is back

- **GIVEN** "Giro" shows a connection error
- **WHEN** the next refresh of "Giro" succeeds
- **THEN** the row of "Giro" shows the balance and no error indicator

### Requirement: Keep the history for good

The app SHALL keep every fetched transaction until the user deletes it or removes the account. A refresh never removes a booked transaction because the bank no longer delivers it.

#### Scenario: Bank keeps 90 days

- **GIVEN** the app has transactions of "Giro" from the last three years and the bank delivers only the last 90 days
- **WHEN** a refresh ends
- **THEN** all transactions of the three years are still in the list

### Requirement: Do not store a transaction twice

The app SHALL recognize a fetched transaction that it already stored and not add it again. It uses the ID of the source when the source gives one. Otherwise it compares account, booking date, amount, currency, counterparty account, end-to-end reference, and purpose, and ignores case and spacing in the purpose.

#### Scenario: Overlapping fetch

- **GIVEN** "Giro" has 40 transactions of the last 14 days
- **WHEN** a refresh delivers these 40 transactions again and 3 new ones
- **THEN** "Giro" has 3 more transactions than before

#### Scenario: Purpose delivered with other spacing

- **GIVEN** a stored transaction with the purpose "Rechnung 1001  Kundennr 4711"
- **WHEN** the bank delivers the same transaction with the purpose "RECHNUNG 1001 KUNDENNR 4711"
- **THEN** the app adds no transaction

#### Scenario: Same amount in another currency

- **GIVEN** "Giro" holds a booked transaction of -800,00 USD on 3 November 2026 with the purpose "Miete November"
- **WHEN** the bank delivers a booked transaction of -800,00 € on 3 November 2026 with the purpose "Miete November"
- **THEN** "Giro" has both transactions
- **AND** the balance in euros counts the new -800,00 €

### Requirement: Recognize a booking text that one source repeats as the purpose

The app SHALL recognize two transactions as the same one when one has no purpose and the other has only its booking text as the purpose. Both have the same booking date, amount, currency, and booking text, and neither has a counterparty or an end-to-end reference. Case and spacing do not count. A deleted transaction without a purpose counts only when its file identity shows that it had no counterparty.

#### Scenario: Booking text as the purpose

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the booking text "Sammelauftrag" and no purpose, counterparty, or end-to-end reference
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with "Sammelauftrag" as the booking text and as the purpose
- **THEN** the app adds no transaction

#### Scenario: Real purpose next to a booking text

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the booking text "Sammelauftrag" and no purpose, counterparty, or end-to-end reference
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with the booking text "Sammelauftrag" and the purpose "Miete November"
- **THEN** the app adds the transaction

### Requirement: Recognize a booking text whose SEPA tags one source reads

The app SHALL recognize two transactions as the same one when one has no purpose and no end-to-end reference, and the other has exactly those that the SEPA tags of its booking text give. Both have the same booking date, amount, currency, and booking text, and neither has a counterparty. The purpose is the text after `SVWZ+` up to the next tag, or else the reference. The reference is the text after `EREF+`.

#### Scenario: Purpose and reference from the tags

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the booking text "EREF+RE-2026-7 SVWZ+Miete November" and no purpose, counterparty, or end-to-end reference
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with that booking text, the purpose "Miete November", and the end-to-end reference "RE-2026-7"
- **THEN** the app adds no transaction

#### Scenario: Import after the refresh

- **GIVEN** a transaction of -300,00 € on 4 November 2026 that the bank delivered with the booking text "EREF+RE-2026-7 SVWZ+Miete November", the purpose "Miete November", and the end-to-end reference "RE-2026-7"
- **WHEN** a file brings a transaction of -300,00 € on 4 November 2026 with that booking text and no purpose, counterparty, or end-to-end reference
- **THEN** the app adds no transaction

#### Scenario: Tags without a reference

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the booking text "EREF+NOTPROVIDED SVWZ+Rechnung 1001 IBAN+DE02120300000000202051" and no purpose, counterparty, or end-to-end reference
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with that booking text, the purpose "Rechnung 1001", and no end-to-end reference
- **THEN** the app adds no transaction

#### Scenario: Tags with another purpose

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the booking text "EREF+RE-2026-7 SVWZ+Miete November" and no purpose, counterparty, or end-to-end reference
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with the booking text "EREF+RE-2026-7 SVWZ+Miete Dezember", the purpose "Miete Dezember", and the end-to-end reference "RE-2026-7"
- **THEN** the app adds the transaction

### Requirement: Recognize a reference that one source gives as the purpose

The app SHALL recognize two transactions as the same one when both have the same end-to-end reference, booking date, amount, and currency, and neither has a purpose of its own. A transaction has no purpose of its own when its purpose is empty, is the reference, or is a text whose SEPA tags give the reference and no purpose. Two such texts that differ stay two transactions, and so do two transactions with different mandate references.

#### Scenario: Reference as the purpose

- **GIVEN** an imported transaction of -300,00 € to "Stadtwerke Musterstadt" on 4 November 2026 with no purpose and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € to "Stadtwerke Musterstadt" on 4 November 2026 with "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds no transaction
- **AND** the stored transaction keeps its empty purpose

#### Scenario: Import after the refresh

- **GIVEN** a transaction of -300,00 € on 4 November 2026 that the bank delivered with "RE-2026-7" as the purpose and as the end-to-end reference
- **WHEN** a file brings a transaction of -300,00 € on 4 November 2026 with no purpose and the end-to-end reference "RE-2026-7"
- **THEN** the app adds no transaction

#### Scenario: Whole text of an MT940 file

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the purpose "EREF+RE-2026-7 MREF+M-1" and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds no transaction

#### Scenario: Real purpose next to the same reference

- **GIVEN** an imported transaction of -300,00 € to "Stadtwerke Musterstadt" on 4 November 2026 with no purpose and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € to "Stadtwerke Musterstadt" on 4 November 2026 with the purpose "Abschlag November" and the end-to-end reference "RE-2026-7"
- **THEN** the app adds the transaction

#### Scenario: Another reference

- **GIVEN** an imported transaction of -300,00 € to "Stadtwerke Musterstadt" on 4 November 2026 with no purpose and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € to "Stadtwerke Musterstadt" on 4 November 2026 with "RE-2026-8" as the purpose and as the end-to-end reference
- **THEN** the app adds the transaction

#### Scenario: The same reference twice

- **GIVEN** a file brought two transactions of -300,00 € on 4 November 2026, each with no purpose and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers three transactions of -300,00 € on 4 November 2026, each with "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds one transaction

### Requirement: Compare the counterparties of transactions with the same reference

The app SHALL keep two transactions with the same end-to-end reference and no purpose of their own apart when their IBANs differ, or when one has no IBAN and their names differ. A name of 26 or 27 characters that starts the other name does not differ, because a refresh cuts a longer name there. A shorter start of a name differs, and so does an empty name.

#### Scenario: Another IBAN

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the IBAN DE89370400440532013000, no purpose, and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with the IBAN DE02120300000000202051 and "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds the transaction

#### Scenario: Another mandate

- **GIVEN** an imported transaction of -300,00 € on 4 November 2026 with the IBAN DE02120300000000202051, no purpose, the end-to-end reference "RE-2026-7", and the mandate reference "Mandat-A"
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with the same IBAN, "RE-2026-7" as the purpose and as the end-to-end reference, and the mandate reference "Mandat-B"
- **THEN** the app adds the transaction

#### Scenario: A short name that starts another one

- **GIVEN** an imported transaction of -300,00 € to "Nordlicht GmbH" on 4 November 2026 with no IBAN, no purpose, and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € to "Nord" on 4 November 2026 with no IBAN and "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds the transaction

#### Scenario: A name that the bank cuts

- **GIVEN** an imported transaction of -300,00 € to "Stadtwerke Musterstadt Versorgung GmbH" on 4 November 2026 with no IBAN, no purpose, and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € to "Stadtwerke Musterstadt Vers" on 4 November 2026 with no IBAN and "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds no transaction

### Requirement: Update a transaction that the source changed

The app SHALL update the stored transaction when a source that gives IDs delivers a known ID with changed details, and keep the category, the comment, and the checkmark of the user.

#### Scenario: Amount corrected by the broker

- **GIVEN** an extension delivered the transaction with the ID "tx-1001" and the amount -100,00 €, and the user gave it the comment "ETF savings plan"
- **WHEN** the extension delivers "tx-1001" with the amount -100,50 €
- **THEN** the list shows one transaction with -100,50 € and the comment "ETF savings plan"

### Requirement: Keep real identical transactions

The app SHALL keep both transactions when one fetch delivers two transactions of one account that are equal in every compared field, because both are real.

#### Scenario: Two coffees on one day

- **GIVEN** the bank delivers two card payments of -3,20 € to "Café Beispiel" with the same date and purpose in one answer
- **WHEN** the refresh ends
- **THEN** the list shows two transactions of -3,20 €
- **AND** the next refresh that delivers both again adds none

### Requirement: Replace a pending transaction by its booked version

The app SHALL replace a pending transaction by the booked transaction when exactly one pending transaction of the account matches it in amount and counterparty within a few days. The booked transaction takes over the comment, the checkmark, and a category that the user assigned by hand.

#### Scenario: Card payment gets booked

- **GIVEN** a pending transaction of -23,80 € to "Buchhandlung Beispiel" with the comment "Gift"
- **WHEN** the bank delivers a booked transaction of -23,80 € to "Buchhandlung Beispiel" two days later
- **THEN** the list shows one booked transaction with the comment "Gift"
- **AND** the pending row is gone

### Requirement: Replace a pending card debit of Targobank by its booking

The app SHALL let a pending card debit of Targobank that it stored with the name "Abbuchung" match a booked transaction by the amount alone within a few days, because it names no counterparty. A pending transaction that matches the booked transaction by the counterparty or by a shared reference comes first, and two such card debits are both candidates, whatever their days.

#### Scenario: Pending card debit of Targobank gets booked

- **GIVEN** the pending card debit of -12,50 € named "Abbuchung" from 12.11.2026 of the Targobank account `0012345678901234`
- **WHEN** the bank books -12,50 € to "Tankstelle Muster" on 13.11.2026, and no other pending transaction of -12,50 € exists
- **THEN** the list shows one booked transaction of -12,50 € to "Tankstelle Muster"
- **AND** the pending row is gone

#### Scenario: Two bookings of the amount of a pending card debit of Targobank

- **GIVEN** the pending card debit of -12,50 € named "Abbuchung" from 12.11.2026 of the Targobank account `0012345678901234`
- **WHEN** the bank books -12,50 € to "Tankstelle Muster" and -12,50 € to "Bäckerei Beispiel" on 13.11.2026
- **THEN** the list shows both booked transactions and the pending row, each marked for review

#### Scenario: Booking that names the party of another pending row

- **GIVEN** a pending transaction of -12,50 € to "Tankstelle Muster" from 11.11.2026 with the comment "Fuel receipt"
- **AND** the pending card debit of -12,50 € named "Abbuchung" from 12.11.2026 of the Targobank account `0012345678901234`, with the comment "Bread receipt"
- **WHEN** the bank books -12,50 € to "Tankstelle Muster" on 13.11.2026 and sends the card debit again
- **THEN** the list shows one booked transaction of -12,50 € to "Tankstelle Muster" with the comment "Fuel receipt"
- **AND** the card debit stays pending with the comment "Bread receipt"

#### Scenario: Two pending card debits of Targobank on different days

- **GIVEN** the pending card debits of -12,50 € named "Abbuchung" from 11.11.2026 and 12.11.2026 of the Targobank account `0012345678901234`
- **WHEN** the bank books -12,50 € to "Tankstelle Muster" on 13.11.2026
- **THEN** the list shows the booked transaction and both pending rows, each marked for review

#### Scenario: Pending row named "Abbuchung" by another bank

- **GIVEN** a pending transaction of -12,50 € named "Abbuchung" with the purpose "Lastschrift" from 12.11.2026
- **WHEN** the bank books -12,50 € to "Tankstelle Muster" on 13.11.2026
- **THEN** the list shows the pending transaction and the booked transaction

### Requirement: Keep a moved card booking as one transaction

The app SHALL update a stored booked transaction of a DKB credit card with a delivered booked transaction of the same amount and counterparty at most seven days before or after it, when no other transaction fits either of the two, directly or through a third one, and the delivered booked transactions span the day of the stored one but no longer include it. The stored transaction keeps its user fields and its split, and takes the date and the texts of the delivered one.

#### Scenario: Booking moved to a later day

- **GIVEN** the DKB card "Visa" has a booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024 from an earlier refresh, with the comment "Family plan", the category "Subscriptions" that the user assigned by hand, and a checkmark
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -19,90 € to "Streaming Beispiel" on 10 March 2024 and none on 8 March 2024
- **THEN** "Visa" shows one transaction of -19,90 € on 10 March 2024 with the comment "Family plan", the category "Subscriptions", and the checkmark

#### Scenario: Booking moved to an earlier day

- **GIVEN** "Visa" has the booked transaction of -19,90 € to "Streaming Beispiel" on 10 March 2024, with the comment "Family plan"
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -19,90 € to "Streaming Beispiel" on 8 March 2024 and none on 10 March 2024
- **THEN** "Visa" shows one transaction of -19,90 € on 8 March 2024 with the comment "Family plan"

#### Scenario: Stored booking still delivered

- **GIVEN** "Visa" has the booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024
- **WHEN** a refresh from 5 March 2024 delivers that transaction again and another one of -19,90 € to "Streaming Beispiel" on 10 March 2024
- **THEN** "Visa" shows both transactions

#### Scenario: More than seven days apart

- **GIVEN** "Visa" has the booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -19,90 € to "Streaming Beispiel" on 16 March 2024 and none on 8 March 2024
- **THEN** "Visa" shows both transactions

#### Scenario: Day before the refresh

- **GIVEN** "Visa" has the booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024
- **WHEN** a refresh from 9 March 2024 delivers a booked transaction of -19,90 € to "Streaming Beispiel" on 10 March 2024
- **THEN** "Visa" shows both transactions

#### Scenario: Answer shorter than asked

- **GIVEN** "Visa" has a booked transaction of -3,20 € to "Café Beispiel" on 2 March 2024
- **WHEN** a refresh from 1 March 2024 delivers booked transactions only from 6 to 12 March 2024, among them -3,20 € to "Café Beispiel" on 6 March 2024
- **THEN** "Visa" shows both transactions of -3,20 €

#### Scenario: Two stored bookings fit

- **GIVEN** "Visa" has two booked transactions of -19,90 € to "Streaming Beispiel", on 7 and on 8 March 2024
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them one of -19,90 € to "Streaming Beispiel" on 10 March 2024 and none on 7 or 8 March 2024
- **THEN** "Visa" shows all three transactions

#### Scenario: Two delivered bookings fit

- **GIVEN** "Visa" has the booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -19,90 € to "Streaming Beispiel" on 9 and on 10 March 2024 and none on 8 March 2024
- **THEN** "Visa" shows all three transactions

#### Scenario: Two equal bookings on one day

- **GIVEN** "Visa" has two booked transactions of -3,20 € to "Café Beispiel" on 8 March 2024, one with the comment "with Max" and one with the comment "with Erika"
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -3,20 € to "Café Beispiel" on 8 March 2024 and on 10 March 2024
- **THEN** "Visa" shows both transactions of 8 March 2024 with their comments, and a new transaction on 10 March 2024

#### Scenario: Bookings with other names on one day

- **GIVEN** "Visa" has two booked transactions of -3,20 € with the purpose "Kartenzahlung" on 8 March 2024, one to "Café Beispiel" and one to "Kino Beispiel", and one of -3,20 € to "Café Beispiel" on 9 March 2024
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -3,20 € to "Café Beispiel" with the purpose "Kartenzahlung" on 8 March 2024 and on 10 March 2024
- **THEN** "Visa" shows the three stored transactions on their days and a new transaction on 10 March 2024

#### Scenario: Two delivered bookings with references

- **GIVEN** "Visa" has a booked transaction of -3,20 € to "Café Beispiel" on 8 March 2024 without a reference, and one on 9 March 2024 with the end-to-end reference "A"
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them two of -3,20 € to "Café Beispiel" on 8 March 2024, with the end-to-end references "A" and "B"
- **THEN** "Visa" shows the two stored transactions on their days and a new transaction on 8 March 2024 with the reference "B"

#### Scenario: Any order of the transactions

- **GIVEN** the stored transactions and the refresh of any scenario of this requirement
- **WHEN** the app holds the stored transactions in another order, or the bank delivers the transactions in another order
- **THEN** "Visa" shows the same transactions with the same fields

#### Scenario: Different references

- **GIVEN** "Visa" has the booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024 with the end-to-end reference "ABO-2024-03"
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -19,90 € to "Streaming Beispiel" on 10 March 2024 with the end-to-end reference "ABO-2024-04", and none on 8 March 2024
- **THEN** "Visa" shows both transactions

#### Scenario: Split booking moved

- **GIVEN** "Visa" has a booked transaction of -80,00 € to "Supermarkt Beispiel" on 8 March 2024 with the category "Groceries", split into two parts
- **AND** a rule assigns the category "Drinks" to the purpose "SUPERMARKT SAGT DANKE"
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -80,00 € to "Supermarkt Beispiel" on 10 March 2024 with the purpose "SUPERMARKT SAGT DANKE", and none on 8 March 2024
- **THEN** "Visa" shows the split transaction on 10 March 2024 with its two parts and the category "Groceries"

#### Scenario: Giro account of DKB

- **GIVEN** the DKB giro account "Giro" has the booked transaction of -19,90 € to "Streaming Beispiel" on 8 March 2024
- **WHEN** a refresh from 5 March 2024 delivers booked transactions from 5 to 25 March 2024, among them -19,90 € to "Streaming Beispiel" on 10 March 2024 and none on 8 March 2024
- **THEN** "Giro" shows both transactions

### Requirement: Replace a pending transaction from before the refresh by its booking

The app SHALL replace a fetched pending transaction whose day a refresh does not cover by a new booked transaction of any later day, when both have the same amount, currency, and end-to-end reference, no other counterparty, and no other stored, deleted, or delivered transaction of the account has that reference. The booked transaction takes over the comment, the checkmark, the split, and a category that the user assigned by hand. An empty reference and "NOTPROVIDED" are no reference.

#### Scenario: Booking 39 days later with the same reference

- **GIVEN** a pending transaction of -500,00 € to "Hotel Beispiel" from 13.11.2026 with the end-to-end reference "RES-4711" and the comment "Trip"
- **WHEN** a refresh on 23.12.2026 covers the days from 23.11.2026 on and delivers a booked transaction of -500,00 € to "Hotel Beispiel" from 22.12.2026 with the reference "RES-4711"
- **THEN** the list shows one booked transaction of -500,00 € from 22.12.2026 with the comment "Trip"

### Requirement: Mark a possible booking of a pending transaction from before the refresh

The app SHALL keep a fetched pending transaction whose day a refresh does not cover, and mark it for review together with each new booked transaction of a later day that has the same amount and currency and no other counterparty, when the app replaced neither of them. A transaction without a counterparty fits every counterparty. A pending transaction that is already marked for review marks no other transaction.

#### Scenario: Booking 39 days later without a reference

- **GIVEN** "Giro" has an initial balance of 1.000,00 € and one transaction, a pending one of -500,00 € to "Hotel Beispiel" from 13.11.2026 without an end-to-end reference
- **WHEN** a refresh on 23.12.2026 covers the days from 23.11.2026 on and delivers a booked transaction of -500,00 € to "Hotel Beispiel" from 22.12.2026
- **THEN** the list shows both transactions, each marked for review
- **AND** the computed balance of "Giro" is 500,00 €

#### Scenario: Two bookings with the same reference

- **GIVEN** a pending transaction of -500,00 € to "Hotel Beispiel" from 13.11.2026 with the end-to-end reference "RES-4711"
- **WHEN** a refresh on 23.12.2026 covers the days from 23.11.2026 on and delivers two booked transactions of -500,00 € to "Hotel Beispiel" from 01.12.2026 and 22.12.2026 with the reference "RES-4711"
- **THEN** the list shows the three transactions, each marked for review

#### Scenario: Reference of a deleted booking

- **GIVEN** the user deleted a booked transaction of -800,00 € to "Hausverwaltung Beispiel" from 01.10.2026 with the end-to-end reference "MIETE"
- **AND** a pending transaction of -800,00 € to "Hausverwaltung Beispiel" from 02.11.2026 with the reference "MIETE"
- **WHEN** a refresh on 23.12.2026 covers the days from 23.11.2026 on and delivers a booked transaction of -800,00 € to "Hausverwaltung Beispiel" from 01.12.2026 with the reference "MIETE"
- **THEN** the list shows the pending and the booked transaction, each marked for review

#### Scenario: Rent of the next months

- **GIVEN** a pending transaction of -800,00 € to "Hausverwaltung Beispiel" from 02.11.2026 with the end-to-end reference "MIETE-11", which the bank dropped
- **WHEN** a refresh on 23.12.2026 covers the days from 23.11.2026 on and delivers a booked transaction of -800,00 € to "Hausverwaltung Beispiel" from 01.12.2026 with the reference "MIETE-12"
- **THEN** the list shows both transactions, each marked for review, and only the one from 01.12.2026 counts in the balance
- **AND** a booked transaction of -800,00 € from 04.01.2027 with the reference "MIETE-01" in a later refresh has no mark for review

#### Scenario: Pending transaction on a day of the refresh

- **GIVEN** a pending transaction of -500,00 € to "Hotel Beispiel" from 13.11.2026
- **WHEN** a refresh on 23.12.2026 covers the days from 01.11.2026 on and delivers only a booked transaction of -500,00 € to "Hotel Beispiel" from 22.12.2026
- **THEN** the pending transaction is gone from the list, and the booked transaction has no mark for review

### Requirement: Keep the day of a pending transaction without a date

The app SHALL keep the date of a pending transaction from the first refresh that delivered it, when the bank sends it again without a date.

#### Scenario: Next refreshes

- **GIVEN** the bank sends a pending transaction of -500,00 € to "Hotel Beispiel" without a date, the refresh on 10.11.2026 stored it, and it has the comment "Trip"
- **WHEN** the refreshes on 11.11.2026 and on 30.11.2026 deliver it again without a date
- **THEN** the list shows one pending transaction of -500,00 € with the date 10.11.2026 and the comment "Trip"

#### Scenario: Another payment to the same counterparty

- **GIVEN** the refresh on 01.11.2026 stored a pending transaction of -3,20 € to "Café Beispiel" with the purpose "Kartenzahlung 1", without a date of the bank, and it has the comment "with Max"
- **WHEN** the refresh on 28.11.2026 delivers its booking from 03.11.2026 and a pending transaction of -3,20 € to "Café Beispiel" with the purpose "Kartenzahlung 2" without a date
- **THEN** the booked transaction has the comment "with Max"
- **AND** the pending transaction has the date 28.11.2026 and no comment

#### Scenario: Booking after a pending transaction without a date

- **GIVEN** the refresh on 10.11.2026 stored a pending transaction of -500,00 € to "Hotel Beispiel" without a date of the bank, and it has the comment "Trip"
- **WHEN** the refresh on 15.11.2026 delivers a booked transaction of -500,00 € to "Hotel Beispiel" from 14.11.2026 and no pending one
- **THEN** the list shows one transaction of -500,00 €, booked on 14.11.2026, with the comment "Trip"

#### Scenario: Two equal pending transactions without a date

- **GIVEN** the refresh on 10.11.2026 delivered two pending transactions of -3,20 € to "Café Beispiel" without a date
- **WHEN** the refresh on 11.11.2026 delivers both again without a date
- **THEN** the list shows two pending transactions of -3,20 € with the date 10.11.2026

### Requirement: Do not guess between several pending transactions

The app SHALL keep all rows and mark them for review when more than one pending transaction matches a booked transaction, and it SHALL not move a comment or a category in that case.

#### Scenario: Two pending coffees, one booked

- **GIVEN** two pending transactions of -3,20 € to "Café Beispiel", one with the comment "with Max"
- **WHEN** the bank delivers one booked transaction of -3,20 € to "Café Beispiel"
- **THEN** the list shows the booked transaction and both pending transactions
- **AND** the three rows are marked for review

### Requirement: Pending transactions marked for review do not count

The app SHALL leave each pending transaction that is marked for review out of every balance, chart, and sum, while the list still shows it with its mark. Every booked transaction counts, also one that is marked for review. The review of a pending transaction ends when the user deletes that row, when a refresh or an imported file books it, or when a refresh no longer delivers it after the user checked it.

#### Scenario: Balance with two pending coffees and one booked

- **GIVEN** the account "Giro" with an initial balance of 500,00 € and two pending transactions of -3,20 € to "Café Beispiel" on 12.11.2026, and no other transaction
- **WHEN** the bank delivers one booked transaction of -3,20 € to "Café Beispiel" on 13.11.2026 and the app marks the three rows for review
- **THEN** the bar of 13.11.2026 in the balance chart of "Giro" shows 496,80 €, not 490,40 €
- **AND** the status line reads "3 Transactions" and the sum -3,20 €
- **AND** the list shows both pending transactions with the mark for review

#### Scenario: Balance with one pending coffee and two booked

- **GIVEN** the account "Giro" with an initial balance of 500,00 € and one pending transaction of -3,20 € to "Café Beispiel" on 12.11.2026, and no other transaction
- **WHEN** the bank delivers two booked transactions of -3,20 € to "Café Beispiel" on 13.11.2026 and the app marks the three rows for review
- **THEN** the bar of 13.11.2026 in the balance chart of "Giro" shows 493,60 €
- **AND** the status line reads "3 Transactions" and the sum -6,40 €

#### Scenario: The user checks the booked transaction

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked"
- **WHEN** the user checks the booked transaction
- **THEN** the booked transaction has no mark for review
- **AND** the bar of 13.11.2026 in the balance chart of "Giro" still shows 496,80 €

#### Scenario: The user deletes one pending transaction

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked"
- **WHEN** the user deletes one of the pending transactions
- **THEN** the other pending transaction keeps its mark for review
- **AND** the bar of 13.11.2026 in the balance chart of "Giro" still shows 496,80 €

#### Scenario: The user deletes both pending transactions

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked"
- **WHEN** the user deletes both pending transactions
- **THEN** the bar of 13.11.2026 in the balance chart of "Giro" still shows 496,80 €
- **AND** the list of "Giro" shows only the booked transaction

#### Scenario: A refresh books the pending transaction under review

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked", and the user deleted one of the pending transactions
- **WHEN** the refresh of 14.11.2026 delivers the booked transaction of 13.11.2026 and a second booked transaction of -3,20 € to "Café Beispiel" on 14.11.2026
- **THEN** the pending transaction becomes the booked transaction of 14.11.2026 and has no mark for review
- **AND** the bar of 14.11.2026 in the balance chart of "Giro" shows 493,60 €

### Requirement: Checking keeps the review of a pending transaction

The app SHALL clear only the new mark and keep the mark for review when the user checks a pending transaction that is marked for review, with its checkbox or with "Mark All Transactions as Checked". Checking a booked transaction clears both marks.

#### Scenario: Mark all as checked during a review

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked", each with the new mark
- **WHEN** the user chooses "Mark All Transactions as Checked" in "Giro"
- **THEN** no row has the new mark, and the booked transaction has no mark for review
- **AND** both pending transactions keep the mark for review
- **AND** the bar of 13.11.2026 in the balance chart of "Giro" still shows 496,80 €
- **AND** the next successful refresh that delivers neither pending transaction removes both, and the computed balance of "Giro" stays 496,80 €

#### Scenario: Check one pending transaction

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked"
- **WHEN** the user checks one of the pending transactions
- **THEN** that row has a checkmark and keeps the mark for review
- **AND** the bar of 13.11.2026 in the balance chart of "Giro" still shows 496,80 €

### Requirement: Remove a pending transaction that the bank dropped

The app SHALL remove a pending transaction when a successful refresh of its account no longer delivers it and no booked transaction replaced it. A pending transaction that is marked for review stays until the first such refresh after the user checked it. When a refresh marks a pending transaction for review, the app clears its checkmark, so only a check after the mark lets a later refresh remove the row. A future pending transaction from a file follows `add-file-import`.

#### Scenario: Hotel deposit released

- **GIVEN** a pending transaction of -200,00 € for a hotel deposit
- **WHEN** the next successful refresh delivers neither this pending transaction nor a booked one for it
- **THEN** the pending transaction is gone from the list

#### Scenario: Refresh failed

- **GIVEN** the same pending transaction
- **WHEN** the refresh of the account fails
- **THEN** the pending transaction stays in the list

#### Scenario: Pending transactions under review

- **GIVEN** the three rows of the scenario "Balance with two pending coffees and one booked"
- **WHEN** the next successful refresh delivers the booked transaction and neither pending transaction
- **THEN** both pending transactions stay in the list with the mark for review
- **AND** the bar of 13.11.2026 in the balance chart of "Giro" still shows 496,80 €

#### Scenario: A checked pending coffee that the bank no longer delivers

- **GIVEN** the account "Giro" with an initial balance of 500,00 € and two pending transactions of -3,20 € to "Café Beispiel" on 12.11.2026, and the computed balance of "Giro" is 493,60 €
- **WHEN** the refresh of 13.11.2026 delivers one booked transaction of -3,20 € to "Café Beispiel" and neither pending transaction
- **THEN** the three rows are marked for review, and the computed balance of "Giro" is 496,80 €
- **AND** after the user deletes one pending transaction, the computed balance of "Giro" is 496,80 €
- **AND** after the user checks the other pending transaction, it keeps the mark for review, and the computed balance of "Giro" is 496,80 €
- **AND** after the refresh of 14.11.2026 delivers the booked transaction and no pending transaction, the list of "Giro" shows only the booked transaction, and the computed balance of "Giro" is 496,80 €

#### Scenario: A refresh marks a checked pending transaction for review

- **GIVEN** the account "Giro" with an initial balance of 500,00 € and one pending transaction of -3,20 € to "Café Beispiel" on 12.11.2026 that the user checked
- **WHEN** the refresh of 13.11.2026 delivers two booked transactions of -3,20 € to "Café Beispiel" and no pending transaction
- **THEN** the pending transaction is marked for review and has no checkmark, and the computed balance of "Giro" is 493,60 €
- **AND** the refresh of 14.11.2026, which delivers the two booked transactions and no pending transaction, keeps the pending transaction in the list

### Requirement: Ask from the oldest pending transaction that a refresh can remove

The app SHALL ask the source in a normal refresh from the day that the source sent for the oldest pending transaction that the refresh can remove, when it is earlier than the 14 days of overlap, and from no more than 90 days before the last successful refresh. A pending transaction under review without a checkmark does not count, because a refresh keeps it.

#### Scenario: Hold that stays pending for more than 90 days

- **GIVEN** the last successful refresh of the account "Kreditkarte" of an extension was on 22.11.2026, and "Kreditkarte" has a pending hold of -400,00 € on 03.07.2026
- **WHEN** a refresh runs and its answer no longer delivers the hold
- **THEN** the app asked the extension for the transactions from 24.08.2026 on
- **AND** the hold stays in the list
- **AND** after "Refresh Account (enforced)", whose answer no longer delivers the hold, the hold is gone

#### Scenario: Pending transaction whose day the user moved

- **GIVEN** the last successful refresh of "Giro" was on 22.11.2026, and "Giro" has a pending transaction of -500,00 € that the bank sent for 01.11.2026 and that the user moved to 10.11.2026
- **WHEN** a refresh runs
- **THEN** the app asks for the transactions from 01.11.2026 on

#### Scenario: Pending transaction under review without a checkmark

- **GIVEN** the last successful refresh of "Giro" was on 22.11.2026, and "Giro" has a pending transaction of -3,20 € on 01.11.2026 that is marked for review and has no checkmark
- **WHEN** a refresh runs
- **THEN** the app asks for the transactions from 08.11.2026 on

#### Scenario: Checked pending transaction under review

- **GIVEN** the pending transaction of the scenario "Pending transaction under review without a checkmark", which the user checked
- **WHEN** a refresh runs
- **THEN** the app asks for the transactions from 01.11.2026 on

### Requirement: Deleted transactions stay deleted

The app SHALL not add a transaction again that the user deleted, when a later refresh delivers it again.

#### Scenario: Deleted duplicate

- **GIVEN** the user deleted a transaction of -12,00 € from "Giro"
- **WHEN** the next refresh delivers that transaction again
- **THEN** the transaction does not return to the list

#### Scenario: Enforced refresh

- **WHEN** the user runs "Refresh Account (enforced)" after deleting the transaction
- **THEN** the transaction does not return to the list

#### Scenario: Deleted transaction whose purpose is its booking text

- **GIVEN** the user deleted an imported transaction of -300,00 € with the booking text "Sammelauftrag" and no purpose, counterparty, or end-to-end reference
- **WHEN** the bank delivers that transaction with "Sammelauftrag" as the booking text and as the purpose
- **THEN** the transaction does not return to the list

#### Scenario: Another booking on the day of a deleted transaction

- **GIVEN** the user deleted an imported transaction of -5,00 € on 4 November 2026 with the name "Shop A" and no purpose, IBAN, or end-to-end reference
- **WHEN** the bank delivers a transaction of -5,00 € on 4 November 2026 with "Entgelt" as the booking text and as the purpose
- **THEN** the app adds the transaction

#### Scenario: Deleted transaction whose booking text has SEPA tags

- **GIVEN** a refresh and then a file brought a transaction of -300,00 € on 4 November 2026 with the booking text "EREF+RE-2026-7 SVWZ+Miete November", and the user deleted it
- **WHEN** the bank delivers that transaction again with the purpose "Miete November" and the end-to-end reference "RE-2026-7"
- **THEN** the transaction does not return to the list

#### Scenario: Deleted transaction without a purpose

- **GIVEN** a file and then a refresh brought a transaction of -300,00 € on 4 November 2026 with the booking text "Entgelt" and no purpose, counterparty, or end-to-end reference in the file, and the user deleted it
- **WHEN** the bank delivers a transaction of -300,00 € on 4 November 2026 with the booking text "SVWZ+Miete November" and the purpose "Miete November"
- **THEN** the app adds the transaction

#### Scenario: Deleted transaction with a purpose and without a reference

- **GIVEN** the user deleted a transaction of -300,00 € on 4 November 2026 with the booking text "MREF+A SVWZ+Miete November", the purpose "Miete November", and no end-to-end reference, which a refresh had delivered
- **WHEN** the user imports a file with a transaction of -300,00 € on 4 November 2026 with the booking text "MREF+B SVWZ+Miete November" and no purpose
- **THEN** the app adds the transaction

#### Scenario: Deleted transaction with a reference and without a purpose

- **GIVEN** the user deleted an imported transaction of -300,00 € on 4 November 2026 with the IBAN DE02120300000000202051, no purpose, and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers two transactions of -300,00 € on 4 November 2026 with the same IBAN, one with "RE-2026-7" and one with "RE-2026-8" as the purpose and as the end-to-end reference
- **THEN** the app adds only the transaction with "RE-2026-8"

### Requirement: Compare a deleted transaction with the same reference

The app SHALL let a deleted transaction with an end-to-end reference and no purpose of its own keep out a transaction with the same reference only when both have the same IBAN, when the names agree, or when all fields that the app keeps of the deleted one are equal. The app knows the name of a deleted transaction only when a file without an IBAN brought it. Without one of these the transaction appears again.

#### Scenario: Deleted transaction next to another name

- **GIVEN** the user deleted an imported transaction of -300,00 € to "Alpha" on 4 November 2026 with no IBAN, no purpose, and the end-to-end reference "Miete"
- **WHEN** the bank delivers two transactions of -300,00 € on 4 November 2026 without an IBAN, first to "Beta" and then to "Alpha", each with "Miete" as the purpose and as the end-to-end reference
- **THEN** the app adds only the transaction to "Beta"
- **AND** the next refresh with the same transactions adds none

#### Scenario: Deleted transaction whose name the bank cuts

- **GIVEN** the user deleted an imported transaction of -300,00 € to "Stadtwerke Musterstadt Versorgung GmbH" on 4 November 2026 with no IBAN, no purpose, and the end-to-end reference "RE-2026-7"
- **WHEN** the bank delivers a transaction of -300,00 € to "Stadtwerke Musterstadt Vers" on 4 November 2026 with no IBAN and "RE-2026-7" as the purpose and as the end-to-end reference
- **THEN** the app adds no transaction

#### Scenario: Deleted transaction whose name is unknown

- **GIVEN** the user deleted a transaction of -300,00 € to "Alpha" on 4 November 2026 that only the bank delivered, with no IBAN and with "Miete" as the purpose and as the end-to-end reference
- **WHEN** a file brings a transaction of -300,00 € to "Alpha" on 4 November 2026 with no IBAN, no purpose, and the end-to-end reference "Miete"
- **THEN** the app adds the transaction

### Requirement: Mark new transactions

The app SHALL mark each transaction that a refresh added as new and show the number of new transactions on the sidebar row of the account. A transaction counts as seen, and leaves that number, when the user opens the view of its account or chooses "Mark All Transactions as Checked". A transaction that a refresh adds while the view of its account is open stays in that number until the user leaves the view, closes the main window, locks the app, or quits it, and then counts as seen.

#### Scenario: Three new transactions

- **WHEN** a refresh adds three transactions to "Giro" while another view is selected
- **THEN** the row of "Giro" shows the count 3
- **AND** the count disappears after the user selects "Giro"

#### Scenario: Refresh while the account is open

- **GIVEN** the user looks at "Giro"
- **WHEN** a refresh adds one transaction to "Giro"
- **THEN** the row of "Giro" shows the count 1 while "Giro" stays open
- **AND** the count disappears when the user selects "Savings"
- **AND** the transaction is not new when the user returns to "Giro"

#### Scenario: Close the main window during the visit

- **GIVEN** the user looks at "Giro", and a refresh added one transaction to "Giro"
- **WHEN** the user closes the main window
- **THEN** the transaction counts as seen
- **AND** the row of "Giro" shows no count when the user opens the main window again

#### Scenario: Lock during the visit

- **GIVEN** the user looks at "Giro", and an automatic refresh added one transaction to "Giro"
- **WHEN** the app locks after 5 minutes without activity
- **THEN** the row of "Giro" shows no count after the unlock
- **AND** the transaction is not new

### Requirement: Update the balance at every refresh

The app SHALL store the balance and its date at every successful refresh of an account, also when the refresh brought no new transaction.

#### Scenario: No new transaction

- **WHEN** a refresh of "Savings" delivers the balance 5.012,40 € and no new transaction
- **THEN** "Savings" shows 5.012,40 € with the date of that balance

### Requirement: Behavior without an Internet connection

The app SHALL say that there is no Internet connection when the user starts a refresh while the Mac is offline. An automatic refresh that finds no connection contacts nothing, shows no error, and runs again when the connection is back.

#### Scenario: Manual refresh offline

- **WHEN** the user presses ⌘R without an Internet connection
- **THEN** the app says that there is no Internet connection
- **AND** the accounts keep their last state without an error

#### Scenario: Automatic refresh offline

- **GIVEN** the Mac is offline when an account becomes due
- **WHEN** the connection returns
- **THEN** the app refreshes the account
