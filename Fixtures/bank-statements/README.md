# Statements in the formats of German banks

Every file in this folder is made up. No file comes from a bank, and no file is a copy of an example of another project. Each file follows the public description of a format, so that the tests read the layout that customers of these banks get. The names, the amounts, and the references are invented. The account is the test IBAN DE02120300000000202051. The counterparties use the published example IBANs DE89370400440532013000, DE12500105170648489890, and DE75512108001245126199.

`Tests/ImportTests/BankStatementTests.swift` checks each transaction of each file. `Tests/StorageTests/BankStatementImportTests.swift` imports the files twice, with overlapping periods, and beside a refresh, and expects each transaction once. Each file has two equal payments of 9 November 2026, which must both stay.

All sources were read on 30 December 2026.

| Files | Format | Imitates | Source |
|---|---|---|---|
| `sparkasse-1.sta`, `sparkasse-2.sta` | MT940, UTF-8 | The export of a savings bank (Sparkasse) | 1 |
| `vr-bank-1.sta`, `vr-bank-2.sta` | MT940, ASCII | The export of a cooperative bank (Volksbank, Raiffeisenbank) | 2 |
| `aareal-bank.sta` | MT940, Windows-1252 | Aareal Bank | 3 |
| `aareal-bank.xml` | camt.053.001.02 | Aareal Bank, the same transactions as `aareal-bank.sta` and one more | 3 |
| `hypovereinsbank-1.xml`, `hypovereinsbank-2.xml` | camt.053.001.08 | HypoVereinsbank | 4 |

1. The parser for savings banks and its test documents in the open source project [jejik/mt940](https://github.com/sandermarechal/jejik-mt940). This is what the project observed, not a document of the savings banks.
2. The test document for Volksbanken and Raiffeisenbanken of the same project.
3. Aareal Bank, ["Aareal Account Datenformate"](https://aareal-bank.com/fileadmin/02_Kunden/06_Downloads_PDF/2024/Flyer_Aareal_Account_Datenformate.pdf), February 2021.
4. HypoVereinsbank, ["Reporting Formate Bank-Kunde"](https://www.hypovereinsbank.de/content/dam/hypovereinsbank/unternehmen/pdf/Downloadcenter/ZV-Reporting-DE.pdf), October 2026, sections 7.1.1 and 7.4.
5. For what the sources above leave open: Deutsche Kreditwirtschaft, [DFÜ agreement, annex 3](https://www.postbank.de/dam/postbank/pdf/firmenkunden/Postbank-DFUe-Spezifikationen-Anlage-3-20211121.pdf), in the copy of Postbank, sections 4.7, 5.1.4, and 5.1.5.

## What the files show

- **Savings bank.** Field 25 has the IBAN. Field 61 has the third letter of the currency after the mark (`DR`, `CR`, `RDR`), and field 86 breaks after 65 characters, also inside a word or a subfield code. The second file has a reversal.
- **Cooperative bank.** Field 61 has no booking date and no reference. Field 86 breaks only before a subfield, and the purpose repeats the IBAN, the BIC, and the end-to-end reference.
- **Aareal Bank.** The first purpose line of the MT940 file is ten digits. The CAMT file gives the status without a code, only a value date, an empty bank transaction code, and both parties of each entry.
- **HypoVereinsbank.** The entries have a deviating recipient, a batch without its payments, a direct debit with a creditor ID, and a return.

## What no source confirms

Do not take these details as facts about a bank:

- the transaction type codes `N058` and `N060`, and which type code goes with which business transaction code, in the savings bank files
- the debit entry of the cooperative bank, because the source shows only credits
- the character set Windows-1252 of `aareal-bank.sta`, and whether its real files have the empty lines that the document prints
- the mandate reference and the creditor ID in `aareal-bank.xml`, which follow source 5
- the return entry of HypoVereinsbank, which follows the example of source 5
- CAMT statements that cover several days
- the bank that keeps the account in the CAMT files: the name "Musterbank" is invented, but its BIC BYLADEM1001 is a real one, the BIC of the bank code 12030000 in the test IBAN
- the bank code 99999999 in the reversal of the savings bank, which is invented
