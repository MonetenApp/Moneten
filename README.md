# Moneten

Moneten is an open source banking app for the Mac. It fetches balances and transactions from German banks and other services and keeps them in an encrypted database on your Mac. The project runs no server, the app needs no account, and it sends no telemetry.

There is no release yet. The [roadmap](docs/roadmap.md) lists what each milestone adds.

## What the current build does

- It fetches balances, transactions, and securities positions over FinTS. It handles approval in a banking app such as pushTAN. It also shows chipTAN flicker codes and photoTAN or QR images, and it takes typed TANs, also by SMS. Tests with real banks so far used approval in a banking app ([issue #11](https://github.com/MonetenApp/Moneten/issues/11)).
- It fetches accounts of other services through Lua extensions. 94 of the 101 published MoneyMoney Web Banking extensions run against made-up responses ([extension coverage](docs/research/extension-coverage.md)).
- It refreshes accounts automatically and sends a notification about new transactions.
- It takes over accounts, categories, transactions, and securities positions from MoneyMoney, and it imports CSV, CAMT, and MT940 files.
- It categorizes transactions with rules, splits transactions, and shows them in a list with search and in charts.

It cannot send payments.

## How it talks to banks

- For FinTS, a helper process in the app bundle runs [hbci4java](https://github.com/hbci4j/hbci4java), the FinTS library of Hibiscus ([ADR 0014](docs/decisions/0014-fints-through-hbci4java.md)).
- An extension is a Lua script for one service, such as a broker or a credit card portal. Each one runs in its own sandboxed process and has no payment functions. Reviewed extensions install from the signed catalog in [moneten-extensions](https://github.com/MonetenApp/moneten-extensions). An extension installed from a file runs after a warning and stays marked "Unverified".

[Architecture](docs/architecture.md) describes the modules, and [decisions](docs/decisions/) records why the project is built this way.

## How your data is protected

- SQLCipher encrypts the database with a key from your database password. Until you set one, a random key in the Keychain protects it.
- If you save the password in the Keychain, the app unlocks at launch, with Touch ID, or with an Apple Watch.
- With a password, the app locks after 10 minutes without activity. You can change the time, turn the lock off, or let it lock when the main window closes.
- The app saves a PIN only if you turn that on for a bank access, and only after the bank accepted it. It never stores a TAN.

[ADR 0009](docs/decisions/0009-database-password-as-in-moneymoney.md) has the details.

## Back up your data

All data lives in one data folder with the subfolders "Database", "Extensions", and "Statements". "Show Database in Finder..." in the Help menu opens it. A backup of your Mac, such as Time Machine, covers it.

"Backup Database..." in the Tools menu copies only the database while the app runs, without statements and extensions. A copy opens on any Mac with the database password that was valid when you made it. Without a database password, the key stays in the Keychain of this Mac, so a copy of the database or of the data folder opens only on the same Mac and user account.

## Build and run

You need macOS 15 or newer, Xcode 16.3 or newer, [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`), and a JDK 17 or later for the FinTS helper (`brew install openjdk@21`). The build reads the FinTS product ID from the login Keychain item "Moneten FinTS product ID". Without it, the app builds, but FinTS refuses to connect.

```sh
scripts/test.sh                     # run the tests of the libraries
scripts/generate-project.sh         # write App/Moneten.xcodeproj, then open it in Xcode
scripts/build-app.sh                # build dist/Moneten.app; add "debug" for a debug build
scripts/build-app.sh developer-id   # sign it with the Developer ID certificate, see docs/releasing.md
scripts/build-app.sh compile        # only compile and link the app in Release, as CI does
open dist/Moneten.app
scripts/check.sh                    # run the checks before a pull request; needs OpenSpec and Periphery
```

To sign with your team, create `App/Local.xcconfig` as `App/Signing.xcconfig` describes. Without a team, each build gets a new signature, and the Keychain refuses each new build the entries of the older one. Set a database password if you rebuild often ([ADR 0011](docs/decisions/0011-app-target-in-an-xcode-project.md)).

The app keeps its data in `~/Library/Application Support/Moneten`. To use another folder, build with `scripts/build-app.sh debug`, quit Moneten, and run `open -n --env MONETEN_DATA_DIR=/path/to/folder dist/Moneten.app`. Without `-n`, `open` brings a running instance to the front with its own data folder. A release build ignores the variable.

## How the project is planned

The project uses [OpenSpec](https://github.com/Fission-AI/OpenSpec). [openspec/changes](openspec/changes/) holds the proposal and specs of each planned change. [openspec/specs](openspec/specs/) holds the specs of archived changes. [MoneyMoney analysis](docs/research/moneymoney-analysis.md) records the behavior that the specs start from.

## Contribute

[CONTRIBUTING.md](CONTRIBUTING.md) explains how to work on a change. To report a security problem, follow [SECURITY.md](SECURITY.md) and do not open a public issue.

## License

Moneten is licensed under the [GNU General Public License v3.0 or later](LICENSE). Extensions in the catalog use a GPL-compatible license such as MIT ([ADR 0020](docs/decisions/0020-keep-gpl-3-after-hbci4java.md)).

Moneten is not affiliated with MoneyMoney, MRH applications GmbH, Banking4, or Subsembly GmbH.
