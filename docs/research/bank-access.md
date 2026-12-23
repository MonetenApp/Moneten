# Bank access for the first test banks

This page records, as of 2026-11-11, how the app can reach five German banks through FinTS, and Trade Republic and PayPal, which have no FinTS. It decides what the first bank tests of issue #11 run against. The sources are listed per row. "Unknown" means no public source says it; the bank parameter data (BPD) of a live connection settles it.

## FinTS banks

The URLs come from the bank list of hbci4java (`blz.properties`, changed 2026-10-19), which Hibiscus uses. All are FinTS 3.0.

| Bank | FinTS for third-party software | Server | TAN methods | Securities holdings over FinTS |
|---|---|---|---|---|
| DKB | Yes ([DKB](https://www.dkb.de/geschaeftskunden/electronic-banking)) | `https://fints.dkb.de/fints`. The old server was switched off on 2024-11-25 ([ifun.de](https://www.ifun.de/dkb-neue-freigabemethoden-und-serverwechsel-fuer-finanzsoftware-243660/)) | DKB app (decoupled), chipTAN. Every login and every download needs an approval | Unknown. DKB moves its securities business to Upvest from late 2026 |
| Consorsbank | Yes ([FAQ](https://www.consorsbank.de/web/Wissen/FAQ/kontokarten/HBCI-Schnittstelle-Konto-und-Zahlungsverkehrsprogramm)) | `https://brokerage-hbci.consorsbank.de/hbci` | Consorsbank app (push) since August 2025. A TAN at every login | Yes, holdings ([FAQ](https://www.consorsbank.de/web/Wissen/FAQ/kontokarten/HBCI-Schnittstelle-unterstuetzte-Funktionen)). Securities transactions not listed |
| flatex | Only for the clearing account ([Lexware](https://help.lexware.de/de-form/articles/661667-lexware-office-flatex-anbinden)) | `https://konto.biw-bank.de/hbci/` in hbci4java, which the project bank list corrects to `https://banking.flatexdegiro.com/hbci` for 10130800, 30330800, and 76030800 (#234, `BankData/corrections.properties`). Check with a real bank (#11) | Unknown | Unknown. flatex documents only a CSV export of depot transactions |
| HypoVereinsbank | Yes, after switching it on in online banking ([fino](https://kws.help.fino.digital/en/support/solutions/articles/80000616994-hypovereinsbank-unicredit)). No page of the bank says so (checked 2026-11-18) | `https://hbci-01.hypovereinsbank.de/bank/hbci` | photoTAN, appTAN, both for FinTS ([HVB](https://www.hypovereinsbank.de/hvb/services/online-banking/tan-verfahren)) | Unknown. Transactions start at the first FinTS download |
| Sparkasse | Yes ([fino](https://depotwechsel.help.fino.digital/en/support/solutions/articles/80000616998-sparkasse)) | One server per region, such as `https://banking-be3.s-fints-pt-be.de/fints30` | pushTAN, chipTAN | Unknown |

Every bank asks for a decoupled approval or a TAN at login, so the first FinTS test needs decoupled TAN handling from the start (`NEED_PT_DECOUPLED` in hbci4java).

## Trade Republic

Trade Republic has no FinTS and no official API. MoneyMoney reads it through its own built-in code, not through an extension ([MoneyMoney](https://moneymoney.app/banken/)).

- The open-source reference is [pytr](https://github.com/pytr-org/pytr) (MIT). It logs in like the web app: `POST /api/v2/auth/web/login` with phone number and PIN, approved in the app. Login v1 needs a token from a JavaScript bot challenge.
- Balances, the timeline, transactions, and positions come only over a WebSocket (`wss://api.traderepublic.com`), as subscriptions with full answers and deltas. There is no REST equivalent.
- The extension API of MoneyMoney has no WebSocket. So Trade Republic needs either a built-in provider in Swift (`URLSessionWebSocketTask`) or a WebSocket call in the extension API that goes beyond MoneyMoney's.
- pytr broke about every one to three months in 2026 and was fixed within days each time (issues #319, #335, #393, #413). A provider for Trade Republic needs the same upkeep.
- Fallback: import the PDF or CSV documents of Trade Republic.

## PayPal

- PayPal's REST Transaction Search needs a business account in production ([PayPal](https://developer.paypal.com/api/rest/reference/policiesandguidelines)).
- MoneyMoney uses the classic API (NVP, `TransactionSearch` and `GetBalance` at `api-3t.paypal.com/nvp`) with an API signature that the user creates for the own account ([MoneyMoney](https://moneymoney.app/banken/paypal/)). This is a plain HTTPS POST and fits the extension API.
- PayPal marks the classic credentials as deprecated. MoneyMoney writes that PayPal will offer no official interface for personal accounts.
- PSD2 access to PayPal is only for licensed providers. finAPI lists PayPal as an API connection.
- Fallback: the CSV download of the PayPal activity.

## First FinTS test, 11 November 2026

The product registration number arrived on 11 November 2026. The FinTSProbe of issue #11, a Swift probe on HBCI4Swift, ran against two banks the same day. The HBCI4Swift findings below are historical: ADR 0014 replaced HBCI4Swift, and issue #107 removed the Swift probe.

- **DKB** answered 9078 "FinTS-Produkt ist nicht registriert". The DK hands new numbers to the banks about once a week, and each bank takes days to weeks. The PIN is not checked before this answer.
- **Consorsbank** first answered 9010 "Ungültiger Signaturaufbau: Fehler im Segmentaufbau". HBCI4Swift sent the security profile `PIN:2` in the encryption head (HNVSK) and `PIN:1` in the signature head (HNSHK) for security function 999. Consorsbank checks that both match. Hibiscus had the same error with Consorsbank in 2019 ([forum](https://homebanking-hilfe.de/forum/topic.php?t=23128&page=7)). With `PIN:1` in both heads for 999, the dialog works. The fix is one line in `HBCISecurityMethodPinTan.swift`. It goes to the author as a pull request.
- With the fix, Consorsbank works with the decoupled Consorsbank app (security function 901). The login name is the account number followed by the three-digit Berechtigtennummer, usually `001` ([FAQ](https://www.consorsbank.de/web/Wissen/FAQ/kontokarten/HBCI-Schnittstelle-Konto-und-Zahlungsverkehrsprogramm)). The bank sent 3 accounts: 2 accounts with an IBAN, which allow AccountBalance, Statements, SepaInfo, SepaTransfer, and SepaInstantPayment, and a depot that allows only CustodyAccountBalance.
- The account information carries no BIC. HKKAZ from version 7 needs IBAN and BIC, and HBCI4Swift drops the order without an error when the BIC is missing. The probe fills it in with `--bic`. The connector of issue #13 has to take it from a bank directory by bank code. For BLZ 76030080 it is `CSDBDE71XXX`.
- Consorsbank offers MT940 only, not CAMT. 90 days arrived without a further approval: 8 and 22 transactions. Every row has a purpose, a booking text, and a value date. No row has the IBAN or BIC of the other party, an end-to-end ID, or a mandate. Rules for Consorsbank accounts can therefore match on name and purpose, not on IBAN. The currency is on the statement, not on the row.

### The same test with hbci4java

`Tools/FinTSProbeJava` ran the same test with hbci4j-core 4.1.17 ([ADR 0014](../decisions/0014-fints-through-hbci4java.md)).

- Login, synchronization, and the decoupled method 901 worked without changes to the library. hbci4java sends `PIN:1` in both security heads for 999.
- The account information again has no BIC. hbci4java has it in its bank directory.
- The depot allows HKWPD. 24 positions arrived, each with ISIN, WKN, name, price, quantity, and value.
- Balance and transactions failed with 9075 "Starke Authentifizierung erforderlich". The dialog initialization with HKTAN for HKIDN gets 3076, no SCA required. The bank parameters mark HKSAL, HKKAZ, and HKWPD with `needtan=N`, so hbci4java sends them without HKTAN, and Consorsbank rejects HKSAL and HKKAZ. Marked `needtan=J`, HKSAL and HKKAZ go with HKTAN, the bank answers 3076 again, and balance and transactions arrive: the same 8 and 22 rows, with the currency on every row. HKWPD with HKTAN fails with 9160 "Erforderliche Auftragsreferenz fehlt", so holdings stay without HKTAN. Reported as [hbci4j/hbci4java#155](https://github.com/hbci4j/hbci4java/issues/155).
- The booking dates differ by one day from the Swift probe. The Swift probe prints dates in UTC, which shows midnight in Germany as the day before. The connector keeps booking dates as calendar days without a time zone.

### Workarounds for bank quirks

| Bank | Quirk | Workaround in the helper | Upstream |
|---|---|---|---|
| Consorsbank, DAB BNP Paribas | HKSAL and HKKAZ need HKTAN although the bank parameters say `needtan=N`. HKWPD must stay without HKTAN | Send HKSAL, HKKAZ, and HKCAZ with HKTAN, and HKWPD without HKTAN, on every access to the server `brokerage-hbci.consorsbank.de`, which both Bankleitzahlen share (`tanRules` in `Tools/FinTSHelper/FinTSHelper.java`) | [hbci4j/hbci4java#155](https://github.com/hbci4j/hbci4java/issues/155) |
| Consorsbank | The account information carries no BIC | The BIC of the bank directory of hbci4java (`dialog` in `Tools/FinTSHelper/FinTSHelper.java`) | None |
| DKB | A credit card allows no statement (HKKAZ, HKCAZ), only the card statement DKKKU | Send only DKKKU for an account that allows it and no statement, and take the balance from its answer (`jobs` and `card` in `Tools/FinTSHelper/FinTSHelper.java`) | None |
| DKB (inferred from the error text of issue #654, until a real run confirms it) | The account data carry no IBAN, or it comes only with the SEPA account data (HKSPA) and without a BIC. hbci4java then cannot build HKSAL from version 7 on or HKCAZ, except from 4.1.19 on at a bank whose HISPAS allows the account number, and it drops an IBAN without a BIC after the first refresh | Keep the IBAN that the bank sent once, else use the IBAN of the app when it fits, else the versions with the account number (`keepIBANs`, `fits`, and `newJob` in `Tools/FinTSHelper/FinTSHelper.java`) | None yet |
| Banks with DKKKU | hbci4java 4.1.19 drops the field `finalized` of each card row, and a row that it cannot read, such as an original amount with three decimals, fails the whole dialog | `CardJob` leaves the answer DIKKU as raw data, and `cardRows` reads the rows from it: `finalized` N makes a row pending, and a row that does not read fails only the card | None yet |
| DKB, comdirect, Berliner Sparkasse (from [hbci4j/hbci4java#142](https://github.com/hbci4j/hbci4java/issues/142), [#132](https://github.com/hbci4j/hbci4java/issues/132), and [#150](https://github.com/hbci4j/hbci4java/issues/150), not tested here) | A balance without its date, a CAMT document, or a card statement that hbci4java cannot read. hbci4java then sends no further order of the refresh | The error stays at its order, and the dialog goes on (`UnreadableAnswer` in `Tools/FinTSHelper/UnreadableAnswer.java`). Orders that never went out go out once in a second dialog (`SecondDialog` in `Tools/FinTSHelper/SecondDialog.java`) | None for the end of the dialog |
| Banks with HKKKU, such as Postbank (from [hbci4j/hbci4java#165](https://github.com/hbci4j/hbci4java/issues/165), not tested here) | The merchant of a card row can hold free text such as an invoice number, and "billed" N does not mean that the row is pending | The name of a row is its first description, the purpose holds the merchant too, and every row is booked (`commonCardRow` in `Tools/FinTSHelper/FinTSHelper.java`) | None |

## Read the bank parameters without a login

The probe asks a bank for its parameters in an anonymous dialog (issue #650). It needs no login and no PIN, only the product ID, which the first line takes from the login Keychain without showing it. Start it yourself in a terminal, because the probe opens no connection without one (issue #668). You can send its output to a file with `> file`:

```sh
export FINTS_PRODUCT_ID="$(security find-generic-password -s 'Moneten FinTS product ID' -w)"
scripts/fints-probe-java.sh --anonymous --bank-code 12030000
```

It prints the name of the bank, the version of its parameters, the versions of each order that Moneten uses, and the TAN methods. The address comes from the bank directory. `--url https://...` takes its place, or stands alone when the directory knows the address. The probe says when the bank refuses the dialog, when it does not know the product ID (9078), and when nothing answers. A bank can refuse an anonymous dialog and still work with a login.

## Record a dialog

`--record DIR` writes the dialog as test data into a new file in `DIR`, without a login or with one:

```sh
scripts/fints-probe-java.sh --anonymous --bank-code 12030000 --record ~/fints-recordings
scripts/fints-probe-java.sh --bank-code 12030000 --url https://... --user <login name> --record ~/fints-recordings
```

With a login, the probe asks for the PIN in the terminal and sends the orders of a refresh of the app. `DIR` belongs to the folder from which you start the script. It must lie outside every git checkout, and the probe makes it before it asks for the PIN, so that only you can read it and the file. The probe keeps the raw messages in memory only. It replaces every value at a place that it does not know to be safe with a placeholder, such as names, accounts, purposes, amounts, days, the PIN, and the TAN.

These placeholders have one fixed length, so a recording does not tell the size of the value:

- the PIN and the TAN: 8 X,
- every amount, quantity, price, and rate: `1,00` or `1.00`,
- every value at a place that the probe does not know: 8 X, or 1 for a number.

What still shows is the shape of the dialog:

- the codes: the segments, the return codes, the bank parameters, the currencies, the marks of debit and credit, and the kind of a booking, such as `SALA` for a salary or `STDO` for a standing order,
- the number of accounts, transactions, and positions,
- the length of a name, a purpose, an ID, and an account number.

A recording enters the public repository only in this order:

1. The person who recorded it reads the complete file. A value other than X, 1, a code, or a bank parameter must not be there. Report one in issue #650, without the value. Every amount must be `1,00` or `1.00`, and in a segment `HNSHA`, the PIN and the TAN must be exactly 8 X each. A name, a purpose, an ID, and an account number keep their length, so a row of X tells how long the value is. The codes stay, so a recording tells that an account got a salary, but not how much. Record another account when that is too much.
2. That person agrees that the file becomes public.
3. The file goes to `Tools/FinTSProbeJava/Dialogs/<bank>.txt`. `scripts/fints-probe-java.sh --build-only` replays it through the FinTS helper, writes the lines that the helper reads into `<bank>.lines`, and fails once. Read these lines too, and commit both files. From then on, CI fails when the helper reads the dialog in another way.

`made-up.txt` in that folder is made up and no recording of a bank.

## Record the large banks

`scripts/record-banks.py` records the bank parameters of the large banks without a login, one bank after the other (issue #661). Only the owner runs it, once, in a terminal:

```sh
scripts/record-banks.py --list
export FINTS_PRODUCT_ID="$(security find-generic-password -s 'Moneten FinTS product ID' -w)"
scripts/record-banks.py ~/fints-bank-parameters
```

The first line contacts no bank. It prints each bank with its Bankleitzahl and its address, which come from the bank directory of the repository: one savings bank for each server of the savings banks, one cooperative bank for each of the two servers of Atruvia, apoBank, and the large direct and private banks.

The last line asks each bank once, in one anonymous dialog. The script refuses a folder inside a git checkout, never prints the product ID, and goes on after a bank that fails. At the end it prints a table: the bank group, recorded or failed, and the reason. The same line again asks only the banks that are still missing. To ask a bank again, remove its file. An old server of the savings banks (`hbci-pintan-...` or `banking.s-fints-pt-...`) may answer no more, and then its row stays failed.

The folder holds one file for each bank, such as `dkb.txt`. A bank that gave no parameters has its answer in the subfolder `failed`, which never goes into the repository. A later recording of the bank removes it. Each file has two requests and two answers. What stays readable is the versions and the limits of each order, the marks for a TAN, the CAMT formats, and the TAN methods with their numbers, technical names, and status limits. The product ID, the Bankleitzahl, the ID of the dialog, the name of the bank, and every text of the bank are X and 1. The name of the file tells the bank.

Before a file enters the repository, read it from its first to its last line:

1. In the segment `HKVVB` of the first request, the product ID is a row of X. In `HKIDN`, the Bankleitzahl is `11111111`, the customer is `9999999999`, the constant for a dialog without a login, and the ID of the system is `0`.
2. In `HIRMG`, `HIRMS`, `HIBPA`, and `HIPINS` of the answers, every text is a row of X. No name, address, or sentence of the bank is there.
3. No line holds a word other than a code, a format such as `camt.052.001.08`, or a TAN method such as `pushTAN 2.0`. Report one in issue #661, without the word.

Then copy the files to `Tools/FinTSProbeJava/Dialogs` and go on with step 3 of "Record a dialog".

### The risks in a recording

`scripts/fints-probe-java.sh --build-only`, which CI runs too, lets the helper build its orders with the parameters of each recording. It prints these risks and writes them as the last lines of `<bank>.lines`:

- An account without an IBAN gets no balance or no transactions: the bank offers HKSAL or HKKAZ only from version 7 on, or no HKKAZ at all, and forbids the national account number.
- The bank offers fewer than 90 days of transactions. The line names the accounts when it does not concern all of them.
- The balance or the transactions need a TAN.
- Cards work only through HKKKU.
- The app reads no CAMT version that the bank offers.
- A TAN method limits the status requests for an approval in the app.

A risk is information and does not fail the check. The check fails when a recording does not read, or when its lines differ from `<bank>.lines`, so a change of the helper or of a bank shows in the review. The parameters without a login can differ from the ones with a login, so the report finds many problems and not all. A recording does not name the server, so the report leaves out the rules of the helper for the server of Consorsbank.

## Test plan for the bank runs of issue #11

The recordings for the tests come from these runs: after a run, record the same access once with the probe ("Record a dialog" above).

Each run takes a few minutes and contacts only the bank under test. It uses a debug build with a throwaway data folder, so it never touches the real database. The debug log holds no names, IBANs, account numbers, purposes, PINs, or TANs (`scripts/check-debug-log.sh` checks that), so its status lines can go into the issue.

### Setup, once

1. Put the product registration number into the login Keychain, if it is not there: `security add-generic-password -s 'Moneten FinTS product ID' -a moneten -w` (it asks for the number).
2. Build: `scripts/build-app.sh debug`. The build bundles the FinTS helper and the product ID.
3. Quit every running Moneten, also one that runs from another folder, and check that none is left: `pgrep -x Moneten` must print nothing. A plain `open` brings a running instance to the front, and that instance keeps its own data folder, which can be the real one.
4. Start a separate instance with a throwaway folder, a throwaway keychain file, and the debug harness, without `MONETEN_FINTS_HELPER`, so the real helper runs. A harness run without `MONETEN_DATA_DIR` or `MONETEN_KEYCHAIN_PATH` exits with status 2 at launch. The keychain file takes the place of the login keychain for every Keychain item of the app. `security create-keychain` on a path changes neither the default keychain nor the search list, as in `scripts/check-debug-log.sh`. The binary started directly is always a new instance, and its stderr keeps the masked diagnostics of the FinTS helper in `$RUN/helper.log`. The run keeps its settings in `$RUN/data/Settings.plist`, so it does not change the settings of the installed Moneten. A harness run refreshes only the made-up bank, so that a check never reaches a real bank. `MONETEN_DEBUG_REAL_BANK=1` lets a refresh that you start in the window, and the automatic refresh, reach the real bank through FinTS, and `$RUN/debug/debug.log` then holds the line `harness real bank allowed`. With it, the harness takes only `create`, `sheet`, and `status`, so you unlock the database, log in, type each PIN and TAN, and start each refresh yourself. An unlock starts the automatic refresh of the accounts that are due, so the harness does not take `unlock`:

   ```sh
   RUN=$(mktemp -d); mkdir "$RUN/debug"
   KEYCHAIN="$RUN/bank-test.keychain-db"
   security create-keychain -p bank-test "$KEYCHAIN"
   security unlock-keychain -p bank-test "$KEYCHAIN"
   security set-keychain-settings "$KEYCHAIN"
   MONETEN_DATA_DIR="$RUN/data" MONETEN_DEBUG_DIR="$RUN/debug" MONETEN_KEYCHAIN_PATH="$KEYCHAIN" MONETEN_DEBUG_REAL_BANK=1 dist/Moneten.app/Contents/MacOS/Moneten 2>"$RUN/helper.log" &
   PID=$!
   ```

5. Make the command for the harness, as `scripts/check-debug-log.sh` does, and create the database with a password, so that the database needs no random key. Every Keychain item of the run goes into the keychain file of step 4, and the end of the runs removes it:

   ```sh
   cat > .build/notify.swift <<'EOF'
   import Foundation
   let a = CommandLine.arguments
   DistributedNotificationCenter.default().postNotificationName(Notification.Name("io.github.moneten.debug"), object: a[1],
   	userInfo: ["command": a[2], "argument": a.count > 3 ? a[3] : ""], deliverImmediately: true)
   EOF
   swiftc -o .build/notify .build/notify.swift
   send() { .build/notify "$RUN/debug" "$@"; }
   send create bank-test
   ```

6. Before any step with the bank, check that the instance with the throwaway folder answered: `ls "$RUN/data/Database/Moneten.sqlite"` shows the new database, and `send status` writes lines into `$RUN/debug/debug.log`. If either is missing, stop, run the commands of "End of the runs", and start again at step 3.

After each step, `send status` writes one line per account into `$RUN/debug/debug.log`: its kind, the error, whether it has a balance, the number of rows, and `historyStart`. The log holds no amounts, so read the balance and the rows in the window. Copy the lines of the run into issue #11.

### Run 1: a savings bank with pushTAN

1. "Add Account..." (or `send sheet newAccount`), search the savings bank by its Bankleitzahl, enter the login name and the PIN. Approve the login in the pushTAN app.
2. Expected: the dialog says "to allow the login", closes by itself after the approval, and the account list shows every account with its type. Record the types (giro, savings, credit card, portfolio) and whether a credit card is in the list.
3. Add all accounts. The first refresh asks for the full history. When the bank asks for a second approval "to allow the download of transactions", approve it once and note whether the list then starts more than 90 days ago (`historyStart`).
4. Open the context menu of the giro account in the sidebar, hold the Option key, and choose "Refresh Account (enforced)". This time click "Cancel" in the dialog for the download. Expected: no error on the account, the last 90 days, and the note "Older transactions may be missing." Record whether the bank asked for the approval at all.
5. Click "Refresh All Accounts" again within a few minutes. Expected: no dialog after the login, or only the login approval.
6. Decline one login approval in the pushTAN app. Expected: "The required authorization was not carried out." Record the code that `send status` shows.

### Run 2: a direct bank with an approval in its app (DKB or Consorsbank)

1. Add the login as in run 1, with the approval in the bank's app. At DKB, record whether 9078 "FinTS-Produkt ist nicht registriert" still comes.
2. At DKB, add a credit card if the bank lists one. Expected: the card shows a balance and transactions from the card statement, and a payment that is not final yet, such as a reservation, shows as pending. Record the line `FinTSHelper: card statement finalized ...` of `$RUN/helper.log`: it counts the values of `finalized` that the bank sent (N, J, or none) and the distinct references of the rows, without any data of a row. Refresh again after a pending row became final and record the line again. If the card fails, record its error.
3. At DKB, after a few days with new card payments, refresh the card again. Expected: each payment shows once, also when DKB moved its day or its texts since the last refresh. Record by how many days a booked card payment moved, if one did. If the card fails because the account data allow no job that the app knows, record the message, which names the card number, and the jobs of the line `FinTSHelper: account without jobs`. If the login reports no TAN method, record the code and the text of the bank.
4. At Consorsbank, refresh the giro account and the depot. Expected: balance, transactions, and the value of the depot, without 9075.

### Run 3: another TAN method (chipTAN, photoTAN, or smsTAN)

1. Add the login with a bank or a method that types a TAN: chipTAN optical (the flicker code), chipTAN QR, photoTAN, or smsTAN with a TAN medium.
2. Expected: the dialog shows the flicker code or the image, or asks for the TAN medium and then for the SMS code. Type a wrong TAN once. Expected: "The bank did not accept the entered TAN" with the code of the bank (9941 or another), and no second request.
3. Change the method inside the dialog, if the bank offers two. Expected: a new challenge with the new method.

### Run 4: ING (issue #235)

1. Add the ING login and refresh the giro account. Record whether the bank parameters allow CAMT (HKCAZ) and SEPA transfers (HKCCS), and how ING lists photoTAN and "Banking to go" among its TAN methods.
2. If ING sends MT942, record one pending row and its booked version: is the entry date of the `:61:` line the day on which ING books the row?
3. Only with an access that has not logged in on www.ing.de for 90 days: record the code and the text of the lock. Expected: 9942 "Bitte erneuern Sie ihre Authentifizierung. Einfach unter ING.de einloggen." and the hint of the app.
4. During the lock, refresh by hand two or three times and record after each one whether ING counts the login toward the block of the PIN, for example a warning of a block to come, or 3938 or 9930 at the next login. The automatic refresh pauses after 2 such refreshes in a row (`RefreshError.lockedLoginLimit`), and this step decides whether that limit can go. Stop at the first warning of a block, because a third failed login may block the PIN and the online banking.
5. Log in on www.ing.de with the QR log-in once, and with the user name and the password once. Record which one unlocks FinTS, and after how long.

### Run 5: HypoVereinsbank (issue #243)

1. Before the first login, record whether the FinTS access is switched on in the online banking. If it is not, log in once and record the code and the text of the bank, then switch it on and record where the online banking offers it.
2. Add the login with the 10-digit Direct Banking number and the PIN. Record whether the server takes that number as the login name, and any sentence the bank shows a new user, such as that only new transactions arrive.
3. Refresh the giro account. Record whether the bank parameters allow CAMT (HKCAZ), or whether the bank sends MT940 and MT942. If it sends MT942, record one pending row and its booked version: is the entry date of the `:61:` line the day on which the bank books the row?
4. Refresh a savings account in euros, such as "Sparkonto". If the bank sends CAMT, compare each entry with the website for the sign, the date, and the booking state, and record each entry that differs.

### End of the runs

Quit the instance and remove the keychain file as a plain file. Never use `security delete-keychain`, which edits the search list. Remove the folder of the run when its lines are in issue #11, because its database holds the data of the bank:

```sh
kill "$PID"; wait "$PID"
rm -f "$KEYCHAIN"
rm -rf "$RUN"
```

### What each run records

- The return codes that the bank sends for a declined approval, a wrong TAN, and a blocked access, when they occur. The app maps 9941, 9943, 9948, and 9951 (`HelperError` in `Sources/FinTS/HelperProtocol.swift`), and a code it does not know shows as the text of the bank.
- The code of a PIN change that the bank requires, if one comes. No source names it yet (task 1.23 of add-fints-banking).
- What a login without a TAN method for FinTS shows. The app means to show "There are no available TAN methods.", so record the text that shows.
- The account types of the login, and the error line of `send status` for each account that fails.
- If the bank sends MT942, one pending row and its booked version: the value date and the entry date of the `:61:` line of the pending row, and the day on which the bank booked it. A pending row takes the value date, except at ING, Commerzbank, and HypoVereinsbank, which take the entry date (#374).

## What follows

1. Issue #11 goes on with `Tools/FinTSProbeJava`: DKB once the product number reaches it, then a Sparkasse. Every test reads the bank parameters for securities holdings (HKWPD) and transactions (HKWDU).
2. Trade Republic is a built-in provider, not a MoneyMoney extension. It needs its own decision record before it is built.
3. PayPal is a candidate for the first real extension of issue #15, because it needs only HTTPS.
