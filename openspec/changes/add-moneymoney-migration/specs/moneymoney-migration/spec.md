# Spec Delta

## Purpose

A user who switches brings years of categorized transactions. This capability defines how the app reads accounts, categories, and transactions from an installed copy of MoneyMoney through its documented scripting interface. The requirements call MoneyMoney the source app. The capability also defines how the user checks the result before anything is stored and what the app reports afterwards.

## ADDED Requirements

### Requirement: Migration command

The app SHALL offer a migration command in the File menu and in the empty state of a database without accounts. The label of the command names the source app. The command starts an assistant with the steps check, summary, import, and report.

#### Scenario: New user

- **GIVEN** a new database without accounts
- **WHEN** the user looks at the main window
- **THEN** the empty state offers the migration command next to the way to add the first account

### Requirement: Preconditions are checked first

The app SHALL check, before it reads any data, that the source app is installed, is running, and has an unlocked database, and that macOS allows the app to control it. For each failed check the assistant says what the user must do and offers to check again.

#### Scenario: Source app is locked

- **GIVEN** the source app runs and shows its lock screen
- **WHEN** the user starts the assistant
- **THEN** the assistant asks the user to unlock the source app and offers "Check again"

#### Scenario: Automation not allowed

- **WHEN** the user denied the macOS request to control the source app
- **THEN** the assistant names the place in System Settings where the permission is granted

#### Scenario: Source app not installed

- **WHEN** the source app is not on the Mac
- **THEN** the assistant says so and offers "Import File..." as the other way to bring in transactions
- **AND** "Import File..." first asks the user to choose an account, then opens the file chooser for that account

#### Scenario: A group, category, or nothing is selected

- **GIVEN** the database has the accounts "Giro" and "Savings", the source app is not installed, and a group, a category, or nothing is selected
- **WHEN** the assistant reports that the source app is not installed
- **THEN** it offers "Import File..."
- **AND** choosing "Savings" imports the file into "Savings", regardless of the sidebar selection

#### Scenario: File import without an account

- **GIVEN** the source app is not installed and the database has no accounts
- **WHEN** the user chooses "Import File..."
- **THEN** the assistant asks the user to add an account before importing transactions
- **AND** it offers "Add Account..."

### Requirement: The source is only read

The app SHALL use only the export commands of the source app. It creates, changes, and deletes nothing in the source app and its data folder.

#### Scenario: After a migration

- **WHEN** the migration finishes
- **THEN** the source app shows the same accounts, transactions, categories, checkmarks, and comments as before

### Requirement: Summary before the import

The app SHALL show a summary after it read the source and before it stores anything. The summary states the number of account groups, accounts, categories, rules, and transactions, the date of the oldest and the newest transaction, and what cannot be migrated. The user continues with "Import" or leaves with "Cancel".

#### Scenario: Summary

- **GIVEN** a source with 2 groups, 5 accounts, 30 categories, and 18,400 transactions from 2014 to 2026
- **WHEN** the reading finishes
- **THEN** the summary shows these numbers and the two dates

#### Scenario: Cancel

- **WHEN** the user chooses "Cancel" in the summary
- **THEN** the database is unchanged

### Requirement: Account groups and accounts

The app SHALL create the account groups and accounts of the source with their names, their order and nesting, and for each account the type, the IBAN or account number, the bank code, the currency, the owner, and the last known balance with its date. Accounts start without a bank access.

#### Scenario: Group tree

- **GIVEN** the source has the group "Private" with the accounts "Giro" and "Savings", in this order, and neither has a pending transaction
- **WHEN** the migration finishes
- **THEN** the sidebar shows "Private" with "Giro" above "Savings", each with the balance from the source

#### Scenario: No bank access yet

- **GIVEN** the open migrated account "Giro" without a bank access
- **WHEN** the user selects "Giro"
- **THEN** the header shows the notice "This account has no bank access yet, so it cannot be refreshed."
- **AND** the notice has "Connect..." as a button filled with the blue of the system and a white label, at the normal size of a button, also in a window that is not active

### Requirement: Closed accounts of a group

The app SHALL mark a migrated account as closed when exactly one set of the accounts directly in its group explains the difference between the balance of the group and the sum of its accounts and nested groups, per currency code in minor units without conversion. The report names each account that the app marked and how to undo the mark.

#### Scenario: One closed account

- **GIVEN** the source has the group "Private" with a balance of 1.734,56 € and the accounts "Giro" with 1.234,56 €, "Savings" with 500,00 €, and "Giro (alt)" with 80,00 €
- **WHEN** the migration finishes
- **THEN** "Giro (alt)" is closed, and "Giro" and "Savings" are open
- **AND** the report says that the source leaves "Giro (alt)" out of the balance of "Private", that the app marked it as closed, and that turning off "The account has been closed" in its settings undoes the mark

#### Scenario: A nested group

- **GIVEN** the group "Private" with 1.300,00 € holds the account "Giro" with 1.000,00 € and the group "Old" with 300,00 €, and "Old" holds "Savings" with 300,00 € and "Giro (alt)" with 80,00 €
- **WHEN** the migration finishes
- **THEN** "Giro (alt)" is closed, and the report names it for "Old" and names no difference for "Private"

#### Scenario: Currency texts in another form

- **GIVEN** the group "Private" with a balance of 100,00 USD holds "Giro" with 100,00 in the currency " eur ", "Card" with -100,00 EUR, and "Dollar" with 100,00 USD
- **WHEN** the migration finishes
- **THEN** every account is open, and the report names no difference for "Private"

### Requirement: Several sets explain the difference of a group

The app SHALL mark no account of a group as closed when several sets of its accounts explain the difference, or when the difference in a currency is no larger in minor units than the number of entries directly in the group, because the source rounds each balance on its own. The report names every account of these sets.

#### Scenario: Several sets explain the difference

- **GIVEN** the source has the group "Private" with a balance of 1.280,00 € and the accounts "Giro" with 1.000,00 €, "Old 1" with 30,00 €, "Old 2" with 50,00 €, "Old 3" with 80,00 €, and "Savings" with 200,00 €
- **WHEN** the migration finishes
- **THEN** every account is open
- **AND** the report says that "Old 1", "Old 2", or "Old 3" can explain the difference of "Private" and asks to turn on "The account has been closed" for each one that is closed

#### Scenario: A difference from rounding

- **GIVEN** the group "Private" with a balance of 3.022 € holds "Fund A" with 1.006 €, "Fund B" with 2.006 €, and "Small" with 0,01 €
- **WHEN** the migration finishes
- **THEN** every account is open, and the report says that "Small" can explain the difference of "Private"

### Requirement: A difference of a group that no set explains

The app SHALL mark no account of a group as closed and name the group in the report when no set of its accounts explains the difference, when a balance of the group or of an entry directly in it is missing or cannot be read, when the group has more than 20 accounts with a balance, or when only accounts that were not migrated explain the difference.

#### Scenario: No set explains the difference

- **GIVEN** the group "Private" with 1.000,02 € holds "Giro" with 1.000,00 € and "Savings" with 0,01 €
- **WHEN** the migration finishes
- **THEN** every account is open, and the report says that the app cannot tell which accounts of "Private" are closed

#### Scenario: A currency that cannot be read

- **GIVEN** the group "Private" with 100,00 € holds "Giro" with 100,00 €, "Giro (alt)" with 80,00 €, and "Cash" with 5,00 in the currency "€"
- **WHEN** the migration finishes
- **THEN** "Giro (alt)" is open, and the report says that the app cannot tell which accounts of "Private" are closed

#### Scenario: A large group

- **GIVEN** the group "Private" holds 21 accounts with a balance other than zero, and its balance differs from their sum
- **WHEN** the migration finishes
- **THEN** every account is open, and the report asks to turn on "The account has been closed" for each closed account of "Private"

#### Scenario: Only accounts that were not migrated explain the difference

- **GIVEN** the group "Private" with 100,00 € holds "Giro" with 100,00 € and "Giro (alt)" with 80,00 €, whose account currency is "€", so it is not migrated
- **WHEN** the migration finishes
- **THEN** the report says that the difference of "Private" comes from accounts that the app did not migrate, so it marked no account of the group as closed

### Requirement: A group without a balance

The app SHALL search no closed account in a group that the export lists without a balance.

#### Scenario: No balance

- **GIVEN** the export lists the group "Private" without a balance, with "Giro" with 100,00 € and "Savings" with 200,00 €
- **WHEN** the migration finishes
- **THEN** both accounts are open, and the report names no difference for "Private"

### Requirement: Closed accounts on a later run

The app SHALL never mark an account of an earlier run as closed. The report names such an account while it is open and the source leaves it out of the balance of its group.

#### Scenario: A later run

- **GIVEN** an earlier run marked "Giro (alt)" as closed and the user opened it again
- **WHEN** the migration runs again with the same export
- **THEN** "Giro (alt)" stays open, and the report says that the source leaves it out of the balance of "Private" while it is open in the app
- **AND** once the user closes it again, a later run names no difference for "Private"

### Requirement: Categories

The app SHALL create the categories and category groups of the source with their names, order, and nesting. The default category of the source maps to "Uncategorized". A category that already exists at the same place in the tree is used and not created twice.

#### Scenario: Tree and default

- **GIVEN** the source has the group "Household" with the categories "Food" and "Pets", and a default category named "Sonstiges"
- **WHEN** the migration finishes
- **THEN** the sidebar shows "Household" with "Food" and "Pets"
- **AND** transactions of "Sonstiges" are in "Uncategorized"

### Requirement: Rules

The app SHALL take over the categorization rule of each category that is neither a group nor the default category when the export of the source contains it, without changing its text.

#### Scenario: Rule taken over

- **GIVEN** the category "Salary" has the rule `"Lohn" OR "Gehalt"` in the source and the export contains it
- **WHEN** the migration finishes
- **THEN** the category "Salary" has the same rule

#### Scenario: Lower case operators keep their meaning

- **GIVEN** the category "Salary" has the rule `"Lohn" or "Gehalt"` in the source
- **WHEN** the migration finishes and the user imports a file into "Giro" with a transaction of 2.500,00 € and the purpose "Gehalt Oktober"
- **THEN** the category "Salary" has the rule `"Lohn" or "Gehalt"`
- **AND** the transaction is in "Salary"

#### Scenario: Export without rules

- **WHEN** the export of the source contains no rules
- **THEN** the report says that rules were not migrated and that the user can copy them by hand from the category settings of the source app

### Requirement: A group rule in the export is reported

The app SHALL leave out a group rule and name the group in a note in the report. The note says that a group holds no transactions and asks the user to move the rule to a category below the group. The note about an export without rules counts group rules but ignores rules of the default category.

#### Scenario: A group and its category both have a rule

- **GIVEN** the export contains the group "Wohnen" with `amount<-1000` and its category "Miete" with `"Miete"`
- **WHEN** the migration finishes
- **THEN** one categorization rule is taken over
- **AND** a note says 'The rule of the group "Wohnen" was not taken over, because a group holds no transactions. Move it to a category below the group.'
- **AND** no note says that the export contains no categorization rules

#### Scenario: Only a group has a rule

- **GIVEN** the export contains the group "Wohnen" with `amount<-1000` and no other rule
- **WHEN** the migration finishes
- **THEN** no categorization rule is taken over
- **AND** a note says 'The rule of the group "Wohnen" was not taken over, because a group holds no transactions. Move it to a category below the group.'
- **AND** no note says that the export contains no categorization rules

#### Scenario: An unchanged repeat run still shows its notes

- **GIVEN** an earlier migration stored the group "Wohnen" with `amount<-1000`, and the source export is unchanged
- **WHEN** the user runs the migration again and there is nothing new to import
- **THEN** the sheet shows the report with the note that the rule of "Wohnen" was not taken over
- **AND** the sheet offers "Save Report..." and "Done" without importing anything

#### Scenario: Only the default category has a rule

- **GIVEN** the export contains a rule only for its default category "Sonstiges"
- **WHEN** the migration finishes
- **THEN** no categorization rule is taken over
- **AND** a note says that the export contains no categorization rules

### Requirement: Migrated rules that the app cannot read

The app SHALL store a migrated rule that it cannot parse with its text unchanged, mark it as invalid in the category settings, and list it in the report. The report entry names the category, the position and the reason of the error, and says that the category receives no transaction through its rule until the user corrects the rule. Migrated transactions keep their category.

#### Scenario: Missing parenthesis

- **GIVEN** the category "Salary" has the rule `("Lohn" OR "Gehalt"` in the source
- **WHEN** the migration finishes
- **THEN** the report says that the rule of "Salary" cannot be read, because a closing parenthesis is missing at the end of the rule
- **AND** the report says that "Salary" receives no transaction through its rule until the rule is corrected in its settings
- **AND** the settings of "Salary" show the rule `("Lohn" OR "Gehalt"` with the same message

#### Scenario: One part of a rule cannot be read

- **GIVEN** the category "Fees" has the rule `"Gebühr" OR purpose:/GA NR[0-9/` in the source, whose regular expression is not valid, and no other category has a rule
- **WHEN** the migration finishes and the user imports a file into "Giro" with a transaction of -2,50 € and the purpose "Gebühr Oktober"
- **THEN** the report lists the rule of "Fees" with the position of the regular expression and the reason that it is not valid
- **AND** the transaction is in "Uncategorized" and not in "Fees"

### Requirement: Migrated rules that search account numbers

The app SHALL report unqualified IBAN or account-number terms and keep rules unchanged. Digit terms count only for a migrated account or counterparty. An IBAN needs a SWIFT registry country, its exact registry length, and mod-97. A quoted term counts only if it is an IBAN, also with spaces between groups of four. Creditor IDs and RF references are no IBANs. Notes name the category and position and suggest `remote_account:`.

#### Scenario: Rule with an IBAN only

- **GIVEN** the category "Rent" has the rule `DE02120300000000202051` in the source
- **WHEN** the migration finishes
- **THEN** the report says that the rule of "Rent" does not search the account fields and that `remote_account:DE02120300000000202051` finds the account of the counterparty
- **AND** the category "Rent" has the rule `DE02120300000000202051`

#### Scenario: Rule with a word and an IBAN

- **GIVEN** the category "Rent" has the rule `"Miete" AND DE02120300000000202051` in the source
- **WHEN** the migration finishes
- **THEN** the report says that the rule of "Rent" does not search the account fields and that `remote_account:DE02120300000000202051` finds the account of the counterparty
- **AND** the category "Rent" has the rule `"Miete" AND DE02120300000000202051`

#### Scenario: Customer number

- **GIVEN** the category "Internet" has the rule `"67890"` in the source, and no migrated account and no counterparty of a migrated transaction has the account number 67890
- **WHEN** the migration finishes
- **THEN** the report does not list the rule of "Internet"

#### Scenario: Account number of a counterparty

- **GIVEN** the category "Rent" has the rule `"Miete" OR 202051` in the source, and a migrated transaction has a counterparty with the account number 202051 and the bank code 12030000
- **WHEN** the migration finishes
- **THEN** the report says that the rule of "Rent" does not search the account fields and that `remote_account:202051` finds the account of the counterparty

#### Scenario: Calendar week

- **GIVEN** the category "Payroll" has the rule `"Lohn" AND KW45` in the source
- **WHEN** the migration finishes
- **THEN** the report does not list the rule of "Payroll", because `KW45` is too short for an IBAN

#### Scenario: Other identifiers and quoted phrases

- **GIVEN** categories with the rules `DE98ZZZ09999999999`, `RF18539007547034`, `"Ab 01 Januar Miete"`, `"EG 12 Hausverwaltung"`, `"EG 16 Hausverwaltung"`, `"AB 50 Januar Miete"`, `"Ab 30 November Miete"`, and `DE9800009999999999`
- **WHEN** the migration finishes
- **THEN** none of these rules gets an account-term note

#### Scenario: All two-digit phrase numbers

- **GIVEN** rules `"EG NN Hausverwaltung"` and `"AB NN Januar Miete"` for every two-digit value NN from 00 to 99
- **WHEN** the migration finishes
- **THEN** none gets an account-term note, even if its letters and digits pass mod-97

#### Scenario: Registry lengths and spacing

- **GIVEN** valid IBAN terms from Germany with 22 characters, Austria with 20, and the Netherlands with 18
- **WHEN** the migration finishes
- **THEN** each gets an account-term note, also in quotation marks with single spaces between groups of four
- **AND** an otherwise valid German term with one character added or removed gets no note, even with a recalculated mod-97 checksum
- **AND** other spacing gets no IBAN note

### Requirement: Migrated rules with operators in lower case

The app SHALL read and, or, and not without quotation marks as operators in any letter case, as the source app does, so a migrated rule with such a word keeps its meaning. The report names no rule for it. A word in quotation marks stays a search word.

#### Scenario: Rule with a lower case or

- **GIVEN** the category "Salary" has the rule `"Lohn" or "Gehalt"` in the source
- **WHEN** the migration finishes
- **THEN** the category "Salary" has the rule `"Lohn" or "Gehalt"`, and it matches a transaction with the purpose "Gehalt Oktober"
- **AND** the report names no rule of "Salary"

#### Scenario: Operators in quotation marks

- **GIVEN** the category "Books" has the rule `"Krieg" "and" "Frieden"` in the source
- **WHEN** the migration finishes
- **THEN** the rule matches a transaction with the purpose "Krieg and Frieden" and does not match one with the purpose "Krieg Frieden"
- **AND** the report names no rule of "Books"

### Requirement: Migrated rules with the words true and false

The app SHALL list in the report every migrated rule that contains true or false as a constant, in any letter case. The app reads `true` as a rule that matches every transaction and `false` as one that matches none, so the rule changes its meaning. The report entry names the category and position, quotes the word, and says that the word in quotation marks searches the word itself. The rule stays unchanged.

#### Scenario: Rule with the word true

- **GIVEN** the category "Drinks" has the rule `true OR "Smoothie"` in the source, meant for the brand "true fruits"
- **WHEN** the migration finishes
- **THEN** the report says that the rule of "Drinks" reads `true` as a rule that matches every transaction and that `"true"` in quotation marks searches the word
- **AND** the category "Drinks" has the rule `true OR "Smoothie"`

#### Scenario: Quoted true

- **GIVEN** the category "Drinks" has the rule `"true" "fruits"` in the source
- **WHEN** the migration finishes
- **THEN** the report does not list the rule of "Drinks"

#### Scenario: False in capitals

- **GIVEN** the category "Drinks" has the rule `FALSE` in the source
- **WHEN** the migration finishes
- **THEN** the report names "Drinks", position 1, and `FALSE`, and says that `"FALSE"` searches the word
- **AND** the category "Drinks" keeps the rule `FALSE`

#### Scenario: Words after a field operator

- **GIVEN** the category "Drinks" has the rule `name:true OR purpose:false OR comment:and` in the source
- **WHEN** the migration finishes
- **THEN** the report does not list the rule, because each word searches its field

### Requirement: Transactions

The app SHALL create every transaction of the source with its booking date, value date, amount, currency, counterparty name, counterparty account and bank code, purpose, booking text, SEPA references, and the state booked or pending.

#### Scenario: Counts and balances match

- **GIVEN** the account "Giro" has 6,200 transactions and a balance of 1.234,56 € in the source, and none of them is pending
- **WHEN** the migration finishes
- **THEN** the account "Giro" has 6,200 transactions and shows 1.234,56 €

#### Scenario: Pending transactions count on top

- **GIVEN** the account "Giro" has a balance of 1.000,00 € in the source, booked transactions of -250,00 €, and a pending transaction of -30,00 €
- **WHEN** the migration finishes
- **THEN** the account "Giro" shows 970,00 €

#### Scenario: Balance follows an imported transaction

- **GIVEN** the migrated account "Giro" shows 1.234,56 €, the balance of the source
- **WHEN** the user imports a file with a transaction of -4,80 € to "Bäckerei Gutbrot"
- **THEN** the account shows 1.229,76 €

### Requirement: Amount limit of the source

The app SHALL refuse a migration when a transaction, an account balance, or a group balance of the source has an amount that is not a finite number or is more than 1,000,000,000,000,000 in the smallest unit of its currency, which is 10.000.000.000.000,00 € for the euro. The app also refuses it when the initial balance of an account would be more. The app names the transaction, the account, or the group and stores nothing.

#### Scenario: Absurd amount in the source

- **WHEN** the transaction 4711 of the source has an amount of 50.000.000.000.000.000,00 €
- **THEN** the assistant says that the amount of transaction 4711 is too large
- **AND** no account, category, or transaction of this run is stored

#### Scenario: Amount that is not a number

- **WHEN** the balance of the account "Savings" in the source is infinite
- **THEN** the assistant says that the balance of the account "Savings" cannot be read
- **AND** no account, category, or transaction of this run is stored

#### Scenario: Initial balance beyond the limit

- **GIVEN** the account "Giro" has a balance of 0,00 € in the source and two transactions of 10.000.000.000.000,00 €
- **WHEN** the migration runs
- **THEN** the assistant says that the initial balance of the account "Giro" is too large
- **AND** no account, category, or transaction of this run is stored

### Requirement: Currency codes of the source

The app SHALL read the currency of each account, each first balance of an account, each transaction, and each category of the source as a code of 3 to 10 letters A to Z and digits that starts with a letter, after trimming and capitals. A missing or empty currency takes the currency of the account in the source for a transaction, and EUR for an account or a category. The app stores no currency text that is not such a code.

#### Scenario: Code in lower case

- **WHEN** the account "Krypto" of the source has the currency "usdc" and a transaction of 20,00 with the currency " usdc"
- **THEN** the account "Krypto" and its transaction are in USDC
- **AND** the complete export of the database imports again with this account and this transaction

#### Scenario: Empty code

- **WHEN** a transaction of the account "Giro" in USD has the currency ""
- **THEN** the transaction is in USD

### Requirement: Source items with a currency that is no code

The app SHALL leave out an account of the source whose currency or first balance currency is not a code, together with its transactions, and a transaction whose currency is not a code. The summary before the import names each of them, an account with the number of its transactions. The list of accounts in the report counts a transaction that stays out for the source, so its account differs. The app migrates every other account and transaction, and the complete export of the result imports again.

#### Scenario: Account currency that is no code

- **GIVEN** the source has the account "Kasse" with the currency "€" and 37 transactions, and the account "Giro" with the currency "EUR"
- **WHEN** the migration finishes
- **THEN** the app has the account "Giro" with its transactions and no account "Kasse"
- **AND** the report says 'The account "Kasse" with its 37 transactions was not migrated, because its currency "€" is not a currency code.'
- **AND** the accounts after "Kasse" keep their order without a gap

#### Scenario: Transaction currency that is no code

- **GIVEN** the account "Giro" of the source has a transaction of -20,00 on 2 November 2026 with the currency "US$" and 3 other transactions in EUR
- **WHEN** the migration finishes
- **THEN** the account "Giro" has the 3 other transactions
- **AND** the report says 'The transaction of 02.11.26 over -20,00 in "Giro" was not migrated, because its currency "US$" is not a currency code.'
- **AND** the list of accounts shows 3 transactions for "Giro" against 4 in the source, and "Differs"

#### Scenario: Many transactions with a currency that is no code

- **GIVEN** 12 transactions of the source have the currency "€"
- **WHEN** the migration finishes
- **THEN** the report names the first 10 of them one by one
- **AND** the report says "2 more transactions were not migrated, because their currency is not a currency code."

### Requirement: Category currency that is no code

The app SHALL migrate a category of the source whose currency is not a code with the currency EUR, as a category without a currency, and name it in the report.

#### Scenario: Category in a currency sign

- **WHEN** the category "Urlaub" of the source has the currency "€"
- **THEN** the app has the category "Urlaub" in EUR
- **AND** the report says 'The category "Urlaub" was migrated in EUR, because its currency "€" is not a currency code.'

### Requirement: Category, comment, and checkmark of each transaction

The app SHALL keep the category, the comment, and the checkmark of each transaction. A migrated category counts as assigned by hand, so that the rules of the app do not move it.

#### Scenario: Manual category survives

- **GIVEN** a transaction with the purpose "REWE" that the user put into "Gifts" in the source, and a rule of "Food" that matches "REWE"
- **WHEN** the migration finishes and a refresh runs later
- **THEN** the transaction is in "Gifts", with its comment and its checkmark

### Requirement: Fields of transactions that a refresh stored first

The app SHALL give a transaction that a refresh stored before the migration the category, the comment, and the checkmark that it has in the source. The user's own category and comment in the app stay, as "Fields of an import for a stored transaction" states. The summary counts such a transaction under "Updated".

#### Scenario: Bank connected before the migration

- **GIVEN** a refresh on 22 December 2026 stored a booked transaction of -500,00 € to "Hotel Beispiel", and the source has it with the category "Work", the comment "Tax 2026", and a checkmark
- **WHEN** the user runs the migration on 23 December 2026
- **THEN** the summary shows 0 new transactions and 1 updated transaction
- **AND** after the import the account has the transaction once, in "Work", with the comment "Tax 2026" and a checkmark

#### Scenario: Own comment and category in the app

- **GIVEN** the user gave the stored transaction the comment "Trip" and put it into "Family" by hand before the migration
- **WHEN** the migration finishes
- **THEN** the transaction has the comment "Trip" and, on the next line, "Tax 2026", a checkmark, and the category "Family"

### Requirement: Migration is all or nothing

The app SHALL store the result of a migration run completely or not at all. When the user cancels during the import, or an error occurs, the database is as it was before the run.

#### Scenario: Source app quits during the import

- **WHEN** the source app quits while the app still reads transactions
- **THEN** the assistant reports that the source app is no longer reachable
- **AND** no account, category, or transaction of this run is stored

### Requirement: Progress

The app SHALL show the current step, the current account when known, and completed and total transaction counts during reading and importing. Counts never decrease within a step and update at least once per second while rows are processed. Until an export returns its total, the assistant shows a waiting message without an invented count. "Cancel" stays available until the database transaction commits.

#### Scenario: Large source

- **GIVEN** the source has 150,000 transactions
- **WHEN** the assistant processes transaction 20,000 of "Giro"
- **THEN** it shows "Transactions: 20,000 of 150,000" and "Giro"
- **AND** the assistant stays responsive

#### Scenario: Progress decision

- **GIVEN** the assistant last showed 1,200 of 5,000 transactions at second 10
- **WHEN** 1,234 transactions have been processed at second 11
- **THEN** it shows "Transactions: 1,234 of 5,000"
- **AND** a later update with 1,200 does not replace that count
- **AND** completion shows 5,000 of 5,000 even before the next second

#### Scenario: Comparing one large account

- **GIVEN** one account has 150,000 transactions
- **WHEN** the assistant compares its history
- **THEN** it publishes the current count at least once per second, including a count of zero while it builds the matching index
- **AND** Cancel stops at a comparison checkpoint without returning a partial plan

#### Scenario: Preview becomes outdated

- **GIVEN** the preview includes one new transaction of 1.00 EUR
- **AND** a bank refresh stores that transaction with another identifier before the import starts
- **WHEN** the user imports the preview
- **THEN** the assistant compares the cached export with the current database in its write transaction and stores no duplicate
- **AND** a transaction deleted since the preview stays deleted
- **AND** a bank booking corrected to 2.00 EUR keeps its corrected value and the user's comment

#### Scenario: Bank refreshes during storage

- **GIVEN** a bank refresh is already running and another refresh becomes due
- **WHEN** the user imports the migration plan
- **THEN** storage waits for the running refresh and its final state and account writes
- **AND** no new refresh starts during migration storage
- **AND** progress and Cancel remain responsive
- **AND** refreshes already queued resume after storage and ledger loading finish

#### Scenario: Other database commands during storage

- **GIVEN** the assistant is storing 150,000 transactions
- **WHEN** the user opens the menus or the Extensions window
- **THEN** commands that read or change the database are disabled
- **AND** Cancel, Cancel Refresh, and Lock remain available

#### Scenario: A catalog download finishes during storage

- **GIVEN** an extension catalog download started before migration storage
- **WHEN** the download finishes while the migration holds the database writer
- **THEN** saving the catalog waits without blocking progress, Cancel, or Lock
- **AND** an extension installation already in progress finishes before migration storage starts
- **AND** no new extension installation starts during storage

#### Scenario: Cancel a bank refresh while migration waits

- **GIVEN** migration waits for a bank refresh to finish
- **WHEN** the user chooses "Cancel Refresh"
- **THEN** no deferred command starts another bank refresh after migration ends
- **AND** new manual refresh commands stay disabled during migration storage

#### Scenario: Waiting for the source

- **WHEN** the assistant waits for the transaction export
- **THEN** it shows "Waiting for transactions..."
- **AND** it shows no total until the export returns
- **AND** "Cancel" closes the assistant without storing anything

#### Scenario: Cancel during import

- **GIVEN** the assistant has written 1,234 of 5,000 transactions in its database transaction
- **WHEN** the user chooses "Cancel" before the transaction commits
- **THEN** the transaction rolls back, including new accounts, categories, and replaced starter categories
- **AND** no background result reopens the assistant
- **AND** the database stays open, and the app does not report that the database file changed on disk

#### Scenario: Cancel after the last write check

- **GIVEN** the assistant has written all 5,000 transactions and passed its last cancellation check
- **WHEN** the user chooses "Cancel" before the progress shows "Finishing..."
- **THEN** the transaction commits
- **AND** the assistant stays open, shows "Finishing...", and then shows the report of the stored migration

### Requirement: Repeated runs add only what is new

The app SHALL recognize accounts, categories, and transactions from an earlier run. A later run adds only new objects and creates no duplicate. Changes that the user made in the app since the earlier run stay. The report keeps notes for earlier migrated rules whose text is unchanged in both apps.

#### Scenario: Second run a week later

- **GIVEN** a first run migrated 18,400 transactions, and the source fetched 35 more since then
- **WHEN** the user runs the migration again
- **THEN** the summary shows 35 new transactions and the import adds exactly these

#### Scenario: Corrected balance of the source

- **GIVEN** the migrated account "Giro" shows 1.229,76 € after a first run with 1.234,56 € and an imported transaction of -4,80 €
- **AND** the source corrected its balance to 1.254,56 € without a new transaction
- **WHEN** the migration runs again
- **THEN** the account shows 1.249,76 €

#### Scenario: Transaction that only a refresh stored

- **GIVEN** a first run migrated the account "GiroA" with a balance of 100,00 € and one transaction of -5,00 €
- **AND** a refresh then stored a transaction of 1,00 € from "Laden A" with its own identifier, which the source does not have
- **WHEN** the migration runs again with the source still at 100,00 €
- **THEN** "GiroA" shows 101,00 €, because the transaction counts on top of the balance of the source

#### Scenario: Category changed in the app

- **GIVEN** the user moved a migrated transaction from "Food" to "Pets" in the app
- **WHEN** the migration runs again
- **THEN** the transaction stays in "Pets"

#### Scenario: Fields cleared in the app

- **GIVEN** a first run gave a transaction of a bank the comment "Tax 2026", a checkmark, and the category "Work", and the user cleared all three in the app
- **WHEN** the migration runs again
- **THEN** the transaction has no comment, no checkmark, and no category, also when the bank gives the transaction an identifier of its own
- **AND** the assistant finds nothing new in the transactions

#### Scenario: Transaction deleted in the app

- **GIVEN** the user deleted a migrated transaction of 89.00 EUR to "Stadtwerke Musterstadt" in the app
- **WHEN** the migration runs again
- **THEN** the import does not add the transaction again

#### Scenario: Transaction booked in the app

- **GIVEN** a migrated pending transaction of 10.00 EUR to "Kiosk" was booked in the app by a file import, and the source still shows it as pending
- **WHEN** the migration runs again
- **THEN** the transaction stays booked

#### Scenario: Unchanged migrated rules keep their notes

- **GIVEN** an earlier run migrated "Drinks" with `true OR "Smoothie"` and "Rent" with `DE02120300000000202051`
- **AND** the source export and the stored rules are unchanged
- **WHEN** the user runs the migration again with nothing new to import
- **THEN** the sheet shows the report with the constant and account-term notes for these rules
- **AND** "Save Report..." includes both notes in the saved text
- **AND** the app keeps the stored rules and imports nothing

### Requirement: Migration into a database with accounts

The app SHALL match an account of the source with an existing account of the app by IBAN, or by bank code and account number. Transactions go into the matched account, and transactions that the account already holds are skipped. Accounts without a match are created. Bank code and account number compare as "Bank and number of an account" states, and they match only an account of the same currency and type, only when exactly one account matches, and never a subaccount by its plain number.

#### Scenario: Account already set up through FinTS

- **GIVEN** the app has a FinTS account with the IBAN DE02120300000000202051 and transactions since August 2026, and the source has the same account with transactions since 2014
- **WHEN** the migration finishes
- **THEN** the account holds the history since 2014 and no transaction twice

#### Scenario: The source gives the IBAN as account number

- **GIVEN** the app has a FinTS account with the account number 202051 and the Bankleitzahl 12030000 and no IBAN
- **AND** the source has an account with DE02120300000000202051 as its account number and BYLADEM1001 as its bank code
- **WHEN** the migration finishes
- **THEN** the transactions of the source go into the FinTS account, and the app creates no second account

#### Scenario: Same number, another account

- **GIVEN** the app has the FinTS giro account 1234567 in EUR and the FinTS savings subaccounts 9/01 and 9/02, all with the Bankleitzahl 12030000 and no IBAN
- **WHEN** the source has the portfolio "Depot" 1234567, the giro account "Giro USD" 1234567 in USD, and the savings account "Spar" 9, all with the Bankleitzahl 12030000
- **THEN** the migration creates "Depot", "Giro USD", and "Spar" as new accounts, and the FinTS accounts keep only their own transactions

### Requirement: Bank and number of an account

The app SHALL compare the bank and the number of two accounts by their Bankleitzahl and their account number without leading zeros. A German IBAN gives the Bankleitzahl and the account number of its account, also when the account number holds the IBAN and the bank code holds a BIC. When one of the two accounts has no Bankleitzahl, their BICs take its place with all 11 characters, and a BIC of 8 characters counts as the one that ends in XXX. A number of only zeros matches nothing.

#### Scenario: The bank lists no IBAN

- **GIVEN** the migrated account "Giro" with DE02120300000000202051 as its account number, BYLADEM1001 as its bank code, and the IBAN DE02120300000000202051
- **WHEN** the bank with the Bankleitzahl 12030000 reports the giro account 0000202051 in EUR without an IBAN
- **THEN** the assistant offers to connect "Giro"

#### Scenario: A savings account with a number and a BIC

- **GIVEN** the migrated savings account "Tagesgeld" with the account number 7654321, BYLADEM1001 as its bank code, and no IBAN
- **WHEN** the bank with the Bankleitzahl 12030000 and the BIC BYLADEM1001 reports the savings account 7654321 in EUR without an IBAN
- **THEN** the assistant offers to connect "Tagesgeld"

#### Scenario: A portfolio with a number and a BIC

- **GIVEN** the migrated portfolio "Depot" with the account number 7654321, BYLADEM1001 as its bank code, and no IBAN
- **WHEN** the bank with the Bankleitzahl 12030000 and the BIC BYLADEM1001 reports the portfolio 7654321 in EUR
- **THEN** the assistant offers to connect "Depot"
- **AND** when a bank with the Bankleitzahl 76350000 and the BIC BYLADEM1ERH reports the portfolio 7654321, the assistant adds it as a new account and leaves "Depot" without an access

### Requirement: Connect a migrated account to its bank

The app SHALL attach a bank access to a migrated account when the add account assistant finds an account with the same IBAN, or the same bank code and account number, and the same currency. A portfolio and an account of another type never match, unless the account has a bank access already. The account keeps its transactions, categories, comments, and checkmarks, and the first refresh adds no duplicates. The assistant prefers an open account to a closed one.

#### Scenario: Add the bank after the migration

- **GIVEN** the migrated account "Giro" with the IBAN DE02120300000000202051 and 6,200 transactions
- **WHEN** the user adds the bank with "Add Account..." and the bank reports that IBAN
- **THEN** the assistant marks the account as already present and offers to connect it
- **AND** after the first refresh "Giro" has its 6,200 transactions plus the new ones

#### Scenario: A closed account with the same IBAN

- **GIVEN** the closed migrated account "Giro (alt)" and the open migrated account "Giro", both in EUR with the IBAN DE02120300000000202051
- **WHEN** the bank reports that IBAN in EUR
- **THEN** the assistant offers to connect "Giro" and leaves "Giro (alt)" as it is

#### Scenario: A portfolio with the number of a giro account

- **GIVEN** the migrated portfolio "Depot" with the Bankleitzahl 12030000 and the account number 202051, in EUR
- **WHEN** the bank reports the giro account 202051 in EUR and no portfolio
- **THEN** the assistant adds the giro account as a new account and leaves "Depot" without an access
- **AND** "Connect..." in "Depot" chooses nothing, and the row of the giro account does not offer "Depot"

#### Scenario: A connected account that a refresh made a portfolio

- **GIVEN** the account "Girokonto" with the IBAN DE02120300000000202051 has a bank access, and a refresh made it a portfolio
- **WHEN** the user chooses "Look for New Accounts..." and the bank still lists that IBAN as a giro account
- **THEN** the assistant counts "Girokonto" as present and adds no second account

#### Scenario: Another currency

- **GIVEN** the migrated account "Giro USD" in USD with the IBAN DE02120300000000202051
- **WHEN** the bank reports that IBAN in EUR
- **THEN** the assistant adds a new account and leaves "Giro USD" without an access

### Requirement: Ask which migrated account to connect

The app SHALL let the user choose the account to connect when more than one open migrated account matches an account of the bank, and when one open migrated account matches more than one account of the bank, such as a migrated account without a subaccount number. Until the user chooses, the assistant adds a new account.

#### Scenario: Several open accounts with the same IBAN

- **GIVEN** the open migrated accounts "Giro" and "Haushalt", both in EUR with the IBAN DE02120300000000202051
- **WHEN** the bank reports that IBAN in EUR
- **THEN** the assistant asks which account to connect, with "New account" selected
- **AND** it connects "Haushalt" only when the user chooses it

#### Scenario: Several subaccounts of one account number

- **GIVEN** the open migrated account "Sparen" with the account number 9 and the Bankleitzahl 12030000, without an IBAN and without a subaccount number
- **WHEN** the bank reports the subaccounts 01 and 02 of the account number 9
- **THEN** the assistant offers "Sparen" in both rows, with "New account" selected
- **AND** it connects "Sparen" only to the row where the user chooses it, and adds the other subaccount as a new account

### Requirement: Connect from a migrated account

The app SHALL offer "Connect..." in a notice in the header of an open migrated account without a bank access. It opens the add account assistant with the IBAN of the account, else its Bankleitzahl, as the bank entry. When the account matches exactly one account of the bank, counting accounts that the app has connected already, and that row is a choice, the row has the account chosen. In every other case the rows stay as the assistant sets them.

#### Scenario: Connect from the account

- **GIVEN** the migrated account "Giro" with the IBAN DE02120300000000202051 and no bank access
- **WHEN** the user selects "Giro" and clicks "Connect..."
- **THEN** the add account assistant opens with DE02120300000000202051 as the bank entry
- **AND** a migrated account without an IBAN starts with its Bankleitzahl 12030000, and one with neither starts with an empty entry

#### Scenario: A closed migrated account

- **WHEN** the user selects the closed migrated account "Giro (alt)"
- **THEN** the header says that the account came from the source app and is not connected to a bank
- **AND** it shows no notice and no "Connect...", because the assistant leaves a closed account as it is

### Requirement: Bank entry of an account with only a BIC

The app SHALL start "Connect..." of a migrated account without an IBAN and without a Bankleitzahl, but with a BIC, with a Bankleitzahl of that BIC from the bank directory. It takes the lowest Bankleitzahl of the banks with that BIC, all 11 characters of it, and a FinTS address, and only when all of them share one FinTS address. Else the entry stays empty.

#### Scenario: Connect from an account with only a BIC

- **GIVEN** the migrated portfolio "Depot" with the account number 7654321, BYLADEM1001 as its bank code, and no IBAN
- **AND** the bank directory lists the BIC BYLADEM1001 for the Bankleitzahlen 12030000 and 12030001 with one FinTS address
- **WHEN** the user selects "Depot" and clicks "Connect..."
- **THEN** the add account assistant opens with 12030000 as the bank entry
- **AND** when the two Bankleitzahlen have different FinTS addresses, the entry stays empty

### Requirement: Hollow color mark of an account without a bank access

The app SHALL draw the color mark of an open migrated account without a bank access hollow, as an edge in the color of the account, darker in light mode, with no fill, wherever the mark shows, and SHALL give its sidebar row the help tag "Not connected to a bank", which VoiceOver also reads.

#### Scenario: Only the account that needs connecting

- **GIVEN** the open migrated account "Girokonto" without a bank access, the offline account "Bargeld", the closed migrated account "Giro (alt)", and the account "Tagesgeld" of a bank access
- **WHEN** the sidebar shows them
- **THEN** only the row of "Girokonto" shows a hollow color mark, and the help tag of its row says "Not connected to a bank"
- **AND** the rows of "Bargeld", "Giro (alt)", and "Tagesgeld" show a filled color mark
- **AND** the names of all four rows start at the same position

#### Scenario: A long name

- **GIVEN** the open migrated account "Gemeinschaftskonto Haushalt und Urlaub Familie Mustermann" without a bank access, with a balance of 1.234,56 €
- **WHEN** the sidebar is 240 points wide
- **THEN** the row shows the hollow color mark, the start of the name with an ellipsis, and 1.234,56 €

#### Scenario: Connected

- **WHEN** the user connects "Girokonto" to its bank
- **THEN** its row shows a filled color mark and no help tag about the connection

### Requirement: Refresh commands and accounts without a bank access

The app SHALL say that an account has no bank access yet and offer "Connect..." for it when a refresh command finds no account to refresh but an open migrated account without a bank access. Every refresh command of the main window does this, also ⌘R, the refresh button under the sidebar, and the context menu of the account. "Connect..." opens the add account assistant for the selected account when the command covers it, else for the first such account in the order of the sidebar.

#### Scenario: Only migrated accounts

- **GIVEN** the open migrated accounts "Giro" and "Sparen" without a bank access, and no other account
- **WHEN** the user presses ⌘R
- **THEN** the app contacts no bank
- **AND** it says "The accounts are not connected to a bank yet." with the buttons "Connect..." and "Cancel"
- **AND** "Connect..." opens the add account assistant for "Giro"

#### Scenario: One migrated account

- **GIVEN** the open migrated account "Sparen" without a bank access
- **WHEN** the user selects "Sparen" and chooses "Refresh Account"
- **THEN** the app says "“Sparen” is not connected to a bank yet." with the buttons "Connect..." and "Cancel"
- **AND** "Connect..." opens the add account assistant for "Sparen"

#### Scenario: Connected accounts besides migrated ones

- **GIVEN** the account "Girokonto" of a bank access and the open migrated account "Sparen" without a bank access
- **WHEN** the user presses ⌘R
- **THEN** the app refreshes "Girokonto" and says nothing about "Sparen"

#### Scenario: Context menu of a migrated account

- **GIVEN** the open migrated account "Sparen" without a bank access
- **WHEN** the user opens the context menu of "Sparen" in the sidebar
- **THEN** "Refresh Account" is enabled, and choosing it says "“Sparen” is not connected to a bank yet." with "Connect..."
- **AND** the menu has no "Edit Login Data..." and no "Look for New Accounts..."

#### Scenario: Menu bar popover

- **GIVEN** the open migrated account "Giro" without a bank access, and no other account
- **WHEN** the user opens the popover of the menu bar icon
- **THEN** "Refresh All Accounts" in the popover is disabled, because the popover shows no alert and the main window can be closed

#### Scenario: Lock right after Connect

- **GIVEN** the alert for "Giro" is open
- **WHEN** the user clicks "Connect..." and the app locks before the alert has slid out
- **THEN** the add account assistant does not open, also not after the unlock

#### Scenario: Nothing to connect

- **GIVEN** the offline account "Cash" and the closed migrated account "Giro (alt)", and no other account
- **WHEN** the user looks at "Refresh All Accounts"
- **THEN** the command is disabled

#### Scenario: Connect one of several accounts with the same IBAN

- **GIVEN** the open migrated accounts "Giro" and "Haushalt", both in EUR with the IBAN DE02120300000000202051
- **WHEN** the user clicks "Connect..." in "Haushalt" and the bank reports that IBAN in EUR
- **THEN** the assistant asks which account to connect, with "Haushalt" selected

#### Scenario: Connect an account without a subaccount number

- **GIVEN** the open migrated account "Sparen" with the account number 9 and the Bankleitzahl 12030000, without a subaccount number
- **WHEN** the user clicks "Connect..." in "Sparen" and the bank reports the subaccounts 01 and 02 of the account number 9
- **THEN** both rows have "New account" selected

#### Scenario: One subaccount connected already

- **GIVEN** the subaccount 01 of the account number 9 is connected as "Sparkonto 01", and the open migrated account "Sparen" has the account number 9 without a subaccount number
- **WHEN** the user clicks "Connect..." in "Sparen" and the bank reports the subaccounts 01 and 02
- **THEN** the assistant offers "Sparen" in the row of 02, with "New account" selected

### Requirement: Portfolio accounts

The app SHALL create portfolio accounts of the source as accounts and take over the current positions of each migrated portfolio without a bank access from the export of the positions.

#### Scenario: Positions of a new portfolio

- **GIVEN** the export of the positions has "Example Fund" and "Example Bond 2030" for the portfolio "Depot"
- **WHEN** the migration finishes
- **THEN** "Depot" shows both positions

### Requirement: Positions come over all together

The app SHALL take over the positions of a portfolio all together or not at all. A position with a value that cannot be read, with a field of another type than the export gives, or without a quantity keeps every position of its portfolio out, and the report names that position.

#### Scenario: A position that cannot be read

- **GIVEN** the export of the positions has "Example Fund" for "Depot" and "Example Bond 2030" with a value whose currency is "€"
- **WHEN** the migration finishes
- **THEN** "Depot" takes over neither position
- **AND** the report says that the positions of "Depot" were not migrated, because the position "Example Bond 2030" cannot be read

#### Scenario: A field of another type

- **GIVEN** an earlier run took over 12.5 units of "Example Fund" for "Depot"
- **WHEN** the migration runs again and the export has "Example Bond 2030" without a quantity, or with the number 840 as the currency of its value
- **THEN** "Depot" keeps the 12.5 units of "Example Fund"
- **AND** the report says that the positions of "Depot" were not migrated, because the position "Example Bond 2030" cannot be read

### Requirement: Positions on a later run

The app SHALL replace the positions of a migrated portfolio on a later run by the export, and keep the ID, the asset class, and the comment of each position that it recognizes, as a refresh does.

#### Scenario: A later run

- **GIVEN** an earlier run took over "Example Fund" with 12.5 units, and the user chose the asset class "ETFs" for it
- **WHEN** the migration runs again and the export has 20 units of "Example Fund"
- **THEN** "Example Fund" shows 20 units and keeps the asset class "ETFs"
- **AND** a run with the same export again changes no position and creates no duplicate

#### Scenario: All positions sold

- **GIVEN** an earlier run took over "Example Fund" for "Depot"
- **WHEN** the migration runs again and the export of the positions is an empty list
- **THEN** "Depot" has no positions

### Requirement: Positions of a connected portfolio

The app SHALL keep the positions of a portfolio with a bank access, and the report names no position of it.

#### Scenario: A connected portfolio

- **GIVEN** "Depot" came over in an earlier run and is now connected to its bank, which fetched 3 units of "Bank Fund"
- **WHEN** the migration runs again
- **THEN** "Depot" keeps the 3 units of "Bank Fund", and the report names no position of "Depot"

### Requirement: No readable export of the positions

The app SHALL keep the stored positions of each migrated portfolio without a bank access, and name each one in the report with the reason, when the source gives no export of the positions, when the export cannot be read, or when it has positions and none of them names a portfolio of the export.

#### Scenario: No export of the positions

- **GIVEN** the source exports "Depot" with a balance of 10,000.00 EUR and gives no export of the positions
- **WHEN** the migration finishes
- **THEN** "Depot" exists with a balance of 10,000.00 EUR and its first portfolio history record
- **AND** the report says that the positions of "Depot" were not migrated, because the source did not export them, and asks to connect the portfolio to its bank to fetch its positions
- **AND** the positions that "Depot" has already stay

#### Scenario: No position names a portfolio

- **GIVEN** an earlier run took over "Example Fund" for "Depot"
- **WHEN** the migration runs again and the only position of the export has no account, or the number 3 as its account
- **THEN** "Depot" keeps "Example Fund"
- **AND** the report says that the positions of "Depot" were not migrated, because the export of the positions cannot be read

### Requirement: A position that names no portfolio

The app SHALL leave out a position that names no portfolio of the export and name it in the report. A portfolio that no position names then keeps its stored positions, and the report names it.

#### Scenario: A position of no portfolio

- **GIVEN** an earlier run took over "Example Fund" for "Depot" and "Example Bond 2030" for "Depot 2"
- **WHEN** the migration runs again and the export has "Example Fund" for "Depot" and "Example Bond 2030" for the unknown account "a9"
- **THEN** "Depot" shows "Example Fund", and "Depot 2" keeps "Example Bond 2030"
- **AND** the report says that the position "Example Bond 2030" names no portfolio of the export, and that the positions of "Depot 2" were not migrated, because the export has positions that name no portfolio

### Requirement: Values of migrated positions

The app SHALL take over the name, ISIN, and security number of each migrated position, the quantity as units or as a nominal amount with its currency, the price with its day, the purchase price, the value, and the comment, with every decimal place of the export. A nominal amount has its prices in percent. A price or a value without a currency is in the currency of the account.

#### Scenario: Positions in the export

- **GIVEN** the export of the positions has for "Depot" 12.5 units of "Example Fund", ISIN "DE000A0SYN01", at a price of 80.25 EUR of 11 December 2026, with a purchase price of 70.10 EUR, a value of 1.003,13 EUR, and the comment "Savings plan"
- **AND** a nominal amount of 1.000,00 EUR of "Example Bond 2030" at 98.2 percent, with a purchase price of 99 percent and a value of 982,00 EUR
- **WHEN** the migration finishes
- **THEN** "Depot" shows both positions with these values, without rounding the quantity or the prices
- **AND** the bond shows a loss of 8,00 EUR
- **AND** the report names no position of "Depot"

### Requirement: Asset classes of migrated positions

The app SHALL show each migrated position under "Others" until the user chooses its asset class, because the app has its own asset classes, and the report says once that the asset classes of the source were not migrated.

#### Scenario: Asset classes of the source

- **GIVEN** "Example Fund" has the asset class "Funds" in the source
- **WHEN** the migration finishes
- **THEN** "Example Fund" shows under "Others"
- **AND** the report says once that the asset classes were not migrated, because the app has its own, and that each position shows under "Others" until the user chooses its asset class

### Requirement: Report

The app SHALL show a report after the import. For each account it lists the number of migrated transactions and the balance without pending transactions next to the numbers of the source, and it lists what was not migrated with the reason. The user can save the report as a text file.

#### Scenario: Pending transactions are no mismatch

- **GIVEN** the account "Giro" has a balance of 1.000,00 € and one pending transaction of -30,00 € in the source
- **WHEN** the migration finishes
- **THEN** the report shows 1.000,00 € for "Giro" next to the balance of the source, 1.000,00 €, as a match

#### Scenario: Two source accounts share an existing target

- **GIVEN** the source accounts "Giro" with 3 transactions and 1.234,56 EUR and "Savings" with 1 transaction and 500,00 EUR both have the IBAN DE02120300000000202051
- **AND** the existing account "Mein Giro" has that IBAN
- **WHEN** the migration finishes
- **THEN** the report lists "Giro" with 3 of 3 transactions and its source balance of 1.234,56 EUR, and "Savings" with 1 of 1 transaction and its source balance of 500,00 EUR
- **AND** one note says '2 source accounts, "Giro", "Savings", were merged into "Mein Giro". Each line shows the source balance; only transactions are compared.'
- **AND** a missing transaction makes only its source account differ

#### Scenario: Identical rows of sources that share a target

- **GIVEN** "Giro" and "Savings" each export one booked transaction of -5,00 EUR with the same date and purpose into one existing account
- **WHEN** only the transaction of "Savings" is stored
- **THEN** the report shows "Giro" with 0 of 1 transactions as a difference and "Savings" with 1 of 1 as a match

#### Scenario: A shared target keeps a row no longer in the source

- **GIVEN** a shared target still holds one migrated transaction that neither source exports any more
- **WHEN** the migration finishes
- **THEN** the shared target note also says "The target also holds 1 migrated transaction no longer in the source export."
- **AND** the report does not assign that transaction to an unknown source account

#### Scenario: Everything matches

- **WHEN** all counts and balances equal those of the source
- **THEN** the report shows a match for every account

#### Scenario: Not migrated

- **WHEN** the migration finishes
- **THEN** the report names login data, templates, standing orders, and statements as not migrated, each with one sentence that says why or what to do
- **AND** the login data note says to connect each migrated account to its bank with "Connect..." in the header of the account
- **AND** the templates note says to use "Export Transfer Templates..." in the source app to keep them
- **AND** the statements note says to use "Show in Finder..." on "Statements" in the source app to find the statement files and copy them to keep them

#### Scenario: Budgets in a version without budgets

- **GIVEN** a version of the app without budgets, and a source in which "Food" has a budget of 200,00 € per month and "Leisure" has a budget of 50,00 € per month
- **WHEN** the migration finishes
- **THEN** the report says that 2 categories have a budget in the source and that the app did not take the budgets over
- **AND** the report promises no later step

#### Scenario: Icons

- **WHEN** the migration finishes for a source in which every account and category has an icon
- **THEN** the report says that the app takes the color of each icon and shows its own icons instead of the pictures

### Requirement: Accounts with the same name in the report

The app SHALL tell accounts of the source with the same name apart in the report by the name of their group, by the last four characters of their account number when they share the group too, and by their place among them from the second on when neither tells them apart.

#### Scenario: Same name in two groups

- **GIVEN** the source has the group "Private" with the accounts "Giro" with the IBAN DE02120300000000202051 and "Giro" with the account number 1234567890, and the group "Business" with the account "Giro"
- **WHEN** the migration finishes
- **THEN** the report lists "Giro (Private, …2051)", "Giro (Private, …7890)", and "Giro (Business)"
- **AND** the three accounts keep the name "Giro"

#### Scenario: Accounts that nothing tells apart

- **GIVEN** the group "Private" holds two accounts "Savings" without an account number, and two accounts "Cash" without a group or an account number follow
- **WHEN** the migration finishes
- **THEN** the report lists "Savings (Private)", "Savings (Private, 2)", "Cash", and "Cash (2)"

### Requirement: The report contains no secrets

The app SHALL write account names, counts, balances, and rule notes to the report and no login data. Before saving, the report warns that it contains account names, balances, the end of the account number of accounts with the same name, and account numbers and IBANs from rules.

#### Scenario: Save the report

- **WHEN** the user chooses "Save Report..."
- **THEN** the app says "The report contains account names, balances, the end of the account number of accounts with the same name, and account numbers and IBANs from rules."
- **AND** the message says "Anyone who can open the file can read them."
- **AND** the app saves it only after the user confirms

### Requirement: Category colors

The app SHALL give each category the color it has in the source. The export of the source has no color, but the source draws the icon of a category in its color, so the app takes the color of the icon. A later run gives the color to categories of an earlier run that have no color of their own.

#### Scenario: Category colors

- **GIVEN** "Food" has a blue icon in the source, and an earlier run created "Pets" without a color and the user then colored it green
- **WHEN** the migration runs again
- **THEN** "Food" is blue and "Pets" stays green
