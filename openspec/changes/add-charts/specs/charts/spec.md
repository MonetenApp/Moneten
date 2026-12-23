# Spec Delta

## Purpose

Charts show the history of a balance and the split of money among categories. This capability defines the three view modes, the balance bar chart and its calibration, the bar chart of a category, and the pie chart.

## ADDED Requirements

### Requirement: Three view modes

The app SHALL offer the view modes "List", "Bar Chart", and "Pie Chart" in the View menu with the shortcuts ⌘1, ⌘2, and ⌘3, and as a switch in the toolbar. "Bar Chart" and "Pie Chart" show the chart above the list. The View menu marks the active mode.

#### Scenario: Switch to the bar chart

- **GIVEN** the account "Giro" in the mode "List"
- **WHEN** the user presses ⌘2
- **THEN** a bar chart appears above the list, and "Bar Chart" has a checkmark in the View menu

#### Scenario: View without charts

- **WHEN** the user selects a view that has no charts, for example "Outbox"
- **THEN** the three modes are disabled in the View menu and in the toolbar

### Requirement: The view mode is remembered

The app SHALL remember the last view mode for account views and for category views separately, also after a restart.

#### Scenario: Back to an account

- **GIVEN** the user chose "Bar Chart" in an account and "Pie Chart" in a category
- **WHEN** the user selects another account
- **THEN** that account shows the bar chart

### Requirement: Balance bar chart of an account

The app SHALL draw the balance of an account over time as a bar chart, with one bar for each day and the oldest day on the left. A negative balance is drawn below the zero line.

#### Scenario: One month

- **GIVEN** the account "Giro" and the period October 2026
- **WHEN** the user chooses "Bar Chart"
- **THEN** the chart shows 31 bars, one for the balance at the end of each day

#### Scenario: Overdrawn days

- **GIVEN** the balance was -120,00 € from 27.10.2026 to 29.10.2026
- **WHEN** the user looks at the chart
- **THEN** the bars of these three days point down from the zero line

### Requirement: Look of the balance chart

The app SHALL draw the balance chart with every bar 4 points wide with a gap of 2 points, gray on the gray band behind the title with a contrast of at least 3:1 against the band in the light and the dark appearance, and red below zero, over a dashed line at zero. A thin line and the name of the month, such as "Oct 26", mark the first day of each month; in the monthly average the year marks January. The chart has no amount axis.

#### Scenario: Bars in the light appearance

- **GIVEN** the light appearance and the daily balance chart of "Giro"
- **WHEN** the user looks at the chart
- **THEN** the bars above zero are gray with at least 3:1 against the band

#### Scenario: Month lines

- **GIVEN** the daily balance chart of "Giro" from September to November 2026
- **WHEN** the user looks at the chart
- **THEN** lines with "Oct 26" and "Nov 26" mark the first of October and of November

### Requirement: Readable text on the band

The app SHALL write the text on the gray band behind the title and the chart with a contrast of at least 4.5:1 in the light and the dark appearance, also with "Increase contrast". In the light appearance the text is dark gray, and negative amounts use a darker red.

#### Scenario: Header in the light appearance

- **GIVEN** the light appearance and the account "Giro" with a balance of -120,00 €
- **WHEN** the user looks at the header
- **THEN** the title is dark on the light gray band and the balance is a dark red, each with at least 4.5:1

### Requirement: Balances are computed from the transactions

The app SHALL compute the balance of an account on a day as its initial balance plus its transactions in its currency up to the end of that day, pending ones included except one marked for review, as the requirement "Pending transactions count" states. The bank balance enters only through the initial balance. A portfolio is the exception: its balance on a day is its last recorded value on or before that day, as the capability `securities-accounts` defines, and nothing before its first record.

#### Scenario: Computed balance

- **GIVEN** an initial balance of 1.000,00 €, a transaction of -200,00 € on 01.10.2026, and a transaction of 50,00 € on 03.10.2026
- **WHEN** the app computes the balances
- **THEN** the balance is 800,00 € on 01.10.2026 and on 02.10.2026, and 850,00 € on 03.10.2026

#### Scenario: Pending transaction

- **GIVEN** an initial balance of 1.000,00 € and a pending transaction of -30,00 € today
- **WHEN** the app computes the balance of today
- **THEN** the balance of today is 970,00 €

#### Scenario: Transaction in another currency

- **GIVEN** an account in euros with an initial balance of 1.000,00 € and a transaction of -10,00 USD today
- **WHEN** the app computes the balance of today
- **THEN** the balance of today is 1.000,00 €

### Requirement: Pending transactions count

The app SHALL count a pending transaction like a booked one in every computed balance, chart, and sum of an account or a category, from the moment the app stores it. A pending transaction marked for review counts in none of them, as the capability `account-refresh` states. A booked transaction counts also when it is marked for review. A booked version counts in place of its pending one, on its own booking date. A pending transaction that the bank drops no longer counts.

#### Scenario: Pending transaction in the charts

- **GIVEN** the account "Giro" with an initial balance of 1.000,00 € and a pending transaction of -30,00 € in "Groceries" on 12.11.2026, and no other transaction
- **WHEN** the user opens the bar chart and then the pie chart of "Giro" on 12.11.2026
- **THEN** the bar of 12.11.2026 shows 970,00 €
- **AND** the pie of withdrawals shows "Groceries" with 30,00 €

#### Scenario: The bank books it on the same day

- **GIVEN** a pending transaction of -30,00 € on 12.11.2026 in the account "Giro"
- **WHEN** a refresh replaces it by its booked version of -30,00 € on 12.11.2026
- **THEN** every bar of the balance chart of "Giro" stays the same

#### Scenario: The bank books it two days later

- **GIVEN** the account "Giro" with an initial balance of 1.000,00 € and a pending transaction of -30,00 € on 12.11.2026, and no other transaction
- **WHEN** a refresh replaces it by its booked version of -30,00 € on 14.11.2026
- **THEN** the bars of 12.11.2026 and 13.11.2026 rise from 970,00 € to 1.000,00 €
- **AND** every bar from 14.11.2026 on stays 970,00 €

#### Scenario: Pending transactions marked for review

- **GIVEN** the account "Giro" with an initial balance of 500,00 € and two pending transactions of -3,20 € on 12.11.2026
- **WHEN** the bank delivers one booked transaction of -3,20 € on 13.11.2026 and the app marks the three rows for review
- **THEN** the bar of 12.11.2026 shows 500,00 € and the bar of 13.11.2026 shows 496,80 €

#### Scenario: The bank drops it

- **GIVEN** a pending transaction of -200,00 € on 05.11.2026 for a hotel deposit in the account "Giro"
- **WHEN** a refresh removes it because the bank no longer delivers it
- **THEN** every bar of "Giro" from 05.11.2026 on rises by 200,00 €

### Requirement: Initial balance of a refreshed account

The app SHALL set the initial balance of an account that a bank refreshes to the bank balance, less the booked transactions in the account currency up to the end of the day of that balance, marked for review or not. Pending transactions do not count, because the bank reports its balance without them. The days before the first transaction show the initial balance. A portfolio, an offline account, and a migrated account keep their initial balance, also when a bank access connects them later.

#### Scenario: First refresh

- **GIVEN** the bank reports a balance of 2.500,00 € and delivers booked transactions that add up to 700,00 € and one pending transaction of -30,00 €
- **WHEN** the first refresh of the new account ends
- **THEN** the initial balance is 1.800,00 €
- **AND** the last bar shows 2.470,00 €

#### Scenario: More money out than in

- **GIVEN** the bank reports a balance of 1.200,00 € today and delivers booked transactions of the last 90 days that add up to -1.350,00 €
- **WHEN** the user opens the bar chart of the account with the period "12 Months"
- **THEN** the last bar shows 1.200,00 €
- **AND** every bar before the first transaction shows 2.550,00 €

#### Scenario: Transactions after the day of the balance

- **GIVEN** today is 12.11.2026, and the bank reports a balance of 500,00 € for 10.11.2026 and delivers booked transactions of -200,00 € on 01.11.2026 and of -30,00 € on 12.11.2026
- **WHEN** the refresh ends
- **THEN** the initial balance is 700,00 €, the bar of 10.11.2026 shows 500,00 €, and the bar of 12.11.2026 shows 470,00 €

### Requirement: The initial balance stays

The app SHALL set the initial balance of a refreshed account only once, at the first refresh that brings a bank balance and the full history. A refresh whose transactions failed does not set it. A later refresh changes a derived value only when it passes a manual transaction, and imports and deletions only through a manual transaction. A value that the user enters stays. A difference between the computed balance and the bank balance that appears later is for the calibration to resolve.

#### Scenario: Later refresh with an older transaction

- **GIVEN** an account whose first refresh set an initial balance of 2.550,00 € with a bank balance of 1.200,00 €
- **WHEN** a refresh brings a bank balance of 800,00 € and booked transactions of -400,00 € today and of -70,00 € from before the first refresh
- **THEN** the initial balance stays 2.550,00 € and the last bar shows 730,00 €
- **AND** the app proposes a calibration that fills in 800,00 €

#### Scenario: Refresh whose transactions failed

- **GIVEN** a new account whose first refresh brings a bank balance of 1.200,00 €, and the bank refuses its transactions
- **WHEN** that refresh ends
- **THEN** the initial balance is not set and stays 0,00 €
- **AND** the next refresh, which brings the balance of 1.200,00 € and booked transactions that add up to -1.350,00 €, sets it to 2.550,00 €

#### Scenario: Deleted transaction

- **GIVEN** an account with a bank balance of 1.200,00 € and an initial balance of 2.550,00 €
- **WHEN** the user deletes a transaction of -950,00 €
- **THEN** the initial balance stays 2.550,00 € and the last bar shows 2.150,00 €
- **AND** the app proposes a calibration that fills in 1.200,00 €

#### Scenario: Entered initial balance

- **GIVEN** an account whose first refresh set an initial balance of 2.550,00 €
- **WHEN** the user enters 3.000,00 under "Initial balance" and the next refresh ends
- **THEN** the initial balance is 3.000,00 €

### Requirement: Manual transactions and the initial balance

The app SHALL count manual transactions when it derives the initial balance of a refreshed account. While the initial balance is derived, a manual transaction booked up to the day of the bank balance that the user adds, changes, or deletes, or that a file matches, moves it by the booked amount of that transaction up to that day, before and after the change. A difference that a bank transaction left stays for the calibration. A value that the user enters stays.

#### Scenario: Deposit before the day of the bank balance

- **GIVEN** a fixed term deposit whose first refresh on 01.11.2026 derived the initial balance from the bank balance of 10.000,00 € and no transactions
- **WHEN** the user adds a manual transaction of 4.000,00 € on 01.03.2026
- **THEN** the initial balance is 6.000,00 € and the computed balance on 01.11.2026 is 10.000,00 €

#### Scenario: Manual transaction that a file matched, then deleted

- **GIVEN** a giro account whose first refresh derived the initial balance from the bank balance of 1.000,00 € on 10.10.2026 and no transactions, and a manual transaction of -12,00 € "Kiosk" on 03.10.2026 that a CSV file with -12,00 € "KIOSK" on 03.10.2026 matched
- **WHEN** the user deletes the manual transaction
- **THEN** the initial balance is 1.000,00 € and the computed balance on 10.10.2026 is 1.000,00 €

#### Scenario: A manual change keeps the calibration proposal

- **GIVEN** a giro account whose first refresh derived an initial balance of 1.000,00 € with the bank balance of 1.000,00 € on 10.10.2026, and a later refresh that brought a bank transaction of -7,00 € on 01.09.2026, so the app proposes a calibration of 7,00 €
- **WHEN** the user adds a manual transaction of -12,00 € on 03.10.2026, changes it to -20,00 €, and deletes it
- **THEN** the initial balance is 1.012,00 €, then 1.020,00 €, then 1.000,00 €
- **AND** the app proposes a calibration of 7,00 € after each step

### Requirement: A refresh past a manual transaction sets the initial balance

The app SHALL set an initial balance that a refresh derived to the new bank balance less the booked transactions in the account currency up to the end of its day when a refresh reports a balance whose day passes a manual transaction, whether the bank delivered a booking for it or not. This also takes in a difference that an older bank transaction left. A refresh whose transactions failed keeps the earlier bank balance until one brings them. A value that the user enters stays.

#### Scenario: Bank that reports only a balance

- **GIVEN** a credit card whose first refresh derived an initial balance of 100,00 € with the bank balance of 100,00 € on 01.11.2026, and a manual transaction of -50,00 € on 05.11.2026
- **WHEN** a refresh on 10.11.2026 reports the balance 50,00 € and no transactions
- **THEN** the initial balance stays 100,00 € and the computed balance on 10.11.2026 is 50,00 €

#### Scenario: Derived value and a planned manual transaction

- **GIVEN** a credit card whose first refresh derived an initial balance of 100,00 € with the bank balance of 100,00 € on 01.11.2026, and a manual transaction of -50,00 € on 05.11.2026
- **WHEN** a refresh on 10.11.2026 brings the booking of -50,00 € on 05.11.2026 and the balance 50,00 €
- **THEN** the initial balance is 150,00 € and the computed balance on 10.11.2026 is 50,00 €

#### Scenario: A refresh past a manual transaction takes in an older difference

- **GIVEN** a credit card whose first refresh derived an initial balance of 100,00 € with the bank balance of 100,00 € on 01.11.2026, a bank transaction of -7,00 € on 20.10.2026 that a later refresh brought, so the app proposes a calibration of 7,00 €, and a manual transaction of -50,00 € on 05.11.2026
- **WHEN** a refresh on 10.11.2026 reports the balance 50,00 € and no transactions
- **THEN** the initial balance is 107,00 €, the computed balance on 10.11.2026 is 50,00 €, and the app proposes no calibration

#### Scenario: Refresh whose transactions failed, then a retry

- **GIVEN** a credit card whose first refresh derived an initial balance of 100,00 € with the bank balance of 100,00 € on 01.11.2026, and a manual transaction of -50,00 € on 05.11.2026
- **WHEN** a refresh on 10.11.2026 reports the balance 50,00 € and the bank refuses its transactions
- **THEN** the account keeps the bank balance of 100,00 € on 01.11.2026 and the initial balance of 100,00 €
- **AND** a refresh on 11.11.2026 that brings the booking of -50,00 € on 05.11.2026 and the balance 50,00 € sets the initial balance to 150,00 €, and the computed balance on 11.11.2026 is 50,00 €

#### Scenario: Entered value and a planned manual transaction

- **GIVEN** a credit card with an initial balance of 3.000,00 € that the user entered, a bank balance of 100,00 € on 01.11.2026, and a manual transaction of -50,00 € on 05.11.2026
- **WHEN** a refresh on 10.11.2026 reports the balance 50,00 € and no transactions
- **THEN** the initial balance stays 3.000,00 €

### Requirement: The initial balance follows the bank balance while older transactions may be missing

The app SHALL derive the initial balance of a refreshed account again at each refresh that brings a bank balance, while older transactions of the account may be missing because the user canceled the TAN for them. The computed balance then meets the bank balance. The first refresh that brings the full history of the account sets the initial balance.

#### Scenario: Older transactions after a canceled TAN

- **GIVEN** the first refresh of "Giro" brought a bank balance of 10.000,00 € and the booked transactions of the last 90 days, because the user canceled the TAN for older transactions
- **WHEN** a later refresh brings the full history with older booked transactions that add up to -500,00 € and a bank balance of 10.000,00 €
- **THEN** the initial balance rises by 500,00 €, and the last bar shows 10.000,00 €, not 9.500,00 €
- **AND** a refresh after it brings booked transactions of -70,00 € from before the first refresh and a bank balance of 9.930,00 €, and the initial balance stays

#### Scenario: Export and import before the full history

- **GIVEN** the first refresh of "Giro" brought a bank balance of 10.000,00 € and the booked transactions of the last 90 days, because the user canceled the TAN for older transactions
- **WHEN** the user exports all data, imports the file into an empty database, a normal refresh brings no new transactions, and a later refresh brings the full history with older booked transactions that add up to -500,00 € and a bank balance of 10.000,00 €
- **THEN** the last bar shows 10.000,00 €, not 9.500,00 €

#### Scenario: A failed write keeps the transactions, the initial balance, and the note together

- **GIVEN** older transactions of "Giro" may be missing, and its initial balance follows the bank balance
- **WHEN** a refresh brings the full history, and the app cannot write it to the database
- **THEN** "Giro" keeps its transactions and its initial balance, and the account view still says that older transactions may be missing
- **AND** the next refresh that brings the full history and is written sets the initial balance, and the last bar shows the bank balance

### Requirement: Initial balance of an account from before

The app SHALL set the initial balance once, at the next refresh, for an account that a bank refreshed before the app set initial balances and whose initial balance is 0,00 €. An account with another initial balance keeps it. A user who wants 0,00 € enters it again after that refresh.

#### Scenario: Account from before

- **GIVEN** an account that a bank refreshed before the app set initial balances, with an initial balance of 0,00 €, a bank balance of 1.000,00 €, and booked transactions of -300,00 €
- **WHEN** its next refresh ends with a bank balance of 1.000,00 €
- **THEN** the initial balance is 1.300,00 €, and the refreshes after it do not change it

### Requirement: Daily balance or monthly average balance

The app SHALL let the user switch the balance chart between "Daily balance" and "Monthly average balance" with a column of the segments "D" and "M" at the bottom of the trailing edge of the chart. The category chart has its "M", "Q", and "Y" in the same place. The monthly average is the mean of the daily balances of a calendar month and is drawn as one bar for each month.

#### Scenario: Monthly average

- **GIVEN** an account with a balance of 1.000,00 € on 15 days of April and 2.000,00 € on the other 15 days
- **WHEN** the user switches to "Monthly average balance"
- **THEN** the bar of April shows 1.500,00 €

### Requirement: The balance chart follows the period

The app SHALL draw the balance chart for the time that the period filter selects. With "Show All" the chart starts at the oldest transaction or portfolio record of the view.

#### Scenario: Twelve months

- **WHEN** the user chooses "12 Months" in the "Period" menu
- **THEN** the chart shows the balances of the last 12 months

### Requirement: Long periods scroll

The app SHALL keep the width of every bar and let the user scroll a longer chart sideways with the trackpad. The chart opens at its newest bar on the right. The scale covers all bars of the period, so scrolling does not change it.

#### Scenario: Ten years of daily balances

- **GIVEN** an account with 10 years of history and the period "Show All"
- **WHEN** the user opens the bar chart
- **THEN** the chart shows the last days at the right edge with one bar for each day, and a swipe to the right on the trackpad shows earlier days

### Requirement: Balance chart of an account group

The app SHALL draw the balance chart of an account group as the sum of the balances of its accounts for each day. Accounts in different currencies are not added. The app draws one chart for each currency and shows one of them at a time, first the currency of most accounts, with a picker for the others. The category bars and the pie charts do the same with the transactions of each currency.

#### Scenario: Two euro accounts

- **GIVEN** the group "Private" with "Giro" at 1.000,00 € and "Savings" at 5.000,00 € on 01.10.2026
- **WHEN** the user opens the bar chart of "Private"
- **THEN** the bar of 01.10.2026 shows 6.000,00 €

#### Scenario: A group with a portfolio

- **GIVEN** the group "Private" with "Giro" at 1.000,00 € and the portfolio "Depot" at 20.000,00 €, whose first recorded value is from 01.11.2026
- **WHEN** the user opens the bar chart of "Private"
- **THEN** the title shows 21.000,00 €, and the bars from 01.11.2026 on include the recorded value of "Depot", so the last bar shows 21.000,00 €
- **AND** the bars before 01.11.2026 show "Giro" alone
- **AND** the chart says "Portfolios from 01.11.2026", with the help text that there have been no recordings of portfolio values before that day

#### Scenario: A group with a portfolio without a recorded value

- **GIVEN** the group "Private" with "Giro" at 1.000,00 € and a portfolio without any recorded value whose balance is 20.000,00 €
- **WHEN** the user opens the bar chart of "Private"
- **THEN** the title shows 21.000,00 €, the last bar shows 1.000,00 €, and the chart says "Portfolios not shown: 20.000,00 €"

#### Scenario: Portfolios with and without a recorded value

- **GIVEN** the group "Private" with "Giro", the portfolio "Depot" recorded since 01.11.2026, and a portfolio "Offline" of 5.000,00 € without any recorded value
- **WHEN** the user opens the bar chart of "Private"
- **THEN** the chart says "Portfolios from 01.11.2026 · Portfolios not shown: 5.000,00 €"

#### Scenario: Euro and dollar accounts

- **GIVEN** a group with one account in euros and one in US dollars
- **WHEN** the user opens the bar chart of the group
- **THEN** the chart area shows one chart for euros and one for US dollars

### Requirement: No balance chart without transactions

The app SHALL show a message in place of the balance chart when an account has no transactions. For a group, the message names the first account without transactions, and no chart is drawn.

#### Scenario: Empty account

- **WHEN** the user opens the bar chart of an account without transactions
- **THEN** the chart area says "No transactions; no bar chart."

#### Scenario: Group with one empty account

- **GIVEN** the group "Private" with "Giro" and the fixed term deposit "Festgeld" that has no transactions
- **WHEN** the user opens the bar chart of "Private"
- **THEN** the chart area says that the account "Festgeld" has no transactions and shows no bar chart

### Requirement: Calibrate the computed balance

The app SHALL open a calibration window from "Calibrate" in the account settings. The window explains that balances are computed from the transactions and that gaps or duplicates must be cleaned up first. It asks for the correct balance at the end of today. On confirmation the app changes the initial balance by the difference, so that every computed balance shifts by the same amount.

#### Scenario: Chart is 50 euros too high

- **GIVEN** the computed balance of today is 1.250,00 € and the initial balance is 300,00 €
- **WHEN** the user opens "Calibrate", enters 1.200,00, and confirms
- **THEN** the initial balance is 250,00 € and every bar is 50,00 € lower

#### Scenario: Balance above the limit

- **WHEN** the user opens "Calibrate" and enters 10.000.000.000.000,01
- **THEN** the button to confirm stays disabled and the initial balance stays as it was

#### Scenario: Initial balance beyond the limit

- **GIVEN** the account "Giro" holds two transactions of 10.000.000.000.000,00 €
- **WHEN** the user opens "Calibrate" and enters 0,00
- **THEN** the window says that the initial balance of the account "Giro" is too large
- **AND** the button to confirm stays disabled and the initial balance stays as it was

#### Scenario: Set the initial balance directly

- **WHEN** the user changes "Initial balance" in the account settings from 300,00 to 0,00
- **THEN** every computed balance drops by 300,00 €

### Requirement: Propose a calibration

The app SHALL propose a calibration when the balance that the bank reports differs from the initial balance plus the booked transactions in the account currency up to the end of the day of that bank balance. The bank reports its balance for that day and without pending transactions, so neither a pending transaction nor a transaction booked after that day leads to a proposal. Accepting the proposal opens the calibration window with the computed balance of today plus the difference filled in.

#### Scenario: Unexplained difference

- **GIVEN** the bank reports 1.200,00 € for today, the computed balance of today is 1.250,00 €, and there are no pending transactions
- **WHEN** a refresh ends
- **THEN** the app proposes to calibrate the account

#### Scenario: Difference from pending transactions

- **GIVEN** the bank reports 1.200,00 € for today, one pending transaction of -50,00 € exists, and the computed balance of today with it is 1.150,00 €
- **WHEN** a refresh ends
- **THEN** the app makes no proposal

#### Scenario: Transactions after the day of the bank balance

- **GIVEN** today is 12.11.2026, the initial balance is 700,00 €, and the account has booked transactions of -200,00 € on 01.11.2026 and of -30,00 € on 12.11.2026
- **WHEN** a refresh ends that reports a balance of 500,00 € for 10.11.2026
- **THEN** the app makes no proposal, although the computed balance of today is 470,00 €

#### Scenario: The proposal fills in the balance of today

- **GIVEN** today is 12.11.2026, the initial balance is 700,00 €, and the account has booked transactions of -200,00 € on 01.11.2026 and of -30,00 € on 12.11.2026
- **WHEN** a refresh ends that reports a balance of 450,00 € for 10.11.2026, and the user accepts the proposal
- **THEN** the calibration window shows 420,00 €
- **AND** confirming it sets the initial balance to 650,00 €

### Requirement: No calibration from an old bank balance

The app SHALL make no proposal after a refresh that brings no balance and changes the booked transactions up to the day of the stored bank balance, until a refresh brings a balance. The stored bank balance does not tell whether it holds these transactions.

#### Scenario: New transaction on the day of an old balance

- **GIVEN** the bank reported 1.200,00 € for 09.11.2026, and the initial balance plus the booked transactions up to that day is 1.200,00 €
- **WHEN** a refresh on 10.11.2026 brings a new booked transaction of -400,00 € on 09.11.2026 and no balance
- **THEN** the app makes no proposal
- **AND** after a refresh that brings the balance 800,00 €, the app makes no proposal
- **AND** after a refresh that brings the balance 750,00 € instead, the app proposes to calibrate the account by -50,00 €

#### Scenario: Refresh without a balance and without a new transaction

- **GIVEN** the app proposes to calibrate the account by 7,00 €
- **WHEN** a refresh ends that brings no balance and no new transaction
- **THEN** the app still proposes to calibrate the account by 7,00 €

### Requirement: Bar chart of a category

The app SHALL draw the sum of a category for each month, each quarter, or each year as a bar chart, with the switch "Monthly view", "Quarterly view", and "Yearly view". A sum above zero is drawn upward and a sum below zero downward. For a category group, a bar is the sum of all categories below the group.

#### Scenario: Monthly spending

- **GIVEN** "Groceries" with sums of -420,00 € in September 2026 and -480,00 € in October 2026
- **WHEN** the user opens the bar chart of "Groceries" in the "Monthly view"
- **THEN** the bars of September and October point down with 420,00 € and 480,00 €

#### Scenario: Yearly view

- **WHEN** the user switches to the "Yearly view"
- **THEN** the chart shows one bar for each calendar year

### Requirement: Look of the category chart

The app SHALL draw the category chart with each bar 40 points wide with a gap of 8 points and its period above it, in the color of the category and darker below zero. A period without transactions shows a line at zero. The highest sum, zero, and the lowest sum stand at the leading edge, and the chart scrolls like the balance chart.

#### Scenario: A month without spending

- **GIVEN** "Groceries" in orange with spending in July and September 2026 and none in August
- **WHEN** the user opens the "Monthly view"
- **THEN** the bars of July and September point down in a darker orange, and August shows a line at zero

### Requirement: The category chart follows the period and the account filter

The app SHALL draw the category bar chart and the pie chart from the transactions that pass the period filter and the account filter of the view.

#### Scenario: One account

- **GIVEN** the category view "Groceries" with the account filter "Credit card"
- **WHEN** the user looks at the bar chart
- **THEN** the bars count only the transactions of "Credit card"

### Requirement: Pie charts of deposits and withdrawals

The app SHALL show two pie charts in the mode "Pie Chart", one for the withdrawals and one for the deposits of the view. Each slice is one category in its color. Its name stands beside the pie, and the pointer shows its amount and share. In the view of a category group the slices are the categories directly below the group.

#### Scenario: Spending of one account

- **GIVEN** the account "Giro" with withdrawals of 600,00 € in "Rent", 300,00 € in "Groceries", and 100,00 € in "Leisure" in the period
- **WHEN** the user chooses "Pie Chart"
- **THEN** the pie of withdrawals shows "Rent" with 60 %, "Groceries" with 30 %, and "Leisure" with 10 %

#### Scenario: No transactions

- **WHEN** the view has no transactions in the period
- **THEN** the chart area says "No transactions; no pie chart."

### Requirement: Look of the pie charts

The app SHALL draw two full pie charts of 110 points, each in a rim of 6 points, side by side on the gray band with 300 points between their middles and no title. A thin line leads from the middle of each slice to its category name outside the pie, on the side of the slice. A slice below 3 % has no name, so that names do not overlap. Under the pointer a slice stands out, and the text below the pie shows its category, amount, and share.

#### Scenario: Names outside the pie

- **GIVEN** the pie of withdrawals with "Rent" at 60 %, "Groceries" at 38 %, and "Leisure" at 2 %
- **WHEN** the user moves the pointer onto the slice "Groceries"
- **THEN** lines lead from "Rent" and "Groceries" to their names outside the pie, "Leisure" has no name, and the text below the pie shows "Groceries", its amount, and "38 %"

### Requirement: Categories can be left out of charts

The app SHALL leave a category whose setting "Show in diagrams" is off out of the pie charts and out of the bar chart of every category group above it. The category's own view still shows its bar chart.

#### Scenario: Transfers between own accounts

- **GIVEN** the category "Transfers" with "Show in diagrams" turned off and withdrawals of 2.000,00 € in the period
- **WHEN** the user opens the pie chart of the account "Giro"
- **THEN** the pie has no slice for "Transfers" and the shares of the other categories add up to 100 %

#### Scenario: Nothing left to show

- **GIVEN** every category of the view has "Show in diagrams" turned off
- **WHEN** the user chooses "Pie Chart"
- **THEN** the chart area says "No visible categories; no pie chart."

### Requirement: Values on hover

The app SHALL show the date or period and the exact amount of a bar, or the category, the amount, and the share of a slice, while the pointer rests on it. A bar gets a light column through the chart, and its date and amount stand below the bars next to it.

#### Scenario: Hover over a bar

- **WHEN** the pointer rests on the bar of 15.10.2026 in a balance chart
- **THEN** the app shows 15.10.2026 and the balance of that day

### Requirement: A click on a bar selects its period

The app SHALL set the period filter to the time of a bar when the user clicks the bar, so that the list shows the transactions of that time.

#### Scenario: Click a month

- **GIVEN** the bar chart of "Groceries" in the "Monthly view"
- **WHEN** the user clicks the bar of October 2026
- **THEN** the list shows the transactions of "Groceries" from 01.10.2026 to 31.10.2026

### Requirement: Charts stay current

The app SHALL redraw a visible chart when a refresh, an import, an edit, a deletion, a split, or a change of category changes the data behind it.

#### Scenario: Import of old transactions

- **GIVEN** the bar chart of "Giro" is visible
- **WHEN** the user imports transactions for 2019
- **THEN** the chart shows the balances of 2019 without a restart

### Requirement: Charts follow the appearance

The app SHALL draw all charts with colors that are readable in the light and in the dark appearance of macOS, and it SHALL redraw them when the appearance changes.

#### Scenario: Switch to dark mode

- **GIVEN** a visible bar chart in light mode
- **WHEN** the user turns on dark mode in the system settings
- **THEN** the chart uses the dark background, and its bars and labels stay readable
