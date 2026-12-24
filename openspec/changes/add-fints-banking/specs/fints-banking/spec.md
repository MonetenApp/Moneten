# Spec Delta

## Purpose

FinTS is the standard interface of German banks for banking software. This capability defines what the app reads through FinTS 3.0 with PIN and TAN, which are accounts, balances, and transactions, and how it reports what the bank answers.

## ADDED Requirements

### Requirement: Find the FinTS address of a bank

The app SHALL take the FinTS address of a bank from its bank directory by Bankleitzahl. The user does not enter an address. A bank without a FinTS address in the directory cannot be reached through FinTS.

#### Scenario: Known bank

- **WHEN** the user sets up an access for the Bankleitzahl 12030000
- **THEN** the app contacts the FinTS address that the bank directory holds for 12030000

#### Scenario: Address changed by the bank

- **GIVEN** an update of the bank directory holds a new FinTS address for "Musterbank"
- **WHEN** the next refresh of an account at "Musterbank" runs
- **THEN** the app contacts the new address and the user does nothing

### Requirement: Use the current FinTS address of flatexDEGIRO Bank

The app SHALL use the FinTS address `https://banking.flatexdegiro.com/hbci` for the Bankleitzahlen 10130800, 30330800, and 76030800 of flatexDEGIRO Bank. The bank list that the project publishes between releases holds this address for the three Bankleitzahlen, also when the bank list of hbci4java holds an older address, none, or no entry. Every other Bankleitzahl keeps the address of the bank list of hbci4java.

#### Scenario: Older address in the bank list of hbci4java

- **GIVEN** the bank list of hbci4java holds `https://konto.biw-bank.de/hbci/` for 10130800
- **WHEN** the project builds the bank list that it publishes
- **THEN** the published list holds `https://banking.flatexdegiro.com/hbci` for 10130800

#### Scenario: No address or no entry in the bank list of hbci4java

- **GIVEN** the bank list of hbci4java holds 30330800 without a FinTS address and does not list 76030800
- **WHEN** the project builds the bank list that it publishes
- **THEN** the published list holds `https://banking.flatexdegiro.com/hbci` for 30330800 and for 76030800

#### Scenario: Neighbor Bankleitzahl

- **GIVEN** the bank list of hbci4java holds `https://www.bv-activebanking.de/hbciTunnel/hbciTransfer.jsp` for 10130600
- **WHEN** the project builds the bank list that it publishes
- **THEN** the published list holds the same address for 10130600

#### Scenario: Refresh after the bank list arrived

- **GIVEN** an access at 10130800 stored `https://konto.biw-bank.de/hbci/`, and the app installed the published bank list
- **WHEN** the next refresh of the access runs
- **THEN** the app contacts `https://banking.flatexdegiro.com/hbci`

### Requirement: Identify the app as a registered product

The app SHALL send its product registration number and its version in every FinTS dialog.

#### Scenario: Dialog start

- **WHEN** the app opens a dialog with a bank
- **THEN** the first message contains the registration number of the app and the app version

### Requirement: FinTS messages travel over HTTPS only

The app SHALL send FinTS messages only to an address that starts with `https`, and it SHALL refuse to connect when the bank directory holds another kind of address.

#### Scenario: Plain HTTP address

- **GIVEN** a bank directory entry with an address that starts with `http://`
- **WHEN** the user sets up an access for that bank
- **THEN** the app refuses the connection and says that the bank offers no encrypted FinTS address

### Requirement: List the accounts of a login

The app SHALL read from the bank all accounts that belong to a login, each with its product name, account type, IBAN and BIC or account number, owner name, and currency.

#### Scenario: Login with three products

- **GIVEN** the login "erika77" has a giro account, a savings account in euro, and a credit card
- **WHEN** the app lists the accounts of the login
- **THEN** it reports three accounts with the types "Giro account", "Savings account", and "Credit card"

### Requirement: Account that the bank lists without an account number

The app SHALL take the bank code and the account number of an account from its German IBAN when the bank lists the account without an account number.

#### Scenario: IBAN alone

- **GIVEN** the bank lists "Giro" with the IBAN DE02120300000000202051 and without an account number, and then "Savings" with the account number 4711223344
- **WHEN** the user adds both accounts and refreshes them
- **THEN** "Giro" has the account number 202051
- **AND** both accounts show their new balance and transactions

#### Scenario: Subnumber in the IBAN

- **GIVEN** the bank lists an account with the IBAN DE72120300000020205101 and without an account number, and its balance names 202051/01
- **WHEN** the user refreshes the account
- **THEN** the account shows its new balance and transactions

#### Scenario: Another subaccount than the one of the IBAN

- **GIVEN** the bank lists an account with the IBAN DE72120300000020205101 and without an account number, and its balance names 202051/00
- **WHEN** the user refreshes the account
- **THEN** the account keeps its balance and its transactions and shows an error

### Requirement: Entry of the account list for no account

The app SHALL leave out an entry of the account list that has neither an account number nor a German IBAN, and SHALL list every account behind it.

#### Scenario: Entry for orders without an account

- **GIVEN** the bank lists an entry without an account number and without an IBAN, and then "Giro"
- **WHEN** the user adds the login
- **THEN** the setup lists "Giro" and no other account

### Requirement: Account that the bank lists without a bank code

The app SHALL use the bank code of the access for an account that the bank lists with an account number, but without a bank code and without an IBAN.

#### Scenario: Loan without a bank code

- **GIVEN** the bank with the Bankleitzahl 12030000 lists "Loan" with the account number 8877665544 and without a bank code
- **WHEN** the user refreshes "Loan"
- **THEN** the order for the balance names the account 8877665544 at the bank 12030000
- **AND** "Loan" shows its new balance

### Requirement: BIC of the bank of the account

The app SHALL take a BIC that the bank does not send from the bank list by the bank code in the German IBAN of the account. When there is no such IBAN or the bank list does not have its bank code, the bank code that the bank lists for the account counts, and then the one of the access.

#### Scenario: Account of a partner bank

- **GIVEN** the login at the bank with the Bankleitzahl 12030000 lists an account with the bank code 30330800 and without a BIC
- **WHEN** the user refreshes the account
- **THEN** its orders hold the BIC `BIWBDE33303`

#### Scenario: Bank code that differs from the IBAN

- **GIVEN** the bank lists an account with the bank code 30330800 and the IBAN DE02120300000000202051, and without a BIC
- **WHEN** the user refreshes the account
- **THEN** its orders hold the BIC `BYLADEM1001`

#### Scenario: Account with the bank code of a merged bank

- **GIVEN** the login at the bank with the Bankleitzahl 12030000 lists an account with the bank code 12030001, which the bank list does not have
- **WHEN** the user refreshes the account
- **THEN** its orders hold the BIC `BYLADEM1001`

### Requirement: Correct a BIC that the bank no longer uses

The app SHALL store the BIC `GENODEF1ETK` for an account of a login at the Bankleitzahl 83094495 when the bank sends the old BIC `GENODEF1ESN` for it. Any other BIC stays as the bank sends it.

#### Scenario: Old BIC of the bank

- **GIVEN** the bank with the Bankleitzahl 83094495 lists the account DE02120300000000202051 with the BIC `GENODEF1ESN`
- **WHEN** the setup adds the account
- **THEN** the account has the BIC `GENODEF1ETK`

#### Scenario: Same BIC at another bank

- **GIVEN** a bank with the Bankleitzahl 12030000 lists an account with the BIC `GENODEF1ESN`
- **WHEN** the setup adds the account
- **THEN** the account has the BIC `GENODEF1ESN`

### Requirement: Accounts of the partners of a cooperative bank

The app SHALL fetch the accounts of the partners that a cooperative bank on a host that ends in `.atruvia.de` or `.bankenit.de` lists for the login, such as a building savings contract of Bausparkasse Schwäbisch Hall or a fund depot of Union Investment, and offer them in the account selection with their balance or value.

#### Scenario: Building savings contract

- **GIVEN** a Volksbank lists a building savings contract of Bausparkasse Schwäbisch Hall with a balance of 4.250,00 € for the login
- **WHEN** the user looks for new accounts
- **THEN** the list offers "Bausparvertrag" with 4.250,00 €

#### Scenario: Fund depot

- **GIVEN** a Volksbank lists a fund depot of Union Investment with a value of 1.200,00 € for the login
- **WHEN** a refresh of the depot ends
- **THEN** the depot is a portfolio with the value 1.200,00 €

### Requirement: Use only what the bank allows

The app SHALL read from the bank which operations the bank offers and which of them each account allows, and it SHALL not send an operation that is not allowed. The user parameters say what a missing operation means: with the usage 0 it is not allowed, and with the usage 1 only the bank can tell ("Ask once for transactions that an incomplete list leaves out"). When the user asks for such an operation, the app says which operation the FinTS server of the bank does not support for which account.

#### Scenario: Account without transactions

- **GIVEN** the bank allows the balance and no transaction list for the account "Loan", and its user parameters have the usage 0
- **WHEN** the user refreshes "Loan"
- **THEN** the app fetches the balance only
- **AND** the account view says that the bank provides no transactions for this account

#### Scenario: Bank adds an operation later

- **GIVEN** the bank starts to offer CAMT transactions
- **WHEN** the next dialog with the bank runs
- **THEN** the app uses CAMT from then on without a new setup

### Requirement: Fetch the balance separately

The app SHALL fetch the balance of each account with its date and currency in its own request and store it even when the transaction list of that account cannot be fetched.

#### Scenario: Balance and transactions

- **WHEN** the app refreshes "Giro"
- **THEN** it stores the balance that the bank reports, for example 2.340,15 € on 07.11.2026, and the new transactions

#### Scenario: Transaction request fails

- **GIVEN** the bank answers the balance request and rejects the transaction request with an error
- **WHEN** the refresh ends
- **THEN** "Giro" shows the new balance and the error of the transaction request

### Requirement: Prefer CAMT over MT940

The app SHALL fetch transactions in the CAMT format when the bank offers it for the account, and in the MT940 format otherwise. An account without an IBAN is the exception ("MT940 for an account without an IBAN"). Both formats lead to the same fields in the transaction list.

#### Scenario: Bank offers both

- **GIVEN** the bank offers CAMT and MT940 for "Giro" and sends its international account data, the IBAN DE02120300000000202051 and the BIC BYLADEM1001
- **WHEN** the app fetches the transactions of "Giro"
- **THEN** it requests CAMT

#### Scenario: Bank offers MT940 only

- **GIVEN** the bank offers only MT940 for "Savings"
- **WHEN** the app fetches the transactions of "Savings"
- **THEN** it requests MT940 and shows booking date, value date, amount, counterparty, and purpose

### Requirement: Keep an IBAN that the bank sent

The app SHALL keep the IBAN that the bank sent for an account when the bank leaves it out of a later answer. An IBAN that the bank sends later replaces it.

#### Scenario: The bank sends the IBAN once

- **GIVEN** the bank sent the IBAN DE02120300000000202051 without a BIC in the first refresh of "Giro" and never again
- **WHEN** the user refreshes "Giro" two more times
- **THEN** each refresh fetches the balance and the transactions of "Giro"

### Requirement: IBAN of the app for an account that the bank sends without one

The app SHALL refresh an account for which the bank never sent an IBAN with the IBAN that the app holds for the account, when that IBAN fits. An IBAN fits when its check digits are right, its country is the country of the account at the bank, and a German IBAN contains the bank code and the account number that the bank lists.

#### Scenario: The app knows the IBAN

- **GIVEN** the bank lists the account 202051 with the bank code 12030000 and without an IBAN
- **AND** "Giro" in the app is that account and has the IBAN DE02120300000000202051
- **WHEN** the user refreshes "Giro" three times
- **THEN** each refresh fetches the balance and the transactions of "Giro"

#### Scenario: The IBAN has another account number

- **GIVEN** the bank lists the account 4711223344 without an IBAN, and the app holds the IBAN DE02120300000000202051 for it
- **WHEN** the user refreshes the account
- **THEN** the app does not send that IBAN to the bank

### Requirement: No computed IBAN

The app SHALL never compute an IBAN from the bank code and the account number.

#### Scenario: Nobody knows the IBAN

- **GIVEN** the bank lists the account 202051 with the bank code 12030000 and without an IBAN, and the app holds no IBAN for it
- **WHEN** the user refreshes the account
- **THEN** the app sends no IBAN to the bank

### Requirement: The IBAN of one account never names another

The app SHALL send an IBAN to the bank only for the one account that it belongs to. When the bank lists the account number of an IBAN more than once, also with other subnumbers, only the bank can say which account the IBAN names.

#### Scenario: Two accounts with one account number

- **GIVEN** the bank lists the account 202051 twice, in EUR with the IBAN DE02120300000000202051 and in USD without an IBAN
- **WHEN** the user refreshes both accounts, in any order
- **THEN** the orders for the account in USD do not contain the IBAN

#### Scenario: The app holds the IBAN of another subaccount

- **GIVEN** the bank lists 202051/00 without an IBAN and 202051/01 with the IBAN DE02120300000000202051, and the app holds that IBAN for both accounts
- **WHEN** the user refreshes both accounts, in any order
- **THEN** the orders for 202051/00 do not contain the IBAN

### Requirement: IBAN of the SEPA account data for the right subaccount

The app SHALL give an IBAN that the bank sends only with its SEPA account data to the account with the same country, bank code, account number, and subnumber. The only entry for the only account with a number belongs to it, unless its subnumber is another number than the one of the account, where no subnumber is 0.

#### Scenario: Two subaccounts

- **GIVEN** the bank lists 202051/00 with a balance of 100,01 € and 202051/01 with a balance of 200,02 €, both without an IBAN
- **AND** its SEPA account data has the IBAN DE02120300000000202051 for 202051/00 and DE72120300000020205101 for 202051/01
- **WHEN** the user refreshes both accounts three times, in any order
- **THEN** each refresh shows 100,01 € for 202051/00 and 200,02 € for 202051/01

#### Scenario: One account with a subnumber on one side only

- **GIVEN** the bank lists only 202051 without a subnumber, and its SEPA account data has the IBAN DE02120300000000202051 for 202051/00
- **WHEN** the user refreshes the account
- **THEN** the orders contain the IBAN

#### Scenario: Giro and securities account with one number

- **GIVEN** the bank lists the number 202051 for a giro account and for a securities account, and its SEPA account data has one IBAN for this number
- **WHEN** the user refreshes both accounts
- **THEN** only the orders for the giro account contain the IBAN

### Requirement: IBAN without a subnumber

The app SHALL give an IBAN that the SEPA account data has without a subnumber to the main account of the number, which has the subnumber 0 or none, unless the IBAN itself holds the subnumber of a subaccount.

#### Scenario: Main account and subaccount

- **GIVEN** the bank lists 202051/00 with a balance of 100,01 € and 202051/01, both without an IBAN, and its SEPA account data has only the IBAN DE02120300000000202051 for 202051 without a subnumber
- **WHEN** the user adds 202051/00 and refreshes it three times
- **THEN** the orders for 202051/00 contain the IBAN
- **AND** each refresh shows 100,01 € for 202051/00

#### Scenario: IBAN that holds a subnumber

- **GIVEN** the bank lists 202051/00 and 202051/01 without an IBAN, and its SEPA account data has only the IBAN DE72120300000020205101 for 202051 without a subnumber
- **WHEN** the app lists the accounts of the login
- **THEN** 202051/01 has the IBAN and 202051/00 has none

### Requirement: No IBAN when nothing tells its account

The app SHALL leave out an IBAN of the SEPA account data that can belong to several subaccounts when the user adds the accounts.

#### Scenario: No main account

- **GIVEN** the bank lists 202051/01 and 202051/02 without an IBAN, and its SEPA account data has only the IBAN DE02120300000000202051 for 202051 without a subnumber
- **WHEN** the user adds both accounts
- **THEN** neither account has an IBAN

#### Scenario: Only one account left

- **GIVEN** the bank lists 202051/01 and 202051/02 without an IBAN
- **AND** its SEPA account data has the IBAN DE02120300000000202051 for 202051 without a subnumber, and an entry without an IBAN for 202051/02
- **WHEN** the user adds both accounts
- **THEN** 202051/01 has the IBAN

### Requirement: No data of another subaccount

The app SHALL store nothing for an account when the balance that the bank sends names another subnumber than the one of the account, where 0, 00, and no subnumber are the same.

#### Scenario: Balance of another subaccount

- **GIVEN** the bank lists 202051/00 and 202051/01, and answers the order for the balance of 202051/00 with a balance that names 202051/01
- **WHEN** the user refreshes both accounts
- **THEN** 202051/01 shows its new balance
- **AND** 202051/00 keeps its balance and its transactions and shows an error

#### Scenario: Number that holds the digits of another subaccount

- **GIVEN** the bank lists the account 20205101/02 without an IBAN, and answers the order for its balance with a balance that names 202051/01
- **WHEN** the user refreshes the account
- **THEN** the account keeps its balance and its transactions and shows an error

#### Scenario: Balance of another subaccount without its date

- **GIVEN** the bank lists 202051/00 and 202051/01
- **WHEN** a refresh of 202051/01 gets 3 transactions and a balance that names 202051/00 and has no date
- **THEN** 202051/01 keeps its balance and its transactions and shows an error

#### Scenario: Balance of a subaccount in the currency of the account

- **GIVEN** the bank lists 202051/00 in USD and 202051/00 in EUR, and answers the order for the balance of the account in USD with 300,03 $ for 202051/01
- **WHEN** the user refreshes the account in USD
- **THEN** the account keeps its balance and its transactions and shows an error

#### Scenario: Subnumber written differently

- **GIVEN** the bank lists 202051/00, and answers the order for its balance with 100,01 € for 202051/0
- **WHEN** the user refreshes the account
- **THEN** the account shows 100,01 €

#### Scenario: Only account with its number

- **GIVEN** the bank lists only 202051 without a subnumber, and answers the order for its balance with 200,02 € for 202051/01
- **WHEN** the user refreshes the account
- **THEN** the account keeps its balance and its transactions and shows an error

### Requirement: Accounts in two currencies with one number

The app SHALL give the only IBAN that the SEPA account data has for a number and a subnumber to the euro account when the bank lists this number and subnumber in euro and in other currencies.

#### Scenario: Euro and US dollar

- **GIVEN** the bank lists 202051/00 in USD with a balance of 300,03 $ and in EUR with a balance of 100,01 €, and its SEPA account data has one IBAN for 202051/00
- **WHEN** the user adds both accounts and refreshes them three times
- **THEN** each refresh shows 100,01 € for the account in EUR and 300,03 $ for the account in USD
- **AND** only the orders for the account in EUR contain the IBAN

### Requirement: Accounts with one number and subnumber stay apart

The app SHALL give one of the IBANs to the account that the bank lists first when the SEPA account data has several IBANs for a number and a subnumber that the bank lists in several currencies.

#### Scenario: The last IBAN belongs to the first account

- **GIVEN** the bank lists 202051/00 in EUR with a balance of 100,01 € and then 202051/00 in USD with a balance of 300,03 $, both without an IBAN
- **AND** its SEPA account data has first DE64120300000000202099, which belongs to the account in USD, and then DE02120300000000202051, which belongs to the account in EUR, both for 202051/00
- **WHEN** the user adds both accounts and refreshes them three times
- **THEN** the account in EUR has the IBAN DE02120300000000202051, and the account in USD has none
- **AND** each refresh shows 100,01 € for the account in EUR and 300,03 $ for the account in USD

#### Scenario: The last IBAN belongs to the second account

- **GIVEN** the bank lists 202051/00 in EUR with a balance of 100,01 € and then 202051/00 in USD with a balance of 300,03 $, both without an IBAN
- **AND** its SEPA account data has first DE02120300000000202051, which belongs to the account in EUR, and then DE64120300000000202099, which belongs to the account in USD, both for 202051/00
- **WHEN** the user adds both accounts and refreshes them three times
- **THEN** the account in EUR has the IBAN DE64120300000000202099, gets no balance and no transactions, and shows an error
- **AND** each refresh shows 300,03 $ for the account in USD, which has no IBAN

#### Scenario: IBAN of an earlier version for the account in US dollars

- **GIVEN** the bank lists 202051/00 in USD with a balance of 300,03 $ and then 202051/00 in EUR with a balance of 100,01 €, both without an IBAN
- **AND** its SEPA account data has only DE64120300000000202099 for 202051/00, which belongs to the account in USD, and an earlier version added the account in USD with this IBAN
- **WHEN** the user refreshes both accounts three times
- **THEN** the orders for the account in USD contain DE64120300000000202099
- **AND** each refresh shows 300,03 $ for the account in USD and 100,01 € for the account in EUR

### Requirement: No data of the account in another currency

The app SHALL store nothing for an account that shares its number and subnumber with an account in another currency when the bank answers with a balance or a transaction in another currency than the one of the account.

#### Scenario: Balance of the euro account for the US dollar account

- **GIVEN** the bank lists 202051/00 in EUR and in USD, and answers the order for the account in USD, which has no IBAN, with a balance in EUR
- **WHEN** the user refreshes both accounts
- **THEN** the account in EUR shows its new balance
- **AND** the account in USD keeps its balance and its transactions and shows an error

### Requirement: IBAN of the account data stays

The app SHALL keep an IBAN that the bank sends with the account data when the SEPA account data has another one for the account.

#### Scenario: Two different IBANs

- **GIVEN** the account data has the IBAN DE02120300000000202051 for 202051/00, and the SEPA account data has DE72120300000020205101 for it
- **WHEN** the user refreshes 202051/00
- **THEN** the orders contain DE02120300000000202051

### Requirement: Correct an IBAN that an earlier version gave to the wrong subaccount

The app SHALL ask the bank once more for the account data and the SEPA account data when accounts of an access share a number and an earlier version stored an IBAN of the SEPA account data for one of them.

#### Scenario: Wrong IBAN in the stored state

- **GIVEN** an earlier version stored the IBAN of 202051/01 for 202051/00
- **WHEN** the user refreshes both accounts three times
- **THEN** each refresh shows the balance of 202051/00 for 202051/00 and the one of 202051/01 for 202051/01
- **AND** only the first refresh asks for the SEPA account data, with one more login

#### Scenario: Access without a shared number

- **GIVEN** an earlier version stored an access whose accounts all have different numbers
- **WHEN** the user refreshes the access
- **THEN** the app does not ask for the SEPA account data again

### Requirement: Ask once for SEPA account data that the bank refuses

The app SHALL ask again for the SEPA account data that the bank refused for an access of an earlier version only when the user looks for new accounts or the bank has sent new bank parameters.

#### Scenario: Three refreshes

- **GIVEN** an earlier version added 202051/00 with an IBAN, the bank also lists 202051/01, and it refuses the request for the SEPA account data
- **WHEN** the user refreshes the account three times
- **THEN** only the first refresh asks for the SEPA account data, with one more login

#### Scenario: After a look for new accounts

- **GIVEN** the bank refused the SEPA account data in the first refresh
- **WHEN** the user looks for new accounts and then refreshes the account twice
- **THEN** the look for new accounts asks for the SEPA account data, and the two refreshes do not

#### Scenario: New bank parameters

- **GIVEN** the bank refused the SEPA account data while its bank parameters had the version 78
- **WHEN** a refresh brings the version 79, and the user refreshes the access twice more
- **THEN** only the first of these two refreshes asks for the SEPA account data

### Requirement: No data of another subaccount for an account with a wrong IBAN

The app SHALL show an error for an account that an earlier version added with an IBAN that the bank gives to another subaccount, also to one that the bank does not list for the login, until the user looks for new accounts of the access and the bank lists the other subaccount.

#### Scenario: Account added with the wrong IBAN

- **GIVEN** an earlier version added 202051/00 with the IBAN of 202051/01
- **WHEN** the user refreshes the account
- **THEN** the account gets no balance and no transactions
- **AND** in English the error is "The bank does not confirm that this account has this IBAN. Choose “Look for New Accounts...” to see the accounts that the bank lists."

#### Scenario: IBAN of a subaccount that the bank does not list

- **GIVEN** the bank lists 202051/00 and 202051/01, an earlier version added 202051/00 with DE64120300000000202099, and the SEPA account data of the bank has this IBAN for 202051/02
- **WHEN** the user refreshes the account three times
- **THEN** the account gets no balance and no transactions, and each refresh shows the error
- **AND** the same is true after a look for new accounts

#### Scenario: Error in the language of the app

- **GIVEN** the refresh of the account failed with this error while the app was in English
- **WHEN** the user switches the app to German and starts it again
- **THEN** the error is "Die Bank bestätigt nicht, dass dieses Konto diese IBAN hat. Wählen Sie „Nach neuen Konten suchen...“, um die Konten zu sehen, die die Bank auflistet."

#### Scenario: After a look for new accounts

- **GIVEN** the account with the IBAN of 202051/01 shows this error
- **WHEN** the user looks for new accounts and refreshes the account
- **THEN** the account shows the balance of 202051/01, which its IBAN names

#### Scenario: The app also has the other subaccount

- **GIVEN** the app holds an account with the IBAN of 202051/01, which an earlier version added as 202051/00, and also holds 202051/01 by its number
- **WHEN** the user looks for new accounts and refreshes both accounts
- **THEN** the account that the app holds as 202051/01 shows the balance of 202051/01
- **AND** the error of the other one is "Two accounts of this access are the same account at the bank."

### Requirement: Keep an IBAN of an earlier version that no other account has

The app SHALL keep an IBAN for the account for which an earlier version listed it when the SEPA account data does not name another account for it.

#### Scenario: Nothing tells whose IBAN it is

- **GIVEN** an earlier version added 202051/01 with the IBAN DE02120300000000202051, the bank also lists 202051/02, and its SEPA account data has the IBAN without a subnumber
- **WHEN** the user refreshes the account three times
- **THEN** the orders contain the IBAN, and each refresh shows the balance of the account
- **AND** the account gets no data when the balance names 202051/02

#### Scenario: The bank refuses the SEPA account data

- **GIVEN** an earlier version added 202051/00 with the IBAN DE02120300000000202051, and the bank refuses the request for the SEPA account data
- **WHEN** the user refreshes the account
- **THEN** the orders contain the IBAN

#### Scenario: Securities account with the IBAN of a subaccount

- **GIVEN** an earlier version added the securities account 202051 with the IBAN of 202051/01
- **WHEN** the user refreshes the securities account
- **THEN** the app orders the securities of the account 202051 by its number

### Requirement: One account of the bank for each account of a refresh

The app SHALL read each account of the bank for at most one account of the app in a refresh.

#### Scenario: One account added twice

- **GIVEN** the app holds the account 202051 of the bank twice, once by its IBAN and once by its number
- **WHEN** the user refreshes both
- **THEN** the account with the IBAN shows its new balance and transactions
- **AND** the error of the other one is "Two accounts of this access are the same account at the bank."

### Requirement: Orders with the account number for an account without an IBAN

The app SHALL fetch the balance and the transactions of an account without a known IBAN with the versions of the orders that name the account by its account number, when the bank offers such versions.

#### Scenario: Older version of the balance offered

- **GIVEN** the bank offers the balance in the versions 6 and 8, and neither the bank nor the app knows the IBAN of "Savings"
- **WHEN** the user refreshes "Savings"
- **THEN** the app requests the balance in the version 6

### Requirement: MT940 for an account without an IBAN

The app SHALL prefer MT940 over CAMT for an account without a known IBAN when the bank offers MT940 in a version that names the account by its account number, because CAMT needs the IBAN at most banks.

#### Scenario: Bank offers both without an IBAN

- **GIVEN** the bank offers CAMT, and MT940 in the version 5, and neither the bank nor the app knows the IBAN of "Savings"
- **WHEN** the user refreshes "Savings"
- **THEN** the app requests the transactions in MT940

### Requirement: Account number alone in an order that has a place for the IBAN

The app SHALL name an account without a known IBAN by its account number alone, without the BIC, in an order that has a place for the IBAN, when the SEPA parameters of the bank allow the account number and the bank offers no version of the order that needs no IBAN.

#### Scenario: Bank allows the account number

- **GIVEN** the bank offers the balance only in the version 8 and the transactions only in CAMT, and its parameters allow the account number
- **AND** neither the bank nor the app knows the IBAN of "Savings" with the account number 202051
- **WHEN** the user refreshes "Savings"
- **THEN** both orders name the account 202051 and hold no IBAN and no BIC
- **AND** "Savings" shows its new balance and transactions

#### Scenario: Bank forbids the account number

- **GIVEN** the same bank, whose parameters do not allow the account number
- **WHEN** the user refreshes "Savings"
- **THEN** "Savings" fails with the error that the bank did not send the IBAN

#### Scenario: The app knows the IBAN

- **GIVEN** the same bank, whose parameters allow the account number, and the app holds the IBAN DE02120300000000202051 for "Savings"
- **WHEN** the user refreshes "Savings"
- **THEN** both orders hold the IBAN DE02120300000000202051

### Requirement: An order that the app cannot build fails alone

The app SHALL run the other orders and refresh the other accounts of the login when it cannot build an order for an account.

#### Scenario: One account without an IBAN

- **GIVEN** the bank offers the balance and the transactions only with the IBAN, sends the IBAN of "Giro", and sends none for "Savings", whose IBAN the app does not know
- **WHEN** the user refreshes both accounts
- **THEN** "Giro" shows its new balance and transactions, and "Savings" shows an error

#### Scenario: Only the transactions need the IBAN

- **GIVEN** the bank offers the balance with the account number and the transactions only in CAMT, and neither the bank nor the app knows the IBAN of "Savings"
- **WHEN** the user refreshes "Savings"
- **THEN** "Savings" shows its new balance and the error that the bank did not send the IBAN

### Requirement: Error of an order that the app cannot build

The app SHALL say in the error of the account what is missing for the order, in the language that the app has when it shows the error. When the bank also answered another order of the account with an error, the error of the bank comes first.

#### Scenario: Missing IBAN

- **GIVEN** the refresh of "Savings" failed because its IBAN is missing
- **WHEN** the app shows the error in English
- **THEN** the error is "The bank did not send the IBAN of this account, and its FinTS server needs the IBAN for this request."

#### Scenario: Other language later

- **GIVEN** the refresh of "Savings" failed because its IBAN is missing while the app was in English
- **WHEN** the user switches the app to German and starts it again
- **THEN** the error is "Die Bank hat die IBAN dieses Kontos nicht gesendet, und ihr FinTS-Server braucht die IBAN für diese Abfrage."

### Requirement: Cause of an order that the app cannot build in the log

The app SHALL write the cause of an order that it cannot build to the log without the account number and the IBAN.

#### Scenario: Cause with an account number

- **GIVEN** the cause is "element my.number has an invalid value: 4711" for the account 4711
- **WHEN** the order cannot be built
- **THEN** the log has the cause without 4711

### Requirement: A normal refresh asks for at most 90 days

The app SHALL ask in a normal refresh for the transactions since the last successful fetch of the account with an overlap of 14 days, or from its oldest pending transaction when that is earlier, and for no more than the last 90 days. The bank then needs no TAN for older transactions, and the refresh can remove a pending transaction that the bank dropped. Only when the answer starts after the day of the last successful fetch does the account view say that older transactions may be missing.

#### Scenario: Daily use

- **GIVEN** the last successful fetch of "Giro" was on 01.11.2026
- **WHEN** a refresh runs on 09.11.2026
- **THEN** the app asks for the transactions from 18.10.2026 on

#### Scenario: Old pending transaction

- **GIVEN** the last successful fetch of "Giro" was on 22.11.2026 and "Giro" has a pending transaction of -500,00 € on 01.11.2026
- **WHEN** a refresh runs
- **THEN** the app asks for the transactions from 01.11.2026 on

#### Scenario: Long pause

- **GIVEN** the last successful fetch of "Giro" was 200 days ago
- **WHEN** a normal refresh runs
- **THEN** the app asks for the last 90 days
- **AND** the account view says that older transactions may be missing and names "Refresh Account (enforced)"

#### Scenario: Pause shorter than 90 days

- **GIVEN** today is 16.11.2026 and the last successful fetch of "Giro" was 80 days ago, on 28.08.2026
- **WHEN** a normal refresh runs
- **THEN** the app asks for the transactions from 18.08.2026 on, 90 days ago
- **AND** the account view says nothing about missing older transactions

#### Scenario: Pending transaction older than 90 days

- **GIVEN** the last successful fetch of "Giro" was yesterday and "Giro" has a pending transaction of -500,00 € from 120 days ago
- **WHEN** a normal refresh runs
- **THEN** the app asks for the last 90 days
- **AND** the account view says nothing about missing older transactions

### Requirement: Ask for no more days than the bank offers

The app SHALL ask in a refresh for no transactions from before the first day that the bank parameters offer for the order. The number of days can differ for each order, such as the transactions in MT940, the transactions in CAMT, and a card statement. Bank parameters without this number, or with the number 0, set no limit.

#### Scenario: Bank offers fewer days than the pause

- **GIVEN** the bank parameters offer 30 days of transactions, and the last successful fetch of "Giro" was 60 days ago
- **WHEN** a normal refresh runs
- **THEN** the app asks for the last 30 days
- **AND** the account view says that older transactions may be missing

#### Scenario: Bank offers more days than the pause

- **GIVEN** the bank parameters offer 30 days of transactions, and the last successful fetch of "Giro" was 10 days ago
- **WHEN** a normal refresh runs
- **THEN** the app asks for the last 24 days
- **AND** the account view says nothing about missing older transactions

#### Scenario: Card statement of 30 days

- **GIVEN** the bank parameters offer 30 days of the card statement and 360 days of transactions, and the last successful fetch of "Kreditkarte" was 60 days ago
- **WHEN** a normal refresh runs
- **THEN** the app asks for the last 30 days of "Kreditkarte"
- **AND** the account view says that older transactions may be missing

#### Scenario: Bank parameters without a number of days

- **GIVEN** the bank parameters offer 0 days of transactions, and the last successful fetch of "Giro" was 60 days ago
- **WHEN** a normal refresh runs
- **THEN** the app asks for the last 74 days
- **AND** the account view says nothing about missing older transactions

#### Scenario: Full history without a number of days

- **GIVEN** the bank parameters offer 0 days of transactions in CAMT
- **WHEN** the first refresh of "Giro" runs
- **THEN** the app asks for the transactions without a first day

### Requirement: Keep the pending transactions of days that the bank does not offer

The app SHALL keep a pending transaction from before the first day that the answer of the bank covers, also after a refresh of the full history. The answer covers no day before the first one that the order asked for, and none before the first one that the bank parameters offer on the day of the order. When the order asks for the full history and the answer has an older booked transaction, the answer covers the days from the oldest booked transaction on.

#### Scenario: Enforced refresh at a bank that offers 30 days

- **GIVEN** the bank parameters offer 30 days of transactions, and "Giro" has a pending transaction of -500,00 € from 40 days ago and one of -20,00 € from 10 days ago
- **WHEN** an enforced refresh delivers neither of them and no booked transaction for them
- **THEN** the pending transaction of -500,00 € stays in the list
- **AND** the pending transaction of -20,00 € is gone from the list

#### Scenario: Full history with more days than the bank offers

- **GIVEN** the bank parameters offer 30 days of transactions, and "Giro" has pending transactions of -500,00 € from 60 days ago and of -20,00 € from 40 days ago
- **WHEN** an enforced refresh delivers neither of them, a pending transaction from 70 days ago, and booked transactions from the last 50 days, none of them for the two
- **THEN** the pending transaction of -500,00 € stays in the list
- **AND** the pending transaction of -20,00 € is gone from the list

#### Scenario: Midnight between the order and the answer

- **GIVEN** the bank parameters offer 30 days of transactions, and the last successful fetch of "Giro" was 60 days ago
- **WHEN** the app builds the order on 22.12.2026 and the answer comes on 23.12.2026
- **THEN** the app asks for the transactions from 22.11.2026 on, and the answer covers the days from 22.11.2026 on

### Requirement: The first refresh asks for the full history

The app SHALL ask in the first refresh of a new account for all transactions that the bank keeps. When the bank asks for a TAN or a confirmation for transactions older than 90 days and the user cancels it, the app fetches the last 90 days. The account view then says that older transactions may be missing, until a refresh brings the full history of the account. The note stays with the account.

#### Scenario: Bank keeps 450 days

- **GIVEN** the bank keeps 450 days of transactions and needs no extra TAN after the login
- **WHEN** the first refresh of "Giro" ends
- **THEN** the list of "Giro" starts 450 days ago

#### Scenario: Bank keeps only 30 days

- **GIVEN** the bank parameters offer 30 days of transactions
- **WHEN** the first refresh of "Giro" ends
- **THEN** the list of "Giro" contains the last 30 days
- **AND** the account view says nothing about missing older transactions, because the bank keeps none

#### Scenario: TAN for older transactions canceled

- **WHEN** the bank asks for a TAN for transactions older than 90 days and the user cancels
- **THEN** the list of "Giro" contains the last 90 days
- **AND** the account shows no error
- **AND** the account view says "Older transactions may be missing. Choose “Refresh Account (enforced)” with the Option key to fetch them."

#### Scenario: Confirmation for older transactions canceled before the bank answers

- **GIVEN** the bank asks for a confirmation in the banking app for transactions older than 90 days
- **WHEN** the user rejects the request in the banking app and clicks "Cancel" in the app before the app asks the bank about the confirmation again
- **THEN** the list of "Giro" contains the last 90 days
- **AND** the account shows no error

#### Scenario: The note stays after a lock

- **GIVEN** the account view of "Giro" says that older transactions may be missing
- **WHEN** the user locks the app and unlocks it, or quits the app and starts it again
- **THEN** the account view of "Giro" still says that older transactions may be missing

#### Scenario: The note stays after an export and an import

- **GIVEN** the account view of "Giro" says that older transactions may be missing
- **WHEN** the user chooses "Export All Data..." and imports the file with "Import All Data..." into an empty database
- **THEN** the account view of "Giro" says that older transactions may be missing

#### Scenario: Enforced refresh after the canceled TAN

- **GIVEN** the first refresh of "Giro" brought the last 90 days after the user canceled the TAN for older transactions, and the bank balance and the computed balance of "Giro" are 10.000,00 €
- **WHEN** the user chooses "Refresh Account (enforced)", enters the TAN, and the bank delivers older transactions that add up to -500,00 € with a bank balance of 10.000,00 €
- **THEN** the computed balance of "Giro" is 10.000,00 €, not 9.500,00 €
- **AND** the account view no longer says that older transactions may be missing

### Requirement: Enforced refresh

The app SHALL offer "Refresh Account (enforced)" in the context menu of an account and "Refresh Accounts (enforced)" for a group while the user holds the Option key. The command asks the bank for the full history again. The result contains no transaction twice.

#### Scenario: Close a gap

- **GIVEN** "Giro" has a gap between February and April 2026, and the bank keeps 450 days
- **WHEN** the user chooses "Refresh Account (enforced)" on 09.11.2026 and enters the TAN that the bank asks for
- **THEN** the transactions of the gap are in the list
- **AND** no transaction that was in the list before appears twice

#### Scenario: Option key not held

- **WHEN** the user opens the context menu of "Giro" without the Option key
- **THEN** the menu shows "Refresh Account" and not the enforced command

### Requirement: Say when the bank has no older transactions

The app SHALL tell the user, after a fetch of the full history, the date of the oldest transaction that the bank delivered, and that the bank provides no older transactions.

#### Scenario: Bank keeps 30 days

- **GIVEN** the bank keeps only 30 days
- **WHEN** an enforced refresh ends on 09.11.2026
- **THEN** the app says that the bank provides no transactions before 10.10.2026

### Requirement: Fetch every part of a long answer

The app SHALL request the next part when a bank delivers a transaction list in several parts, until the list is complete, and store the transactions only when all parts arrived.

#### Scenario: List in three parts

- **GIVEN** the bank delivers 1,400 transactions in three parts
- **WHEN** the fetch ends
- **THEN** the account has all 1,400 transactions

### Requirement: Amount limit of a bank answer

The app SHALL fail an account when the bank sends a balance, a value, or a transaction, or a position whose quantity times its price gives an amount, of more than 1,000,000,000,000,000 in the smallest unit of its currency, which is 10.000.000.000.000,00 € for the euro. The app stores nothing of that account from this refresh, and the other accounts of the login refresh as usual.

#### Scenario: Absurd balance

- **WHEN** the bank sends a balance of 50.000.000.000.000.000,00 € for the account "Giro"
- **THEN** the account "Giro" shows that the bank sent an amount that is too large
- **AND** the account "Tagesgeld" of the same login shows its new balance

#### Scenario: Absurd position

- **WHEN** the bank sends a position of 10.000.000.000 units at a price of 10.000.000.000,00 € without a market value for the portfolio "Depot"
- **THEN** the portfolio "Depot" shows that the bank sent an amount that is too large

### Requirement: Currency codes of a bank answer

The app SHALL read each currency that the bank sends for an account, a balance, a transaction, or a position as a code of 3 to 10 letters A to Z and digits that starts with a letter, after trimming and capitals. A missing or empty currency of a balance, a transaction, a value, or accrued interest takes the currency of the account. Any other text fails the account and names the field. The app stores nothing of that account from this refresh, and the other accounts of the login refresh as usual.

#### Scenario: Code in lower case

- **WHEN** the bank sends a transaction of the account "Giro" with the currency "usd"
- **THEN** the transaction is in USD

#### Scenario: Balance without a currency

- **WHEN** the bank sends a balance of 10,00 for the account "Dollar" in USD without a currency
- **THEN** the account "Dollar" shows 10,00 USD

#### Scenario: Transaction currency that is no code

- **WHEN** the bank sends a transaction of the account "Giro" with the currency "€"
- **THEN** the account "Giro" shows "The transaction currency that the bank sent is not a currency code, so nothing of this account was stored."
- **AND** the account "Tagesgeld" of the same login shows its new balance

#### Scenario: Position currency that is no code

- **WHEN** the bank sends a position of the portfolio "Depot" with a price in the currency "US$"
- **THEN** the portfolio "Depot" shows "The price currency that the bank sent is not a currency code, so nothing of this account was stored."
- **AND** the same applies to the balance currency, the quantity currency, the value currency, the accrued interest currency, the purchase price currency, and the exchange rate currency

### Requirement: Currency codes of listed accounts

The app SHALL leave out an account of the list of a login whose currency is not a code of 3 to 10 letters A to Z and digits that starts with a letter, after trimming and capitals, and show a notice that names it. The other accounts of the login can be added, and the app keeps the state of the access. A missing or empty currency is EUR.

#### Scenario: Listed account with a currency that is no code

- **GIVEN** the bank lists the account 202051 in EUR and the account 202051/01 with the currency "€"
- **WHEN** the add account assistant lists the accounts of the login
- **THEN** the assistant offers the account 202051
- **AND** it shows the notice 'The bank listed the account 202051/01 with the currency "€", which is not a currency code, so Moneten leaves it out.'

### Requirement: Mark pending transactions

The app SHALL take over the transactions that a bank reports as not yet booked and mark each of them as pending.

#### Scenario: Card payment not yet booked

- **GIVEN** the bank reports a card payment of -23,80 € as pending
- **WHEN** the refresh ends
- **THEN** the list shows the payment as a pending transaction

#### Scenario: Pending MT942 row of Commerzbank

- **GIVEN** the FinTS server `fints.commerzbank.de` sends a pending MT942 row whose `:61:` line has the value date 14.11.2026, the entry date 15.11 as the expected booking day, the amount -42,00 €, and the name "Stadtwerke Musterstadt"
- **WHEN** the refresh ends
- **THEN** the pending transaction has the booking date 15.11.2026, the value date 14.11.2026, and the name "Stadtwerke Musterstadt"

#### Scenario: Expected booking day in the year before

- **GIVEN** the FinTS server `fints.commerzbank.de` sends a pending MT942 row whose `:61:` line has the value date 02.01.2026 and the entry date 31.12
- **WHEN** the refresh ends
- **THEN** the pending transaction has the booking date 31.12.2025

#### Scenario: Pending Postbank card payment without a name

- **GIVEN** the bank on the host `hbci.postbank.de` reports a pending row with the booking text "Kartenzahlung", no counterparty, the purpose "Kartenzahlung / Buchhandlung Beispiel", and the amount -23,80 €
- **WHEN** the refresh ends
- **THEN** the pending transaction has the name "Buchhandlung Beispiel", the text after the first " / " of the purpose
- **AND** when the bank later books -23,80 € to "Buchhandlung Beispiel", the booked transaction replaces the pending one

#### Scenario: Pending Postbank card payment of one word

- **GIVEN** the bank on the host `hbci.postbank.de` reports a pending row with the booking text "Kartenzahlung", no counterparty, and the purpose "PayPal"
- **WHEN** the refresh ends
- **THEN** the pending transaction has the name "PayPal"
- **AND** a purpose of several words without " / ", a booked row, a row with a counterparty, and a row of another bank keep the name that the bank sent

### Requirement: Date a pending transaction without a date by the refresh

The app SHALL give a pending transaction that the bank sends with neither a booking date nor a value date the day of the refresh as its date.

#### Scenario: Pending CAMT entry without a date

- **GIVEN** the bank sends a pending CAMT entry of -77,77 € to "Hotel Beispiel" with neither a booking date nor a value date
- **WHEN** "Giro" refreshes on 10.11.2026
- **THEN** the list shows the pending transaction of -77,77 € with the date 10.11.2026 and no value date
- **AND** the list shows the other transactions of the answer

#### Scenario: Refresh over midnight

- **WHEN** a refresh asks for the transactions on 10.11.2026 at 23:59 and gets a pending CAMT entry of -77,77 € without a date on 11.11.2026 at 00:01
- **THEN** the pending transaction of -77,77 € has the date 10.11.2026

### Requirement: Store a pending card debit of Targobank as a debit

The app SHALL store a pending transaction of Targobank with a positive amount and no name, no purpose, no booking text, and no IBAN, on an account whose account number has 16 digits, as a pending debit of the same amount with the name "Abbuchung". An access belongs to Targobank by the Bankleitzahl 30020900 or by the FinTS host `fints.targobank.de`.

#### Scenario: Pending card debit without a name

- **GIVEN** the account `0012345678901234` of an access with the Bankleitzahl 30020900 and the FinTS address "https://fints.targobank.de/travicretail_fints30pintanbroker/FinTs30PinTanHttpGate"
- **WHEN** the bank sends a pending MT940 row of 12,50 € with no name, no purpose, no booking text, and no IBAN, and the refresh ends
- **THEN** the list shows a pending transaction of -12,50 € with the name "Abbuchung"

#### Scenario: Pending card debit in another currency

- **GIVEN** the account `0012345678901234` at Targobank
- **WHEN** the bank sends a pending row of 12,50 € with the original amount 13,00 US dollars and no name, no purpose, no booking text, and no IBAN
- **THEN** the list shows a pending transaction of -12,50 € with the name "Abbuchung" and the original amount -13,00 US dollars

#### Scenario: Pending credit with a name

- **GIVEN** the account `0012345678901234` at Targobank
- **WHEN** the bank sends a pending row of 12,50 € from "Erika Mustermann" with the purpose "Rückzahlung Kino"
- **THEN** the list shows a pending transaction of 12,50 € from "Erika Mustermann"

#### Scenario: Row that is not such a debit

- **GIVEN** the account `0012345678901234` at Targobank
- **WHEN** the bank sends a booked row of 12,50 € with no name, no purpose, and no booking text, a pending row of 12,50 € with the booking text "Gutschrift", a pending row of 12,50 € with the IBAN DE02120300000000202051, and a pending row of -12,50 € with no name
- **THEN** each transaction keeps the amount and the name that the bank sent

#### Scenario: Other account or other bank

- **GIVEN** a pending row of 12,50 € with no name, no purpose, no booking text, and no IBAN
- **WHEN** it comes for the Targobank account DE02120300000000202051 or `00123456789ABCDE`, or for the account `0012345678901234` of an access with the Bankleitzahl 99090000 and the FinTS address "https://fints.musterbank.example/fints"
- **THEN** the pending transaction keeps 12,50 € and no name

### Requirement: Explain the missing name of a pending card debit of Targobank

The app SHALL give a pending card debit of Targobank that it stored as a debit the purpose "Targobank übermittelt den Namen einer vorgemerkten Kartenzahlung erst mit der Buchung. Der Umsatz ändert sich, wenn die Bank ihn bucht.", which says that the bank sends the name with the booking.

#### Scenario: Purpose of the pending card debit

- **GIVEN** the pending transaction of -12,50 € named "Abbuchung" from the account `0012345678901234` at Targobank
- **WHEN** the user opens the transaction details
- **THEN** the purpose is "Targobank übermittelt den Namen einer vorgemerkten Kartenzahlung erst mit der Buchung. Der Umsatz ändert sich, wenn die Bank ihn bucht."

### Requirement: Date a pending MT942 transaction of ING by its expected day

The app SHALL give a pending transaction from an MT942 statement of the FinTS server of ING (`fints.ing.de`) the entry date of its ":61:" line as its date, because ING sends there the day on which it expects to book the transaction. A line without an entry date keeps its value date.

#### Scenario: Pending ING row with an expected date

- **GIVEN** a refresh of "Giro" at ING with the FinTS address "https://fints.ing.de/fints/"
- **WHEN** the bank sends a pending MT942 row of -9,99 € to "Musterverlag" with the value date 14.11.2026 and the entry date 15.11.2026
- **THEN** the pending transaction of -9,99 € has the date 15.11.2026 and the value date 14.11.2026

#### Scenario: Pending row without an entry date

- **GIVEN** a refresh of "Giro" at ING with the FinTS address "https://fints.ing.de/fints/"
- **WHEN** the bank sends a pending MT942 row of -9,99 € with the value date 14.11.2026 and no entry date
- **THEN** the pending transaction of -9,99 € has the date 14.11.2026

### Requirement: Date a pending MT942 transaction by its value date

The app SHALL give a pending transaction from an MT942 statement the value date of its ":61:" line as its date. The FinTS servers of ING, of Commerzbank (`fints.commerzbank.de`, `hbci.commerzbank.de`), and of HypoVereinsbank (a host that ends in `.hypovereinsbank.de`) send the expected booking day as the entry date of the line, so their pending transactions take that entry date. A booked transaction keeps its booking date.

#### Scenario: Pending row of another bank

- **GIVEN** a refresh of "Giro" at a bank with the FinTS address "https://fints.musterbank.example/fints"
- **WHEN** the bank sends a pending MT942 row of -42,00 € to "Stadtwerke Musterstadt" with the value date 14.11.2026 and the entry date 15.11
- **THEN** the pending transaction of -42,00 € has the date 14.11.2026 and the value date 14.11.2026
- **AND** a pending row of the same kind from `fints.comdirect.de` has the date 14.11.2026 too

#### Scenario: Pending row of HypoVereinsbank

- **GIVEN** a refresh of "Giro" at HypoVereinsbank with the FinTS address "https://hbci-01.hypovereinsbank.de/bank/hbci"
- **WHEN** the bank sends a pending MT942 row of -120,50 € with the value date 14.11.2026 and the entry date 15.11
- **THEN** the pending transaction of -120,50 € has the date 15.11.2026 and the value date 14.11.2026

#### Scenario: Booked row of another bank

- **GIVEN** a refresh of "Giro" at a bank with the FinTS address "https://fints.musterbank.example/fints"
- **WHEN** the bank sends a booked MT940 row of -42,00 € with the value date 14.11.2026 and the entry date 15.11
- **THEN** the booked transaction has the date 15.11.2026 and the value date 14.11.2026

### Requirement: Store booking date and value date

The app SHALL store for each transaction the booking date and the value date that the bank reports.

#### Scenario: Different dates

- **WHEN** the bank reports a transaction booked on 02.11.2026 with the value date 30.10.2026
- **THEN** the transaction details show both dates

#### Scenario: Booking in December with a value date in January

- **WHEN** an MT940 statement reports a transaction with the value date 02.01.2027 and the entry date 30.12.
- **THEN** the booking date is 30.12.2026

#### Scenario: Booking in January with a value date in December

- **WHEN** an MT940 statement reports a transaction with the value date 30.12.2026 and the entry date 02.01.
- **THEN** the booking date is 02.01.2027

#### Scenario: CAMT dates with a time

- **WHEN** a CAMT document reports a transaction with the booking date "2026-11-04T23:59:59Z" and the value date "2026-11-05T00:00:00+14:00"
- **THEN** the booking date is 04.11.2026 and the value date is 05.11.2026 on a Mac in any time zone

### Requirement: Name of an MT940 transaction in UTF-8

The app SHALL show the letters of a name that the bank sent in UTF-8 in an MT940 statement, and change no name that mixes UTF-8 with ISO 8859-1 or holds no letter in UTF-8.

#### Scenario: Name in UTF-8

- **WHEN** an MT940 statement holds the name "Müller & Söhne" in UTF-8
- **THEN** the transaction shows the name "Müller & Söhne"

#### Scenario: Name with a real tilde

- **WHEN** an MT940 statement holds the name "SÃO PAULO" in ISO 8859-1
- **THEN** the transaction shows the name "SÃO PAULO"

### Requirement: Counterparty of a transaction with a misread name

The app SHALL treat a stored name that holds letters in UTF-8 as ISO 8859-1 characters and the same name with these letters as one counterparty when it looks for the stored version of a delivered transaction.

#### Scenario: Booking of a pending transaction with a misread name

- **GIVEN** a stored pending transaction of 3 November 2026 with the name "MÃ¼ller GmbH", the amount -500,00 €, the comment "Kitchen", and no IBAN
- **WHEN** a refresh delivers a booking of 5 November 2026 with the name "Müller GmbH" and the amount -500,00 €
- **THEN** the account holds one transaction with the name "Müller GmbH" and the comment "Kitchen"

#### Scenario: Another name

- **GIVEN** a stored pending transaction of 3 November 2026 with the name "MÃ¶ller GmbH", the amount -500,00 €, and no IBAN
- **WHEN** a refresh delivers a booking of 5 November 2026 with the name "Müller GmbH" and the amount -500,00 €
- **THEN** the booking is a new transaction

### Requirement: Split the structured purpose into fields

The app SHALL take the counterparty name, the counterparty IBAN and BIC, the booking text, the end-to-end reference, the mandate reference, the creditor ID, and the purpose text from a transaction as separate fields, also when an MT940 statement delivers them as tagged text inside the purpose.

#### Scenario: Tagged text in MT940

- **GIVEN** an MT940 transaction with the text "EREF+RE-2026-1001 MREF+M-4711 CRED+DE98ZZZ09999999999 SVWZ+Rechnung 1001"
- **WHEN** the app stores the transaction
- **THEN** the end-to-end reference is "RE-2026-1001", the mandate reference is "M-4711", the creditor ID is "DE98ZZZ09999999999", and the purpose is "Rechnung 1001"

#### Scenario: Structured fields in CAMT

- **GIVEN** a CAMT transaction with the debtor "Stadtwerke Musterstadt" and the end-to-end reference "SW-778899"
- **WHEN** the app stores the transaction
- **THEN** the counterparty is "Stadtwerke Musterstadt" and the end-to-end reference is "SW-778899"

### Requirement: Join purpose lines

The app SHALL join the lines of an MT940 purpose so that words cut at a line end are whole again and separate words stay separate. A line of 27 or 35 characters, a tag at its start included, joins the next one without a character. Other lines join with a space, as does a full line that ends in lowercase before a line that starts in uppercase or with a tag. The app reads the tags and their values from the lines joined without a character.

#### Scenario: Word cut at the line end

- **GIVEN** the bank delivers the MT940 purpose in the lines "Abschlagszahlung Strom Kund" and "ennummer 4711"
- **WHEN** the app stores the transaction
- **THEN** the purpose reads "Abschlagszahlung Strom Kundennummer 4711"

#### Scenario: Word cut after a tag

- **GIVEN** the bank delivers the MT940 purpose in the lines "EREF+RE-2026-1001", "SVWZ+Abschlag Strom Kundenn", and "ummer 4711"
- **WHEN** the app stores the transaction
- **THEN** the purpose reads "Abschlag Strom Kundennummer 4711" and the end-to-end reference is "RE-2026-1001"

#### Scenario: Short lines

- **GIVEN** the bank delivers the MT940 purpose in the lines "Miete November" and "Wohnung 3"
- **WHEN** the app stores the transaction
- **THEN** the purpose reads "Miete November Wohnung 3"

#### Scenario: New word at a full line end

- **GIVEN** the bank delivers the MT940 purpose in the lines "Rechnung vom Elektromeister" and "Musterstadt Nr 17"
- **WHEN** the app stores the transaction
- **THEN** the purpose reads "Rechnung vom Elektromeister Musterstadt Nr 17"

#### Scenario: Tag cut at the line end

- **GIVEN** the bank delivers the MT940 purpose in the lines "SVWZ" and "+Miete November"
- **WHEN** the app stores the transaction
- **THEN** the purpose reads "Miete November"

#### Scenario: Reference across short lines

- **GIVEN** the bank delivers the MT940 purpose in the lines "EREF+RE-2026-10", "01", and "SVWZ+Miete"
- **WHEN** the app stores the transaction
- **THEN** the end-to-end reference is "RE-2026-1001" and the purpose is "Miete"

### Requirement: Join CAMT purpose lines

The app SHALL remove the spaces at both ends of each purpose line of a CAMT transaction, fold repeated spaces into one, leave out empty lines, and join a line of 140 characters to the next one without a character and any other line with a space.

#### Scenario: CAMT lines

- **GIVEN** a CAMT transaction with the purpose lines " Miete  November " and "Wohnung 3"
- **WHEN** the app stores the transaction
- **THEN** the purpose reads "Miete November Wohnung 3"

#### Scenario: Full CAMT line

- **GIVEN** a CAMT transaction whose first purpose line is 140 characters long and ends with "Kundenn", and whose second line is "ummer 4711"
- **WHEN** the app stores the transaction
- **THEN** the purpose contains "Kundennummer 4711"

### Requirement: Use the end-to-end reference when the purpose is missing

The app SHALL show the end-to-end reference as the purpose of a transaction when the bank delivers an end-to-end reference and no purpose text.

#### Scenario: Reference only

- **WHEN** the bank delivers a transaction with the end-to-end reference "INV-2026-0042" and an empty purpose
- **THEN** the list shows "INV-2026-0042" as the purpose

#### Scenario: Placeholder reference

- **WHEN** the bank delivers the end-to-end reference "NOTPROVIDED" and an empty purpose
- **THEN** the purpose stays empty

### Requirement: Keep the original amount and the deviating party

The app SHALL store the original amount and currency of a transaction that the bank converted, and the deviating party, the deviating originator of a credit or the deviating recipient of a debit, and show both in the transaction details. A positive original amount of a debit takes the minus of the booked amount. An original amount in the booked currency, one that does not read in full, or one whose currency is not three letters, case ignored, is not stored.

#### Scenario: Card payment abroad

- **GIVEN** the bank reports a card payment of -46,12 € with the original amount 50,00 US dollars
- **WHEN** the user opens the transaction details
- **THEN** the details show -50,00 US dollars as the original amount

#### Scenario: Sign of the original amount of an MT942 row

- **GIVEN** the bank reports a pending MT942 row of -10,00 € with the original amount 11,00 US dollars
- **WHEN** the refresh ends
- **THEN** the original amount is -11,00 US dollars

#### Scenario: Original amount in the same currency

- **GIVEN** a CAMT transaction of -46,00 € with the instructed amount 46,00 €
- **WHEN** the user opens the transaction details
- **THEN** the details show no original amount

#### Scenario: Original amount that does not read

- **GIVEN** an MT940 transaction of -46,12 € with the tag "/OCMT/USD50.99/"
- **WHEN** the user opens the transaction details
- **THEN** the details show no original amount

#### Scenario: Payment through a payment service

- **GIVEN** the bank reports a debit with the counterparty "Zahlungsdienst Muster GmbH" and the deviating recipient "Buchhandlung Beispiel"
- **WHEN** the user opens the transaction details
- **THEN** the details show the name "Zahlungsdienst Muster GmbH" and the deviating recipient "Buchhandlung Beispiel"

#### Scenario: Credit on behalf of someone else

- **GIVEN** the bank reports a credit of 25,00 € from "Zahlungsdienst Muster GmbH" with the MT940 tags "ABWA+Erika Mustermann" and "ABWE+Max Beispiel"
- **WHEN** the user opens the transaction details
- **THEN** the details show "Erika Mustermann" as the deviating originator
- **AND** the list still shows the name "Zahlungsdienst Muster GmbH"

### Requirement: CAMT entry without transaction details

The app SHALL store a CAMT entry of the bank that holds no transaction detail, such as a collective booking of which the bank sends only the number of the payments, as one transaction with the amount, the sign, the dates, and the text of the entry.

#### Scenario: Collective booking between two transactions

- **GIVEN** the bank sends a CAMT document for "Giro" with -46,12 €, -300,00 €, and 1.234,56 € in this order, and the entry of -300,00 € has the text "Sammelauftrag", the number of its 3 payments, and no transaction detail
- **WHEN** the refresh ends
- **THEN** "Giro" shows 3 new transactions, the second one of -300,00 € with the booking text "Sammelauftrag" and no purpose

#### Scenario: Collective booking from a file and from the bank

- **GIVEN** a camt.053 file and the bank both have the entry of -300,00 € with the text "Sammelauftrag", the number of its 3 payments, and no transaction detail
- **WHEN** the user imports the file and refreshes "Giro", in either order
- **THEN** "Giro" shows one transaction of -300,00 €

#### Scenario: Entry without any details from a file and from the bank

- **GIVEN** a camt.053 file and the bank both have an entry of -300,00 € with the text "Sammelauftrag" and nothing about its payments
- **WHEN** the user imports the file and refreshes "Giro", in either order and twice
- **THEN** "Giro" shows one transaction of -300,00 €

#### Scenario: Collective booking with transaction details

- **WHEN** the bank sends an entry of -300,00 € with the transaction details -100,00 € to "Stadtwerke Musterstadt" and -200,00 € to "Hausverwaltung Muster"
- **THEN** the list shows one transaction of -300,00 € to "Stadtwerke Musterstadt"

### Requirement: Original amount of a CAMT batch

The app SHALL give a CAMT entry the instructed amount of the entry as its original amount. Without one, an entry with several transaction details gets the sum of their original amounts when each detail has one in the same currency, and no original amount otherwise.

#### Scenario: Amount of the entry

- **GIVEN** a CAMT entry of -70,00 € with the instructed amount 77,00 US dollars and one transaction detail of 50,00 US dollars
- **WHEN** the user opens the transaction details
- **THEN** the details show -77,00 US dollars as the original amount

#### Scenario: Batch of converted payments

- **GIVEN** a CAMT entry of -92,24 € with two transaction details of 50,00 US dollars each
- **WHEN** the user opens the transaction details
- **THEN** the details show -100,00 US dollars as the original amount

#### Scenario: Batch with one detail in another currency

- **GIVEN** a CAMT entry of -92,24 € with one transaction detail of 50,00 US dollars and one of 50,00 Swiss francs
- **WHEN** the user opens the transaction details
- **THEN** the details show no original amount

### Requirement: Credit cards through FinTS

The app SHALL list a credit card as an account of the type "Credit card" when the bank offers it through FinTS, and fetch its balance and transactions like those of any other account.

#### Scenario: Card of the house bank

- **GIVEN** the bank reports a credit card for the login of the giro account
- **WHEN** the user adds the card in the account selection
- **THEN** the card appears as its own account with its transactions

### Requirement: Ask for the name of the apoTAN device

The app SHALL ask for the name of the apoTAN device in a text field that may stay empty when the FinTS server `fints.apobank.de` asks for a TAN medium and lists none. The hint under the field says that the user leaves it empty unless the bank reports an error in the next step, and then enters the name exactly as the apoTAN settings of the website of apoBank show it. The app remembers the answer for the access, also an empty one, and sends it again while the bank lists no TAN media.

#### Scenario: Empty list of TAN media

- **GIVEN** the user adds an account of apoBank, whose FinTS server is `fints.apobank.de`
- **WHEN** the bank asks for a TAN medium and lists none
- **THEN** the dialog shows an empty text field "apoTAN device name" with the hint
- **AND** "Continue" is enabled

#### Scenario: Next refresh

- **GIVEN** the user left the field "apoTAN device name" empty in the setup
- **WHEN** the next refresh of the access asks for a TAN medium and the bank lists none
- **THEN** the app sends the empty name again and shows no dialog for it

#### Scenario: Name needed after the setup

- **WHEN** the dialog shows the field "apoTAN device name"
- **THEN** the hint also says that the user enters the name with "Edit Login Data..." when a later refresh reports the error

#### Scenario: Other bank without a list

- **GIVEN** a bank on another FinTS server asks for a TAN medium and lists none
- **WHEN** the dialog opens
- **THEN** the dialog asks for the name of the TAN medium, and "Continue" stays disabled while the field is empty

### Requirement: Name of the TAN medium at a savings bank

The app SHALL say in the dialog for the TAN medium that the user enters "Alle Geräte" when a bank on the FinTS servers of the savings banks lists no TAN media.

#### Scenario: Savings bank without a list

- **GIVEN** a Sparkasse with the FinTS address "https://banking-hs6.s-fints-pt-hs.de/fints30"
- **WHEN** the bank asks for a TAN medium and lists none
- **THEN** the dialog says "At a Sparkasse, enter “Alle Geräte”. If the bank refuses it, enter the name of the medium that the online banking shows."

#### Scenario: Savings bank with a list

- **WHEN** the same bank lists the TAN medium "Handy"
- **THEN** the dialog does not name "Alle Geräte"

### Requirement: Fetch a credit card through its card statement

The app SHALL fetch the transactions and the balance of a credit card from its card statement when the bank allows the card statement for the card and no transaction list.

#### Scenario: Card with only the card statement

- **GIVEN** the bank allows only the card statement for the credit card "Visa" with the card number 1234567890123456
- **AND** the card statement reports the debit 19,90 with the mark "D", booked on 09.11.2026 with the value date 08.11.2026, for "Streaming Beispiel" in "Musterstadt"
- **WHEN** the user refreshes "Visa" from 01.10.2026
- **THEN** the app asks the bank for the card statement of the card number 1234567890123456 from 01.10.2026
- **AND** the list shows -19,90 € with the name "Streaming Beispiel" and the purpose "Streaming Beispiel / Musterstadt", booked on 09.11.2026 with the value date 08.11.2026

#### Scenario: Card with the balance and the card statement

- **GIVEN** the bank allows the balance and the card statement for "Visa", and no transaction list
- **WHEN** the user refreshes "Visa"
- **THEN** the app fetches the card statement, which brings the balance and the transactions of "Visa"
- **AND** the account view does not say that the bank provides no transactions for this account

#### Scenario: Sign of a credit

- **WHEN** the card statement reports the amount 25,00 with the mark "C"
- **THEN** the list shows +25,00 €

#### Scenario: Balance of the card

- **WHEN** the card statement reports the balance 1.234,56 with the mark "D" on 12.11.2026
- **THEN** "Visa" shows the balance -1.234,56 € on 12.11.2026, the amount that the user owes on the card

#### Scenario: Balance in two parts of the answer

- **WHEN** the first part of the card statement reports the balance -80,10 € and the second part -95,00 €
- **THEN** "Visa" shows the balance -80,10 €

#### Scenario: Repeated fetch

- **GIVEN** "Visa" has the payment of -19,90 € from 09.11.2026 from the last refresh
- **WHEN** the next refresh brings the same payment again
- **THEN** the list shows the payment once

#### Scenario: Payment that is not final

- **GIVEN** the card statement reports a hotel reservation of -150,00 € as not final
- **WHEN** the refresh ends
- **THEN** the list shows the reservation as a pending transaction
- **AND** when a later refresh no longer reports the reservation, the list no longer shows it

#### Scenario: Reservation that gets booked

- **GIVEN** "Visa" shows the pending reservation of -150,00 € for "Hotel Beispiel" from 10.11.2026, with the comment "Trip", the category "Travel", and a checkmark
- **WHEN** the next refresh reports the same payment as final, booked on 12.11.2026
- **THEN** the list shows one transaction of -150,00 € for "Hotel Beispiel", booked on 12.11.2026 and no longer pending
- **AND** the transaction keeps the comment "Trip", the category "Travel", and the checkmark

#### Scenario: Original amount with three decimals

- **WHEN** the card statement reports a payment of -3,69 € with the original amount 1,234 Kuwaiti dinar
- **THEN** the list shows the payment with -3,69 €

#### Scenario: A row that does not read

- **GIVEN** the login "erika77" has the giro account "Giro" and the credit card "Visa"
- **WHEN** the card statement of "Visa" has a row without an amount
- **THEN** "Visa" fails with "Moneten could not read the answer of the bank." and keeps its transactions
- **AND** "Giro" gets its balance and its transactions

### Requirement: Fetch a credit card through the common card orders

The app SHALL fetch the transactions of a credit card through the common card statement of FinTS (HKKKU) when the bank allows it for the card, and neither a transaction list nor the card statement DKKKU.

#### Scenario: Card with the common card statement

- **GIVEN** the bank allows only HKKKU and the card balance HKKKS for the credit card "Mastercard" with the card number 1234567890123456
- **AND** the first part of the statement reports the debit 19,90 with the mark "D", booked on 09.11.2026 with the value date 08.11.2026, the description "Streaming Beispiel" with the addition "Musterstadt", and the merchant text "RE 4711", and the second part reports a debit of 3,69
- **WHEN** the user refreshes "Mastercard" from 01.10.2026
- **THEN** the app asks the bank for the card statement of the card number 1234567890123456 from 01.10.2026
- **AND** the list shows -19,90 € with the name "Streaming Beispiel" and the purpose "RE 4711 / Streaming Beispiel / Musterstadt", booked on 09.11.2026 with the value date 08.11.2026
- **AND** the list shows -3,69 €

#### Scenario: Card with both card statements

- **GIVEN** the bank allows DKKKU, HKKKU, and HKKKS for "Visa", and "Visa" has transactions from DKKKU
- **WHEN** the user refreshes "Visa"
- **THEN** the app asks only for DKKKU, so no transaction appears twice

#### Scenario: Sign of an amount

- **WHEN** the common card statement reports the amount 25,00 with the mark "C" and the amount -5,00 with the mark "D"
- **THEN** the list shows +25,00 € and -5,00 €

#### Scenario: Row that no bill holds yet

- **WHEN** the common card statement reports the debit 150,00 as not billed
- **THEN** the list shows -150,00 € as a booked transaction

#### Scenario: Original amount in another currency

- **WHEN** the common card statement reports the debit 3,69 € with the original amount 1,234 Kuwaiti dinar
- **THEN** the list shows the payment with -3,69 €

### Requirement: Balance of a credit card from the card balance

The app SHALL fetch the balance of a credit card through the card balance of FinTS (HKKKS) when the bank allows it for the card, and neither a transaction list nor the card statement DKKKU.

#### Scenario: Balance of the card

- **WHEN** the card balance of "Mastercard" reports 1.234,56 with the mark "D" on 12.11.2026, and its card statement the balance 987,65 with the mark "D" on 31.10.2026
- **THEN** "Mastercard" shows the balance -1.234,56 € on 12.11.2026

#### Scenario: Bank refuses the card balance

- **GIVEN** the card statement of "Mastercard" reports the balance 987,65 with the mark "D" on 31.10.2026
- **WHEN** the bank refuses the card balance with the code 9010
- **THEN** "Mastercard" shows its transactions, the balance -987,65 €, and the error with the code 9010

#### Scenario: Card with only the card balance

- **GIVEN** the bank allows only HKKKS for "Mastercard"
- **WHEN** the user refreshes "Mastercard"
- **THEN** "Mastercard" shows its new balance

### Requirement: Ask once for transactions that an incomplete list leaves out

The app SHALL ask once for the transactions of an account when the user parameters have the usage 1, the list of allowed orders of the account names no order for transactions, and the bank offers such an order in its parameters. The app asks for the last 90 days at most. An order that the bank carries out counts as a listed order from then on, also for its errors. A securities account and an account without a list get no such question.

#### Scenario: Bank carries out the order

- **GIVEN** the user parameters have the usage 1, the list of "Giro" names only HKSAL, and the bank offers HKCAZ
- **WHEN** the user refreshes "Giro"
- **THEN** the app asks for the balance and then for HKCAZ, and "Giro" shows its transactions
- **AND** each later refresh asks for HKCAZ as for a listed order

#### Scenario: Bank refuses CAMT and carries out MT940

- **GIVEN** the user parameters have the usage 1, the list of "Giro" names only HKSAL, and the bank offers HKCAZ and HKKAZ
- **WHEN** the bank answers HKCAZ with the code 9010 and carries out HKKAZ in the same dialog
- **THEN** "Giro" shows its transactions and no error
- **AND** the next refresh asks for HKKAZ and not for HKCAZ

#### Scenario: Card with an incomplete list

- **GIVEN** the user parameters have the usage 1, the list of the credit card "Visa" names only HKSAL, and the bank offers DKKKU and HKKKU
- **WHEN** the bank answers DKKKU with the code 9010
- **THEN** the app asks for HKKKU in the same dialog

#### Scenario: Complete list

- **GIVEN** the user parameters have the usage 0, the list of "Loan" names only HKSAL, and the bank offers HKCAZ
- **WHEN** the user refreshes "Loan"
- **THEN** the app asks only for the balance

### Requirement: Only the user starts the question for unlisted transactions

The app SHALL send an order that is not in the list only in a refresh that the user started, because the bank can answer it with a push message or an SMS. The first fetch after the setup of an access counts as started by the user. An automatic refresh never sends such an order, whatever the bank parameters say about its TAN. An order that the bank carried out before goes out in every refresh.

#### Scenario: Automatic refresh

- **GIVEN** the user parameters have the usage 1, the list of "Giro" names only HKSAL, and the bank offers HKCAZ without a TAN
- **WHEN** the automatic refresh fetches "Giro"
- **THEN** the app asks only for the balance
- **AND** the next refresh that the user starts asks for HKCAZ

#### Scenario: Automatic refresh after the bank carried out the order

- **GIVEN** the bank carried out HKCAZ for "Giro", whose list names only HKSAL
- **WHEN** the automatic refresh fetches "Giro"
- **THEN** the app asks for the balance and for HKCAZ

### Requirement: First transactions after refreshes with the balance alone

The app SHALL treat the first answer with transactions of an account as its first fetch, also when earlier refreshes brought the balance alone. A normal refresh then asks for 90 days. The app derives a derived initial balance again, keeps one that the user set, and says that older transactions may be missing unless the answer is complete. Transactions of a file or of a migration count for the derived value.

#### Scenario: Question after refreshes with the balance alone

- **GIVEN** "Giro" shows the balance 10.000,00 € and no transactions after a refresh yesterday
- **WHEN** the user refreshes "Giro", and the bank carries out HKCAZ with the rows -500,00 € and 200,00 €
- **THEN** the app asked for the last 90 days, and "Giro" still shows 10.000,00 € and no calibration
- **AND** the account view says that older transactions may be missing

#### Scenario: List gains the transactions

- **GIVEN** the list of "Giro" named only HKSAL at the last refresh
- **WHEN** the bank adds HKCAZ to the list, and the next refresh uses it
- **THEN** the app asks for the last 90 days and derives the initial balance again

#### Scenario: Initial balance of the user

- **GIVEN** the user set the initial balance of "Giro" to 7.000,00 €, and the refreshes brought the balance alone
- **WHEN** a refresh brings the first transactions
- **THEN** the initial balance stays 7.000,00 €

### Requirement: Remember the refusal of an order that is not in the list

The app SHALL remember for each account and each order that the bank does not take the order, and not send it again until the bank sends new bank parameters, new user parameters, or another list for the account. The bank does not take the order when it answers with 9010, with a code for the form of the order (9110, 9130, 9140, 9145, 9150, 9160, 9170, or 9180), or with a code for a missing right (9370 or 9380). New parameters arrive with a login, so the refresh after that login asks again.

#### Scenario: Loan without transactions

- **GIVEN** the user parameters have the usage 1, the list of "Loan" names only HKSAL, and the bank offers HKKAZ
- **WHEN** the user refreshes "Loan" twice, and the bank answers HKKAZ with the code 9010
- **THEN** the first refresh sends HKKAZ once, and the second does not send it
- **AND** "Loan" shows its balance and no error after both

#### Scenario: Loan at a bank that refuses with another code

- **GIVEN** the user parameters have the usage 1, the list of "Loan" names only HKSAL, and the bank offers HKKAZ
- **WHEN** the user refreshes "Loan" twice, and the bank answers HKKAZ with the code 9130
- **THEN** the first refresh sends HKKAZ once, and the second does not send it
- **AND** "Loan" shows its balance and no error after both

#### Scenario: New user parameters

- **GIVEN** the bank refused HKKAZ for "Loan" with the version 3 of the user parameters
- **WHEN** the bank sends the version 4 with a login
- **THEN** the next refresh asks for HKKAZ once more

#### Scenario: State of an earlier version

- **GIVEN** the stored state of an access comes from a version of the app that did not remember refusals
- **WHEN** the user refreshes the access
- **THEN** the refresh works without a new setup and asks for the transactions once

### Requirement: The question for unlisted transactions comes last

The app SHALL send an order that is not in the list only after every listed order of the refresh and all its parts, in the same dialog, and never ask the user for a TAN or a TAN medium for it. An order for which the bank wants a TAN counts as refused, although the bank can have sent the TAN by then. The order never changes the balance of its account or the data of another account.

#### Scenario: Bank wants a TAN for the order

- **GIVEN** the user parameters have the usage 1, the list of "Savings" names only HKSAL, and the bank offers HKCAZ
- **WHEN** the bank answers HKCAZ with a challenge
- **THEN** the app shows no TAN dialog, and "Savings" shows its balance and no error
- **AND** the next refresh does not send HKCAZ for "Savings"

#### Scenario: Bank ends the dialog at the order

- **GIVEN** a refresh of "Giro" and "Savings", in which the transactions of "Giro" arrive in two parts, and the app asks for the unlisted transactions of "Savings"
- **WHEN** the bank answers that order with the code 9800
- **THEN** "Giro" shows its balance and both parts of its transactions, and "Savings" shows its balance and no error
- **AND** the bank sees one login

#### Scenario: No TAN medium yet

- **GIVEN** the TAN method of the user needs the name of a TAN medium, and the user chose none so far
- **WHEN** the app would ask for unlisted transactions
- **THEN** the app does not send the order and shows no dialog for the TAN medium

### Requirement: No error for the question for unlisted transactions

The app SHALL not show an error of the bank to an order that is not in the list, unless the bank blocks the access or refuses the PIN. An end of the dialog with the code 9800 alone shows no error either, and the next refresh of the user asks again. The log gets the code without the text of the bank. An answer with transactions that the app cannot read shows its error.

#### Scenario: Error that can be temporary

- **GIVEN** the user parameters have the usage 1, the list of "Loan" names only HKSAL, and the bank offers HKCAZ
- **WHEN** the bank answers HKCAZ with the code 9999
- **THEN** "Loan" shows its balance and no error, and the log has the code without the text of the bank
- **AND** the next refresh asks for HKCAZ again

#### Scenario: Transactions that do not read

- **GIVEN** the user parameters have the usage 1, the list of "Giro" names only HKSAL, and the bank offers HKCAZ
- **WHEN** the bank carries out HKCAZ, and the CAMT document ends early
- **THEN** "Giro" shows its balance and that the app could not read the answer

### Requirement: Card statement for a card without a list of allowed orders

The app SHALL fetch a new credit card for which the bank sends no list of allowed orders through the card statement that the bank offers: DKKKU, or else the common card statement HKKKU, with the card balance HKKKS when the bank offers it. A card that no refresh fetched so far counts as new. When the bank offers no card statement, the app asks for the balance and the transactions, as for any other account without a list.

#### Scenario: Bank offers DKKKU

- **GIVEN** the bank sends no list of allowed orders for the credit card "Visa", and it offers DKKKU and HKKKU
- **WHEN** the user refreshes "Visa"
- **THEN** the app asks only for DKKKU, which brings the balance and the transactions of "Visa"

#### Scenario: Bank offers only the common card orders

- **GIVEN** the bank sends no list of allowed orders for the credit card "Mastercard", and it offers HKKKU and HKKKS and not DKKKU
- **WHEN** the user refreshes "Mastercard"
- **THEN** the app asks for HKKKS and HKKKU, and "Mastercard" shows its balance and its transactions

#### Scenario: Bank offers no card statement

- **GIVEN** the bank sends no list of allowed orders for the credit card "Visa", and it offers neither DKKKU nor HKKKU
- **WHEN** the user refreshes "Visa"
- **THEN** the app asks for the balance and the transactions as for a current account

#### Scenario: Card that never succeeded

- **GIVEN** the bank sends no list of allowed orders for the credit card "Visa", it offers DKKKU, and every refresh of "Visa" failed so far
- **WHEN** the user refreshes "Visa"
- **THEN** the app asks for DKKKU

#### Scenario: Current account without a list

- **GIVEN** the bank sends no list of allowed orders for "Giro", and it offers DKKKU
- **WHEN** the user refreshes "Giro"
- **THEN** the app asks for the balance and the transactions, and not for DKKKU

### Requirement: A card without a list keeps its orders

The app SHALL keep the orders that brought the transactions of a credit card without a list of allowed orders, also when the bank offers another card statement. The rows of another statement have other texts, so they would come twice. The state of the access says which order brought them. A state of an earlier version does not say it, so a card that was refreshed before keeps the orders of a current account.

#### Scenario: Card of an earlier version

- **GIVEN** an earlier version of the app fetched the credit card "Visa" without a list through HKSAL and HKKAZ, and the bank also offers DKKKU
- **WHEN** the user refreshes "Visa", or refreshes it enforced
- **THEN** the app asks for HKSAL and HKKAZ, and not for DKKKU

#### Scenario: Bank adds another card statement

- **GIVEN** HKKKU brought the transactions of the credit card "Mastercard" without a list
- **WHEN** the bank starts to offer DKKKU
- **THEN** the next refresh asks for HKKKU

### Requirement: Name the DKB card that the bank offers no statement for

The app SHALL name the card number, DKB, and the DKB support in the error of a DKB credit card whose account data allow no job that the app knows, so that the user can quote the error to the DKB support. A DKB access has the Bankleitzahl 12030000 or a FinTS address on a host that ends in ".dkb.de", and a DKB card has the 16 digit card number as its account number.

#### Scenario: DKB card without a job that the app knows

- **GIVEN** a DKB login whose account data list the card 1234567890123456 with no job that the app knows, neither the card statement nor the balance nor a transaction list
- **WHEN** the refresh of the card ends
- **THEN** the card fails with "The FinTS server of DKB offers neither the balance nor the transactions of the card 1234567890123456. Try again later, or contact the DKB support with this message."

#### Scenario: Card of another bank without a job that the app knows

- **GIVEN** a login at a bank other than DKB whose account data list the card 1234567890123456 with no job that the app knows
- **WHEN** the refresh of the card ends
- **THEN** the card fails with "The FinTS server of the bank offers neither the balance nor the transactions of this account."

### Requirement: Read the value of a securities account

The app SHALL fetch the value of a securities account through the custody account balance (HKWPD) in place of its balance and transactions when the bank allows it, and store it with the date of the statement as the value of the portfolio on that day. The value sums the totals of all pages of the statement, or the values and accrued interest of the holdings of a page without a total. When the app cannot read a value, the account says why.

#### Scenario: Value of a securities account

- **GIVEN** the bank offers the custody account balance for "Depot" and reports a total of 24.518,37 € on 12.11.2026
- **WHEN** the user refreshes "Depot"
- **THEN** "Depot" shows 24.518,37 €
- **AND** the value of "Depot" on 12.11.2026 is 24.518,37 €

#### Scenario: Empty securities account

- **GIVEN** "Depot" showed 24.518,37 € on 12.11.2026, and the user sold every holding
- **WHEN** the bank answers the custody account balance of "Depot" on 13.11.2026 without holdings and without a total
- **THEN** "Depot" shows 0,00 €
- **AND** the value of "Depot" on 13.11.2026 is 0,00 €

#### Scenario: Securities account with the balance only

- **GIVEN** the bank allows the balance for the securities account "Depot" and not the custody account balance
- **WHEN** the user refreshes "Depot"
- **THEN** the app fetches the balance of "Depot" as for any other account
- **AND** a securities account that allows both gets only the custody account balance

#### Scenario: Bank without the custody account balance

- **GIVEN** the bank lists the securities account "Fondsdepot" and allows neither the custody account balance, nor the balance, nor the transactions for it
- **WHEN** the user refreshes "Fondsdepot"
- **THEN** "Fondsdepot" shows "Moneten can't read this securities account at this bank yet."

#### Scenario: Answer without a value

- **GIVEN** the bank answers the custody account balance of "Depot" without a total, and its holdings have no value in one currency
- **WHEN** the refresh ends
- **THEN** "Depot" shows "The bank sent no value for this securities account."

#### Scenario: Note without a statement

- **GIVEN** "Depot" showed 24.518,37 € on 12.11.2026
- **WHEN** the bank answers the custody account balance of "Depot" with the note 3010 "Keine Einträge vorhanden" and without a statement
- **THEN** the error of "Depot" quotes "Keine Einträge vorhanden" and shows the code 3010
- **AND** "Depot" keeps 24.518,37 €

#### Scenario: Bank rejects the request

- **WHEN** the bank answers the custody account balance of "Depot" with the code 9160 and the text "Erforderliche Auftragsreferenz fehlt"
- **THEN** the error of "Depot" quotes "Erforderliche Auftragsreferenz fehlt" and shows the code 9160

#### Scenario: Consorsbank

- **GIVEN** a login at Consorsbank, whose bank parameters say that no order needs a TAN
- **WHEN** the app refreshes a giro account and a securities account of the login
- **THEN** the balance and the transactions go with HKTAN, and the custody account balance goes without HKTAN

#### Scenario: Consorsbank sends new parameters in the login

- **GIVEN** a login at Consorsbank, whose bank parameters say that the balance and the transactions need no TAN
- **WHEN** the login of a refresh brings new bank parameters that say the same
- **THEN** the balance and the transactions of the refresh go with HKTAN, and the custody account balance goes without HKTAN

#### Scenario: DAB BNP Paribas on the server of Consorsbank

- **GIVEN** a login at DAB BNP Paribas, whose FinTS server is brokerage-hbci.consorsbank.de
- **WHEN** the app refreshes a giro account and a securities account of the login
- **THEN** the balance and the transactions go with HKTAN, and the custody account balance goes without HKTAN

#### Scenario: Another server with a similar name

- **GIVEN** a login whose FinTS server is brokerage-hbci-other.consorsbank.de or brokerage-hbci.other.consorsbank.de
- **WHEN** the app refreshes a giro account and a securities account of the login
- **THEN** every order goes with or without HKTAN as the bank parameters say

### Requirement: Value of a holding from its quantity and its price

The app SHALL count a holding without a value on a page of the custody account balance without a total with its quantity times its price, and a nominal amount at a price in percent with the nominal amount times the price divided by 100, in the currency of the security. When a holding has no value and the app cannot compute one, the account fails, so that the app never shows a sum that leaves out a holding.

#### Scenario: Holdings without a value but with a quantity and a price

- **GIVEN** the bank answers the custody account balance of "Depot" on 12.11.2026 without a total, with a share worth 1.200,00 €, 4 shares at the price 12,50 € without a value, and a bond in euro with the nominal amount 1.000,00 at the price 98 % without a value
- **WHEN** the refresh ends
- **THEN** "Depot" shows 2.230,00 €
- **AND** the value of "Depot" on 12.11.2026 is 2.230,00 €

#### Scenario: Holding without a value and without a price

- **GIVEN** "Depot" showed 24.518,37 € on 12.11.2026
- **WHEN** the bank answers the custody account balance of "Depot" without a total, with a holding worth 10.000,00 € and a holding of 10 shares without a price and without a value
- **THEN** "Depot" shows "The bank sent no value for this securities account."
- **AND** "Depot" keeps 24.518,37 €

#### Scenario: Bond without a value and without the currency of the security

- **WHEN** the bank answers the custody account balance of "Depot" without a total, with a bond of the nominal amount 1.000 at the price 98 % without a value and without the currency of the security
- **THEN** "Depot" shows "The bank sent no value for this securities account."

### Requirement: Bonds as units with a value 100 times too large

The app SHALL read a holding as units at a price in percent as a nominal amount, and divide its market value and its accrued interest by 100, when a bank test showed that the FinTS server of the account sends a bond so with a value 100 times too large. Every other server keeps the values of the bank.

#### Scenario: Bond as units at a server that sends its value 100 times too large

- **GIVEN** a bank test showed that the FinTS server of "Depot" sends a bond as units with a value 100 times too large
- **WHEN** the bank answers the custody account balance of "Depot" without a total, with a bond of 1.000 units at the price 98 % and the value 98.000,00 €
- **THEN** the bond counts 980,00 € with the nominal amount 1.000
- **AND** "Depot" shows 980,00 €

#### Scenario: Bond as units at any other server

- **WHEN** the FinTS server of another bank answers the custody account balance of "Depot" without a total, with a bond of 1.000 units at the price 98 % and the value 98.000,00 €
- **THEN** "Depot" shows 98.000,00 €

### Requirement: Holdings in more than one currency

The app SHALL count each holding of a page of the custody account balance without a total with its value and its accrued interest in the currency of the account, which the bank can send next to a value in another currency. When a holding has no value in the currency of the account, the account fails, also when every holding of the page has its value in the same other currency, because the app never converts a value.

#### Scenario: Holdings in another currency with a value in the currency of the account

- **GIVEN** the euro account "Depot"
- **WHEN** the bank answers the custody account balance of "Depot" without a total, with a holding worth 1.000,00 USD that the bank also states as 920,00 €, and a holding worth 500,00 €
- **THEN** "Depot" shows 1.420,00 €

#### Scenario: Every holding with a first value in another currency

- **GIVEN** the euro account "Depot"
- **WHEN** the bank answers the custody account balance of "Depot" without a total, with a holding worth 1.000,00 USD that the bank also states as 920,00 €, and a holding worth 500,00 USD that the bank also states as 460,00 €
- **THEN** "Depot" shows 1.380,00 €

#### Scenario: Holding in another currency without a value in the currency of the account

- **WHEN** the bank answers the custody account balance of the euro account "Depot" without a total, with a holding worth 1.000,00 USD and a holding worth 500,00 €
- **THEN** "Depot" shows "The bank sent no value for this securities account."

#### Scenario: Every holding only in another currency

- **GIVEN** the euro account "Depot" showed 24.518,37 € on 12.11.2026
- **WHEN** the bank answers the custody account balance of "Depot" without a total, with 10 shares at the price 110,00 USD without a value
- **THEN** "Depot" shows "The bank sent no value for this securities account."
- **AND** "Depot" keeps 24.518,37 €

### Requirement: Holdings show the values that the account counts

The app SHALL show each holding of a page of the custody account balance without a total with the value and the accrued interest that the value of the account counts.

#### Scenario: Holding with a second value in the currency of the account

- **GIVEN** the euro account "Depot"
- **WHEN** the bank answers the custody account balance of "Depot" without a total, with a holding worth 1.000,00 USD with the accrued interest 10,00 USD that the bank also states as 920,00 € with the accrued interest 9,20 €, and a holding worth 500,00 €
- **THEN** the first holding shows 929,20 € and the second holding shows 500,00 €
- **AND** "Depot" shows 1.429,20 €

### Requirement: Value of a page without a total as the sum of its holdings

The app SHALL round the value and the accrued interest of each holding of a page of the custody account balance without a total to the minor unit of the currency, add them, and round a computed sum again, so that the value of the account is the sum of the values that its holdings show.

#### Scenario: Accrued interest below a cent

- **WHEN** the bank answers the custody account balance of "Depot" without a total, with two holdings of 3 shares each at the price 0,3345 € without a value and with the accrued interest 0,0015 €
- **THEN** each holding shows 1,00 €
- **AND** "Depot" shows 2,00 €

### Requirement: Recognize a securities account by its jobs

The app SHALL treat an account as a securities account when the bank gives it the FinTS account type 30 to 39 or 60 to 69, or when the bank allows the custody account balance (HKWPD) or the turnover of the holdings (HKWDU) for it and neither the balance (HKSAL) nor the transactions (HKKAZ, HKCAZ). The jobs decide also when the bank gives the account no type or another type. The setup lists a securities account as a portfolio.

#### Scenario: Securities account without an account type

- **GIVEN** the bank lists "Depot" without an account type, allows the custody account balance (HKWPD) for it, and allows neither the balance (HKSAL) nor the transactions (HKKAZ, HKCAZ)
- **WHEN** the user adds the login
- **THEN** the setup lists "Depot" as a portfolio

#### Scenario: Securities account with another account type

- **GIVEN** the bank lists "Depot" with the account type 1 of a giro account and allows only the custody account balance (HKWPD) for it
- **WHEN** the user adds the login
- **THEN** the setup lists "Depot" as a portfolio

### Requirement: The value of a securities account makes a portfolio

The app SHALL make an account a portfolio when a refresh fetches the value of a securities account for it, whatever type the account had, also a type that the user chose.

#### Scenario: Securities account added with the wrong type

- **GIVEN** an earlier setup added "Depot" as an account of the type "Other", and the bank allows the custody account balance (HKWPD) for it and neither the balance (HKSAL) nor the transactions (HKKAZ, HKCAZ)
- **WHEN** the user refreshes "Depot"
- **THEN** the app fetches the custody account balance (HKWPD)
- **AND** "Depot" becomes a portfolio and shows its value of 24,518.37 EUR

### Requirement: One dialog for all accounts of a login

The app SHALL fetch all accounts of one login that are due in a refresh inside one FinTS dialog, so that the bank sees one login and asks for at most one TAN for that login.

#### Scenario: Three accounts, one login

- **GIVEN** "Giro", "Savings", and "Card" belong to the login "erika77"
- **WHEN** the user chooses "Refresh All Accounts" and the bank asks for a TAN at login
- **THEN** the user enters one TAN
- **AND** all three accounts are refreshed

### Requirement: Keep the other accounts when an answer does not read

The app SHALL fetch every other account of a refresh when it cannot read one answer of the bank, in the same dialog as long as the bank keeps the dialog open.

#### Scenario: Balance without its date

- **GIVEN** a refresh of "Giro", "Savings", and "Depot" in one dialog
- **WHEN** the bank answers the balance request of "Savings" without the date of the balance
- **THEN** "Giro" shows its new balance of 1.234,56 € and "Depot" its new value of 14.200,00 €
- **AND** the bank sees one login, and the user approves nothing

#### Scenario: Two answers in one refresh

- **GIVEN** a refresh of "Giro", "Holiday", and "Card" in one dialog
- **WHEN** the CAMT document of "Giro" ends early and the balance of "Holiday" has no date
- **THEN** "Card" shows its new balance of -87,20 €

### Requirement: Say that an answer does not read

The app SHALL store nothing of an answer that it cannot read, and say on the account "Moneten could not read the answer of the bank."

#### Scenario: Transactions that do not read

- **GIVEN** "Giro" has 12 transactions, and its last refresh was on 09.11.2026
- **WHEN** a refresh on 10.11.2026 gets a CAMT document with 3 transactions for "Giro" that ends early
- **THEN** "Giro" keeps its 12 transactions and shows "Moneten could not read the answer of the bank."
- **AND** the next refresh asks for the transactions since the refresh of 09.11.2026 again

#### Scenario: Answer that does not read with a refusal

- **WHEN** the bank answers the balance request of "Giro" with a balance without its date, the code 9930, and the text "Zugang gesperrt"
- **THEN** "Giro" shows that the bank blocked the access with the text "Zugang gesperrt"

#### Scenario: Transaction without a date

- **GIVEN** the bank refuses the balance of "Savings" with the code 9210
- **WHEN** one of the 4 booked transactions of "Savings" has neither a booking date nor a value date
- **THEN** the app stores none of the 4 transactions
- **AND** "Savings" shows "Moneten could not read the answer of the bank."

#### Scenario: Transaction whose amount is not a number

- **GIVEN** "Giro" has 12 transactions, and its last refresh was on 09.11.2026
- **WHEN** a refresh on 10.11.2026 gets a CAMT document with 3 transactions for "Giro", and the amount of the last one is "abc", empty, or missing
- **THEN** "Giro" keeps its 12 transactions, gets none of the 3, and shows "Moneten could not read the answer of the bank."
- **AND** the next refresh asks for the transactions since the refresh of 09.11.2026 again

#### Scenario: Transaction without a mark of debit or credit

- **WHEN** the CAMT document of "Giro" has 3 transactions, and the last one says neither that it is a debit nor that it is a credit
- **THEN** "Giro" gets none of the 3 and shows "Moneten could not read the answer of the bank."

#### Scenario: Transaction with an amount of zero

- **WHEN** the CAMT document of "Giro" has 3 transactions, and the amount of the last one is "0.00"
- **THEN** the list shows all 3 transactions, the last one with 0,00 €

### Requirement: Keep the system ID of a failed refresh

The app SHALL store a new system ID that the bank gave during a refresh, also when that refresh fails later, and change nothing else in the stored state of the access.

#### Scenario: System ID that the bank no longer knows

- **GIVEN** the app logs in with the system ID "4711815"
- **WHEN** the bank refuses the login with the code 9391, gives the system ID "4711816", and the refresh fails
- **THEN** the next refresh logs in with the system ID "4711816"
- **AND** the TAN method and the bank parameters of the access stay

#### Scenario: Failure before the bank gave a system ID

- **WHEN** the bank refuses the login of a refresh with the code 9800 and gives no system ID
- **THEN** the stored state of the access stays as it was

### Requirement: Start the encrypted connection once more after a wrong tag

The app SHALL connect once more when the TLS handshake with the FinTS server fails with a wrong authentication tag. The app never sends a message again that the bank may have received.

#### Scenario: Wrong tag in one handshake

- **GIVEN** a refresh of "Giro"
- **WHEN** the TLS handshake for the balance request fails with "Tag mismatch", and the next handshake works
- **THEN** the bank gets the balance request once, and "Giro" shows its new balance

#### Scenario: Wrong tag in two handshakes

- **WHEN** the TLS handshake for the balance request of "Giro" fails with "Tag mismatch" twice in a row
- **THEN** the app does not connect a third time, and "Giro" shows a network error

#### Scenario: Wrong tag after the handshake

- **WHEN** the connection fails with "Tag mismatch" while the bank sends its answer to the balance request
- **THEN** the app does not send the balance request again

### Requirement: Send nothing more after the bank ended the dialog

The app SHALL send no further order of a refresh and not log in again after an answer in which the bank ends the dialog with the code 9800, blocks the access, or refuses the PIN.

#### Scenario: Transactions with the end of the dialog

- **GIVEN** a refresh of "Giro", "Savings", and "Depot" in one dialog, in which the balance of "Giro" arrived
- **WHEN** the bank answers the transaction request of "Giro" with the code 9800 and the text "Dialog abgebrochen"
- **THEN** the bank gets no other order, and it sees one login
- **AND** "Giro" shows its new balance and the error "Dialog abgebrochen"
- **AND** "Savings" and "Depot" show "Moneten did not ask the bank for this account, because the connection ended before."

#### Scenario: End of the dialog between two parts of the transactions

- **GIVEN** a refresh of "Savings" and "Depot", in which the balance and the first part of the transactions of "Savings" arrived
- **WHEN** the bank answers the request for "Depot" with the code 9800
- **THEN** "Savings" shows its new balance and keeps its transactions

#### Scenario: Block in the first answer

- **GIVEN** a refresh of "Giro", "Savings", and "Depot" in one dialog
- **WHEN** the bank answers the balance request of "Giro" with the code 9930 and the text "Zugang gesperrt"
- **THEN** the bank gets no other order, and it sees one login
- **AND** "Giro" shows that the bank blocked the access
- **AND** "Savings" and "Depot" show "Moneten did not ask the bank for this account, because the connection ended before."

#### Scenario: Block in the last answer

- **GIVEN** a refresh of "Giro" and "Depot", in which the balance and the transactions of "Giro" arrived
- **WHEN** the bank answers the request for "Depot" with the code 9930
- **THEN** "Giro" shows its new balance and its new transactions, and "Depot" shows that the bank blocked the access
- **AND** the bank sees one login

#### Scenario: Error of one order

- **GIVEN** a refresh of "Giro" and "Savings" in one dialog
- **WHEN** the bank answers the balance request of "Giro" with the code 9010, because the account does not allow it
- **THEN** the bank gets the transaction request of "Giro" and both requests of "Savings"

#### Scenario: Code 9800 at the normal end

- **WHEN** the bank answers every order of a refresh, and then answers the end of the dialog with the code 9800
- **THEN** every account shows its new balance and its new transactions, and no account shows an error

#### Scenario: Balance that does not read with the end of the dialog

- **GIVEN** a refresh of "Giro", "Savings", and "Depot" in one dialog
- **WHEN** the bank answers the balance request of "Giro" with a balance without its date, the code 9800, and the text "Dialog abgebrochen"
- **THEN** the bank gets no other order, and it sees one login
- **AND** "Savings" shows "Moneten did not ask the bank for this account, because the connection ended before."

#### Scenario: End of the dialog beside the request for a TAN

- **GIVEN** a refresh of "Giro" and "Savings" in one dialog
- **WHEN** the bank answers the transaction request of "Giro" with the text "Bitte Auftrag freigeben" for a TAN and with the code 9800
- **THEN** the app asks the user for no TAN and no approval
- **AND** "Giro" shows the error "Dialog abgebrochen"
- **AND** "Savings" shows "Moneten did not ask the bank for this account, because the connection ended before."

#### Scenario: End of the dialog beside the request for the TAN of the login

- **WHEN** the bank answers the login of a refresh with the text "Bitte Auftrag freigeben" for a TAN and with the code 9800
- **THEN** the app asks the user for no TAN and no approval
- **AND** the refresh fails with the error "Dialog abgebrochen"

#### Scenario: Block after a question mark

- **GIVEN** a refresh of "Giro" and "Holiday" in one dialog
- **WHEN** the bank answers the balance request of "Giro" with a balance without its date, the code 9050 with the text "Fehler?", and the code 9930 with the text "Zugang gesperrt"
- **THEN** the bank gets no other order, and "Giro" shows that the bank blocked the access

### Requirement: Go on after a refused TAN

The app SHALL send the other orders of a refresh after an answer that reads and in which the bank refuses the TAN or the approval of one order.

#### Scenario: Declined approval

- **GIVEN** a refresh of "Giro", "Savings", and "Depot", in which the bank asks for an approval of the transactions of "Giro" and of "Savings"
- **WHEN** the user declines the approval for "Giro", and the bank answers with the code 9941
- **THEN** "Giro" shows its new balance and that the user did not approve
- **AND** the app asks for the approval for "Savings", and "Savings" and "Depot" show their new data

### Requirement: Set up an access whose bank ends a dialog with 9800

The app SHALL go on with the setup of an access when the code 9800 is the only error in the answer to the end of a dialog.

#### Scenario: 9800 after the login for the system ID

- **GIVEN** the user adds an access that Moneten does not know yet
- **WHEN** the bank sends the system ID, and then answers the end of that dialog with the code 9800 and the text "Dialog abgebrochen"
- **THEN** the app lists the accounts of the login, and the first refresh gets their data

#### Scenario: Block at the end of a dialog

- **GIVEN** the user adds an access that Moneten does not know yet
- **WHEN** the bank answers the end of the dialog for the system ID with the code 9930 and the text "Zugang gesperrt"
- **THEN** the setup fails and shows that the bank blocked the access

### Requirement: Keep the part of an account that reads

The app SHALL store the balance or the transactions of an account when it can read only one of the two.

#### Scenario: Balance that does not read

- **GIVEN** "Giro" shows the balance of 500,00 € from 09.11.2026
- **WHEN** a refresh on 10.11.2026 gets 3 new transactions of "Giro" and a balance without its date
- **THEN** "Giro" shows the 3 transactions and keeps the balance of 500,00 € from 09.11.2026
- **AND** the app shows a notice that names "Giro" and says "Moneten could not read the answer of the bank."

#### Scenario: Balance whose amount is not a number

- **GIVEN** "Giro" shows the balance of 500,00 € from 09.11.2026
- **WHEN** a refresh on 10.11.2026 gets 3 new transactions of "Giro" and a balance with the amount "1.234,56", which has a separator that FinTS does not allow
- **THEN** "Giro" shows the 3 transactions and keeps the balance of 500,00 € from 09.11.2026
- **AND** the app shows a notice that names "Giro" and says "Moneten could not read the answer of the bank."

#### Scenario: Transactions that do not read beside a balance

- **GIVEN** the last refresh of "Savings" was on 08.11.2026
- **WHEN** a refresh on 11.11.2026 gets the balance of 2.750,00 € and an MT940 statement that does not read
- **THEN** "Savings" shows the balance of 2.750,00 € and an error
- **AND** the time of its last successful refresh stays on 08.11.2026

### Requirement: Send orders that never went out in a second dialog

The app SHALL send the orders of a refresh that never went out, because an answer that does not read ended the dialog, once in a second dialog.

#### Scenario: Answer that ends the dialog

- **GIVEN** a refresh of "Giro" and "Savings" in one dialog
- **WHEN** the answer to the balance request of "Giro" has the number of another message, which ends the dialog
- **THEN** the app logs in a second time and sends the transaction request of "Giro" and both requests of "Savings"
- **AND** it does not send the balance request of "Giro" again

#### Scenario: Second dialog ends early too

- **GIVEN** a refresh of "Giro", "Savings", and "Depot", whose first dialog ended at an answer for "Giro"
- **WHEN** the second dialog ends at an answer for "Savings" before the app asked for "Depot"
- **THEN** the app starts no third dialog
- **AND** "Depot" shows "Moneten did not ask the bank for this account, because the connection ended before."

### Requirement: Cancel the TAN for older transactions in the second dialog

The app SHALL fetch the last 90 days of an account when the user cancels the TAN or the confirmation for its older transactions in the second dialog, and keep every answer that the bank already gave in the refresh.

#### Scenario: Canceled TAN for one account

- **GIVEN** the first refresh of "Depot" and "Giro", in which "Depot" got its value of 14.200,00 € before the first dialog ended
- **WHEN** the bank asks in the second dialog for a TAN for the older transactions of "Giro" and the user cancels
- **THEN** the list of "Giro" contains the last 90 days
- **AND** "Depot" shows its value of 14.200,00 €, and the app does not ask the bank for it again

#### Scenario: The next login fails

- **GIVEN** the second dialog brought the balance of 1.234,56 € for "Giro"
- **WHEN** the user cancels the TAN for the older transactions of "Giro", and the bank refuses the next login with the code 9800
- **THEN** "Giro" shows the balance of 1.234,56 € and the error of the bank

### Requirement: Change the TAN method in the second dialog

The app SHALL send only the orders without a complete answer again when the user changes the TAN method in the second dialog, and keep every answer that the bank already gave in the refresh.

#### Scenario: Change at the login

- **GIVEN** a refresh of "Giro" and "Depot", in which the user approved the transactions of "Giro" before the first dialog ended
- **WHEN** the bank asks for a TAN for the login of the second dialog, and the user changes from "mobileTAN" to "pushTAN 2.0"
- **THEN** the app logs in with "pushTAN 2.0" and sends the request for "Depot"
- **AND** it asks for no second approval of the transactions of "Giro"

#### Scenario: Change at the transactions

- **GIVEN** the second dialog brought the balance of 1.234,56 € for "Giro"
- **WHEN** the bank asks for a TAN for the transactions of "Giro", and the user changes the TAN method
- **THEN** the app sends the transaction request of "Giro" again, and not its balance request

### Requirement: No second dialog after a refusal

The app SHALL start no second dialog after the bank refused the PIN, blocked the access, or ended the dialog with the code 9800, after the user canceled, or without a network connection.

#### Scenario: Block in the first dialog

- **GIVEN** a refresh of "Giro" and "Savings" at `fints.comdirect.de`
- **WHEN** comdirect asks to send the transaction request of "Giro" again and answers the one of "Savings" with the code 9930
- **THEN** the bank sees one login

#### Scenario: Cancel in the first dialog

- **GIVEN** a refresh of "Giro" and "Depot"
- **WHEN** the user cancels the approval for the balance of "Giro"
- **THEN** the app sends no request for "Depot" and does not log in again

#### Scenario: Cancel after the last answer

- **GIVEN** a refresh of "Card", whose balance answer has the number of another message, which ends the dialog
- **WHEN** the user cancels the refresh before the second login
- **THEN** the bank sees one login

#### Scenario: comdirect ends the dialog

- **WHEN** comdirect asks to send the transaction request of "Card" again in an answer with the code 9800
- **THEN** the bank gets that request once and sees one login

### Requirement: Say that the connection broke

The app SHALL show the error of the network on the account whose request it sent when the connection broke.

#### Scenario: Connection lost at the transactions

- **WHEN** the balance of "Giro" arrives and the connection breaks at its transaction request
- **THEN** "Giro" shows its new balance and that the app could not reach the bank

### Requirement: Say that an approval took too long

The app SHALL say "The approval in the banking app took longer than the bank allows." when the user did not approve before the bank allows no further question for the approval.

#### Scenario: Approval of an order that never comes

- **GIVEN** the bank allows 3 questions for an approval
- **WHEN** the bank asks for an approval of the balance of "Giro", and the user approves nothing
- **THEN** the app shows that text for "Giro"
- **AND** "Depot", which needs no approval, shows its new value

#### Scenario: Two orders wait for an approval

- **GIVEN** "Savings" has a pending transaction of -46,12 €, and its last refresh was on 09.11.2026
- **WHEN** the bank asks for an approval of the transactions of "Giro" and of "Savings", and the time for the one of "Giro" ends
- **THEN** both accounts show that text
- **AND** "Savings" keeps the pending transaction of -46,12 €
- **AND** the time of the last successful refresh of "Savings" stays on 09.11.2026

#### Scenario: Bank without a limit

- **GIVEN** the bank sets the number of questions to 0, which means no limit
- **WHEN** the user approves the login after the fourth question
- **THEN** the refresh goes on

### Requirement: Show notices of the bank

The app SHALL show a notice that the bank sends through FinTS, such as planned maintenance, in a window titled "Notice" with the name of the bank and the text of the bank when the refresh ends. A notice about one account also names the account and the code of the bank. Each notice is shown once until the app locks. A notice of an automatic refresh waits until a refresh that the user started ends or the main window comes forward.

#### Scenario: Maintenance announcement

- **GIVEN** the bank sends the notice "Wartungsarbeiten am 14.11.2026 von 1 bis 5 Uhr"
- **WHEN** a refresh that the user started ends
- **THEN** the app shows the notice with the name of the bank
- **AND** the next refresh does not show the same notice again

#### Scenario: Notice of an automatic refresh

- **GIVEN** the main window is closed
- **WHEN** the automatic refresh at 03:00 ends with the notice "Wartungsarbeiten am 14.11.2026 von 1 bis 5 Uhr"
- **THEN** no window opens
- **AND** the window "Notice" shows the notice when the user opens the main window at 08:00

#### Scenario: Notice before a failed login

- **GIVEN** the bank sends the notice "Wartungsarbeiten bis 5 Uhr" and then ends the login with the code 9800 and the text "Dialog abgebrochen"
- **WHEN** a refresh that the user started ends
- **THEN** the window "Notice" shows "Wartungsarbeiten bis 5 Uhr"
- **AND** the error of the account quotes "Dialog abgebrochen"

#### Scenario: Error about one account

- **GIVEN** the bank delivers the transactions of "Tagesgeld" and answers its balance request with the code 9210 and the text "Saldo nicht verfügbar"
- **WHEN** a refresh that the user started ends
- **THEN** the window "Notice" shows "Tagesgeld" with "Saldo nicht verfügbar" and the code 9210

#### Scenario: Notice in the setup

- **GIVEN** the assistant "Add Account" showed the notice "Wartungsarbeiten am 14.11.2026 von 1 bis 5 Uhr" after the login
- **WHEN** the first refresh after the setup ends with the same notice
- **THEN** no window "Notice" opens

#### Scenario: Notice before a failed login in the setup

- **GIVEN** the app has an access of Musterbank
- **AND** the bank sends the notice "Wartungsarbeiten bis 5 Uhr" and then ends the login of a new access in the assistant "Add Account" with the code 9800 and the text "Dialog abgebrochen"
- **WHEN** the user clicks "Next" in the login step
- **THEN** the login step shows the error with "Dialog abgebrochen"
- **AND** it shows "Wartungsarbeiten bis 5 Uhr" under "Notices of the bank"
- **AND** no window "Notice" opens when the next refresh of the access of Musterbank ends with the same notice

#### Scenario: Lock

- **GIVEN** the window "Notice" showed the notice "Wartungsarbeiten am 14.11.2026 von 1 bis 5 Uhr"
- **WHEN** the user locks and unlocks the app, and a refresh that the user started ends with the same notice
- **THEN** the window "Notice" shows the notice once more

### Requirement: Show errors in the words of the bank

The app SHALL show the text and the return code that the bank sends when the bank rejects a request, name the bank and the account, and add its own explanation only as a separate sentence.

#### Scenario: Bank rejects a request

- **WHEN** the bank answers a transaction request with the code 9010 and the text "Verarbeitung nicht möglich"
- **THEN** the error of the account quotes "Verarbeitung nicht möglich" and shows the code 9010

#### Scenario: Code of the second factor without its cause

- **GIVEN** the last challenge of the refresh asked for a typed TAN, and the bank allows the user the TAN method "pushTAN 2.0"
- **WHEN** the bank answers with the code 9951 and the text "Zeitüberschreitung im Zwei-Schritt-Verfahren", or with the code 9955 and the text "Ein-Schritt-TAN-Verfahren nicht zugelassen"
- **THEN** the error of the account quotes the text of the bank and shows its code

#### Scenario: Warning with a successful answer

- **WHEN** the bank delivers the transactions together with a warning text
- **THEN** the transactions are stored
- **AND** the log contains the warning

### Requirement: Send an order again that needs an approval after all

The app SHALL send an order of a refresh a second time, once, with a request for a TAN (HKTAN) when the bank parameters say that the order needs no TAN and the bank refuses it with the code 9075.

#### Scenario: Bank needs no approval for the second request

- **GIVEN** the bank parameters say that the balance needs no TAN
- **WHEN** the bank refuses the balance of "Giro" with the code 9075, and answers the second request with the note 3076 that it needs no approval
- **THEN** "Giro" shows its new balance and transactions, and the user approves nothing

#### Scenario: Bank asks for an approval

- **WHEN** the bank refuses the balance of "Giro" with the code 9075 and asks for a TAN for the second request
- **THEN** the user approves the balance once
- **AND** "Giro" shows its new balance

#### Scenario: Balance in a refresh of the full history

- **GIVEN** the first refresh of "Giro" asks for the full history
- **WHEN** the bank refuses the balance of "Giro" with the code 9075 and asks for a TAN for the second request
- **THEN** the dialog does not offer to skip older transactions

#### Scenario: Bank refuses the second request

- **WHEN** the bank refuses the balance of "Giro" with the code 9075 twice
- **THEN** the app sends the balance no third time
- **AND** the error of "Giro" shows the code 9075, and "Giro" shows its new transactions

#### Scenario: Bank ended the dialog

- **WHEN** the bank refuses the balance of "Giro" with the code 9075 and ends the dialog with the code 9800
- **THEN** the app sends the balance no second time

#### Scenario: comdirect asks for the request again

- **WHEN** comdirect refuses the balance with the code 9075 and answers the second request with "Bitte senden Sie die Anfrage erneut."
- **THEN** the app sends the balance no third time

### Requirement: Read the bank parameters again after an update

The app SHALL read the bank parameters again in the first refresh with another version of its FinTS library, because the stored parameters have the names of the version that read them.

#### Scenario: Refresh of a card after an update

- **GIVEN** the last refresh of "Visa" stored the bank parameters with the version 4.1.17 of the library
- **WHEN** the user refreshes "Visa" with the version 4.1.19
- **THEN** the app asks the bank for its parameters, and "Visa" shows its new balance and transactions
- **AND** the next refresh uses the stored parameters

#### Scenario: Bank gives its parameters only in a login

- **GIVEN** the last refresh of "Visa", the only account of its access, stored the bank parameters with the version 4.1.17 of the library
- **AND** the bank refuses a dialog without a login
- **WHEN** the user refreshes "Visa" with the version 4.1.19
- **THEN** "Visa" shows its new balance and transactions
- **AND** the app stores the parameters that the bank sends in the login

### Requirement: Send a request to comdirect again when comdirect asks for it

The app SHALL send a request of a refresh to the FinTS server `fints.comdirect.de` a second time, once, in a second dialog, when comdirect answers it with a text that contains "Bitte senden Sie die Anfrage erneut" and the request needs no TAN. A request needs no TAN when the PIN/TAN parameters of the bank mark it so and it asks for no full history. Any other request, and a second answer with that text in an error, fails its account with the text of the bank.

#### Scenario: Second answer succeeds

- **GIVEN** a refresh of a comdirect account at `fints.comdirect.de`, whose bank parameters mark the transaction request as one without a TAN
- **WHEN** comdirect answers the transaction request with the code 9010 and the text "Bitte senden Sie die Anfrage erneut."
- **THEN** the app sends the request a second time
- **AND** the transactions of the second answer are stored, and the account shows no error

#### Scenario: Second answer is the same

- **GIVEN** a refresh of a comdirect account at `fints.comdirect.de`, whose bank parameters mark the transaction request as one without a TAN
- **WHEN** comdirect answers the transaction request twice with the code 9010 and the text "Bitte senden Sie die Anfrage erneut."
- **THEN** the app sends no third request
- **AND** the account fails with "Bitte senden Sie die Anfrage erneut." and the code 9010

#### Scenario: TAN for the login of the second dialog

- **GIVEN** the first refresh of the comdirect accounts "Girokonto" and "Tagesgeld" asks for the full history of "Girokonto", and comdirect asked to send the transaction request of "Tagesgeld" again
- **WHEN** comdirect asks for a photoTAN for the login of the second dialog
- **THEN** the dialog says that the TAN allows the login, and it does not offer to skip older transactions
- **AND** a cancel of the dialog ends the refresh of the access and starts no new one

#### Scenario: Request that needs a TAN

- **GIVEN** the first refresh of a comdirect account at `fints.comdirect.de`, which asks for the full history
- **WHEN** comdirect answers the transaction request with the code 9010 and the text "Bitte senden Sie die Anfrage erneut."
- **THEN** the app sends no second request and asks for no second TAN
- **AND** the account fails with "Bitte senden Sie die Anfrage erneut." and the code 9010

#### Scenario: Another bank

- **GIVEN** a refresh at the FinTS server of "Musterbank"
- **WHEN** the bank answers the transaction request with the text "Bitte senden Sie die Anfrage erneut."
- **THEN** the app sends no second request, and the account fails with that text

### Requirement: Keep the other accounts when the second request to comdirect fails

The app SHALL fail only the accounts with a request that comdirect asked to send again when the second dialog fails, and keep the answers of the first dialog for the other accounts of the refresh.

#### Scenario: Second dialog fails

- **GIVEN** a refresh of the comdirect accounts "Girokonto" and "Tagesgeld", in which comdirect asked to send the transaction request of "Girokonto" again
- **WHEN** the second dialog fails with the code 9800 and the text "Dialog abgebrochen"
- **THEN** "Girokonto" fails with "Dialog abgebrochen"
- **AND** "Tagesgeld" keeps the transactions of the first answer

### Requirement: Handle a PIN change that the bank requires

The app SHALL stop the dialog when the bank reports that the PIN must be changed, tell the user so, and name the ways to change it, which are the website of the bank and the PIN change assistant when the app has one.

#### Scenario: First login with a start PIN

- **WHEN** the bank answers the login with the request to change the PIN
- **THEN** the account shows that the server requires a PIN change and where to change it
- **AND** the app sends no further request with the old PIN

#### Scenario: OLB requires a PIN change

- **GIVEN** a first login with a start PIN at an access whose FinTS address is on the host `hbci.olb.de`
- **WHEN** the bank answers the login with the request to change the PIN
- **THEN** the access shows that OLB requires a PIN change, that the user changes the PIN on the website of OLB, and then runs "Edit Login Data..."
- **AND** the app sends no further request with the old PIN, because the FinTS server of OLB offers no PIN change

### Requirement: Handle a blocked access

The app SHALL stop when the bank reports that the PIN or the access is blocked, show the message of the bank, tell the user to ask the bank to unblock it, and not log in again for that access until the user starts a refresh by hand. When one code of the bank means a wrong PIN or a block, the app treats the answer as a block only when its text reports a block that happened and names no remaining attempts, no block to come, and no denial, and as a wrong PIN with the text of the bank otherwise.

#### Scenario: PIN blocked after wrong attempts

- **WHEN** the bank answers the login with the code 9930 and the text "PIN gesperrt"
- **THEN** the accounts of the access show that the bank blocked the access, the text "PIN gesperrt" with the code 9930, and "Ask the bank to unblock it."
- **AND** the app asks for no new PIN
- **AND** the automatic refresh skips this access from then on

#### Scenario: Warning of a blocked access in a login

- **GIVEN** a refresh of "Giro"
- **WHEN** the bank accepts the login with the code 0020 and the warning 3938 "Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben."
- **THEN** the app sends no request for "Giro" and the refresh fails
- **AND** "Giro" shows that the bank blocked the access, the text of the warning with the code 3938, and "Ask the bank to unblock it."

#### Scenario: Warning of a blocked access in the setup

- **GIVEN** the assistant "Add Account" logs in to "Musterbank"
- **WHEN** the bank accepts the login with the warning 3938 "Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben."
- **THEN** the assistant lists no accounts and shows that the bank blocked the access with "Ask the bank to unblock it."

#### Scenario: Block with the code of a failed login

- **WHEN** the bank answers the login with the code 9931 and the text "Teilnehmersperre durchgeführt, Entsperren nur durch Kreditinstitut"
- **THEN** the accounts of the access show that the bank blocked the access and "Ask the bank to unblock it."
- **AND** the app asks for no new PIN

#### Scenario: Wrong PIN with the code of a failed login

- **WHEN** the bank answers the login with the code 9931 and the text "Anmeldename oder PIN ist falsch"
- **THEN** the PIN sheet opens again with "Anmeldename oder PIN ist falsch"

#### Scenario: Warning of a block to come in an automatic refresh

- **GIVEN** the app has the PIN of "Musterbank" saved
- **WHEN** the automatic refresh logs in and the bank answers with the code 9931 and the text "PIN falsch. Weitere Fehlversuche führen zur Sperrung."
- **THEN** the app deletes the saved PIN and sends no second login
- **AND** the accounts of the access show that the bank did not accept the PIN, with "PIN falsch. Weitere Fehlversuche führen zur Sperrung."
- **AND** the automatic refresh sends no PIN for this access until the user starts a refresh
- **AND** the PIN sheet of the refresh that the user starts shows "PIN falsch. Weitere Fehlversuche führen zur Sperrung."

#### Scenario: Warning of a block to come in a manual refresh

- **WHEN** the bank answers the login with the code 9931 and the text "Weitere Fehlversuche führen zur Sperrung"
- **THEN** the PIN sheet opens again with "Weitere Fehlversuche führen zur Sperrung"

#### Scenario: Wrong PIN with a text that denies a block

- **WHEN** the bank answers the login with the code 9931 and the text "PIN falsch, Zugang nicht gesperrt"
- **THEN** the PIN sheet opens again with "PIN falsch, Zugang nicht gesperrt"

#### Scenario: Block with a text that also names a wrong PIN

- **WHEN** the bank answers the login with the code 9931 and the text "PIN ungültig - Zugang ist blockiert"
- **THEN** the accounts of the access show that the bank blocked the access and "Ask the bank to unblock it."
- **AND** the app asks for no new PIN

#### Scenario: Wrong PIN with a count of the attempts that remain before a block

- **WHEN** the bank answers the login with the code 9931 and the text "PIN falsch. Noch 1 Fehlversuch bis zur Sperrung."
- **THEN** the PIN sheet opens again with "PIN falsch. Noch 1 Fehlversuch bis zur Sperrung."

#### Scenario: Block with a text that names the unblock to come

- **WHEN** the bank answers the login with the code 9931 and the text "Zugang ist gesperrt und wird erst nach Freischaltung wieder nutzbar."
- **THEN** the accounts of the access show that the bank blocked the access and "Ask the bank to unblock it."
- **AND** the app asks for no new PIN

### Requirement: Say how to unblock the app at a savings bank

The app SHALL stop when a bank on the FinTS servers of the savings banks answers that the user deactivated the app ("Kundenprodukt" or "Kontozugriff" with "vom Benutzer deaktiviert"), and tell the user to unblock it under "Kontozugriffe" in the online banking. A bank is on these servers when its host label before ".de" starts with "s-fints-pt-" or is "s-hbci". The app forgets the PIN and asks for no new PIN until a refresh by hand.

#### Scenario: App deactivated in the online banking

- **GIVEN** a refresh of "Giro" at a Sparkasse with the FinTS address "https://banking-hs6.s-fints-pt-hs.de/fints30"
- **WHEN** the bank answers the login with the code 9800 "Dialog abgebrochen" and the code 9010 "Kundenprodukt wurde vom Benutzer deaktiviert"
- **THEN** "Giro" shows that Moneten is blocked in the online banking of the Sparkasse, the text "Kundenprodukt wurde vom Benutzer deaktiviert" with the code 9010, and "Unblock Moneten there under “Service > Persönliche Einstellungen > Kontozugriffe”, then refresh the account."
- **AND** the app asks for no new PIN
- **AND** the automatic refresh skips this access until the user starts a refresh

#### Scenario: App deactivated during the setup

- **GIVEN** the assistant "Add Account" logs in to a Sparkasse with the FinTS address "https://banking-hs6.s-fints-pt-hs.de/fints30"
- **WHEN** the bank answers the login with the code 9010 "Kundenprodukt wurde vom Benutzer deaktiviert"
- **THEN** the assistant lists no accounts and says where the user unblocks Moneten

#### Scenario: Card or TAN method blocked by the user

- **GIVEN** a refresh of "Giro" at a Sparkasse with the FinTS address "https://banking-hs6.s-fints-pt-hs.de/fints30"
- **WHEN** the bank answers the login with the code 9942 "PIN falsch" and the code 9010 "pushTAN wurde vom Kunden deaktiviert"
- **THEN** the PIN sheet opens again with "PIN falsch"
- **AND** the app names no "Kontozugriffe"

#### Scenario: Same text from another bank

- **GIVEN** a refresh of "Giro" at "Musterbank" with the FinTS address "https://fints.musterbank.example/fints"
- **WHEN** the bank answers the login with the code 9010 "Kundenprodukt wurde vom Benutzer deaktiviert"
- **THEN** "Giro" shows the text of the bank with the code 9010 and no hint about "Kontozugriffe"

### Requirement: Say how to unlock the FinTS login of ING

The app SHALL stop when the FinTS server of ING (`fints.ing.de`) answers the login with the code 9942 and "Bitte erneuern Sie ihre Authentifizierung", show the text and code of the bank, and add that the user logs in once at https://www.ing.de/ with the user name and the password, not with the QR code, and that the login works again after about 24 hours. The app keeps the PIN and opens no PIN sheet.

#### Scenario: Login locked until a login on the website

- **GIVEN** the app has the PIN of the ING access saved, and a refresh of "Giro" at ING with the FinTS address "https://fints.ing.de/fints/"
- **WHEN** the bank answers the login with the code 9800 "Der Dialog wurde abgebrochen." and the code 9942 "Bitte erneuern Sie ihre Authentifizierung. Einfach unter ING.de einloggen."
- **THEN** "Giro" shows that ING asks for a login on its website first, the text "Bitte erneuern Sie ihre Authentifizierung. Einfach unter ING.de einloggen." with the code 9942, and "Log in once at https://www.ing.de/ with the user name and the password, not with the QR code. About 24 hours later, the login of Moneten works again."
- **AND** the app opens no PIN sheet and keeps the saved PIN
- **AND** the next automatic refresh logs in to ING again

#### Scenario: Login locked during the setup

- **GIVEN** the assistant "Add Account" logs in to ING with the FinTS address "https://fints.ing.de/fints/"
- **WHEN** the bank answers the login with the code 9942 "Bitte erneuern Sie ihre Authentifizierung. Einfach unter ING.de einloggen."
- **THEN** the assistant lists no accounts and says that the user logs in once at https://www.ing.de/ with the user name and the password

#### Scenario: Wrong PIN at ING

- **GIVEN** a refresh of "Giro" at ING with the FinTS address "https://fints.ing.de/fints/"
- **WHEN** the bank answers the login with the code 9942 "PIN falsch"
- **THEN** the PIN sheet opens again with "PIN falsch"
- **AND** the app names no https://www.ing.de/

#### Scenario: Same sentence with another code or from another bank

- **WHEN** ING answers with the code 9010 "Bitte erneuern Sie ihre Authentifizierung.", or "Musterbank" with the FinTS address "https://fints.musterbank.example/fints" answers with the code 9942 and the same sentence
- **THEN** the app shows the text of the bank with its code as for any other answer with that code, and names no https://www.ing.de/

### Requirement: Pause the automatic refresh while the FinTS login of ING stays locked

The app SHALL pause the automatic refresh of an ING access after 2 automatic refreshes in a row that end because ING waits for a login on its website, and say so on its accounts. The count belongs to the access and stays when the user closes, reopens, or deletes its accounts. A refresh by hand always runs and starts the count again, a successful refresh or another failure ends it, and the PIN stays saved.

#### Scenario: Second locked login in a row

- **GIVEN** an ING access with the accounts "Giro", refreshed four times a day, and "Visa", refreshed once a day, the saved PIN, and the last automatic refresh of "Giro" ended with the code 9942 "Bitte erneuern Sie ihre Authentifizierung. Einfach unter ING.de einloggen."
- **WHEN** the next automatic refresh of "Giro" ends with the same answer
- **THEN** "Giro" and "Visa" show the text of the bank with the code 9942, the hint about https://www.ing.de/, and "The automatic refresh paused after 2 attempts. After the login on the website, refresh the account by hand."
- **AND** the automatic refresh skips "Giro" and "Visa" until the user starts a refresh
- **AND** an automatic refresh of "Visa" that waited for the end of the second refresh does not start
- **AND** the PIN stays saved

#### Scenario: Account closed or deleted during the pause

- **GIVEN** the automatic refresh of the ING access with "Giro" and "Visa" paused after 2 locked logins of "Giro"
- **WHEN** the user closes or deletes "Giro"
- **THEN** the automatic refresh still skips "Visa"

#### Scenario: Account closed and reopened during the pause

- **GIVEN** the automatic refresh of the ING access with "Giro" and "Visa" paused after 2 locked logins
- **WHEN** the user closes "Giro", reopens "Giro", and then closes "Visa"
- **THEN** "Giro" shows the lock with the pause, and the automatic refresh still skips "Giro"

#### Scenario: Refresh by hand during the pause

- **GIVEN** the automatic refresh of the ING access paused after 2 locked logins
- **WHEN** the user chooses "Refresh Account" and the login ends with the same answer
- **THEN** "Giro" shows the text of the bank and the hint without the pause
- **AND** the automatic refresh logs in again, at most 2 times in a row

#### Scenario: Successful login ends the count

- **GIVEN** the last automatic refresh of the ING access ended because ING waits for a login on its website
- **WHEN** the next automatic refresh succeeds
- **THEN** the lock goes from every account of the access, and 1 later locked login does not pause the automatic refresh

#### Scenario: The lock goes and the time of the try stays

- **GIVEN** an ING access with "Giro" and "Visa", both refreshed four times a day, whose automatic refresh ended at 08:00 with the lock for both
- **WHEN** the user logs in at https://www.ing.de/ and refreshes "Giro" by hand at 09:00
- **THEN** "Visa" shows no error any more
- **AND** the automatic refresh fetches "Visa" at 14:00 and not before

### Requirement: Cancel and interruption

The app SHALL end the FinTS dialog with the bank when the user cancels a refresh, and it SHALL store nothing for an account whose fetch was canceled, timed out, or lost its connection. Accounts that were complete before stay stored.

#### Scenario: Cancel during the second account

- **GIVEN** a refresh of "Giro" and "Savings" in one dialog, and "Giro" is complete
- **WHEN** the user chooses "Cancel Refresh" while "Savings" is being fetched
- **THEN** "Giro" shows its new transactions
- **AND** "Savings" is unchanged

#### Scenario: Timeout

- **WHEN** the bank does not answer within the time limit
- **THEN** the account shows that the connection to the FinTS server of the bank timed out
