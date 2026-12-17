# Design

## Context

The change `redesign-portfolio-holdings` (#605, #607, #609) built the list of positions in `App/Sources/Views/HoldingsView.swift` as a SwiftUI `Table` with six columns and native headers, a tag with the asset class next to the ISIN, and the day of a quote only when it is old. The owner approved draft 5 of the next step on 27 November 2026. The draft is an HTML page with made-up data on the owner's Mac. Its measures are in this design, so no part needs the file.

This change modifies requirements of changes that are not archived yet:

- Of `redesign-portfolio-holdings`: "Position row content", "Quantities as units or as a nominal amount", "Profit or loss", and "Filter by asset class". It removes "Asset class tag" and "Day of an old quote".
- Of `add-securities-accounts`, which `redesign-portfolio-holdings` does not touch: "Order of positions", "Search positions", and "Sum of the selected positions".
- Of `add-portfolio-analysis`: it takes over "Pie chart by asset class" and "The charts follow the asset class filter" as the allocation popover and removes both from that change. The allocation counts every position of the view, the opposite of the removed requirement, because the popover is an overview of the whole portfolio.
- Of `defer-v0.1-follow-ups`: it takes over "Comment on a position" with its scenario "Quantity changed", which moves into "A comment survives a refresh", and removes it from that change, so that the capability gets the requirement once. On 17 December 2026 it also takes over "Enter and edit the purchase price" and "A purchase price from the user survives a refresh", rewritten as the requirements of part 8.

OpenSpec applies the delta of a change to the specs when it archives the change, so the order is `add-securities-accounts`, `redesign-portfolio-holdings`, `defer-v0.1-follow-ups`, and then this change. `add-portfolio-analysis` has the milestone "later" and adds only requirements that this change does not touch.

The view modes of `add-charts` ("Three view modes") stay for every other view. "View modes of a portfolio view" in this change is the exception for portfolios.

## Scope

Four parts, one pull request each, in this order. Parts 2 to 4 each change `HoldingsView.swift`, so they wait for part 1.

- Part 1 (#610): the rows, the inset, the ribbon in the default color of its class, the security number, the header, the sorting, and the opening of a position. The opening has no visible effect yet, because no position has a comment before part 2.
- Part 2 (#611): the comment, its storage and export, the sheet, the comment mark, the comment line of an open position, and the search.
- Part 3 (#612): the filters "Profit/Loss" and "Quote", their lines, the count of the status line, the filters across views, and the pin.
- Part 4 (#613): the editable colors, the grouping, ⌘K, the drop on a heading, the allocation, and the view modes of a portfolio view.
- Part 8 (owner decision of 17 December 2026): the purchase price editor, its double click, and the rule that keeps a purchase price across a refresh.

## Decisions

### The table stays, with a header of its own (part 1)

The list stays a SwiftUI `Table`. It gives the selection with ⌘ and ⇧, the keyboard, the context menu of the selection, VoiceOver, and the `NSTableView` that the debug harness and `App/Sources/PerfCheck.swift` look for by its column "Quantity". A list of own rows would have to build all of that again.

The native header gives each column one title that sorts by one value, and cannot sort the column of "Purchase price" and "Last quote" by either value. So the table hides its header with `.tableColumnHeaders(.hidden)`, as the transaction table does, and `HoldingsHeader` draws the header above it in SwiftUI. Header and table share one set of column widths, `PositionColumns`: every column except "Name" has a fixed width, and "Name" takes the rest. The header lays out its cells with the same widths and the same gap between cells as the table, 17 points. The columns cannot be resized or moved, because the header could not follow.

A classic scroll bar, which macOS shows with a mouse attached and the default setting "Automatically based on mouse or trackpad", takes its width from the table but not from the header. The view of the table reports the width of its scroll view less the width of its clip view, 0 with an overlay scroll bar, and the header adds it as trailing padding. The view reports it again when the clip view changes its frame and when the preferred style of the scroll bars changes, so the right columns stay under their headers.

Measures of the draft, in points:

| Part | Measure |
|---|---|
| Columns | 92, the rest, 70, 104, 132, with a gap of 16 (the table gives 17), and 20 at the right end. The first column is 95 since part 4, as the date column of a transaction. |
| Inset | 20 from the left edge for the day, the name of the header, and the first filter of the filter bar |
| Row | 9 above the first line, 10 below the second, 6 between the lines (part 5: the gaps of the transaction cells, so a row is 55 high) |
| Fonts | 11.5 for the text, 12.5 bold for the name, 14 semibold for the value, 10.5 for the second lines and the header (part 5: `ListFont`, see below) |
| Ribbon | The category ribbon of a transaction: 113 wide and 14 high from the left edge of the row, with a notch of 7, its text 10 bold with a spacing of 0.2 and 4 from the edge (part 4, the owner's request of 27 November 2026) |

The table starts its first cell 6 points from the edge of the row (`DateCell.cellInset`), so the first cell adds 14 points before the day, and the ribbon reaches back to the edge with a negative padding, as `CategoryRibbon` does. Since part 4 both use one view, `Ribbon`, with one size, one font, and one fill, and the first column of the positions is as wide as the date column of a transaction, 95 points, so the ribbon ends in the gap before the name and the name starts 118 points from the edge, as in the transaction list. The second lines use the color `Palette.detail` of the app, and the profit, the loss, and the old day use `Palette.green`, `Palette.red`, and `Palette.warning`, whose values are the light values of the draft. The dark values of the draft differ a little from the system colors that these colors keep in dark mode, which measured with enough contrast in #607.

Every modifier sits in a cell, never on a row (#519). The header is outside the table.

### Default colors of the asset classes (part 1, editable in part 4)

Part 1 gave each class a color of the draft. In part 4 the owner asked that the ribbon of a position look exactly like the category ribbon of a transaction, so the defaults are the first eight colors of `CategoryColors.palette`, one for each class in the order of the menu: blue, orange, green, pink, purple, teal, yellow, and indigo. They are system colors, a little lighter in dark mode, as the colors of the categories are.

Every ribbon mutes its color toward gray, `color.mix(with: Color(white: 0.6), by: 0.5)` as the category ribbon did before, and so do the dot of a class in its heading and its share in the allocation, so a class looks the same everywhere. `RibbonColor.fill(of:)` in `Domain` computes this mix in OKLab, the space in which SwiftUI mixes two colors. The text of every ribbon is white at 0.95, as the category ribbon had it, for every color, by the owner's decision of 28 November 2026. The settings accept any color, as the category settings do, so a very light color that the user chose, such as #FFFFFF or #FFD60A, gives white text a low contrast, and that is the choice of the user.

`AssetClassColors` in `App/Sources/Views/Format.swift` holds the defaults next to `CategoryColors`. The color that the user chooses in part 4 wins over the default.

### The security number comes from the source (part 1)

The app already carries a national number in `Security.securityNumber`, and part 1 only shows it with the label "WKN". Nothing derives it, also not from the digits 4 to 9 of a German ISIN. The spec calls it the security number everywhere, also in the details of `defer-v0.1-follow-ups`, and "WKN" is only its label.

What hbci4java 4.1.17 delivers, read from the bytecode of `GVWPDepotList`, which parses field 35B of MT535 into `GVRWPDepotList.Entry.Gattung`:

- When the field starts with "ISIN ", hbci4java takes the rest of the first line as `isin`. When the second line starts with "/DE/", it takes the rest of that line as `wkn`. A number of another country, such as "/US/", stays out of `wkn` and becomes the start of `name`.
- When the field does not start with "ISIN ", hbci4java takes the first line from its fifth character as `wkn`, whatever its country code. "/US/123456789" gives `wkn` "123456789".
- The rest of the field is the name.

The helper sends `wkn` as hbci4java gives it (`position` in `Tools/FinTSHelper/FinTSHelper.java`), and `AccountResult.Position` maps it to `securityNumber`. So a FinTS position with an ISIN has a security number only when the bank sends a German one, and a position without an ISIN can have a foreign one. An extension sends `securityNumber`, which the web banking API ([ADR 0004](../../../docs/decisions/0004-moneymoney-compatible-extension-api.md)) defines as the WKN, and `ResultMapping` maps it the same way. The MoneyMoney migration takes over no positions.

The app shows every security number under "WKN". To show the label only for a German number, the app would need the country of the number, which hbci4java drops and an extension never sends, and hiding the number would lose what the source sent. `securityNumber` is also a key of `Holding.identify` for a position without an ISIN, so the helper keeps sending what hbci4java gives. A test of `FinTSConnectorTests` with a position without an ISIN and the `wkn` "123456789" pins this down.

### Sorting (part 1)

`PortfolioSort` in `Sources/Domain/PortfolioRows.swift` is a key and a direction. The keys are the seven header lines: the day of the quote, the name, the quantity, the purchase price, the last quote, the value, and the profit or loss. `PortfolioSort.sorted(_:currency:)` sorts the positions by the number of the key as the row shows it, with the value and the profit or loss in the currency of the account, and with nil for a missing value. A quote of 0 is the number 0. Positions with nil come last in both directions, and equal values keep the order by name in both directions. The sort is stable, so two positions of the same security in two portfolios keep the order of the ledger in both directions. Numbers in different currencies, and a percentage of a nominal amount next to a price, sort by their plain numbers, as a table of mixed rows does. Nil for the key means the order by name.

`AppModel.portfolioSort` keeps the choice while the user moves between portfolios. It is not saved, so the app starts with the order by name. `AppModel.sortPositions(by:)` computes the new order inside the change of `AppModel.replacingTable`, so a quick second click builds on the first, and the table starts over with the placeholder in between. In place, SwiftUI turns a new order into moves of rows and measures each moved row: the perf scenario "sort-many-positions" took 2.4 seconds to reverse 500 positions that way. A new table measures only the rows on screen.

A refresh of a sorted list can change the order without removing a row, such as new quotes in a list sorted by quote. `TransactionFilter.movesShownPositions(before:after:sort:currency:)`, next to `hidesShownPositions(before:after:)`, tells whether the positions that the list shows before and after the refresh stand in another order. When either rule holds, the refresh starts the table over, as a refresh that removes a shown position does (#135, #151).

### Opening a position (part 1, the comment line in part 2)

`AppModel.openedPosition` holds the table key and the ID of the open position, as `AppModel.revealedRow` holds its key, so a position of another view never shows as open, and nothing needs to clear it when the view changes. A plain click on a row opens its position, and a click on the open position closes it. A click with ⌘, ⇧, ⌃, or ⌥, a double click, and a click on a scroll bar open nothing. The table reports no click on a row that is selected already, so `PositionClickWatcher`, a view behind the table with its frame, watches the clicks of the window with a local monitor. It first checks that the click is inside its own frame, and it keeps a weak reference to its table, so a click elsewhere costs no search through the views. The keyboard moves the selection and leaves the open position alone.

Part 1 has no comments, so an open row looks like a closed one. The debug harness command `holdingclick <row>` hands a click to the watcher and to the window and logs the open position, so a check can see it, and `holdingsort <line>` does what a click on a line of the header does. Part 2 adds the comment line in the name cell: below the two lines, after a gap of 7 points, it shows the speech bubble and the comment, which runs over the columns to the right to the end of the value. The table measures a row with the ideal width of its cells and shows one line in a cell by default, so the line has a width of its own and no line limit. `CommentLine` gives the width: the width of the table less a classic scroll bar, the fixed columns before the name, and the insets. Only the open row reads it, so a new width of the window redraws that row and not the table. The table measures the new height of the row from its cells.

Part 1 opened a position on the mouse-down. Part 4 adds dragging positions onto a heading, and a drag would then open the position it starts on, so the opening moves to the mouse-up within the same row. The table tracks the mouse in a loop of its own until the button goes up or a drag starts, and a monitor of the window sees no event of that loop. So the watcher notes the row on the mouse-down and looks again when the run loop is back in its default mode: a drag that started in between counts in `AppModel.positionDrags` and opens nothing, a mouse-up over another row opens nothing, and when no loop took the mouse, a monitor waits for the mouse-up.

### Comments (part 2)

`Holding.comment` is an optional text. `Holding.identify` hands it from the stored position to the delivered one, as it hands `userAssetClass`, and clears it on every delivered position first, because no source sends a comment. A position whose quantity changes keeps its ID, so it keeps its comment. Migration `v36` adds the column `holding.comment`. `Store.setComment(_:ofHolding:)` and `Ledger.setComment(_:of:)` change it, in this order, through `AppModel`. The complete export writes the optional key `comment` of a holding, which does not change the format version (see [the export format](../../../docs/export-format.md)). `Holding.matches(_:)` also looks at the comment.

The menu command "Add Comment..." with ⇧⌘K opens the comment sheet of the selected position in a portfolio view, and of the selected transactions elsewhere. The sheet is the one of a transaction. A comment belongs to one position, so the command and the item of the context menu act only while one position is selected or clicked; with several, the context menu has no item and the command is disabled. `AppModel.selectedPositions` holds the selected positions for the command. A new comment that takes a position out of a search that found it by its old comment starts the table over, as a new asset class does. The speech bubble uses the note color of the draft, `Palette.note`.

### Filters (part 3)

`TransactionFilter` gets `gain`, with `.all`, `.gains`, and `.losses`, and `quote`, with `.all` and `.outdated`. `positions(of:)` applies both. The sign of a profit or loss comes from `Format.gainSign(_:)` of the amount as the row shows it, so a profit that rounds to 0,00 € is neither a gain nor a loss, and a position without a purchase price has no gain. "Outdated" uses `Holding.oldQuoteDays(in:)` of all positions of the view, and a quote whose amount is 0. `positionHints` gets one line for each active filter, in the order of the bar. `hidesShownPositions(before:after:)` already compares the shown positions, so a refresh that turns a gain into a loss starts the table over.

`resetHidden(in:)` leaves both filters alone, so they stay between views. The pin saves them and "Group by asset class" with the other filters of `FilterBar`, and turning the pin off sets them back, as it sets back the other filters. The filter "Asset class" is never saved, because its entries are the classes of the view.

The status line shows "n of m Portfolio Items" while a filter hides positions. A selection of two or more shows "k of n", the selected of the n shown positions, as the status line does today. The spec states both in "Count of a filtered portfolio" and in the modified "Sum of the selected positions".

### Asset classes as categories (part 4)

Migration `v37` adds the table `assetClassColor` with the raw value of a class and a color as hex text, and the complete export carries it. "Asset Class Settings..." at the end of the submenu "Asset Class" opens a sheet with one row for each class: its ribbon, its name, and the color control of the category settings. No other menu has the command, because the classes have no row in the sidebar.

"Group by asset class" is a switch in the filter bar. The headings stand in the cells of the first row of each class, as the headings of "Group transactions by account" do (#519), so the table keeps one row for each position and the rows carry no modifier. The sort applies inside each section. A heading accepts a drop of positions, which calls `AppModel.setAssetClass(_:of:)`.

⌘K opens a picker of the classes in a portfolio view, the same command that opens the category picker elsewhere.

`Allocation` in `Sources/Domain/PortfolioRows.swift` sums the values of all positions of the view by class and by currency, whatever the filters and the search show, with the share of each class in two places, and never converts a currency. The shares of a bar add up to exactly 100 %: each is rounded down, and the hundredths that are left go to the largest remainders, the first class in the order of the menu on a tie. The popover shows one stacked bar for each currency. Its button sits above the switch "D" and "M" in `App/Sources/Views/ChartArea.swift`, so the history chart keeps its place.

In a portfolio view "Pie Chart" is disabled in the View menu and in the toolbar, and the mode "Pie Chart" of the account views shows the history chart there. The view does not change the mode that the app remembers for account views, so "Giro" still shows its pie chart.

### One type for positions and transactions (part 5)

On 16 December 2026 the owner asked in the Release build 445 that a portfolio and an account look the same: the same font for every kind of text, a larger header in one style, clean icons in the chart corner, and the asset class from its ribbon as the category from its ribbon.

`ListFont` holds one font for each kind of text, and both tables use it. The sizes are those of the transaction list, which match the measures of MoneyMoney:

| Kind of text | Before in a position | Now in both |
|---|---|---|
| Name | 12.5 bold | 13 bold |
| ISIN and WKN, quantity, prices, comment | 11.5 | 13, as the purpose |
| Day of the quote | 11.5 | 12, as the booking date |
| Value | 14 semibold | 18 regular, as the amount |
| Profit or loss, unit of the quantity | 10.5 | 11, as the balance below an amount |
| Heading of a class | 11.5 semibold over 10.5 | 11 semibold over 11, as the heading of an account |
| Header | 10.5, the first lines medium, the second lines lighter | 12 (`Font.callout`) regular in `Palette.detail` for every line |

The header takes the size and the color of the labels of the filter bar right above it, 12 points. 13 points, the size of the row text, would compete with the names below it, and 11 points is the small system size that the owner found too small at 10.5. The transaction list has no header, as in MoneyMoney, so the header of the positions is the only one.

The gaps between the two lines of a cell are those of the transaction cells: 4 points under the name, 1 under the value, as under an amount, 5 under the day, as under the booking date, and 6 under the quantity, whose unit is smaller. Every second line of a row then stands on about one baseline, and a row of a position is 55 points high, as a row of a transaction.

The ribbon of a position is a control, as the category ribbon. `RibbonButton` holds what both share: the light under the pointer, the help tag, and the click. A click on the asset class ribbon opens the entries of the submenu "Asset Class" at the pointer. `AssetClassMenu.popUp` builds them on the click, with the marks of `AssetClassMenu.sharedChoice(of:)` that the submenu uses too, and each entry calls `AppModel.setAssetClass(_:of:)` as the submenu does. This is the way of `CategoryChoices.popUp`: a SwiftUI menu in every row would build its entries for every row. `PositionClickWatcher` opens a position on a plain click in its row, also on the ribbon, so it opens nothing for a click on the ribbon. It decides by the place of the click: the ribbon starts at the edge of the row, is `Ribbon.width` wide, and stands `PositionColumns.ribbonTop` below the top of the cells, which start below the heading of a class when the row has one. The pointer decides nothing, because the pointer can rest while a scroll moves a ribbon under it, and no hover event comes then, and a menu can swallow the event of the pointer that leaves the ribbon.

Two sizes change with the type, beyond the table above. The speech bubble of a comment had its own 10.5 points and now takes the 13 points of the name line, as the note icon of a transaction does. The mark of the order in the header grows from 7 to 8 points with the text.

The ribbon as a control costs time in the scenarios of many positions: each row now has a button with a tracking area, a help tag, and the state of the light in its first cell. In the Perf build on a loaded Mac, sorting took 144 ms in place of 108 ms, and grouping 296 ms in place of 221 ms. Both stay within the budget of 500 ms.

The owner looks at the app on displays without Retina. A border of 0.5 points covers half a pixel there, and SwiftUI draws it as a gray line at half strength over the edge of the fill, which looked grainy at the round corners of the allocation button and the switch "D" and "M" below it. The border is now one pixel of the display, `1 / displayScale`, so 0.5 points on Retina as before, and the fill is clipped to the shape one pixel inside, so no pixel of the fill lies under the edge of the border. Both shapes have circular corners. The outline symbol `chart.pie` read as a clock at 12 points without Retina, so the button shows `chart.pie.fill`. The hollow mark of an account without a bank access has a border of 1.5 points, which blurred without Retina too. It is now 1.5 points rounded to whole pixels: 3 on Retina, 2 without.

### The header in one line (part 6)

On 17 December 2026 the owner asked in the Release build 447 for the header of the positions in one line, or else for another presentation. Measured in that build at 1280 by 820 points and at the narrowest window of 900 points, with the sidebar 328 points wide: no label wrapped, but "Purchase price" stood over "Last quote" and "Value" over "Profit/Loss", so the header took two lines. At 900 points the header also stood out of line with the cells, because its name column grew narrower than the 160 points of the table, and the table scrolled sideways while the header did not.

A column with two values now names both in one line, the value of the first line first, apart by a dot: "Purchase · Quote" and "Value · Profit/Loss", in German "Kaufpreis · Kurs" and "Wert · Gewinn/Verlust". Each label still sorts by its own value. The two full names do not fit: in 12 points "Purchase price · Last quote" is 155 points and "Kaufpreis · Letzter Kurs" 133, and the column is 104. A wider column would take the room from the name column, which is at its narrowest at 900 points. So "Purchase" and "Quote" stand for the two prices, "Kurs" in German as in "Kursdatum", and their help tags give the full names. The labels in 12 points with the 14 points of the dot:

| Column | Width for the text | English | German |
|---|---|---|---|
| Prices | 104 | 101 | 93 |
| Value and profit or loss | 132 (146 less the 14 at the right end) | 106 | 126 |

The mark of the order of the first label stands in place of the dot, so neither label moves when the order changes, and the mark of the second label stands in the gap after the column, as for every other label. The dot is 14 points wide because the mark is 10 points wide and needs space from the next label.

The header keeps the narrowest name column of the table, 160 points, and takes no width from the view, so a table wider than the window cuts both on the right at the same place. The view of the table reports how far its clip view is scrolled sideways, and the header moves by that much. The scroll view of the table reaches under the sidebar, so the content starts at the left inset of the clip view, and the offset counts from there. Only the header reads the offset, through `HeaderScroll`, so a scroll draws no row again.

### The narrowest window (part 7)

On 17 December 2026 the owner asked for a portfolio view that is clean at every width of the window, in English and German, after part 6 reported three problems in the narrowest window of 900 points. Measured in harness snapshots of 4e2efd3 with the sidebar 328 points wide:

- The view beside the sidebar is 572 points wide. The table with its narrowest name column is 655 points: the inset of 6 at both ends, the columns of 95, 160, 70, 104, and 146, and four gaps of 17. So the value column was cut, and the user had to scroll sideways. Without the name column the table takes 495 points, which leaves 77 points for the names, and 62 with a scroll bar that always shows.
- The German filter bar is wider than the view, so the whole German view stood out of the window on the right, and "Group by asset class" wrapped into three lines in English.
- "WKN 123456" ran into "shares", because the line of the ISIN and the WKN kept its full width.

A minimum width on the portfolio view does not make the split view narrow the sidebar: the sidebar floats over the detail view, which spans the whole window. In a prototype with a minimum of 655 points, the sidebar stayed 328 points wide and the detail view grew to 963 points, so the view stood 63 points out of the window.

So the main window is now at least 1000 points wide: the sidebar at its default width of 328 points, the table at its narrowest of 655 points, and 15 points for a scroll bar that always shows, 998 points in all. A sidebar that the user makes wider than its default still leaves the table narrower than its columns, and the table then scrolls sideways with its header, as part 6 built.

The switch "Group by asset class" shows its name where the name fits in one line, and else an icon with the name in its help tag, as the pin of the transactions. The short German name "Gruppieren" did not fit: at 1000 points the German view stood about 13 points out of the window, and the class "Kryptowährungen" in the filter "Anlageklasse" makes the bar 18 points wider than "Alle anzeigen". With the icon the German bar fits at 1000 points, also with "Kryptowährungen": the balance of the header ends 17.5 points from the right edge, as in English.

The ISIN and the WKN are now one text, so a narrow name column ends the line with an ellipsis inside the column. A name that the column cuts shows its full name in its help tag.

### The purchase price (part 8)

On 17 December 2026 the owner decided for v0.1 that the user adds, changes, and clears the purchase price of a position, and that a refresh keeps it. Banks deliver wrong purchase prices, and until now each refresh replaced the price that the migration brought over.

A position keeps one purchase price, `Holding.purchasePrice`, which the database already stores in `purchasePrice`, `purchasePriceCurrency`, and `purchaseDay`. So the schema does not change: no second price, no mark of who entered it, and no migration. The complete export writes the one price as before.

`PurchasePriceEditor` in `Domain` holds the arithmetic of the editor, pure and tested. A position is a rate when its price is a percentage, or without a price when its quote is a percentage or its quantity a nominal amount in a currency (`Holding.purchaseIsRate`). The factor is the quantity, or the nominal amount divided by 100 for a rate. On opening, the per-unit field shows the stored price when it is zero or more, and the total the price times the factor when the factor is above 0. On closing, the chosen field decides alone: a per-unit value of zero or more is the price and a negative one removes it, a total is divided by the factor and a negative one gives 0, a factor of 0 makes a total change nothing, and an empty field removes the price. The fields show the price with up to 8 places and the total in the places of its currency. Closing gives `PurchasePriceEditor.Entry`: `unchanged`, or a price to store, nil to remove it. A text that the user did not change is `unchanged`, so a rounded total or a long price is never written back rounded, and an untouched field never writes the price of the opening over one that a refresh brought meanwhile. A text that does not read as a number is `unchanged` too, and so is a price whose purchase value or profit does not fit, which `Holding.amountsFit(in:)` checks as at every source. Such a text shows in red. `AppModel.setPurchasePrice(_:ofPosition:)` writes nothing for a price equal to the stored one.

The currency of a share is the currency of its stored price, else of its market value, else of the account. A stored price in US dollars on a share that the bank values in euros thus stays in dollars: the fields show the stored number, and the editor never stores 95 euros for 95 dollars.

`Holding.identify` carries the price over in a refresh. A delivered position that takes the ID of a stored one, by ISIN, security number, or name as before, keeps the stored price when the quantity is equal and the bank sends no price or one in the same currency, a percentage counting as one currency. It takes the price of the bank, also none, when the quantity changed, and the price of the bank when its currency differs or none is stored. The rule applies to every stored price, whoever entered it, because there is only one. Among the free stored positions of one key, such as two lots of one ISIN, a delivered position takes the first one with its quantity, and else the first one, so lots that the bank sends in another order keep their own IDs, comments, and prices. Two lots with the same quantity carry the same values, so their order does not matter. `AppModel.removesShownRows` previews a refresh through the same function, so a list under "Gains" starts over exactly when the stored result leaves it. A migration that runs again over stored positions goes through the same function.

`Store.setPurchasePrice(_:ofHolding:)` writes the three columns, and `Ledger.setPurchasePrice(_:of:)` then changes the position, in this order, through `AppModel`. A new price can take the position out of "Gains" or move it in a list sorted by the purchase price or the profit, so such a change runs inside `replacingTable`, as a new comment does. The row, the total in the header, and the totals of the asset classes read the ledger, so they show the new profit at once.

The popover. `AppModel.purchasePriceEditor` holds the position and the table key, as `openedPosition` does, and the purchase price cell of that row presents the popover with its arrow at the price. The cell and not the row carries the modifier, so a change redraws only the price cells on screen. SwiftUI reports no disappearance of the content of a popover in a table cell (tested: `onDisappear` never ran), so the popover keeps what closing stores in `AppModel.purchaseEntry` on every key, and clearing `purchasePriceEditor` stores it. Return clears it, and so does the binding of the popover when a click outside closes it, a new editor for another position, and a change of the view. Escape drops the entry first, so it stores nothing. The entry keeps the editor that made it, and clearing stores it only while `PurchasePriceEditor.isCurrent(_:accountCurrency:)` finds the quantity, the currencies, and the price of the opening in the ledger. A refresh that changes one of them closes the popover without storing, because its fields show values that the position no longer has: 900 € typed for 40 units would else store 22,50 € for 45 units. Each line has a radio group with one entry, which shows chosen while the selection is its tag, so the label, the field, and the sign line up in a grid. A field that does not read as a number shows in red, as an amount field does.

The double click. `PositionClickWatcher` gets every mouse-down of the window. A plain click with the click count 1 opens or closes the position on the mouse-up, as before. The second mouse-down of a double click has the click count 2. The first click can close a comment line, so the row grows shorter and the second click can land on the next row. So the watcher keeps the position of the first mouse-down and edits that one. The second click goes through the same checks as a single click: it opens the editor once the button goes up in the same row, and not when a drag started, so a press and drag onto the heading of a class opens nothing. The first click has opened or closed the position by then, and the second click does not toggle it again, so the comment line changes once. A wait for a possible second click before a single click acts would delay every opening of a position by the double-click interval of the system, up to a few tenths of a second. A double click on a ribbon or on the heading of a class opens no editor, as a single click there opens nothing.

Escape. The popover has no cancel button, so Escape is the one way to leave it without a change, as in other popovers of macOS. Return and a click outside store.

## Risks / Trade-offs

- A sidebar wider than its default in the narrowest window can leave the table narrower than its columns, and the German filter bar wider than the view. The user can make the window wider or the sidebar narrower.
- The columns of the positions can no longer be resized or moved, because the header is drawn outside the table. The draft has no resized columns, and the transaction table has hidden headers too.
- `PositionClickWatcher` reads the clicks of the window, which a future SwiftUI version could offer as a click action of a row. Until then it is the one place that knows about `NSTableView`. A click that the debug harness sends never passes the monitor of the window, so the harness hands it to the watcher directly, and only a click of a person checks the monitor.
- A bank that sends a foreign national number without an ISIN shows it under "WKN", because hbci4java keeps it as `wkn`. No recorded answer of a bank shows this. The bank tests of issue #11 can check it.
- The refresh keeps a stored price of the bank too when the bank sends a new one for the same quantity in the same currency. A bank that corrects its own price without a purchase or a sale shows the old price until the quantity changes or the user clears it.
- The popover stores through `AppModel.purchaseEntry` and not through the life of its view. A future SwiftUI that reports the disappearance would allow the simpler form.
- OpenSpec applies this delta only after the changes that it modifies are archived, in the order of the context.
- Saved searches do not keep the portfolio filters, against the text of #612, because a saved search shows no positions. The owner confirms this before part 3.
