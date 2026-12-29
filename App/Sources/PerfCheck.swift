#if DEBUG || PERF_HARNESS
import AppKit
import Domain
import ExtensionCatalog
import FinTS
import Foundation
import Storage
import SwiftUI
import Synchronization

/// The UI performance check of `scripts/perf-check.sh`. Each scenario drives the real app on
/// 50,000 transactions in 10 accounts and measures the longest main-thread stall, from the start of
/// `run` until the main thread is idle again, so it includes the SwiftUI and AppKit work that a
/// change of the model starts. A stall over the budget of the spec is "slow" and reported. A stall
/// over `hangLimit`, a view that never settles, or a table that misses rows is "fail".
@MainActor
struct PerfScenario {
	let name: StaticString
	let budget: Duration
	/// Brings the app into the state the scenario starts from. It is not measured.
	var setUp: @MainActor (PerfContext) async -> Void = { _ in }
	let run: @MainActor (PerfContext) async -> Void

	static let transactions = 50_000
	static let accounts = 10
	/// "The app SHALL show the first rows of a view within half a second", add-main-window.
	static let halfSecond = Duration.milliseconds(500)
	/// Fails the check. The table bug of build 36 blocked the main thread for minutes. On the macOS
	/// runners of CI, group-by-account took 4 to 5.5 seconds before issue #519, so the limit leaves room
	/// above the slow scenarios and still catches a hang. Issue #51 brings the scenarios under the budget.
	static let hangLimit = Duration.seconds(10)

	static let all: [PerfScenario] = [
		PerfScenario(name: "open-account-with-new-rows", budget: halfSecond,
			setUp: { await $0.select("Bulk") },
			run: { await $0.select("Account 1") }),
		PerfScenario(name: "group-from-scrolled-account", budget: halfSecond,
			setUp: { await $0.select("Account 2"); await $0.scroll { $0 / 2 } },
			run: { await $0.select("Bulk") }),
		// Each row used to parse its counterparty IBAN to read it also in groups of four. Ten of the 500 counterparties of
		// `DemoData.bulk` hold "0001 0000 1" in groups. The next scenario sets a search of its own.
		PerfScenario(name: "search-remote-account-regex", budget: halfSecond,
			run: { c in
				c.model.filter.searchText = "remote_account:/0001 0000 1/"
				await c.settle()
				if c.model.visibleTransactions.isEmpty { c.fail("the search finds no counterparty IBAN in groups of four") }
			}),
		PerfScenario(name: "clear-search-while-scrolled", budget: halfSecond,
			setUp: { c in
				c.model.filter.searchText = "Tankstelle"
				await c.settle()
				await c.scroll { $0 - 1 }
			},
			run: { $0.model.filter.searchText = "" }),
		// The lines of the active filters below the last row (#475). "Unchecked" keeps all 50,000 rows of "Bulk".
		// The first scenario draws the table with the lines, the second scrolls to the lines at the end of the list.
		PerfScenario(name: "filter-hint-first-draw", budget: halfSecond,
			setUp: { c in
				await c.select("Account 1")
				c.model.filter.status = .unchecked
				await c.settle()
			},
			run: { c in
				await c.select("Bulk")
				if c.model.visibleTransactions.count != PerfScenario.transactions { c.fail("the filter hid rows of Bulk", ("visible", .count(c.model.visibleTransactions.count))) }
				if c.harness.filterHintsShown() != false { c.fail("the lines of the filters are in view before the end of the list", c.harness.filterHintsValues()) }
				if !c.harness.filterHintsRoomBounded() { c.fail("the room of the lines grew past their height", c.harness.filterHintsValues()) }
			}),
		PerfScenario(name: "filter-hint-scroll-to-end", budget: halfSecond,
			run: { c in
				await c.harness.scrollTablesToEnd()
				await c.settle()
				if c.harness.filterHintsShown() != true { c.fail("the lines of the filters are not in view at the end of the list", c.harness.filterHintsValues()) }
				if !c.harness.filterHintsRoomBounded() { c.fail("the room of the lines grew past their height", c.harness.filterHintsValues()) }
				// The room must not grow from one layout to the next (CI round 2 of #501, where it reached a million points).
				let bottoms = await c.harness.relayoutTables(5)
				if Set(bottoms).count > 1 || !c.harness.filterHintsRoomBounded() {
					c.fail("the room of the lines changed over five layouts", [("bottoms", .list(bottoms.map { .count($0) }))] + c.harness.filterHintsValues())
				}
				// SwiftUI writes the insets of the table again when the selection changes, which took the room of the lines.
				c.model.selectedTransactions = Set(c.model.visibleTransactions.suffix(1).map(\.id))
				await c.settle()
				await c.harness.scrollTablesToEnd()
				await c.settle()
				if c.harness.filterHintsShown() != true { c.fail("the lines of the filters are not in view at the end of the list after a selection", c.harness.filterHintsValues()) }
				if !c.harness.filterHintsRoomBounded() { c.fail("the room of the lines grew past their height", c.harness.filterHintsValues()) }
				c.model.selectedTransactions = []
				// The smallest main window, which a runner with a small screen comes close to. The window gets its frame back.
				if let window = c.harness.mainWindow {
					let frame = window.frame
					window.setContentSize(NSSize(width: 900, height: 560))
					await c.settle()
					await c.harness.scrollTablesToEnd()
					await c.settle()
					if c.harness.filterHintsShown() != true { c.fail("the lines of the filters are not in view at the end of the list in a small window", c.harness.filterHintsValues()) }
					if !c.harness.filterHintsRoomBounded() { c.fail("the room of the lines grew past their height", c.harness.filterHintsValues()) }
					window.setFrame(frame, display: true)
				} else {
					c.fail("no main window")
				}
			}),
		// The two scenarios before it leave the status filter on.
		PerfScenario(name: "large-category", budget: halfSecond,
			setUp: { c in
				c.model.filter.status = .all
				await c.settle()
			},
			run: { await $0.select("Uncategorized") }),
		// "Go to" from the first row of "Account 1" to its category "Uncategorized", which holds all 50,000 rows, with the last
		// row selected. The table must select that row and scroll to it. The scroller looked for the table by its class and
		// skipped every outline view, which a SwiftUI table is on macOS 26, so a long view stayed at its top (issue #632).
		PerfScenario(name: "go-to-row-far-down", budget: halfSecond,
			setUp: { await $0.select("Account 1") },
			run: { await goToRowFarDown($0) }),
		// The header compares the bank balance with the booked rows on each drawing, over all rows of the ledger.
		PerfScenario(name: "open-account-with-calibration-proposal", budget: halfSecond,
			setUp: { c in
				guard var account = c.model.ledger.accounts.first(where: { $0.name == "Account 3" }) else { return }
				account.source = .bank
				account.initialBalanceIsSet = true
				account.bankBalanceMinor = c.model.ledger.computedBalance(of: account, through: .today()).minorUnits + 5_000
				account.bankBalanceDate = Date()
				c.model.save(account: account)
				await c.select("Bulk")
			},
			run: { c in
				await c.select("Account 3")
				if c.model.selectedAccount.flatMap(c.model.proposedCalibration) == nil { c.fail("the header proposes no calibration") }
			}),
		// A change of a category draws every row of the sidebar again, and each row used to filter all transactions
		// for its own amount.
		PerfScenario(name: "change-sidebar-amount", budget: halfSecond,
			run: { c in
				guard var category = c.model.ledger.categories.first(where: { $0.name == "Uncategorized" }) else { return c.fail("no category Uncategorized") }
				category.sidebarAmount = .currentMonth
				c.model.save(category: category)
			}),
		PerfScenario(name: "split-row-in-open-view", budget: halfSecond,
			setUp: { c in
				await c.select("Bulk")
				guard var row = c.model.visibleTransactions.first else { return c.fail("no split row") }
				row.amountMinor = -8000
				c.model.save(transaction: row, adding: false)
				c.model.selectedTransactions = [row.id]
				await c.settle()
				await c.checkStaleSplitWrites(row)
			},
			run: { c in
				guard c.model.ledger.transactions.count == 50000,
					let row = c.model.visibleTransactions.first, row.amountMinor == -8000,
					let account = c.model.ledger.account(row.accountID),
					let table = c.harness.transactionTables().first, table.numberOfRows == 50000 else {
					return c.fail("the split did not start in a drawn view of 50000 rows")
				}
				let balance = c.model.ledger.computedBalance(of: account)
				guard await c.model.split(row: row.id, off: [Money(minorUnits: -2500, currency: row.currency)]) == .done else {
					return c.fail("split failed")
				}
				await c.settle()
				let parts = c.model.ledger.parts(of: row.id)
				if parts.map(\.amountMinor) != [-2500, -5500] || c.model.visibleTransactions.count != 50001
					|| c.model.selectedTransactions != Set(parts.map(\.id)) || c.model.ledger.row(row.id) != nil
					|| c.model.ledger.computedBalance(of: account) != balance {
					c.fail("split rows, selection, or balance differ")
				}
				if c.harness.transactionTables().first === table { c.fail("split removed a shown row in place") }
				if c.harness.transactionTables().first?.selectedRowIndexes.count != 2 { c.fail("split parts were not selected in the table") }
			}),
		// Last, because it adds rows: "Uncategorized" above holds exactly the 50,000.
		PerfScenario(name: "import-into-open-view", budget: halfSecond,
			setUp: { await $0.select("Bulk"); await $0.scroll { $0 / 2 } },
			run: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 3" }) else { return }
				let today = Day.today()
				let rows = (0..<2_000).map { i in
					Transaction(accountID: account.id, bookingDate: today.adding(days: -(i % 400)), amountMinor: -Int64(1_000 + i), name: "Online Shop", purpose: "Order \(i)")
				}
				await c.model.replacingTable {
					// SwiftUI has replaced the table with the placeholder before the rows change (issue #151). AppKit
					// can remove the old table view a moment later (2 of 48 swaps measured), so this is a note only.
					if !c.harness.transactionTables().isEmpty { c.harness.log("perf import-into-open-view note: the old table view was still in the window") }
					_ = try? c.model.merge(.file(rows), into: account.id)
				}
			}),
		// A first refresh fetches the whole history into the open view. A refresh changes the rows of the
		// table in place (issue #135), so the table must stay the same object.
		PerfScenario(name: "refresh-into-open-view", budget: halfSecond,
			setUp: { await $0.select("Bulk"); await $0.scroll { $0 / 2 } },
			run: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 4" }) else { return }
				// A strong reference, so that a new table cannot get the address of this one.
				let table = c.harness.transactionTables().first
				let today = Day.today()
				let rows = (0..<2_000).map { i in
					Transaction(accountID: account.id, bookingDate: today.adding(days: -(i % 400)), amountMinor: -Int64(1_000 + i), name: "Card Payment", purpose: "Refresh \(i)")
				}
				let result = RefreshResult(balance: nil, transactions: FetchedTransactions(rows: rows, from: today.adding(days: -400)))
				try? c.model.merge(.refresh(result), into: account.id)
				await c.settle()
				if c.harness.transactionTables().first.map(ObjectIdentifier.init) != table.map(ObjectIdentifier.init) {
					c.fail("the refresh replaced the transaction table")
				}
			}),
		// A refresh that drops pending rows of the open table starts the table over. Removing shown rows in
		// place stopped the app in AttributeGraph (issue #135).
		PerfScenario(name: "refresh-drops-shown-pending", budget: halfSecond,
			setUp: { c in
				await c.select("Account 1")
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 1" }) else { return }
				let pending = (0..<20).map { i in
					Transaction(accountID: account.id, bookingDate: Day.today().adding(days: -1), amountMinor: -Int64(500 + i), name: "Card Payment", purpose: "Pending \(i)", isPending: true)
				}
				await c.model.replacingTable { _ = try? c.model.merge(.file(pending), into: account.id) }
				await c.settle()
			},
			run: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 1" }) else { return }
				let table = c.harness.transactionTables().first
				let result = RefreshResult(balance: nil, transactions: FetchedTransactions(rows: [], from: Day.today().adding(days: -2)))
				try? await c.model.sync.deliver(account.id, result)
				await c.settle()
				if c.model.ledger.transactions(ofAccount: account.id).contains(where: \.isPending) { c.fail("the refresh dropped no pending row") }
				if c.harness.transactionTables().first.map(ObjectIdentifier.init) == table.map(ObjectIdentifier.init) {
					c.fail("the refresh removed shown rows in place")
				}
			}),
		PerfScenario(name: "refresh-undoes-shown-split", budget: halfSecond,
			setUp: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 1" }) else { return c.fail("no account for split") }
				let original = Transaction(accountID: account.id, bookingDate: .today(), amountMinor: -8000,
					name: "Split refresh", sourceID: "TX-1")
				do {
					try await c.model.sync.deliver(account.id, RefreshResult(balance: nil, transactions: FetchedTransactions(rows: [original], from: .today())))
				} catch { return c.fail("split setup refresh failed") }
				let parts = [-2500, -5500].enumerated().map { SplitPart(transactionID: original.id, position: $0.offset, amountMinor: Int64($0.element)) }
				guard await c.model.replaceParts(of: original.id, with: parts) else { return c.fail("split setup failed") }
				c.model.filter.searchText = "Split refresh"
				await c.select("Account 1")
				c.model.selectedTransactions = Set(parts.map(\.id))
				await c.settle()
			},
			run: { c in
				let rows = c.model.visibleTransactions
				guard rows.map(\.amountMinor) == [-2500, -5500], !rows.contains(where: \.isPending),
					let part = rows.first.flatMap({ c.model.ledger.part($0.id) }),
					let original = c.model.ledger.transaction(part.transactionID),
					let table = c.harness.transactionTables().first, table.numberOfRows == 2,
					c.model.visibleSelection == Set(rows.map(\.id)) else { return c.fail("split parts were not drawn and selected") }
				var corrected = original; corrected.amountMinor = -8500
				do {
					try await c.model.sync.deliver(original.accountID, RefreshResult(balance: nil,
						transactions: FetchedTransactions(rows: [corrected], from: .today())))
				} catch { return c.fail("split correction refresh failed") }
				await c.settle()
				if c.harness.transactionTables().first === table { c.fail("the correction removed shown parts in place") }
				let shown = c.model.visibleTransactions
				if shown.map(\.id) != [original.id] || shown.first?.amountMinor != -8500 || shown.first?.review != .splitUndone {
					c.fail("the correction did not show the reviewed original")
				}
				if rows.contains(where: { c.model.ledger.row($0.id) != nil }) || !c.model.ledger.parts(of: original.id).isEmpty {
					c.fail("the correction kept old parts")
				}
				c.model.filter.searchText = ""
			}),
		// An import replaces the table while a refresh of another account of the open group lands in the same
		// pass. The refresh changes the rows in place only after the placeholder is drawn (issue #151).
		PerfScenario(name: "import-meets-refresh", budget: halfSecond,
			setUp: { await $0.select("Bulk") },
			run: { c in
				guard let imported = c.model.ledger.accounts.first(where: { $0.name == "Account 5" }),
					let refreshed = c.model.ledger.accounts.first(where: { $0.name == "Account 6" }) else { return }
				let today = Day.today()
				let imports = (0..<500).map { i in
					Transaction(accountID: imported.id, bookingDate: today.adding(days: -(i % 100)), amountMinor: -Int64(1_100 + i), name: "Online Shop", purpose: "Meets \(i)")
				}
				// Both tasks run in the same pass of the main queue: the swap raises its hold, then the refresh lands.
				let swap = Task { await c.model.replacingTable { _ = try? c.model.merge(.file(imports), into: imported.id) } }
				let refresh = Task {
					let rows = (0..<200).map { i in
						Transaction(accountID: refreshed.id, bookingDate: today, amountMinor: -Int64(900 + i), name: "Card Payment", purpose: "Meets \(i)")
					}
					try? await c.model.sync.deliver(refreshed.id, RefreshResult(balance: nil, transactions: FetchedTransactions(rows: rows, from: today)))
					// Without a wait the merge ran in this pass, while the old table was still on screen.
					if c.model.tableHolds > 0, !c.harness.transactionTables().isEmpty { c.fail("the refresh changed the rows of a table that its placeholder replaces") }
				}
				await swap.value
				await refresh.value
			}),
		// A click on another view, or a new filter, right after a refresh reaches the table only after SwiftUI
		// drew the new rows, so that the table never goes in the drawing that changes its rows (issue #151).
		PerfScenario(name: "view-change-after-refresh", budget: halfSecond,
			setUp: { await $0.select("Account 2") },
			run: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 2" }),
					let group = c.model.ledger.groups.first(where: { $0.name == "Bulk" }) else { return }
				let today = Day.today()
				@MainActor func refresh(_ tag: String) {
					let rows = (0..<50).map { i in
						Transaction(accountID: account.id, bookingDate: today, amountMinor: -Int64(700 + i), name: "Card Payment", purpose: "\(tag) \(i)")
					}
					_ = try? c.model.merge(.refresh(RefreshResult(balance: nil, transactions: FetchedTransactions(rows: rows, from: today))), into: account.id)
				}
				refresh("Search")
				c.model.filter.searchText = "Card"
				if c.model.tableKey.filter.searchText == "Card" { c.fail("the search changed the table in the drawing of the new rows") }
				await c.settle()
				if c.model.tableKey.filter.searchText != "Card" { c.fail("the table did not follow the search") }
				c.model.filter.searchText = ""
				await c.settle()
				refresh("Click")
				c.harness.select("Bulk")
				if c.model.tableKey.selection == .group(group.id) { c.fail("the view changed in the drawing of the new rows") }
				await c.settle()
				if c.model.tableKey.selection != .group(group.id) { c.fail("the table did not follow the click") }
			}),
		// A refresh that drops a shown position of a portfolio starts the table of positions over, as a
		// refresh that drops shown pending rows does (issue #151).
		PerfScenario(name: "refresh-drops-shown-position", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Depot" }) else { return }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.positions(depot.id, 3)))
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Depot" }) else { return }
				let table = c.harness.holdingsTables().first
				if table == nil { c.fail("the portfolio shows no table of positions") }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.positions(depot.id, 2)))
				await c.settle()
				if c.model.ledger.holdings(of: [depot.id]).count != 2 { c.fail("the refresh did not drop the sold position") }
				if c.harness.holdingsTables().first.map(ObjectIdentifier.init) == table.map(ObjectIdentifier.init) {
					c.fail("the refresh removed a shown position in place")
				}
			}),
		// A click on a line of the header sorts 500 positions, and the next click reverses the order. Each new order starts
		// the table over: in place, SwiftUI moved every row and the reversal took 2.4 seconds (refine-portfolio-view, #610).
		PerfScenario(name: "sort-many-positions", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Sort Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Sort Depot" }) else { return }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.positions(depot.id, 500)))
				await c.select("Perf Sort Depot")
			},
			run: { c in
				let table = c.harness.holdingsTables().first
				if table?.numberOfRows != 500 { c.fail("the portfolio does not show its 500 positions") }
				await c.model.sortPositions(by: .value)
				await c.settle()
				await c.model.sortPositions(by: .value)
				await c.settle()
				if c.model.portfolioSort != PortfolioSort(key: .value, isAscending: false) { c.fail("the second click did not reverse the order") }
				let sorted = c.harness.holdingsTables().first
				if sorted.map(ObjectIdentifier.init) == table.map(ObjectIdentifier.init) { c.fail("a new order moved the rows in place") }
				if sorted?.numberOfRows != 500 { c.fail("the sorted table misses positions") }
				await c.model.sortPositions(by: nil)
				await c.settle()
			}),
		// A refresh with new quotes of 500 positions sorted by "Last quote" changes their order without removing a row. It
		// starts the table over, as a new order of the header does, because SwiftUI would move every row in place.
		PerfScenario(name: "refresh-reorders-sorted-positions", budget: halfSecond,
			setUp: { c in
				await c.select("Perf Sort Depot")
				await c.model.sortPositions(by: .lastQuote)
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Sort Depot" }) else { return c.fail("the portfolio is missing") }
				let table = c.harness.holdingsTables().first
				if table?.numberOfRows != 500 { c.fail("the portfolio does not show its 500 positions") }
				// The quotes in the reverse order of the delivery before.
				let reversed = PerfScenario.positions(depot.id, 500).enumerated().map { i, h in
					var h = h
					h.quote = Quote(amount: Decimal(1_000 - i), currency: "EUR", day: Day.today())
					return h
				}
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: reversed))
				await c.settle()
				let sorted = c.harness.holdingsTables().first
				if sorted.map(ObjectIdentifier.init) == table.map(ObjectIdentifier.init) { c.fail("the refresh moved the sorted rows in place") }
				if sorted?.numberOfRows != 500 { c.fail("the refreshed table misses positions") }
				await c.model.sortPositions(by: nil)
				await c.settle()
			}),
		// A refresh of 500 positions in the filter "Profit/Loss" at "Gains" whose new quotes turn half of them into losses
		// starts the table over, as a refresh that drops shown positions does (#135, #151), and the filter keeps the rest.
		PerfScenario(name: "refresh-turns-gains-into-losses", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Gain Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Gain Depot" }) else { return }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.bought(depot.id, 500, losses: 0)))
				await c.select("Perf Gain Depot")
				c.model.filter.gain = .gains
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Gain Depot" }) else { return c.fail("the portfolio is missing") }
				let table = c.harness.holdingsTables().first
				if table?.numberOfRows != 500 { c.fail("the filter Gains does not show the 500 positions in profit") }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.bought(depot.id, 500, losses: 250)))
				await c.settle()
				let refreshed = c.harness.holdingsTables().first
				if refreshed.map(ObjectIdentifier.init) == table.map(ObjectIdentifier.init) { c.fail("the refresh removed shown positions in place") }
				if refreshed?.numberOfRows != 250 { c.fail("the filter Gains does not show the 250 positions still in profit") }
				c.model.filter.gain = .all
				await c.settle()
			}),
		// A choice in the submenu "Asset Class" that takes a shown position out of the filter "Asset class" starts the table
		// of positions over, as a refresh that drops a shown position does (issue #135).
		PerfScenario(name: "asset-class-leaves-filter", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Class Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Class Depot" }) else { return }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.positions(depot.id, 3)))
				await c.select("Perf Class Depot")
				c.model.filter.assetClass = .others
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Class Depot" }),
					let moved = c.model.ledger.holdings(of: [depot.id]).first else { return c.fail("the portfolio has no position") }
				let table = c.harness.holdingsTables().first
				if table == nil { c.fail("the portfolio shows no table of positions") }
				c.model.setAssetClass(.stocks, of: [moved.id])
				await c.settle()
				if c.model.ledger.holdings(of: [depot.id]).first(where: { $0.id == moved.id })?.assetClass != .stocks { c.fail("the choice did not reach the ledger") }
				if c.harness.holdingsTables().first.map(ObjectIdentifier.init) == table.map(ObjectIdentifier.init) {
					c.fail("the choice removed a shown position in place")
				}
				c.model.filter.assetClass = nil
				c.model.setAssetClass(nil, of: [moved.id])
				await c.settle()
			}),
		// "Group by asset class" for 500 positions of eight classes starts the table over with a heading above the first position
		// of each class, and a drop on a heading that moves a position into another section starts it over again: in place,
		// SwiftUI would move the rows (refine-portfolio-view, #613).
		PerfScenario(name: "group-many-positions", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Group Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Group Depot" }) else { return }
				let classes = AssetClass.allCases
				let holdings = PerfScenario.bought(depot.id, 500, losses: 100).enumerated().map { i, h in
					var h = h
					h.sourceAssetClass = classes[i % classes.count]
					return h
				}
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: holdings))
				await c.select("Perf Group Depot")
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Group Depot" }) else { return c.fail("the portfolio is missing") }
				let flat = c.harness.holdingsTables().first
				c.model.filter.groupsByAssetClass = true
				await c.settle()
				let grouped = c.harness.holdingsTables().first
				if grouped.map(ObjectIdentifier.init) == flat.map(ObjectIdentifier.init) { c.fail("the grouping changed the rows in place") }
				if grouped?.numberOfRows != 500 { c.fail("the grouped list does not show the 500 positions") }
				guard let moved = c.model.ledger.holdings(of: [depot.id]).first(where: { $0.assetClass == .stocks }) else { return c.fail("no stock position") }
				c.model.drop(positions: [moved.id], on: .bonds)
				await c.settle()
				if c.model.ledger.holdings(of: [depot.id]).first(where: { $0.id == moved.id })?.assetClass != .bonds { c.fail("the drop did not reach the ledger") }
				if c.harness.holdingsTables().first.map(ObjectIdentifier.init) == grouped.map(ObjectIdentifier.init) { c.fail("the drop moved a row in place") }
				c.model.setAssetClass(nil, of: [moved.id])
				c.model.filter.groupsByAssetClass = false
				await c.settle()
			}),
		// 500 positions with a comment each: the first draw of their rows, each with the speech bubble and the comment as its
		// tooltip, a scroll through all of them, a click that opens the long comment of the first, and a narrower and a wider
		// window with the open row, which measures the comment again at each width (#619, #620).
		PerfScenario(name: "comments-on-many-positions", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Comment Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Comment Depot" }) else { return }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.bought(depot.id, 500, losses: 100)))
				// A refresh drops a comment of the source, so each comment goes in as the sheet stores it, while another view shows.
				for (i, h) in c.model.ledger.holdings(of: [depot.id]).sorted(by: Holding.isOrdered).enumerated() {
					c.model.setComment(i == 0 ? PerfScenario.longComment : "Sparplan \(i), 50 € am 1.", ofPosition: h.id)
				}
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Comment Depot" }),
					let first = c.model.ledger.holdings(of: [depot.id]).sorted(by: Holding.isOrdered).first else { return c.fail("the portfolio is missing") }
				if first.comment != PerfScenario.longComment { c.fail("the long comment did not reach the ledger") }
				await c.select("Perf Comment Depot")
				guard let table = c.harness.holdingsTables().first, let window = table.window else { return c.fail("the portfolio shows no table of positions") }
				if table.numberOfRows != 500 { c.fail("the portfolio does not show its 500 positions", ("rows", .count(table.numberOfRows))) }
				table.scrollRowToVisible(table.numberOfRows - 1)
				await c.settle()
				table.scrollRowToVisible(0)
				await c.settle()
				let closed = table.rect(ofRow: 0).height
				c.model.clickPosition(first.id, in: c.model.tableKey)
				await c.settle()
				let opened = table.rect(ofRow: 0).height
				if opened <= closed { c.fail("the open position does not show its comment", ("closed", .count(Int(closed))), ("open", .count(Int(opened)))) }
				// The smallest main window, which wraps the comment into more lines, and the frame from before, which gives them back.
				let frame = window.frame
				window.setContentSize(NSSize(width: 900, height: 560))
				await c.settle()
				let narrow = table.rect(ofRow: 0).height
				if narrow <= opened { c.fail("the narrow window did not measure the comment again", ("open", .count(Int(opened))), ("narrow", .count(Int(narrow)))) }
				window.setFrame(frame, display: true)
				await c.settle()
				let wide = table.rect(ofRow: 0).height
				if wide != opened { c.fail("the wide window did not give the lines back", ("open", .count(Int(opened))), ("wide", .count(Int(wide)))) }
				if c.harness.holdingsTables().first.map(ObjectIdentifier.init) != ObjectIdentifier(table) { c.fail("the comment started the table over") }
				c.model.clickPosition(first.id, in: c.model.tableKey)
				await c.settle()
			}),
		// A refresh in which the bank sends another class for a shown position, while the filter "Asset class" is on, starts
		// the table of positions over. When the class of the filter loses its last position, the filter goes back to "Show
		// All" with the same new table.
		PerfScenario(name: "refresh-moves-position-out-of-filter", budget: halfSecond,
			setUp: { c in
				await c.model.addOfflineAccount(name: "Perf Refresh Depot", kind: .portfolio, currency: "EUR", groupID: nil)
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Refresh Depot" }) else { return }
				try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: PerfScenario.positions(depot.id, 3)))
				await c.select("Perf Refresh Depot")
				c.model.filter.assetClass = .others
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Refresh Depot" }) else { return c.fail("the portfolio is missing") }
				@MainActor func refresh(etfs: Int) async {
					let positions = PerfScenario.positions(depot.id, 3).enumerated().map { i, h in
						var h = h
						if i < etfs { h.sourceAssetClass = .etfs }
						return h
					}
					try? await c.model.sync.deliver(depot.id, RefreshResult(balance: nil, transactions: nil, isPortfolio: true, holdings: positions))
					await c.settle()
				}
				// The tables stay referenced, so a new table cannot take the address of the old one.
				let first = c.harness.holdingsTables().first
				if first == nil { c.fail("the portfolio shows no table of positions") }
				await refresh(etfs: 1)
				if c.model.ledger.holdings(of: [depot.id]).filter({ $0.assetClass == .etfs }).count != 1 { c.fail("the refresh did not bring the new class") }
				if c.model.filter.assetClass != .others { c.fail("the filter left a class that still has positions") }
				let second = c.harness.holdingsTables().first
				if second == nil || second === first { c.fail("the refresh removed a shown position in place") }
				await refresh(etfs: 3)
				if c.model.filter.assetClass != nil { c.fail("the filter kept a class without positions") }
				if c.model.tableKey.filter.assetClass != nil { c.fail("the table kept the filter of a class without positions") }
				let third = c.harness.holdingsTables().first
				if third == nil || third === second { c.fail("the refresh removed the last shown position in place") }
			}),
		// The last transaction of a portfolio goes: the view changes to its positions one drawing after the
		// rows, never in the drawing that changes them (issue #151).
		PerfScenario(name: "delete-last-transaction-of-portfolio", budget: halfSecond,
			setUp: { c in
				await c.select("Perf Depot")
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Depot" }) else { return }
				let row = Transaction(accountID: depot.id, bookingDate: Day.today(), amountMinor: -1_000, name: "Depot fee", purpose: "Perf")
				await c.model.replacingTable { _ = try? c.model.merge(.file([row]), into: depot.id) }
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Depot" }) else { return }
				if c.model.tableKey.portfolios != nil { c.fail("the portfolio with a transaction shows its positions") }
				c.model.delete(transactions: Set(c.model.ledger.transactions(ofAccount: depot.id).map(\.id)))
				if c.model.tableKey.portfolios != nil { c.fail("the positions came in the drawing that removed the transaction") }
				await c.settle()
				if c.model.tableKey.portfolios != [depot.id] || c.harness.holdingsTables().isEmpty { c.fail("the view did not change to the positions") }
			}),
		// A view change with selected rows, from transactions to positions and back. The old table loses its
		// selection in a drawing of its own and goes one drawing later, and a click that it reports after that
		// is ignored: SwiftUI stopped the app in AttributeGraph when a table saw a change of its selection in the
		// drawing that removed it (issue #135).
		PerfScenario(name: "view-change-with-selected-rows", budget: halfSecond,
			setUp: { c in
				await c.select("Account 1")
				c.harness.transactionTables().first?.selectRowIndexes(IndexSet(0..<3), byExtendingSelection: false)
				await c.settle()
			},
			run: { c in
				guard let depot = c.model.ledger.accounts.first(where: { $0.name == "Perf Depot" }) else { return c.fail("no portfolio") }
				let selected = c.model.selectedTransactions
				if selected.count != 3 { c.fail("the table reported the wrong number of selected rows", ("selected", .count(selected.count)), ("expected", .count(3))) }
				let old = c.model.tableKey
				c.harness.select("Perf Depot")
				if c.model.tableKey != old { c.fail("the table changed in the drawing that clears its selection") }
				if !c.model.selectedTransactions.isEmpty { c.fail("the view change kept the selected rows") }
				await c.settle()
				if c.model.tableKey.portfolios != [depot.id] { c.fail("the view did not change to the positions") }
				c.model.select(transactions: selected, in: old)
				if !c.model.selectedTransactions.isEmpty { c.fail("a table that went changed the selection") }
				c.harness.holdingsTables().first?.selectRowIndexes(IndexSet(0..<2), byExtendingSelection: false)
				await c.settle()
				if c.model.selectedPositions.count != 2 { c.fail("the trail counts the wrong number of selected positions", ("selected", .count(c.model.selectedPositions.count)), ("expected", .count(2))) }
				await c.select("Account 1")
				if c.model.tableKey.portfolios != nil || c.harness.transactionTables().isEmpty { c.fail("the view did not change back to the transactions") }
			}),
		// A refresh lands while a move out of the open group waits for its drawing. The move reads the account
		// when it happens, so it keeps what the refresh stored, in the ledger and in the database (issue #151).
		PerfScenario(name: "refresh-while-move-waits", budget: halfSecond,
			setUp: { await $0.select("Bulk") },
			run: { c in
				guard let moved = c.model.ledger.accounts.first(where: { $0.name == "Account 7" }),
					let other = c.model.ledger.accounts.first(where: { $0.name == "Account 8" }),
					let bulk = moved.groupID else { return }
				let today = Day.today()
				// A refresh of another account in place leaves rows that SwiftUI has not drawn, so the move waits.
				let rows = (0..<20).map { i in
					Transaction(accountID: other.id, bookingDate: today, amountMinor: -Int64(300 + i), name: "Card Payment", purpose: "Move \(i)")
				}
				_ = try? c.model.merge(.refresh(RefreshResult(balance: nil, transactions: FetchedTransactions(rows: rows, from: today))), into: other.id)
				c.model.move(account: moved.id, toGroup: nil)
				let balance = Money(minorUnits: 2_000_000, currency: "EUR")
				_ = try? c.model.merge(.refresh(RefreshResult(balance: balance, transactions: nil)), into: moved.id)
				await c.settle()
				let now = c.model.ledger.account(moved.id)
				if now?.groupID != nil { c.fail("the account did not move") }
				if now?.bankBalanceMinor != balance.minorUnits { c.fail("the move wrote back the balance from before the refresh") }
				if let stored = try? c.model.store?.loadLedger().account(moved.id), stored.groupID != nil || stored.bankBalanceMinor != balance.minorUnits {
					c.fail("the database lost the refresh or the move")
				}
				// Back into "Bulk", so that the scenarios below see the same group.
				c.model.move(account: moved.id, toGroup: bulk)
				await c.settle()
			}),
		// "The list stays fluid with a large history" (add-transaction-list, task 1.20): the group of 50,000 rows from
		// the top to the bottom in 20 steps, and every visible row has its view after each step.
		PerfScenario(name: "scroll-large-group", budget: halfSecond,
			setUp: { await $0.select("Bulk"); await $0.scroll { _ in 0 } },
			run: { c in
				for step in 1...20 {
					c.harness.scrollTables { min($0 * step / 20, $0 - 1) }
					await c.settle()
					guard let table = c.harness.transactionTables().first else { return c.fail("no transaction table") }
					let visible = table.rows(in: table.visibleRect)
					let blank = (visible.location..<visible.location + visible.length).filter { table.rowView(atRow: $0, makeIfNecessary: false) == nil }
					if !blank.isEmpty { c.fail("blank rows", ("step", .count(step)), ("rows", .count(blank.count))) }
				}
			}),
		PerfScenario(name: "select-all-in-large-group", budget: halfSecond,
			setUp: { await $0.select("Bulk") },
			run: { c in
				c.harness.transactionTables().first?.selectAll(nil)
				await c.settle()
				if c.model.selectedTransactions.count != c.model.visibleTransactions.count {
					c.fail("rows not all selected", ("selected", .count(c.model.selectedTransactions.count)), ("shown", .count(c.model.visibleTransactions.count)))
				}
				c.harness.transactionTables().first?.deselectAll(nil)
			}),
		// A drag of all rows onto a category: the table starts it, and one item carries every row (issues #709 and #710).
		PerfScenario(name: "drag-all-in-large-group", budget: halfSecond,
			setUp: { c in
				await c.select("Bulk")
				c.harness.transactionTables().first?.selectAll(nil)
				await c.settle()
			},
			run: { c in
				let dragged = c.harness.draggedTransactions(from: 1)
				if dragged != c.model.visibleTransactions.count { c.fail("the drag does not carry the selected rows", ("dragged", .count(dragged ?? 0))) }
				c.model.endDrag()
				c.harness.transactionTables().first?.deselectAll(nil)
			}),
		// "Daily balance" reads the balances of every day of the account from the whole ledger.
		PerfScenario(name: "daily-balance-in-account", budget: halfSecond,
			setUp: { await $0.select("Account 1") },
			run: { c in
				c.model.showsDailyBalance = true
				await c.settle()
				c.model.showsDailyBalance = false
			}),
		// After the other scenarios of "Bulk", because it leaves "Bulk" grouped by account, with a heading above the first row of
		// each account. A table of sections, and grouped rows that were a new array in each update, made SwiftUI visit all
		// 50,000 rows (issue #519).
		PerfScenario(name: "group-by-account", budget: halfSecond,
			setUp: { c in
				if var g = c.model.ledger.groups.first(where: { $0.name == "Bulk" }) {
					g.groupsByAccount = true
					c.model.save(group: g)
				}
				await c.select("Account 2")
			},
			run: { await $0.select("Bulk") }),
		// The first two rows of the grouped "Bulk" selected, as a click with Shift does, the first with the heading of its account. The table
		// keeps its grouped rows, and SwiftUI does not visit all rows again.
		PerfScenario(name: "select-in-grouped-group", budget: halfSecond,
			run: { c in
				guard let table = c.harness.transactionTables().first else { return c.fail("no table") }
				table.selectRowIndexes(IndexSet(0...1), byExtendingSelection: false)
				await c.settle()
				if c.model.selectedTransactions.count != 2 { c.fail("the selection misses a row", ("selected", .count(c.model.selectedTransactions.count))) }
				table.deselectAll(nil)
			}),
		// The seal check of the whole app, which the launch runs before it opens the database. It reads
		// more than 100 MB with the Java runtime, so it must run away from the main thread.
		PerfScenario(name: "seal-check-at-launch", budget: halfSecond,
			setUp: { await $0.settle() },
			run: { await checkSeal($0) }),
		// Opens the Extensions window on a catalog of 200 packages, through the menu item.
		PerfScenario(name: "open-extensions-window", budget: halfSecond,
			setUp: { c in
				if let index = try? CatalogIndex.parse(catalog(entries: 200)) { c.model.extensions.show(index) }
				await c.settle()
			},
			run: { $0.harness.openExtensionsWindow() }),
		// A CSV file into the open account, confirmed in its preview. The rows are read away from the main actor,
		// so the stall is the time of storing them, while the import sheet says "Storing...".
		PerfScenario(name: "import-large-csv", budget: halfSecond,
			setUp: { c in
				await c.select("Account 7")
				writeImportFile(prefix: "Large")
			},
			run: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 7" }) else { return }
				let before = c.model.ledger.transactions(ofAccount: account.id).count
				let model = c.model
				Task { await confirmPreview(model) }
				await c.model.importFiles([importFile], into: account, alwaysPreview: false)
				c.harness.run("alert", "")
				let stored = c.model.ledger.transactions(ofAccount: account.id).count - before
				if stored != importedRows { c.fail("the import stored the wrong number of rows", ("stored", .count(stored)), ("expected", .count(importedRows))) }
			}),
		PerfScenario(name: "import-csv-category-limit", budget: halfSecond,
			setUp: { c in
				await c.select("Account 8")
				let rows = (0..<importedRows).map { "03.11.2026;Online Shop;Purpose \($0);-4,20" }
				try? (["Buchungstag;Name;Kategorie;Betrag"] + rows).joined(separator: "\n").write(to: importFile, atomically: true, encoding: .utf8)
			},
			run: { c in
				guard let account = c.model.selectedAccount else { return c.fail("no target account") }
				let before = c.model.ledger.transactions.count
				let categories = c.model.ledger.categories.count
				let model = c.model
				Task { await confirmPreview(model, creatingCategories: true) }
				await model.importFiles([importFile], into: account, alwaysPreview: true)
				c.harness.run("alert", "")
				if model.ledger.transactions.count - before != importedRows { c.fail("the category import did not store every row") }
				if model.ledger.categories.count - categories != 1_000 { c.fail("the category creation limit did not hold") }
			}),
		// "Cancel" while a large CSV file is stored (issue #222). The write runs away from the main actor and checks the cancel
		// before each row, so the cancel ends the import within `cancelLimit` and leaves the account as it was. The setup
		// starts the import and confirms its preview, so the stall is the one of storing and of the cancel.
		PerfScenario(name: "cancel-large-import", budget: halfSecond, setUp: { await startImportToCancel($0) }, run: { await cancelImport($0) }),
		PerfScenario(name: "refresh-booked-file-history", budget: halfSecond,
			setUp: { c in
				let account = Account(position: c.model.ledger.accounts.count, name: "Booked file history", kind: .giro, source: .offline)
				c.model.save(account: account)
				let rows = (0..<50_000).map { i in
					Transaction(accountID: account.id, bookingDate: Day.today().adding(days: -(i % 2_000)), amountMinor: -Int64(i + 1),
						name: "Shop", purpose: "File history \(i)")
				}
				do { _ = try c.model.merge(.file(rows), into: account.id) }
				catch { c.fail("file history setup failed") }
				await c.select("Booked file history")
			},
			run: { c in
				guard let account = c.model.ledger.accounts.first(where: { $0.name == "Booked file history" }) else { return c.fail("no history account") }
				let stored = c.model.ledger.transactions(ofAccount: account.id)
				let rows = Array(stored.filter { $0.fileIdentity != nil }.prefix(300))
				if stored.filter({ $0.fileIdentity != nil }).count != 50_000 || rows.count != 300 { c.fail("file history has wrong row count") }
				do {
					let result = try c.model.merge(.refresh(RefreshResult(balance: nil, transactions: FetchedTransactions(rows: rows, from: Day.today().adding(days: -2_000)))), into: account.id)
					if result.skipped != 300 || !result.added.isEmpty || !result.dropped.isEmpty { c.fail("booked refresh changed history") }
				} catch { c.fail("booked file refresh failed") }
				if c.model.ledger.transactions(ofAccount: account.id).count != stored.count { c.fail("booked file refresh changed row count") }
			}),
		// "Supported Banks..." on a directory of 2,700 banks, as many as the bank directory of the helper has with a
		// FinTS address. The window used a `List`, and its rows are now a lazy stack (add-account-setup, task 1.21).
		PerfScenario(name: "open-supported-banks", budget: halfSecond,
			setUp: { _ in
				SupportedBanksPerf.directory = SupportedBanksPerf.load()
				SupportedBanksList.lastShown = nil
			},
			run: { c in
				guard let directory = SupportedBanksPerf.directory else { return }
				let window = NSWindow(contentViewController: NSHostingController(rootView: SupportedBanksList(directory: .success(directory)).environment(c.model)))
				window.title = "Supported Banks Perf"
				window.setContentSize(NSSize(width: 560, height: 640))
				window.isReleasedWhenClosed = false
				window.makeKeyAndOrderFront(nil)
				SupportedBanksPerf.window = window
				await SupportedBanksPerf.expect(c, "open", banks: 2_700, first: "Musterbank Altstadt 1028")
			}),
		PerfScenario(name: "search-supported-banks", budget: halfSecond,
			run: { c in
				guard let field = SupportedBanksPerf.field else { return c.fail("the search field has no focus") }
				SupportedBanksList.lastShown = nil
				field.insertText("Sparkasse", replacementRange: NSRange(location: NSNotFound, length: 0))
				await SupportedBanksPerf.expect(c, "search", banks: 540, first: "Sparkasse Beispielstadt 1015")
			}),
		PerfScenario(name: "clear-supported-banks-search", budget: halfSecond,
			run: { c in
				guard let field = SupportedBanksPerf.field else { return c.fail("the search field has no focus") }
				SupportedBanksList.lastShown = nil
				field.selectAll(nil)
				field.deleteBackward(nil)
				await SupportedBanksPerf.expect(c, "clear", banks: 2_700, first: "Musterbank Altstadt 1028")
				await c.settle()
				SupportedBanksPerf.window?.close()
				SupportedBanksPerf.window = nil
			}),
		// The sidebar opens a group of 200 bank accounts with long names and balances in three currencies. Each row asks
		// its balances for their ideal width before the name gets the rest (issue #359).
		PerfScenario(name: "expand-group-of-200-wallets", budget: halfSecond,
			setUp: { await manyWallets($0) },
			run: { c in
				guard var group = c.model.ledger.groups.first(where: { $0.name == "Wallets" }) else { return c.fail("no group Wallets") }
				let wallets = c.model.ledger.accounts.filter { $0.groupID == group.id }.count
				if wallets != 200 { c.fail("the group has the wrong number of accounts", ("accounts", .count(wallets)), ("expected", .count(200))) }
				let rowsBefore = c.harness.sidebarList()?.numberOfRows ?? 0
				group.isExpanded = true
				c.model.save(group: group)
				await c.settle()
				let added = (c.harness.sidebarList()?.numberOfRows ?? 0) - rowsBefore
				if added != 200 { c.fail("the sidebar did not show the accounts of the group", ("added", .count(added)), ("expected", .count(200))) }
				// Collapsed again, so that the next scenario starts from the sidebar it had before.
				group.isExpanded = false
				c.model.save(group: group)
			}),
		// Ten years of days in the daily balance chart, which builds only the months around the part in view (issue #711).
		PerfScenario(name: "open-long-history", budget: halfSecond,
			setUp: { c in
				if !c.model.ledger.accounts.contains(where: { $0.name == "History" }) { await DemoData.history(c.model) }
				await c.select("Account 1")
			},
			run: { await $0.select("History") }),
		// Last, because it adds 50,000 rows and leaves the window for a new transaction open: closing it draws the
		// table of 100,000 rows again, which this scenario does not measure. Each keystroke in the name field searches
		// 50,000 different names for suggestions. A name that matches none reads every row, the slowest case.
		PerfScenario(name: "type-name-over-50000-names", budget: .milliseconds(100),
			setUp: { await nameHistory($0) },
			run: { c in
				for character in "Zahnarzt" {
					c.harness.run("type", String(character))
					await c.settle()
				}
				if c.harness.focusedSheetText() != "Zahnarzt" { c.fail("the name field did not take the typed name") }
			}),
	]

	/// A click in the sidebar from one view to another in the large ledger of `DemoData.large`, and back: the stall from the
	/// change of the selection until the new list, header, and chart are drawn. `perf switching` runs them.
	static let switching: [PerfScenario] = [
		switchScenario("account-to-account", from: "Giro 1", to: "Giro 2"),
		switchScenario("account-to-account-back", from: "Giro 2", to: "Giro 1"),
		switchScenario("account-to-group", from: "Giro 1", to: "Giro"),
		switchScenario("group-to-account", from: "Giro", to: "Giro 1"),
		switchScenario("group-to-group", from: "Giro", to: "Karten"),
		switchScenario("group-to-group-back", from: "Karten", to: "Giro"),
		switchScenario("account-to-portfolio", from: "Giro 1", to: "Depot A"),
		switchScenario("portfolio-to-account", from: "Depot A", to: "Giro 1"),
		switchScenario("portfolio-to-portfolio", from: "Depot A", to: "Depot D"),
		switchScenario("portfolio-to-portfolio-back", from: "Depot D", to: "Depot A"),
		switchScenario("portfolio-to-portfolio-group", from: "Depot A", to: "Depots"),
		switchScenario("portfolio-group-to-account", from: "Depots", to: "Giro 1"),
	]

	private static func switchScenario(_ name: StaticString, from: String, to: String) -> PerfScenario {
		PerfScenario(name: name, budget: .milliseconds(100), setUp: { await $0.select(from) }, run: { c in
			let before = c.model.selection
			c.harness.select(to)
			if c.model.selection == before { c.fail("the view to switch to is missing") }
		})
	}

	/// Runs the seal check of the launch again and logs how long it took.
	@MainActor static func checkSeal(_ c: PerfContext) async {
		let start = ContinuousClock.now
		if await !LaunchChecks.sealIsIntactNow() { c.fail("the seal check of the app failed") }
		c.harness.log("perf seal", ("check_ms", .count(Int(((ContinuousClock.now - start) / .milliseconds(1)).rounded()))))
	}

	/// The setup of "type-name-over-50000-names": an offline account with 50,000 different names, and the window for a
	/// new transaction open. It is a function of its own, because inside the list of scenarios the type checker of the
	/// CI compiler gives up on it.
	@MainActor private static func nameHistory(_ c: PerfContext) async {
		let account = Account(position: c.model.ledger.accounts.count, name: "Name history", kind: .cash, source: .offline)
		c.model.save(account: account)
		let today: Day = Day.today()
		var rows: [Transaction] = []
		rows.reserveCapacity(50_000)
		for i in 0..<50_000 {
			let name: String = i % 2 == 0 ? "Händler \(i)" : "Haendler \(i)"
			let amount: Int64 = -Int64(100 + i % 9_000)
			rows.append(Transaction(accountID: account.id, bookingDate: today.adding(days: -(i % 2_000)), amountMinor: amount,
				name: name, purpose: "Names \(i)"))
		}
		do { _ = try c.model.merge(.file(rows), into: account.id) }
		catch { c.fail("name history setup failed") }
		await c.select("Name history")
		c.model.sheet = .transaction(nil)
		await c.settle()
	}

	/// The setup of "expand-group-of-200-wallets": a collapsed group with 200 bank accounts, each with a long name and
	/// balances in euros, US dollars, and Swiss francs. A plain loop with typed locals, so the CI compiler checks it in time.
	@MainActor private static func manyWallets(_ c: PerfContext) async {
		await c.model.addGroup(name: "Wallets")
		guard var group = c.model.ledger.groups.first(where: { $0.name == "Wallets" }) else { return c.fail("no group Wallets") }
		for i in 0..<200 {
			let euros: Int64 = 1_000_000_000 + Int64(i) * 12_345
			let others: [Money] = [Money(minorUnits: 900_000_000 + Int64(i) * 101, currency: "USD"), Money(minorUnits: 50_000_000 + Int64(i), currency: "CHF")]
			let account = Account(groupID: group.id, position: c.model.ledger.nextTreePosition(in: group.id), name: "Gemeinsame Reisekasse \(i)",
				kind: .other, source: .bank, bankBalanceMinor: euros, otherBankBalances: others)
			c.model.save(account: account)
		}
		group.isExpanded = false
		c.model.save(group: group)
		await c.select("Account 1")
	}

	/// A CSV file waits in the preview, which reads it away from the main actor, until "Import".
	@MainActor static func confirmPreview(_ model: AppModel, creatingCategories: Bool = false) async {
		for _ in 0..<1_200 where model.fileImport?.preview?.chosen == nil { try? await Task.sleep(for: .milliseconds(50)) }
		model.fileImport?.preview?.layout.createsCategories = creatingCategories
		model.fileImport?.confirm()
	}

	/// `importedRows` rows of made-up payments over 2,000 days, each with its own purpose, as a CSV file without a saved profile.
	private static func writeImportFile(prefix: String) {
		let today = Day.today()
		let rows = (0..<importedRows).map { i in
			let d = today.adding(days: -(i % 2_000))
			return String(format: "%02d.%02d.%04d;Online Shop;%@ %d;-%d,%02d", d.day, d.month, d.year, prefix, i, 1 + i % 400, i % 100)
		}
		try? (["Buchungstag;Name;Verwendungszweck;Betrag"] + rows).joined(separator: "\n").write(to: importFile, atomically: true, encoding: .utf8)
	}

	/// The setup of "cancel-large-import": an import of `importedRows` rows into "Account 9", confirmed in its preview,
	/// that has started to store.
	@MainActor private static func startImportToCancel(_ c: PerfContext) async {
		await c.select("Account 9")
		writeImportFile(prefix: "Cancel")
		guard let account = c.model.selectedAccount else { return c.fail("no target account") }
		let model = c.model
		pendingImport = Task { await model.importFiles([importFile], into: account, alwaysPreview: false) }
		await confirmPreview(model)
		for _ in 0..<2_400 where model.fileImport?.storing == nil { try? await Task.sleep(for: .milliseconds(50)) }
		if model.fileImport?.storing == nil { c.fail("the import did not start storing") }
	}

	/// "Go to" from the first row of the open account to its category, with the last row of that view selected.
	@MainActor private static func goToRowFarDown(_ c: PerfContext) async {
		guard let first = c.model.visibleTransactions.first, let category = c.model.ledger.effectiveCategoryID(of: first) else { return c.fail("no row") }
		let target = SidebarSelection.category(category)
		guard let last = c.model.rows(for: TableKey(selection: target, filter: c.model.filter)).rows.last else { return c.fail("no target row") }
		c.model.go(to: target, selecting: last.id)
		await c.settle()
		// The scroller waits up to 2 seconds for the rows of the new table, in turns that do not block the main thread.
		let deadline = ContinuousClock.now + .seconds(3)
		while ContinuousClock.now < deadline, !(c.harness.transactionTables().first.map(DebugHarness.shows(selectedRowOf:)) ?? false) {
			try? await Task.sleep(for: .milliseconds(100))
		}
		guard let table = c.harness.transactionTables().first else { return c.fail("no table") }
		let expected = c.model.visibleTransactions.count - 1
		if c.model.visibleTransactions.count < transactions || table.selectedRow != expected || !DebugHarness.shows(selectedRowOf: table) {
			c.fail("the table does not show the row of Go to", [("expected", .count(expected))] + DebugHarness.revealValues(of: table))
		}
	}

	@MainActor private static func cancelImport(_ c: PerfContext) async {
		guard let account = c.model.ledger.accounts.first(where: { $0.name == "Account 9" }), let run = c.model.fileImport,
			let pending = pendingImport else { return c.fail("no import to cancel") }
		pendingImport = nil
		let before = c.model.ledger.transactions(ofAccount: account.id).count
		// Into the write, which takes more than a second for 50,000 rows.
		try? await Task.sleep(for: .milliseconds(300))
		let clock = ContinuousClock()
		let start = clock.now
		run.cancel()
		await pending.value
		let took = clock.now - start
		// The result waits in line until the import sheet has slid out, and then shows as an alert sheet.
		let ended = clock.now
		while c.model.alerts.panel == nil, clock.now - ended < alertLimit { try? await Task.sleep(for: .milliseconds(50)) }
		let shown = c.model.alerts.panel != nil
		let alertTook = clock.now - ended
		let canceled = c.model.alert?.message.hasPrefix("Import canceled. 0 files were imported before.") == true
		// A user reads the result before closing it. Closing it at once glued its slide out to the slides of the import
		// sheet and of the alert, in which AppKit blocks the main thread, and the scenario measured them as one stall of
		// about a second (issue #519). The slide out still counts, as a stall of its own.
		await c.settle()
		c.harness.run("alert", "")
		c.harness.log("perf cancel", ("cancel_ms", .count(Int((took / .milliseconds(1)).rounded()))), ("canceled", .flag(canceled)),
			("alert_ms", .count(Int((alertTook / .milliseconds(1)).rounded()))), ("shown", .flag(shown)))
		if !canceled { c.fail("the result does not report the cancel") }
		if !shown { c.fail("the result did not show after the sheet closed") }
		if took > cancelLimit { c.fail("the cancel did not end the import in time") }
		if c.model.ledger.transactions(ofAccount: account.id).count != before { c.fail("the cancel changed the ledger") }
		if await storedRows(of: account.id, in: c.model.store) != before { c.fail("the cancel left rows in the database") }
	}

	/// The rows of an account in the database, read away from the main actor.
	nonisolated private static func storedRows(of account: UUID, in store: Store?) async -> Int? {
		try? store?.loadLedger().transactions(ofAccount: account).count
	}

	/// The import of "cancel-large-import", which its setup starts and its run cancels.
	private static var pendingImport: Task<Void, Never>?
	/// A canceled write rolls back and the sheet closes. Before the cancel was checked in the write, it waited for all rows.
	/// Before issue #519 the end waited behind the slides of the import sheet and of the alert, about 700 ms on a Mac. It
	/// takes 40 to 450 ms now. The limit stays at 2 seconds, because the scenarios have no factor for a slow runner, and a
	/// runner that GitHub hosts took 2,039 ms before the change.
	private static let cancelLimit = Duration.seconds(2)
	/// The result shows once the sheet has slid out. A sheet without `onDismiss` holds it back for 3 seconds, so this waits longer.
	private static let alertLimit = Duration.seconds(4)
	static let importedRows = 50_000
	static let importFile = FileManager.default.temporaryDirectory.appending(path: "perf-import.csv")

	/// `count` made-up positions of a portfolio, the same securities in every call.
	static func positions(_ account: UUID, _ count: Int) -> [Holding] {
		(0..<count).map { i in
			Holding(accountID: account, security: Security(name: "Fonds \(i)", isin: "DE000000000\(i)"), quantity: Decimal(10 + i),
				quote: Quote(amount: Decimal(100 + i), currency: "EUR", day: Day.today()))
		}
	}

	/// A comment of about 3,000 characters, which an open position wraps into a dozen lines or more.
	static let longComment = (1...24).map { "Notiz \($0): Nachkaufen unter 70 €, wenn der Kurs nach der Hauptversammlung fällt, und die Dividende im Mai prüfen." }
		.joined(separator: " ")

	/// `positions(_:_:)` bought at 90 euros each below their quotes of 100 euros or more, so each of them is in profit, except
	/// the first `losses`, quoted at 50 euros.
	static func bought(_ account: UUID, _ count: Int, losses: Int) -> [Holding] {
		positions(account, count).enumerated().map { i, h in
			var h = h
			h.purchasePrice = Quote(amount: 90, currency: "EUR")
			if i < losses { h.quote = Quote(amount: 50, currency: "EUR", day: Day.today()) }
			return h
		}
	}

	/// An index in the format of the catalog with made-up packages. The window shows it without a signature check.
	static func catalog(entries: Int) -> Data {
		let digest = String(repeating: "0", count: 64)
		let packages: [[String: Any]] = (0..<entries).map { i in
			let manifest: [String: Any] = ["id": "package-\(i)", "name": "Bank \(i)", "version": "1.\(i % 10)",
				"description": "Fetches balances and transactions from the made-up Bank \(i).", "files": ["Bank.lua"],
				"hosts": ["api.bank\(i).example"], "services": [["name": "Bank \(i)", "login": [["label": "Username"], ["label": "Password", "secret": true]]]],
				"kinds": ["balances", "transactions"], "apiVersion": 1, "license": "MIT", "maintainer": ["name": "Moneten maintainers", "github": "example-maintainer"]]
			return ["id": "package-\(i)", "status": i % 50 == 0 ? "unmaintained" : "active", "manifest": manifest,
				"files": ["Bank.lua", "LICENSE", "README.md", "manifest.json"].map { ["path": $0, "size": 1, "sha256": digest] }]
		}
		let index: [String: Any] = ["formatVersion": 1, "version": 1, "published": "2026-11-13T08:00:00Z", "extensions": packages]
		return (try? JSONSerialization.data(withJSONObject: index)) ?? Data()
	}
}

/// The window and the made-up bank directory of the scenarios of "Supported Banks".
@MainActor
enum SupportedBanksPerf {
	static var directory: BankDirectory?
	static var window: NSWindow?

	static var field: NSTextView? { window?.firstResponder as? NSTextView }

	/// Waits up to five seconds for the rows that `step` expects: `banks` banks match, the list shows at most
	/// 500 of them, and `first` is the first bank. A search that the list starts again for other reasons can
	/// end first, so this waits for the expected rows and reports the last rows only when they never come.
	static func expect(_ c: PerfContext, _ step: StaticString, banks: Int, first: String) async {
		for _ in 0..<100 {
			if let shown = SupportedBanksList.lastShown, shown.bankCount == banks, shown.banks.count == min(banks, 500),
				shown.banks.first?.name == first { return }
			try? await Task.sleep(for: .milliseconds(50))
		}
		// The log holds the counts and the hash of the first name, never a name.
		let shown = SupportedBanksList.lastShown
		c.fail("supported banks rows", ("step", .word(step)), ("rows", .presence(shown != nil)), ("banks", .count(shown?.bankCount ?? 0)),
			("shown", .count(shown?.banks.count ?? 0)), ("first", .hash(shown?.banks.first?.name ?? "")))
	}

	/// 2,700 made-up banks, as many as the bank directory of the FinTS helper has with a FinTS address, one in
	/// ten of a merged bank.
	static func load() -> BankDirectory {
		let places = ["Musterstadt", "Beispielstadt", "Altstadt", "Neustadt", "Bergdorf", "Talheim"]
		let kinds = ["Sparkasse", "Volksbank", "Raiffeisenbank", "Musterbank", "Privatbank"]
		return BankDirectory((0..<2_700).map { i in
			let place = places[i % places.count]
			return BankDirectory.Entry(code: String(10_000_000 + i * 3_217), city: place,
				bank: FinTSBank(name: "\(kinds[i % kinds.count]) \(place) \(i)\(i % 10 == 0 ? " -alt-" : "")", bic: nil, url: URL(string: "https://fints.bank\(i).example/fints")))
		})
	}
}

@MainActor
final class PerfProblems {
	var list: [(problem: StaticString, values: [(StaticString, LogValue)])] = []
}

@MainActor
struct PerfContext {
	let model: AppModel
	let harness: DebugHarness
	let watchdog: MainThreadWatchdog
	/// What a scenario found wrong itself. The run counts the scenario as failed.
	let problems = PerfProblems()

	func fail(_ problem: StaticString, _ values: (StaticString, LogValue)...) { problems.list.append((problem, values)) }

	func fail(_ problem: StaticString, _ values: [(StaticString, LogValue)]) { problems.list.append((problem, values)) }

	func checkStaleSplitWrites(_ original: Transaction) async {
		var row = original
		let currencySplit = Task { await model.split(row: row.id, off: [Money(minorUnits: -2500, currency: "EUR")]) == .done }
		for _ in 0..<1000 where model.tableHolds == 0 { await Task.yield() }
		guard model.tableHolds > 0 else {
			_ = await currencySplit.value
			return fail("the currency race missed the drawing wait")
		}
		row.currency = "USD"
		model.save(transaction: row, adding: false)
		let currencySaved = await currencySplit.value
		do {
			guard let stored = try model.store?.loadLedger() else { return fail("no stored currency race") }
			if currencySaved || model.ledger.transaction(row.id)?.currency != "USD"
				|| stored.transaction(row.id)?.currency != "USD" || !stored.parts(of: row.id).isEmpty
				|| !model.ledger.parts(of: row.id).isEmpty || model.selectedTransactions != [row.id] {
				fail("a waiting split overwrote a currency correction")
			}
		} catch { return fail("the currency race could not be read") }
		row.currency = "EUR"
		model.save(transaction: row, adding: false)
		guard let parts = try? model.ledger.splitting(row: row.id, off: [Money(minorUnits: -3000, currency: "EUR")]),
			await model.replaceParts(of: row.id, with: parts) else { return fail("no parts for the edit race") }
		await settle()
		let editedSplit = Task { await model.split(row: parts[0].id, off: [Money(minorUnits: -1000, currency: "EUR")]) == .done }
		for _ in 0..<1000 where model.tableHolds == 0 { await Task.yield() }
		guard model.tableHolds > 0 else {
			_ = await editedSplit.value
			return fail("the part edit race missed the drawing wait")
		}
		guard let category = model.ledger.categories.first(where: { !$0.isGroup && !$0.isDefault && $0.id != parts[1].categoryID }) else {
			_ = await editedSplit.value
			return fail("no category for the part edit race")
		}
		model.assign(category: category.id, to: [parts[1].id])
		let editSaved = await editedSplit.value
		var expected = parts; expected[1].categoryID = category.id
		do {
			guard let stored = try model.store?.loadLedger() else { return fail("no stored part edit race") }
			if editSaved || model.ledger.parts(of: row.id) != expected || stored.parts(of: row.id) != expected
				|| model.selectedTransactions != Set(expected.map(\.id)) {
				fail("a waiting split overwrote a newer part edit")
			}
		} catch { return fail("the part edit race could not be read") }
		guard await model.replaceParts(of: row.id, with: []) else { return fail("the part edit race did not reset") }
		await settle()
		await checkStaleSplitOfCategory(row)
	}

	/// ⌘K or a rule run during the drawing wait moves the row to another category. The waiting split would store
	/// its parts in the old category, so it reports a change and stores nothing.
	func checkStaleSplitOfCategory(_ row: Transaction) async {
		guard let category = model.ledger.categories.first(where: { !$0.isGroup && !$0.isDefault && $0.id != row.categoryID }) else {
			return fail("no category for the category race")
		}
		let split = Task { await model.split(row: row.id, off: [Money(minorUnits: -1000, currency: "EUR")]) }
		for _ in 0..<1000 where model.tableHolds == 0 { await Task.yield() }
		guard model.tableHolds > 0 else {
			_ = await split.value
			return fail("the category race missed the drawing wait")
		}
		model.assign(category: category.id, to: [row.id])
		let outcome = await split.value
		do {
			guard let stored = try model.store?.loadLedger() else { return fail("no stored category race") }
			if outcome != .changed || !model.ledger.parts(of: row.id).isEmpty || !stored.parts(of: row.id).isEmpty
				|| stored.transaction(row.id)?.categoryID != category.id {
				fail("a waiting split stored its parts in the old category")
			}
		} catch { return fail("the category race could not be read") }
		model.assign(category: row.categoryID, to: [row.id])
		await settle()
		// A VAT entry has no window to stay open, so the same race shows a message.
		let vat = Task { await model.splitVAT(row: row.id, rate: VATRate(hundredths: 1900)) }
		for _ in 0..<1000 where model.tableHolds == 0 { await Task.yield() }
		guard model.tableHolds > 0 else {
			_ = await vat.value
			return fail("the VAT category race missed the drawing wait")
		}
		model.assign(category: category.id, to: [row.id])
		if await vat.value || !model.ledger.parts(of: row.id).isEmpty
			|| model.alert?.message != String(localized: "The transaction changed. Try again.") {
			fail("a waiting VAT split did not report the change")
		}
		model.alert = nil
		model.assign(category: row.categoryID, to: [row.id])
		await settle()
	}

	func select(_ name: String) async {
		harness.select(name)
		await settle()
	}

	func scroll(to row: (Int) -> Int) async {
		harness.scrollTables(to: row)
		await settle()
	}

	/// Waits until no ping took longer than 50 ms for a second. SwiftUI applies a change on a later turn
	/// of the run loop, so the second starts no earlier than the call. Returns false after 60 seconds.
	@discardableResult
	func settle() async -> Bool {
		let start = ContinuousClock.now
		let deadline = start + .seconds(60)
		while !watchdog.isIdle(quiet: .seconds(1), since: start) {
			if ContinuousClock.now >= deadline { return false }
			try? await Task.sleep(for: .milliseconds(50))
		}
		return true
	}
}

extension DebugHarness {
	/// "switching <rounds> [<part of a name>]" runs the switch scenarios, or those whose name holds the part, that many times
	/// on the large ledger. Any other argument runs every scenario of `PerfScenario.all` once.
	func runPerf(_ argument: String) async {
		guard let model else { return }
		let context = PerfContext(model: model, harness: self, watchdog: MainThreadWatchdog())
		let parts = argument.split(separator: " ")
		let switching = parts.first == "switching"
		if switching, !model.ledger.groups.contains(where: { $0.name == "Depots" }) {
			await DemoData.large(model)
		} else if !switching, !model.ledger.groups.contains(where: { $0.name == "Bulk" }) {
			await DemoData.bulk(model, count: PerfScenario.transactions, newAccounts: PerfScenario.accounts)
		}
		await context.settle()
		var failures = 0
		var slow = 0
		let rounds = switching ? max(1, parts.dropFirst().first.flatMap { Int($0) } ?? 1) : 1
		let only = parts.dropFirst(2).first.map(String.init)
		let scenarios = switching ? PerfScenario.switching.filter { only.map("\($0.name)".contains) ?? true } : PerfScenario.all
		for scenario in Array(repeating: scenarios, count: rounds).joined() {
			await scenario.setUp(context)
			context.watchdog.reset()
			let start = ContinuousClock.now
			await scenario.run(context)
			let settled = await context.settle()
			let stall = context.watchdog.longest
			let busy = max(stall, context.watchdog.lastSlowPing.map { $0 - start } ?? .zero)
			let shown = transactionTables().first?.numberOfRows ?? 0
			let expected = model.visibleTransactions.count
			let current = shown == expected
			if !current { log("perf", ("", .word(scenario.name)), ("", .word("the table shows the wrong number of rows")), ("shown", .count(shown)), ("expected", .count(expected))) }
			let problems = context.problems.list
			context.problems.list = []
			for problem in problems { log(LogLine("perf", values: [("", .word(scenario.name)), ("", .word(problem.problem))] + problem.values)) }
			let failed = !settled || !current || !problems.isEmpty || stall > PerfScenario.hangLimit
			let isSlow = !failed && stall > scenario.budget
			if failed { failures += 1 }
			if isSlow { slow += 1 }
			log("perf", ("", .word(scenario.name)), ("stall_ms", .count(Self.milliseconds(stall))), ("budget_ms", .count(Self.milliseconds(scenario.budget))),
				("footprint_mb", .count(Int(MainThreadWatchdog.footprint() / 1_048_576))), ("result", .word(failed ? "fail" : isSlow ? "slow" : "pass")),
				("busy_ms", .count(Self.milliseconds(busy))))
		}
		log("perf done", ("failures", .count(failures)), ("slow", .count(slow)))
	}

	private static func milliseconds(_ d: Duration) -> Int { Int((d / .milliseconds(1)).rounded()) }
}

/// Measures how long the main thread stays blocked. A background thread sends a ping to the main
/// queue every 20 ms and waits for it to run before it sends the next one, so a blocked main thread
/// never collects a backlog of pings. The latency of a ping is the stall it ran into.
final class MainThreadWatchdog: Sendable {
	private struct State {
		var longest = Duration.zero
		var pendingSince: ContinuousClock.Instant?
		var lastRun: ContinuousClock.Instant
		var quietSince: ContinuousClock.Instant
		var lastSlow: ContinuousClock.Instant?
	}

	private static let slow = Duration.milliseconds(50)
	private let state: Mutex<State>

	init() {
		let now = ContinuousClock.now
		state = Mutex(State(lastRun: now, quietSince: now))
		let thread = Thread { [self] in pingForever() }
		thread.name = "Main thread watchdog"
		thread.qualityOfService = .userInteractive
		thread.start()
	}

	private func pingForever() {
		while true {
			let sent = ContinuousClock.now
			state.withLock { $0.pendingSince = sent }
			let done = DispatchSemaphore(value: 0)
			DispatchQueue.main.async {
				let ran = ContinuousClock.now
				self.state.withLock { s in
					s.longest = max(s.longest, ran - sent)
					s.pendingSince = nil
					s.lastRun = ran
					if ran - sent > Self.slow { s.quietSince = ran; s.lastSlow = ran }
				}
				done.signal()
			}
			done.wait()
			Thread.sleep(forTimeInterval: 0.02)
		}
	}

	func reset() {
		state.withLock { $0.longest = .zero; $0.lastSlow = nil }
	}

	/// When the main thread last ran a ping that waited longer than 50 ms since the last reset: the end of the busy time of a
	/// scenario.
	var lastSlowPing: ContinuousClock.Instant? { state.withLock { $0.lastSlow } }

	/// The longest stall since the last reset, including a ping that has not run yet.
	var longest: Duration {
		let now = ContinuousClock.now
		return state.withLock { s in max(s.longest, s.pendingSince.map { now - $0 } ?? .zero) }
	}

	/// Pings run on time, and none was slow for `quiet`, counted from `start` at the earliest.
	func isIdle(quiet: Duration, since start: ContinuousClock.Instant) -> Bool {
		let now = ContinuousClock.now
		return state.withLock { now - $0.lastRun < .milliseconds(100) && now - max($0.quietSince, start) >= quiet }
	}

	/// The physical footprint of the process in bytes, the number Activity Monitor shows as memory.
	static func footprint() -> UInt64 {
		var info = task_vm_info_data_t()
		var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
		let result = withUnsafeMutablePointer(to: &info) {
			$0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count) }
		}
		return result == KERN_SUCCESS ? info.phys_footprint : 0
	}
}
#endif
