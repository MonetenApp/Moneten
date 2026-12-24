# Format of the complete export

"Export All Data..." writes one JSON file with all user data of a database, and "Import All Data..." reads it into an empty database. This page describes format version 5 key by key. The reader also accepts versions 1 to 4. The test `AllDataTests` checks that each key of an export is described here.

## Conventions

- An amount is decimal text with a point and the decimal places of its currency, such as `"-1234.56"`, next to a currency code. No amount is a JSON number, so no reader rounds it.
- A day is a valid calendar day with exactly four ASCII year digits, two month digits, and two day digits, separated by hyphens, such as `"2026-11-03"`. It has no time zone. The reader checks this bounded form before parsing the date.
- A time is ISO 8601 text in UTC with milliseconds, such as `"2026-11-14T23:46:40.000Z"`.
- An identifier is a UUID as text. Objects refer to each other by these identifiers.
- An optional key without a value is left out, and a reader takes a missing optional key as empty. Every other key is always written, also an empty list or an empty text such as `purpose`.
- A currency code has 3 to 10 uppercase ASCII letters and digits and starts with a letter, `[A-Z][A-Z0-9]{2,9}`. This also applies to optional currencies of holdings and both currencies of an exchange rate. An ISO 4217 code such as `EUR` has this form, and so does the ticker of a crypto token such as `USDC`, which an extension can give as the currency of a position. BTC has 8 decimal places, ETH 9, USDC and USDT 6, and every other code that is not in ISO 4217 has 2, so 0.00012345 BTC is `"0.00012345"` and 20 USDC is `"20.000000"`. An extension amount with more decimal places than its code, such as 0.004 DOGE, fails its account, so the database never holds it rounded.
- Adding an optional key does not change the format version. A reader treats a missing `csvProfiles`, `savedSearches`, or `assetClassColors` key as an empty list.
- A change that a reader of an earlier version cannot read raises the format version: a new required key, a required key that is removed or renamed, and a new value of a fixed word such as `reason` in `failure` or `review`. A reader of the earlier version then refuses the file as needing a newer app, and not as damaged.
- The lists keep the order of the database.
- A category or account group cannot contain itself, directly or through its parents. The reader refuses a loop and names its position.
- The complete export is written atomically with mode 0600, so only its owner can read or write it. An unreadable stored holding fails the export instead of being omitted.

## File

| Key | Content |
|---|---|
| `format` | Always `"moneten-export"` |
| `version` | The format version as a number, `5` for this page. A reader refuses a version below 1 as damaged and a version above 5 as needing a newer app. |
| `exportedAt` | The time of the export |
| `accountGroups` | List of account groups |
| `accounts` | List of accounts |
| `accesses` | List of bank accesses |
| `categories` | List of categories and category groups |
| `transactions` | List of stored originals, once each |
| `splitParts` | Required list of split parts, empty when none |
| `deletedTransactions` | List of deleted transactions, so that a refresh or a migration does not add them again |
| `portfolioValues` | List of daily values of portfolios |
| `holdings` | List of positions of portfolios |
| `csvProfiles` | Optional list of saved CSV profiles, including unreadable versions. Left out when there are none. |
| `savedSearches` | Optional list of saved searches of the sidebar section "Searches". Left out when there are none. |
| `assetClassColors` | Optional list of the colors that the user chose for asset classes, in the order of the submenu "Asset Class". Left out when every class has its default color. |

## CSV profile

| Key | Content |
|---|---|
| `name` | Saved profile name |
| `version` | Version of the profile payload, currently `1`, separate from the export format version |
| `payload` | Base64 of the exact stored JSON bytes. The complete export preserves unreadable profiles and unknown fields without interpreting them. |

A version-1 payload contains `name`, `header`, `delimiter`, and `layout`. The header is a list of column titles, and the optional delimiter is the saved field separator. The layout contains `encoding`, `columns`, `dateOrder`, optional `decimalMark`, and `createsCategories`. The columns object maps the field names of `CSVField` in [the CSV reader](../Sources/Import/CSVImport.swift) to zero-based column positions. The other settings use the raw values of `CSVEncoding`, `DateOrder`, and `DecimalMark` from the reader. A profile save updates known fields and preserves unknown fields, including unknown column mappings. A profile with a negative known column position is unreadable and is not applied. Its raw payload remains stored and exported.

## Saved search

| Key | Content |
|---|---|
| `id` | Identifier |
| `name` | Name in the sidebar |
| `position` | Order in the sidebar section "Searches", a number. The import keeps the order and numbers the saved searches from 0. |
| `searchText` | The text of the search field, possibly empty |
| `period` | The period choice, see below |
| `status` | `all`, `checked`, or `unchecked` |
| `amount` | The amount filter, see below |
| `categoryID` | The category of the "Category" menu. Left out for "Show All". |
| `accountID` | The account of the "Account" menu. Left out for "Show All" and for an account group. |
| `accountGroupID` | The account group of the "Account" menu, which shows the accounts of the group and of its subgroups. Left out for "Show All" and for an account. |

The period has a `kind` and, for some kinds, days. `all`, `days30`, `days90`, and `months12` have no days, and the last three count back from the day the user selects the search. `month`, `quarter`, and `year` have the first day of that month, quarter, or year in `start`. `custom` has `start` and `end`, both included. The amount filter has a `kind` of `all`, `deposits`, `withdrawals`, or `range`. A range has at least one of `min` and `max` as decimal text without a currency, such as `"-500"` and `"-99.99"`, because each row compares them in its own currency. A missing end leaves the range open. The reader refuses an unknown kind, a missing day, a range without an end or with its minimum above its maximum, and a saved search with both `accountID` and `accountGroupID`. A category, an account, or an account group that the file does not contain comes back as "Show All" when the user selects the search.

## Account group

| Key | Content |
|---|---|
| `id` | Identifier |
| `name` | Name |
| `parentID` | The group that contains this group |
| `position` | Order among the groups and accounts of the same parent, a number |
| `showSum` | Whether the sidebar shows the sum of the group |
| `isExpanded` | Whether the sidebar shows the group open |
| `groupsByAccount` | Whether the list of the group shows its transactions by account |

## Account

| Key | Content |
|---|---|
| `id` | Identifier |
| `groupID` | The account group that contains the account |
| `position` | Order among the groups and accounts of the same parent |
| `name` | Name |
| `kind` | `giro`, `savings`, `fixedTermDeposit`, `loan`, `creditCard`, `portfolio`, `cash`, or `other` |
| `source` | `offline` for an account without a bank access, `migrated` for an account taken over from MoneyMoney, `bank` for an account with a bank access |
| `currency` | Currency of the account |
| `iban`, `bic` | IBAN and BIC |
| `accountNumber`, `bankCode` | Account number and bank code, such as the Bankleitzahl |
| `bankName` | Name of the bank |
| `owner` | Owner of the account |
| `bankBalance` | The last balance that the bank or the source app reported, an amount in the currency of the account |
| `bankBalanceDate` | The time of that balance |
| `otherBankBalances` | Optional list of the balances in other currencies that the bank reported with `bankBalance`, each with `amount` and `currency` |
| `bonusPoints` | Optional whole number of bonus points that the bank reported with `bankBalance` |
| `initialBalance` | The balance before the first transaction, an amount in the currency of the account |
| `initialBalanceIsSet` | Whether the initial balance is set, by the user or by the first refresh |
| `initialBalanceIsDerived` | Optional `true` while the initial balance is the value that a refresh derived, so a manual row in the bank balance moves it. Missing means a value that the user entered or that came from the source. |
| `isClosed` | Whether the account is closed |
| `comment` | Comment |
| `sourceID` | Identifier of the account in the source it came from, such as `moneymoney:<uuid>` |
| `color` | Color of the icon, such as `"#3478F6"` |
| `accessID` | The bank access that refreshes the account |
| `remoteID` | Identifier of the account at its bank |
| `refreshedAt` | Time of the last successful refresh |
| `refreshError` | The error of the last refresh, with `failure`, `date`, `notices` (the notices of the bank), `waitsForUser` (whether only a refresh command of the user can resolve it), and `suggestsEditLoginData` (whether the refresh of the whole access failed, at the login or after it, in a way that can mean that the bank wants it set up again, so the error names "Edit Login Data..."). A reader takes a missing `waitsForUser` or `suggestsEditLoginData` as false. `failure` holds `reason`, the cause in a fixed English word such as `pinRejected`, `bank`, or `network`, and the values of that cause: `code` and `text`, the return code and the answer of the bank as the bank sent them, `accountName`, the account that the answer is about, `request` for `needsUser` (`pin`, `secondFactor`, `allowHost`, or `login`), `detail` for `network`, `unsupported`, and `notSaved`, `nextStep` for `noTANMethodOfBank` (`dkbApp`), `extensionName` for `invalidLogin`, `noAccountList`, and `accountListedTwice`, `accountNumber` and `currency` for `accountListedTwice`, and `host` for `hostNotAllowed`. `nothingSent`, `ibanNotSent`, `orderNotBuilt`, `ibanNotConfirmed`, `answerNotRead`, `notAsked`, and `approvalExpired` have no values. The app words the error in its own language when it shows it. A file of version 1 or 2 has `message` and `code` in place of `failure`, and a reader takes them as an answer of the bank with that text and code. |
| `refreshInterval` | `fourTimesADay`, `onceADay`, `onceAWeek`, `onlyManually`, or `never`. A file of an earlier version can hold `everyTwoHours`, which a reader takes as `fourTimesADay`. |
| `missesOlderTransactions` | Whether older transactions of the account may be missing, because a refresh fetched less than the time since the last successful fetch, such as after a canceled TAN for older transactions. While it is true, no refresh sets `initialBalanceIsSet`, and the refresh that brings the full history sets this key to false. A reader takes a missing key as false. |
| `bankBalanceIsOutdated` | Optional `true` while the bank balance is older than a booked transaction up to its day, because a refresh brought that transaction and no balance. The app then proposes no calibration. Missing means false. |

## Access

An access is a login at a bank. The file never holds its PIN or the data that its connector keeps between refreshes, so the first refresh after an import asks for the PIN.

| Key | Content |
|---|---|
| `id` | Identifier |
| `connector` | How the app reaches the bank. One of `fints` with `bankCode` and `url` (the FinTS address), `extension` with `id` (the name of the extension), or `finAPI` with `connection` |
| `bankName` | Name of the bank or service |
| `userID` | The user ID of the login |

## Category

| Key | Content |
|---|---|
| `id` | Identifier |
| `parentID` | The category group that contains the category |
| `position` | Order among the categories of the same parent |
| `name` | Name |
| `isGroup` | Whether this is a category group |
| `isDefault` | Whether this is the category of transactions without a category ("Uncategorized") |
| `color` | Color, such as `"#3478F6"` |
| `symbol` | Name of the SF Symbol of its icon |
| `currency` | Currency of the sums of the category |
| `showInDiagrams` | Whether the charts show the category |
| `sidebarAmount` | The amount in the sidebar: `none`, `currentMonth`, `currentQuarter`, `currentYear`, or `totalSum` |
| `restrictedToID` | The account or account group whose transactions alone the rule takes |
| `rule` | The rule for automatic categorization as text, empty for none |
| `isExpanded` | Whether the sidebar shows the group open |
| `sourceID` | Identifier of the category in the source it came from |
| `starterKey` | The place of a category that the starter set made, such as `"living.rent"`, until the user renamed it or moved it to another group. Left out for every other category |

## Transaction

| Key | Content |
|---|---|
| `id` | Identifier |
| `accountID` | The account |
| `bookingDate` | Booking day |
| `valueDate` | Value day |
| `amount`, `currency` | Amount and its currency |
| `name` | Name of the counterparty |
| `purpose` | Purpose, with its line breaks |
| `counterpartyIBAN`, `counterpartyBIC` | Account and bank of the counterparty, an IBAN or an account number, and a BIC or a bank code |
| `bookingText` | Booking text of the bank, such as "Lastschrift" |
| `endToEndReference`, `mandateReference`, `creditorID` | SEPA references |
| `returnReason` | ISO 20022 return reason of a returned payment, such as `"AC04"` for a closed account. Missing means no return reason. |
| `originalAmount`, `originalCurrency` | The amount before the bank converted it, as decimal text in its own currency, such as `"-50.00"` and `"USD"`. Both are missing when the bank reported no conversion, and one never comes without the other. |
| `deviatingParty` | The deviating originator of a credit or the deviating recipient of a debit, such as the shop behind a payment service. Missing means none. |
| `comment` | Comment of the user |
| `isChecked` | The checkmark |
| `isPending` | Whether the bank has not booked the transaction yet |
| `categoryID` | The category, missing for "Uncategorized" |
| `categorizedBy` | `none`, `rule` for a category from a rule, or `manual` for a category the user chose |
| `importedFields` | Which fields a file or a migration gave the transaction, as a sum: 1 for the comment, 2 for the checkmark, 4 for the category. A later import does not give them again. A file of an earlier version has no such key. Then 7 counts for a transaction with a `fileIdentity`, for one that neither a refresh nor the user added, and for one with a `sourceID` in an account that has a `sourceID` or a transaction with a `sourceID` of a migration. All others count as 0. |
| `isNew` | Whether the transaction is marked as new |
| `review` | Optional `"unclearBooking"` for an unclear pending match or `"splitUndone"` for a split undone by a bank correction. Missing means no review. |
| `isFetched` | Whether a refresh delivered the transaction |
| `fileIdentity` | Original file fingerprint, if a file import recorded one; absent or null means no file identity. It holds the amount in minor units, so a file of version 3 or lower holds 2 places for BTC, ETH, USDC, and USDT, which the reader converts. |
| `isManual` | Optional `true` for a transaction that the user added with "Add Transaction...". Missing means a transaction that a source delivered. |
| `sourceID` | Identifier of the transaction at its bank or source, such as `moneymoney:<id>` |
| `createdAt` | Time when the app stored the transaction |
| `original` | Present only for a transaction that the user edited: the values that its source delivered, with the keys `bookingDate`, `valueDate`, `amount`, `name`, and `purpose`, in the currency of the transaction. A refresh finds the transaction by these values and keeps the edited ones. |

## Deleted transaction

What the app keeps of a transaction that the user deleted, so that no refresh, file, or migration adds it again. A manual transaction that no file and no migration matched leaves no record, because no source delivers it.

| Key | Content |
|---|---|
| `accountID` | The account |
| `fileIdentity` | Original file fingerprint, if a file import recorded one; absent or null means no file identity. It holds the amount in minor units, so a file of version 3 or lower holds 2 places for BTC, ETH, USDC, and USDT, which the reader converts. |
| `sourceID` | Identifier of the transaction at its bank or source |
| `bookingDate` | Booking day |
| `amount`, `currency` | Amount and its currency |
| `isPending` | Whether it was pending |
| `purpose` | Purpose |
| `counterpartyIBAN` | Account of the counterparty |
| `endToEndReference` | SEPA end-to-end reference |
| `wasFetched` | Whether a refresh had delivered it |
| `deletedAt` | Time of the deletion |

## Portfolio value

| Key | Content |
|---|---|
| `accountID` | The portfolio |
| `day` | Day of the value |
| `value`, `currency` | Value of the portfolio on that day and the currency of the portfolio. The reader refuses a different currency instead of converting it. |

## Holding

A position of a portfolio, as its bank reported it last.

| Key | Content |
|---|---|
| `id` | Identifier |
| `accountID` | The portfolio |
| `name`, `isin`, `securityNumber` | Name, ISIN, and German security number (WKN) of the security |
| `quantity` | Number of units, or the nominal amount, as decimal text |
| `isNominal` | Whether `quantity` is a nominal amount |
| `nominalCurrency` | Currency of the nominal amount |
| `price` | The price, with `amount` (decimal text), `currency` (missing for a price in percent), and `day` |
| `marketValue`, `accruedInterest` | Market value and accrued interest, each with `amount` and `currency` |
| `purchasePrice` | The purchase price, with `amount`, `currency`, and `day` like `price` |
| `exchangeRate` | The rate between two currencies, with `base`, `quoted`, and `rate` (decimal text, units of `quoted` for one unit of `base`) |
| `sourceAssetClass` | Optional asset class that the bank or source sent: `stocks`, `funds`, `bonds`, `realEstate`, `commodities`, `etfs`, `cryptocurrencies`, or `others`. Left out when the source sent none. |
| `userAssetClass` | Optional asset class that the user chose, with the same words. It wins over `sourceAssetClass`. Left out when the user chose none. A holding with neither shows "Others". |
| `comment` | Optional comment of the user. Left out when the holding has none. |

## Asset class color

The color that the user chose for one asset class in the asset class settings. A class without an entry shows its default color.

| Key | Content |
|---|---|
| `assetClass` | The asset class, with the words of `sourceAssetClass` |
| `color` | Color, `#` and six hexadecimal digits, such as `"#2E7D32"`. The reader refuses another form and a class with two colors. |

## Split part

Database migrations are v17 for the split table and v20 for review reasons. v18 adds file identity, v19 adds CSV profiles, and v23 adds the manual mark. The file format version is separate from these migration numbers.

Each split part has these keys.

| Key | Content |
|---|---|
| `id` | Identifier of the part |
| `transactionID` | Identifier of its original in `transactions` |
| `position` | Zero-based order within the split, a number |
| `amount` | Decimal amount text in the currency of the original, such as `"-100.00"` |
| `categoryID` | Identifier of its category, missing for "Uncategorized" |
| `comment` | Comment of this part, missing for none |
| `vat` | Optional object with `role` (`"net"` or `"tax"`) and `rate` (a number in hundredths of a percent, such as `1900` for 19 %, always above zero) |

The original stays once in `transactions` with its category and comment for undo. Parts stay in `splitParts`, never as additional transactions. Their IDs, links, positions, amounts, categories, comments, and VAT data survive an export and import. Each split has at least two parts of nonzero amounts that add up to its booked original. The reader refuses an unknown review reason or malformed part. The import refuses missing original or category references, duplicate row IDs or positions, negative positions, pending originals, and parts that break the split rules, without changing the target database.

## Earlier versions

A version-1 file has neither `splitParts` nor `review`. The reader imports it with no parts and maps `needsReview: true` to `review: "unclearBooking"` and `needsReview: false` to no review. A version-2 file writes `review` and omits `needsReview`. The version-1 app refuses a version-2 file as needing a newer app.

A version-3 file writes the error of a refresh as `failure` and omits `message` and `code` (#310). A reader of version 2 requires `message`, so version 3 lets it refuse the file as needing a newer app. The reader of version 3 reads the `message` and `code` of a version-1 or version-2 file as an answer of the bank with that text and code.

A version-5 file can have the reasons `ibanNotSent` and `orderNotBuilt` (#654), `ibanNotConfirmed` (#656), and `answerNotRead`, `notAsked`, and `approvalExpired` (#658), in `failure`. A reader of version 4 does not know them, so version 5 lets it refuse the file as needing a newer app. Nothing else changed since version 4.

A version-4 file writes the amounts in BTC, ETH, USDC, and USDT with 8, 9, 6, and 6 decimal places (#581). A reader of version 3 gives these codes 2 places and refuses an amount with more as damaged, so version 4 lets it refuse the file as needing a newer app. An amount of a file of version 3 or lower reads with the new places and keeps its value, so "0.25" BTC is still 0.25 BTC. The file identity of a row in one of these codes holds the amount in minor units with 2 places, such as `2:25` for 0.25 BTC, and the reader multiplies it to the places of the code, `8:25000000`, as the database migration v34 does with stored rows.
