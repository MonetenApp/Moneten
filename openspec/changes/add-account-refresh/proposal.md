# Proposal: Refresh accounts by hand and automatically without duplicates

## Why

The value of the app is a transaction list that is current and correct. The user wants new transactions to arrive without work, and must be able to trust that a transaction is in the list once, that nothing disappears, and that a problem at one bank does not block the others. Banks give no stable identity for a transaction, so the app has to decide which rows are the same.

## What Changes

- "Refresh All Accounts", a refresh of one account or one group, and "Cancel Refresh".
- An automatic refresh with the setting "Automatically refresh accounts" and an interval for each account.
- No automatic refresh while the app is locked or the Mac is in Power Nap. An automatic refresh never asks the user for anything.
- The accounts of one login are refreshed in one session.
- Each account shows the time of its last refresh or an error with the message of the bank.
- Fetched transactions are kept for good. A transaction that arrives again is not stored twice. A pending transaction is replaced by its booked version and keeps what the user added.
- New transactions are marked until the user has seen them.

## Capabilities

### New Capabilities

- `account-refresh`: when and how the app fetches new data, how it reports the result for each account, and how it merges fetched transactions into the stored history.

### Modified Capabilities

None.

## Impact

- Milestone: v0.1
- Issues: #6, #7, #40
- Modules: `Domain` owns the sync states, the identity of a transaction, and the merge of pending and booked rows. `Storage` keeps the history. `App` owns the commands, the schedule, the sidebar states, and the error popover. Every connector reports through the same states.
- Depends on the changes `add-fints-banking`, `add-web-banking-extensions`, `add-login-credentials`, `add-tan-handling`, and `add-app-lock`.
- The changes `add-notifications-and-menu-bar` and `add-categorization-rules` act on the result of a refresh.
- Decisions: none apply. [Architecture](../../../docs/architecture.md) describes the state machine and the identity of a transaction.

## Reference behavior

### Observed in MoneyMoney 2.5.3

- The File menu has "Refresh All Accounts" (⌘R) and "Cancel Refresh". The Account menu and the context menus have "Refresh Account" and "Refresh Accounts" (⇧⌘R). A button under the sidebar refreshes all accounts, and a single account shows a refresh button next to the date of its last refresh. See [analysis](../../../docs/research/moneymoney-analysis.md#main-window-u).
- The settings have "Automatically refresh accounts". The account settings have "Refresh" with "every two hours", "four times a day", "once a day", "once a week", "only manually", and "never". See [analysis](../../../docs/research/moneymoney-analysis.md#account-settings-u-s).
- "never" also excludes an account from the manual refresh (version history 2.3.21).
- No account is refreshed in the background while the app is locked (version history 2.4.49) or during a Power Nap (2.3.25), so that no two-factor authentication starts unattended.
- An account that needs an authorization shows an error that tells the user to run "Refresh Account" to perform it. An account with a failed refresh shows its error text in the sidebar in place of the balance (running app, strings).
- An error popover shows "The last refresh was aborted with the following error", the message, the date and time of the event, and a notice of the bank when there is one (strings, version history 2.1.1).
- Strings show "Canceled because of previous FinTS/HBCI server error." for accounts that follow a failed one in the same session.
- Accounts of the same bank are combined into one session to keep the number of logins and TAN entries low (https://moneymoney.app/sca/).
- All fetched transactions are stored for good on the Mac (https://moneymoney.app/help/).
- The app detects duplicates when it fetches transactions (version history 2.0.21 and later entries). Two identical transactions on the same day are both loaded (beta notes 2.5.4).
- After a payment the app starts a refresh of the account (version history 2.4.8).
- Notifications count new transactions, for example "3 new transactions" (strings).

### Decided for Moneten

- "Automatically refresh accounts" is on for a new installation, and a new account starts with "four times a day". The defaults of MoneyMoney were inferred from one installation.
- "four times a day" is the shortest interval, and the app does not offer the "every two hours" of MoneyMoney. The rules of PSD2 limit an access without the user to four a day, and a bank can block a client that asks more often. An account of an earlier version with "every two hours" gets "four times a day". The commands of the user have no limit (#690).
- The limit of four a day holds for each bank access and not for each account, because the rule of the bank is about the login: at least six hours lie between two automatic refreshes of one access. A second login that belongs to the same refresh counts with it: the one after an unlock, and a second dialog that the bank needs, such as comdirect. An account that becomes due in between waits for the next refresh, which fetches every due account of the access. An access of an extension keeps the limit for each account, because the rule is about payment accounts at a bank and an extension also reads other services (#693).
- The app also runs the automatic refresh after launch and after the Mac wakes, for accounts that are due. This was not observed.
- A transaction is identified by the ID of the source when there is one. Otherwise it is identified by account, booking date, amount, currency, counterparty account, end-to-end reference, and the purpose without regard to case and spacing. MoneyMoney's rule is not public.
- A pending transaction is replaced by a booked one only when exactly one pending transaction fits. When several fit, the app keeps all rows and marks them for review. This follows issue #7.
- While rows are marked for review, every booked transaction counts and each pending transaction with the mark counts in no balance, chart, or sum. The list still shows them with the mark. Two pending coffees of -3,20 € and one booked coffee of -3,20 € then move the balance by -3,20 € and not by -9,60 €. Checking a pending transaction clears only its new mark, also with "Mark All Transactions as Checked", and its mark for review stays until the user deletes it, a refresh books it, or a refresh no longer delivers it after the user checked it. So a review never counts one payment twice, and a routine "Mark All Transactions as Checked" cannot bring the double count back.
- A booked transaction of a DKB credit card that the bank moved by at most seven days, in either direction, stays one transaction, as in MoneyMoney. MoneyMoney also pairs two such rows by the amount alone and takes the first that fits, and it also looks at stored rows up to five days before the days that the answer covers. The app pairs them only when the counterparty agrees, as for a pending transaction and its booked version, only when no other row fits either of the two, directly or through a third one, and only inside the days that the answer holds, so it never merges two different payments of the same amount, and the order of the rows never decides a move (#232).
- A pending transaction that the bank no longer reports and that has no booked version is removed. A pending transaction marked for review is removed this way only after the user checked it, and a refresh that marks it clears its checkmark. Otherwise a leftover pending transaction would stay forever and start a new review at each later booking of the same amount. This was not observed.
- A transaction that the user deleted does not come back at a later refresh. This was not observed.
- A transaction counts as seen when the user opens the view of its account, or marks all transactions as checked. MoneyMoney's rule was not observed.
- Without an Internet connection the automatic refresh does nothing and shows no error. This was not observed.
- The automatic refresh checks once a minute which accounts are due. MoneyMoney's timing was not observed.
- After a failed refresh the automatic refresh tries the account again when its interval passed since the failure, not at every check, so a bank that does not answer is not asked every minute. The spec counts the interval from the last successful refresh, and MoneyMoney's rule after a failure was not observed.
- An account whose last refresh needs the user stays out of the automatic refresh until a refresh command ends without that error. This covers a needed PIN, TAN, or login, a rejected PIN or login, and a blocked access. The account shows the text that asks for "Refresh Account", as in MoneyMoney. Whether MoneyMoney tries such an account again by itself was not observed.
- The app treats Power Nap as a sleeping display: no automatic refresh starts while the display sleeps. A locked screen with the display on does not stop the automatic refresh. This was not observed.
- An automatic refresh shows no alert, also for an access that has no connector. When it cannot save its result or remove a rejected PIN, the status line shows the problem, and a click opens it. Not observed.
- A manual refresh of an access that an automatic refresh already fetches makes that refresh ask the user: its next request shows the dialog, a refresh that waits for its turn asks when it starts, and one that already failed for want of the user runs again. Not observed.
- An automatic refresh that waits for its turn is dropped when its turn comes while the app is locked, the display sleeps, the Mac is offline, or the setting is off. Its accounts stay due. Not observed.
- Cancel in the PIN sheet or the dialog "Two-Factor Authentication" counts like "Cancel Refresh", so the automatic refresh does not log in again a minute later. Not observed.
- After "Cancel Refresh" the automatic refresh starts the canceled accounts again only when their interval passed since the cancel. A cancel counts also after a restart. The lock does not count as a cancel: the unlock continues an automatic refresh that the lock stopped, with the accounts that were not complete. This was not observed.
