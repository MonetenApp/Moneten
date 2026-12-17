# Spec Delta

## ADDED Requirements

### Requirement: Space at the left edge

The app SHALL start the text of the rows, of the column header, and of the filter bar of a portfolio view 20 points from the left edge of the list.

#### Scenario: Rows, header, and filter bar

- **GIVEN** a portfolio with the position "Musterwerke AG"
- **WHEN** the user opens the portfolio
- **THEN** the filter "Asset class", the header "Quote date", and the day of the quote of "Musterwerke AG" each start 20 points from the left edge

### Requirement: Asset class ribbon

The app SHALL show the asset class of a position as a ribbon below the day of the quote, from the left edge of the row, that looks like the category ribbon of a transaction: the same size, the color of the class muted toward gray as the color of a category is, and the name of the class in capitals in white, as the name of a category is.

#### Scenario: Ribbon of a share

- **GIVEN** the position "Musterwerke AG" with the class "Stocks"
- **WHEN** the user opens the portfolio
- **THEN** the row shows the ribbon "STOCKS" in the muted color of "Stocks" below the day of the quote
- **AND** the ribbon is as wide and as high as the ribbon of a category in the transaction list

### Requirement: Asset class ribbon lights up under the pointer

The app SHALL show the asset class ribbon of a position lighter while the pointer is over it, so that it reads as a control, as the category ribbon of a transaction does.

#### Scenario: Pointer over the ribbon

- **GIVEN** the position "Musterwerke AG" with the ribbon "STOCKS"
- **WHEN** the user moves the pointer over the ribbon
- **THEN** the ribbon shows lighter
- **AND** after the pointer leaves it the ribbon shows in the muted color of "Stocks" again

### Requirement: Asset class from the ribbon

The app SHALL open the entries of the submenu "Asset Class" at the pointer when the user clicks the asset class ribbon of a position. The entries have the same marks and work as the same entries of the submenu.

#### Scenario: Choose a class with the ribbon

- **GIVEN** the position "Anleihe Musterland 2030" with the class "Bonds" from its source
- **WHEN** the user clicks its ribbon "BONDS"
- **THEN** a menu at the pointer lists "Automatic", the eight classes, and "Asset Class Settings...", and marks "Automatic"
- **AND** after the user chooses "Stocks" the row shows the ribbon "STOCKS"

### Requirement: Ribbon choice for the selected positions

The app SHALL apply a choice from the asset class ribbon of a row that is one of two or more selected positions to all selected positions, and a choice from the ribbon of any other row only to the position of that row.

#### Scenario: Ribbon of a selected row

- **GIVEN** the user selects the positions "Musterwerke AG" and "Beispiel Welt ETF"
- **WHEN** the user clicks the ribbon of "Musterwerke AG" and chooses "ETFs"
- **THEN** both positions have the class "ETFs"

#### Scenario: Ribbon of a row outside the selection

- **GIVEN** the user selects the positions "Musterwerke AG" and "Beispiel Welt ETF"
- **WHEN** the user clicks the ribbon of "Anleihe Musterland 2030" and chooses "Bonds"
- **THEN** only "Anleihe Musterland 2030" has the class "Bonds" as the user's choice

### Requirement: A click on the ribbon does not open the position

The app SHALL neither open nor close a position when the user clicks its asset class ribbon. A click elsewhere in the row opens or closes it as before.

#### Scenario: The click does not open the position

- **GIVEN** the position "Musterwerke AG" with the comment "Langfristig halten" is closed
- **WHEN** the user clicks its ribbon and closes the menu with Escape
- **THEN** the row does not show the comment line

#### Scenario: A click beside the ribbon opens the position

- **GIVEN** the position "Musterwerke AG" with the comment "Langfristig halten" is closed
- **WHEN** the user clicks the row 2 points right of the end of its ribbon
- **THEN** the row shows the comment line "Langfristig halten"

### Requirement: One font for each kind of text in positions and transactions

The app SHALL show the same kind of text in the rows of a portfolio and of an account in the same font: a name in 13 points bold, other text such as the ISIN or the purpose in 13 points, a day in 12 points, a value or an amount in 18 points, and the line below it in 11 points.

#### Scenario: A position next to a transaction

- **GIVEN** the position "Musterwerke AG" with the value 1.000,00 € and the profit +200,00 €, and the transaction "REWE Markt" of −42,50 € in "Girokonto"
- **WHEN** the user opens the portfolio and then "Girokonto"
- **THEN** "Musterwerke AG" and "REWE Markt" both show in 13 points bold
- **AND** 1.000,00 € and −42,50 € both show in 18 points
- **AND** "+200,00 €" and the balance below −42,50 € both show in 11 points
- **AND** both rows are 55 points high

### Requirement: Day of the last quote

The app SHALL show the day of the last quote of a position in the first line of its row. When the day is older than the newest quote day among the positions of the same portfolio, the day and the last quote show in the warning color. A position without a day of the quote leaves the line empty.

#### Scenario: Current and old quotes

- **GIVEN** a portfolio with two positions quoted on 27.11.2026 and the position "Ostsee Rohstoff ADR" quoted on 03.03.2022
- **WHEN** the user opens the portfolio
- **THEN** the two positions show "27.11.2026" in the color of the second lines
- **AND** "Ostsee Rohstoff ADR" shows "03.03.2022" and its last quote in the warning color

#### Scenario: Quote without a day

- **GIVEN** an extension returns the security "Bitcoin" with the price 60000 and no day of the price
- **WHEN** the user opens the portfolio
- **THEN** the first line of the row of "Bitcoin" is empty, and the ribbon stands at its place below it

### Requirement: Security numbers below the name

The app SHALL show below the name of a position its ISIN after the label "ISIN", and its security number after the label "WKN". Each shows only when the source sends it. The security number is the national number that the source sends, and the app never derives it from an ISIN. A line wider than the name column ends with an ellipsis inside the column.

#### Scenario: ISIN and security number from the bank

- **GIVEN** the bank sends the position "Musterwerke AG" with the ISIN DE000MUST001 and the security number MUST00
- **WHEN** the user opens the portfolio
- **THEN** the line below the name reads "ISIN DE000MUST001  WKN MUST00"

#### Scenario: Only an ISIN

- **GIVEN** the bank sends the position "Weltindex UCITS ETF" with the ISIN IE00WELT0003 and no security number
- **WHEN** the user opens the portfolio
- **THEN** the line below the name reads "ISIN IE00WELT0003" and shows no "WKN"

#### Scenario: Foreign number without an ISIN

- **GIVEN** the bank sends the position "Muster Inc." without an ISIN and with the line "/US/123456789" as its number
- **WHEN** the user opens the portfolio
- **THEN** the line below the name reads "WKN 123456789"

#### Scenario: Extension with a security number

- **GIVEN** an extension returns the security "Beispiel Chemie AG" with the ISIN DE000BSPC002 and the security number BSPC00
- **WHEN** the refresh ends
- **THEN** the line below the name reads "ISIN DE000BSPC002  WKN BSPC00"

#### Scenario: Narrowest name column

- **GIVEN** the position "Musterwerke AG" of 40 shares with the ISIN DE000MUST001 and the security number MUST00, and a name column 160 points wide
- **WHEN** the user opens the portfolio
- **THEN** the line below the name starts with "ISIN DE000MUST001" and ends with an ellipsis inside the name column
- **AND** no part of the line stands over "shares" in the column of the quantity

### Requirement: Full name in the help tag

The app SHALL end the name of a position with an ellipsis when it is wider than the name column, and SHALL show the full name in the help tag of the name.

#### Scenario: Long name

- **GIVEN** the position "Anleihe Musterland 2030 Serie A" and a name column 160 points wide
- **WHEN** the pointer rests on the name
- **THEN** the name ends with an ellipsis inside the name column
- **AND** the help tag reads "Anleihe Musterland 2030 Serie A"

### Requirement: Column header in one line

The app SHALL show above the positions a header in one line that names each column: "Quote date", "Name", "Quantity", "Purchase · Quote", and "Value · Profit/Loss". A column with two values names both, the value of its first line first, apart by a dot. Every label of the header shows in the font of the filter bar, 12 points, in one weight and one color, and stands above its column at every width of the window.

#### Scenario: Header of a portfolio

- **GIVEN** a portfolio with 5 positions
- **WHEN** the user opens the portfolio
- **THEN** the header shows one line that reads "Quote date", "Name", "Quantity", "Purchase · Quote", and "Value · Profit/Loss"
- **AND** "Quote date" and "Quote" show in 12 points in the same weight and color as the label "Asset class:" of the filter bar

#### Scenario: Narrowest window

- **GIVEN** the window is 1000 points wide and the sidebar 328 points
- **WHEN** the user opens a portfolio with the position "Musterwerke AG" of 40 shares
- **THEN** each label of the header shows in one line
- **AND** "Quantity" ends where 40 ends

#### Scenario: Table scrolled to the right

- **GIVEN** the sidebar is so wide that the rest of the window is narrower than the columns of the table
- **WHEN** the user scrolls the table 60 points to the right
- **THEN** the header moves 60 points to the left with the table, and "Quantity" still ends where 40 ends

#### Scenario: Full names in the help tags

- **GIVEN** the header of a portfolio
- **WHEN** the pointer rests on "Purchase" and then on "Quote"
- **THEN** the help tags read "Purchase price" and "Last quote"

### Requirement: Every column in the narrowest window

The app SHALL keep the main window at least 1000 points wide, so that a portfolio view beside the sidebar at its default width of 328 points shows every column of the positions without a sideways scroll, also when the scroll bars always show.

#### Scenario: Narrowest window with a scroll bar that always shows

- **GIVEN** the scroll bars always show, the sidebar is 328 points wide, and the portfolio "Depot" holds the position "Musterwerke AG" worth 1.000,00 €
- **WHEN** the user makes the window as narrow as it goes
- **THEN** the window is 1000 points wide
- **AND** the value 1.000,00 € shows in full, 20 points left of the scroll bar, without a sideways scroll

### Requirement: Sort positions by a header label

The app SHALL sort the positions by the value of a header label when the user clicks it, in ascending order, and in descending order on the next click on the same label. The header marks the label and the direction right of the label.

#### Scenario: Sort by value

- **GIVEN** a portfolio with positions worth 50.129,60 €, 130.100,40 €, and 4.955,00 €
- **WHEN** the user clicks "Value" in the header
- **THEN** the rows show 4.955,00 €, 50.129,60 €, and 130.100,40 €
- **AND** the header marks "Value" as ascending

#### Scenario: Second click

- **GIVEN** the list is sorted by "Value" in ascending order
- **WHEN** the user clicks "Value" again
- **THEN** the rows show 130.100,40 €, 50.129,60 €, and 4.955,00 €

#### Scenario: Two values in one column

- **GIVEN** a portfolio with "Musterwerke AG" bought at 156,15 € and quoted at 77,60 €, and "Beispiel Chemie AG" bought at 191,83 € and quoted at 458,10 €
- **WHEN** the user clicks "Quote" in the header
- **THEN** "Musterwerke AG" comes first
- **AND** the header marks "Quote" and not "Purchase"

#### Scenario: Mark of the first of two labels

- **GIVEN** the header reads "Purchase · Quote"
- **WHEN** the user clicks "Purchase"
- **THEN** the mark of the order stands between "Purchase" and "Quote" in place of the dot
- **AND** "Purchase" and "Quote" keep their places

### Requirement: Missing and equal values in a sorted list

The app SHALL put a position without the value of the sorted label last, in both directions, and keep positions with the same value in the order by name, in both directions. A last quote of 0, which the row shows as "–", sorts as 0.

#### Scenario: Position without a purchase price

- **GIVEN** a portfolio with a position without a purchase price and two positions with purchase prices
- **WHEN** the user clicks "Purchase" once and then again
- **THEN** the position without a purchase price is the last row both times

#### Scenario: Same day of the quote

- **GIVEN** "Anleihe Musterland", "Beispiel Chemie AG", and "Musterwerke AG", all quoted on 27.11.2026
- **WHEN** the user clicks "Quote date" once and then again
- **THEN** the rows show "Anleihe Musterland", "Beispiel Chemie AG", and "Musterwerke AG" both times

#### Scenario: Quote of zero

- **GIVEN** "Ostsee Rohstoff ADR" quoted at 0,00 € and "Musterwerke AG" quoted at 77,60 €
- **WHEN** the user clicks "Quote"
- **THEN** "Ostsee Rohstoff ADR" with "–" comes first

### Requirement: The order of the positions stays across views

The app SHALL keep the order that the user chose in the header while the user opens other portfolios and other views, until the app quits. After a start the positions show in the order by name.

#### Scenario: Another portfolio

- **GIVEN** the user sorted the portfolio "Depot" by "Value" in descending order
- **WHEN** the user opens the portfolio "Zweitdepot"
- **THEN** its positions show by value in descending order, and the header marks "Value"

#### Scenario: Restart

- **GIVEN** the user sorted the positions by "Value"
- **WHEN** the user quits the app and opens it again
- **THEN** the positions show in the order by name, and no header label is marked

### Requirement: Open a position

The app SHALL open a position when the user clicks it. The row of an open position grows and shows the comment of the position below its two lines, over the full width of the row, without a separator line and with a small gap. A second click on the position, or a click on another position, closes it. A position without a comment keeps the height of its row.

#### Scenario: Open and close

- **GIVEN** the position "Musterwerke AG" has the comment "Nachkaufen unter 70 €."
- **WHEN** the user clicks "Musterwerke AG"
- **THEN** its row shows "Nachkaufen unter 70 €." below the two lines, from the start of the name to the right end of the row
- **AND** a second click on "Musterwerke AG" hides the comment again

#### Scenario: Click on another position

- **GIVEN** "Musterwerke AG" is open and "Weltindex UCITS ETF" has the comment "Sparplan 500 € am 1."
- **WHEN** the user clicks "Weltindex UCITS ETF"
- **THEN** the row of "Musterwerke AG" shows no comment
- **AND** the row of "Weltindex UCITS ETF" shows "Sparplan 500 € am 1."

### Requirement: Comment on a position

The app SHALL let the user add, change, and remove the comment of a position with "Add Comment..." or "Edit Comment..." in its context menu and with ⇧⌘K, in the same sheet as the comment of a transaction. An empty comment removes it.

#### Scenario: Add a comment

- **GIVEN** the position "Musterwerke AG" has no comment
- **WHEN** the user chooses "Add Comment..." in its context menu, types "Nachkaufen unter 70 €.", and confirms
- **THEN** the position has the comment "Nachkaufen unter 70 €."
- **AND** its context menu shows "Edit Comment..."

#### Scenario: Remove a comment

- **GIVEN** the position "Musterwerke AG" has the comment "Nachkaufen unter 70 €."
- **WHEN** the user presses ⇧⌘K, deletes the text, and confirms
- **THEN** the position has no comment

### Requirement: Comment mark

The app SHALL show a speech bubble in the color of a note right after the name of a position that has a comment. When the pointer rests on the bubble, the app shows the comment as a tooltip.

#### Scenario: Position with a comment

- **GIVEN** the position "Weltindex UCITS ETF" has the comment "Sparplan 500 € am 1."
- **WHEN** the user rests the pointer on the speech bubble after its name
- **THEN** the tooltip reads "Sparplan 500 € am 1."

### Requirement: A comment survives a refresh

The app SHALL keep the comment of a position when a refresh delivers the position again, also with another quantity. A position that leaves the portfolio takes its comment with it, and a security that comes back later has no comment.

#### Scenario: Refresh with a new quote

- **GIVEN** the position "Musterwerke AG" has the comment "Nachkaufen unter 70 €."
- **WHEN** a refresh delivers "Musterwerke AG" with a new quote
- **THEN** the position still has the comment "Nachkaufen unter 70 €."

#### Scenario: Quantity changed

- **GIVEN** the portfolio shows 40 units of "Musterwerke AG" with the comment "Sparplan"
- **WHEN** a refresh delivers 45 units of the security with the same ISIN
- **THEN** the row shows the quantity "45" and still has the comment "Sparplan"

#### Scenario: Sold and bought again

- **GIVEN** the position "Musterwerke AG" has the comment "Nachkaufen unter 70 €."
- **WHEN** a refresh delivers the portfolio without "Musterwerke AG", and a later refresh delivers it again
- **THEN** the position has no comment

### Requirement: Comments in the complete export

The app SHALL write the comment of each position into the complete export and read it back when it imports the file.

#### Scenario: Export and import

- **GIVEN** the position "Musterwerke AG" has the comment "Nachkaufen unter 70 €."
- **WHEN** the user exports all data and imports the file into an empty database
- **THEN** the position "Musterwerke AG" has the comment "Nachkaufen unter 70 €."

### Requirement: Purchase price command of a position

The app SHALL show "Add Purchase Price..." in the context menu of one position without a purchase price, and "Edit Purchase Price..." for one with a purchase price, right after the comment item. With two or more positions selected, the menu has neither item. The command has no key equivalent and no item in the menu bar.

#### Scenario: Position without a purchase price

- **GIVEN** 12,3456 units of "Beispiel Welt ETF" without a purchase price
- **WHEN** the user opens the context menu of the position
- **THEN** the menu shows "Add Purchase Price..." right after "Add Comment..."

#### Scenario: Position with a purchase price

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user opens the context menu of the position
- **THEN** the menu shows "Edit Purchase Price..."

#### Scenario: Two positions selected

- **GIVEN** the user selected "Musterwerke AG" and "Beispiel Welt ETF"
- **WHEN** the user opens the context menu
- **THEN** the menu shows neither "Add Purchase Price..." nor "Edit Purchase Price..."

### Requirement: Purchase rate command of a bond

The app SHALL name the command "Add Purchase Rate..." or "Edit Purchase Rate..." for a position whose purchase price is a percentage of the nominal amount, and for a position without a purchase price whose quote is a percentage or whose quantity is a nominal amount in a currency.

#### Scenario: Bond with a purchase rate

- **GIVEN** the nominal amount 5.000,00 € of "Anleihe Musterland 2030" with the purchase rate 97,00 %
- **WHEN** the user opens the context menu of the position
- **THEN** the menu shows "Edit Purchase Rate..."

#### Scenario: Bond without a purchase rate

- **GIVEN** the nominal amount 5.000,00 € of "Anleihe Musterland 2030" with the quote 98,50 % and no purchase price
- **WHEN** the user opens the context menu of the position
- **THEN** the menu shows "Add Purchase Rate..."

### Requirement: Double click opens the purchase price editor

The app SHALL open the purchase price editor of a position when the user double-clicks its row. The first click of the double click opens or closes the position as a single click does, and the second click leaves it as it is.

#### Scenario: Double click on a closed position

- **GIVEN** "Musterwerke AG" has the comment "Sparplan" and is closed
- **WHEN** the user double-clicks the row of "Musterwerke AG"
- **THEN** the purchase price editor of "Musterwerke AG" opens
- **AND** the row shows "Sparplan" below its two lines

#### Scenario: First click closes a comment line

- **GIVEN** "Beispiel Welt ETF" is open with the comment "Sparplan" and "Muster Inc." is the next row
- **WHEN** the user double-clicks the lower part of the row of "Beispiel Welt ETF", so the second click lands on "Muster Inc." after the comment line closed
- **THEN** the purchase price editor of "Beispiel Welt ETF" opens

#### Scenario: Drag on the second click

- **GIVEN** "Group by asset class" is on
- **WHEN** the user clicks "Musterwerke AG", presses the button again, and drags the position onto the heading of "Bonds"
- **THEN** no purchase price editor opens

### Requirement: Purchase price editor

The app SHALL edit the purchase price in a popover at the row of the position, with two radio buttons: "Purchase price:" for the price of one unit and "Purchase amount:" for the total. The popover has no button and no field for a date.

#### Scenario: Open the editor

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user chooses "Edit Purchase Price..." in its context menu
- **THEN** a popover at the row shows "Purchase price:" and "Purchase amount:" with a radio button each
- **AND** it shows no button and no date

### Requirement: Only the chosen field takes input

The app SHALL let only the field of the chosen radio button of the purchase price editor take input.

#### Scenario: Choose the total

- **GIVEN** the editor of 40 units of "Musterwerke AG" is open with "Purchase price:" chosen
- **WHEN** the user chooses "Purchase amount:"
- **THEN** the field of "Purchase amount:" takes input
- **AND** the field of "Purchase price:" takes none

### Requirement: Closing the purchase price editor

The app SHALL store the entry of the editor when the user presses Return or clicks outside the popover, and close the popover. Escape closes the popover and stores nothing.

#### Scenario: Return

- **GIVEN** the editor of "Musterwerke AG" without a purchase price is open
- **WHEN** the user types "20" under "Purchase price:" and presses Return
- **THEN** the popover closes and the row shows the purchase price 20,00 €

#### Scenario: Click outside

- **GIVEN** the editor of "Musterwerke AG" without a purchase price is open
- **WHEN** the user types "20" under "Purchase price:" and clicks another row
- **THEN** the popover closes and the row shows the purchase price 20,00 €

#### Scenario: Escape

- **GIVEN** the editor of "Musterwerke AG" with the purchase price 20,00 € is open
- **WHEN** the user types "25" under "Purchase price:" and presses Escape
- **THEN** the popover closes and the row still shows the purchase price 20,00 €

### Requirement: A refresh closes an open purchase price editor

The app SHALL close the purchase price editor and store nothing when a refresh changes the quantity, the currency, or the purchase price of its position while the editor is open.

#### Scenario: New quantity with the total chosen and untouched

- **GIVEN** the editor of 40 units of "Musterwerke AG" with the purchase price 20,00 € is open with "Purchase amount:" chosen and not changed
- **WHEN** a refresh delivers 45 units with the purchase price 21,00 €
- **THEN** the popover closes
- **AND** the row shows the purchase price 21,00 €

#### Scenario: New quantity with a typed total

- **GIVEN** the editor of 40 units of "Musterwerke AG" is open with 900,00 typed under "Purchase amount:"
- **WHEN** a refresh delivers 45 units with the purchase price 21,00 €
- **THEN** the popover closes
- **AND** the row shows the purchase price 21,00 €, not 22,50 €

#### Scenario: New quote only

- **GIVEN** the editor of 40 units of "Musterwerke AG" with the purchase price 20,00 € is open with "22" typed under "Purchase price:"
- **WHEN** a refresh delivers 40 units with the purchase price 20,00 € and a new quote
- **THEN** the popover stays open
- **AND** Return stores the purchase price 22,00 €

### Requirement: Purchase rate in the editor

The app SHALL label the per-unit field of a bond "Purchase rate:" with a percent sign after the field, and show the purchase amount in the currency of the nominal amount.

#### Scenario: Open the editor of a bond

- **GIVEN** the nominal amount 5.000,00 € of "Anleihe Musterland 2030" with the purchase rate 97,00 %
- **WHEN** the user opens its editor
- **THEN** "Purchase rate:" shows 97,00 with a percent sign after the field
- **AND** "Purchase amount:" shows 4850,00 with the euro sign after the field

### Requirement: Currency of the purchase price fields

The app SHALL show both fields of a share in the currency of its stored purchase price. Without a purchase price, both fields are in the currency of the market value of the position, or else in the account currency.

#### Scenario: Share without a purchase price

- **GIVEN** a position with the market value 1.249,99 € and no purchase price
- **WHEN** the user opens its editor
- **THEN** both fields have the euro sign after them

#### Scenario: Purchase price in US dollars

- **GIVEN** 15 units of "Muster Inc." with the market value 1.666,67 € and the purchase price 95,146858 USD
- **WHEN** the user opens its editor
- **THEN** "Purchase price:" shows 95,146858 and both fields have the dollar sign after them

### Requirement: Values when the purchase price editor opens

The app SHALL show the stored purchase price in the per-unit field and the price times the factor in the amount field when the editor opens. The factor is the number of units, or the nominal amount divided by 100 for a rate. Without a purchase price both fields are empty.

#### Scenario: Price and amount

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user opens its editor
- **THEN** "Purchase price:" shows 20,00 and "Purchase amount:" shows 800,00

#### Scenario: No purchase price

- **GIVEN** "Beispiel Welt ETF" without a purchase price
- **WHEN** the user opens its editor
- **THEN** both fields are empty

### Requirement: A change of the radio button shows the opening values

The app SHALL leave the other field of the purchase price editor as it is while the user types, and show the values of the opening in both fields again when the user chooses the other radio button.

#### Scenario: Change of the radio button

- **GIVEN** the editor of 40 units of "Musterwerke AG" with the purchase price 20,00 € is open
- **WHEN** the user types "22" under "Purchase price:" and chooses "Purchase amount:"
- **THEN** "Purchase price:" shows 20,00 and "Purchase amount:" shows 800,00

### Requirement: Store the price of one unit

The app SHALL store the per-unit value as the purchase price when the editor closes with "Purchase price:" chosen and a value of zero or more. A negative value removes the purchase price. An empty field removes it. A value that equals the stored price changes nothing.

#### Scenario: New price

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user enters 22,50 under "Purchase price:" and presses Return
- **THEN** the row shows the purchase price 22,50 €

#### Scenario: Negative price

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user enters -5 under "Purchase price:" and presses Return
- **THEN** the row shows no purchase price

#### Scenario: Empty price field

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user empties "Purchase price:" and presses Return
- **THEN** the row shows no purchase price

#### Scenario: Unchanged price

- **GIVEN** 15 units of "Muster Inc." with the purchase price 95,146858 USD
- **WHEN** the user opens its editor and presses Return without a change
- **THEN** the stored purchase price is still 95,146858 USD

### Requirement: Store the purchase amount

The app SHALL store the purchase amount divided by the factor as the purchase price when the editor closes with "Purchase amount:" chosen and an amount of zero or more. A negative amount stores the purchase price 0. With a factor of 0 an amount changes nothing. An empty field removes the purchase price.

#### Scenario: Amount of a share

- **GIVEN** 40 units of "Musterwerke AG" without a purchase price
- **WHEN** the user chooses "Purchase amount:", enters 900,00, and presses Return
- **THEN** the row shows the purchase price 22,50 €

#### Scenario: Amount of a bond

- **GIVEN** the nominal amount 5.000,00 € of "Anleihe Musterland 2030" without a purchase price
- **WHEN** the user chooses "Purchase amount:", enters 4.900,00, and presses Return
- **THEN** the row shows the purchase price 98,00 %

#### Scenario: Quantity of zero

- **GIVEN** a position with the quantity 0 and the purchase price 20,00 €
- **WHEN** the user chooses "Purchase amount:", enters 500,00, and presses Return
- **THEN** the row still shows the purchase price 20,00 €

#### Scenario: Empty amount field

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user chooses "Purchase amount:", empties its field, and presses Return
- **THEN** the row shows no purchase price

#### Scenario: Negative amount

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user chooses "Purchase amount:", enters -100,00, and presses Return
- **THEN** the row shows the purchase price 0,00 €

### Requirement: An unusable entry changes nothing

The app SHALL show the text of a purchase price field in red and store nothing for it when the text does not read as a number, or when the purchase value or the profit of the position with that price is larger than the largest amount that the app stores.

#### Scenario: Text that is not a number

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user types "zwanzig" under "Purchase price:"
- **THEN** the text shows in red
- **AND** after Return the row still shows the purchase price 20,00 €

#### Scenario: Number out of range

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user types 100000000000000000000 under "Purchase price:"
- **THEN** the text shows in red
- **AND** after Return the row still shows the purchase price 20,00 € and its profit

### Requirement: Clear the purchase price

The app SHALL show no purchase price and no profit or loss for a position after the user empties the field of the editor, until a later refresh delivers a purchase price.

#### Scenario: Clear and refresh

- **GIVEN** 40 units of "Musterwerke AG" with the purchase price 20,00 €
- **WHEN** the user empties "Purchase price:" and presses Return
- **THEN** the row shows no purchase price and no profit or loss
- **AND** a refresh that delivers 40 units with the purchase price 20,00 € shows 20,00 € again

### Requirement: Profit and loss after an entry

The app SHALL show the profit or loss of the row, the total of the portfolio, and the total of each asset class with the new purchase price as soon as the editor closes.

#### Scenario: Enter a price

- **GIVEN** 40 units of "Musterwerke AG" with the value 1.000,00 € and no purchase price
- **WHEN** the user enters 20,00 under "Purchase price:" and presses Return
- **THEN** the row shows "+200,00 €" and "+25,00 %"
- **AND** the total profit of the portfolio grows by 200,00 €

### Requirement: One purchase price for each position

The app SHALL keep one purchase price for each position. A price that the user enters replaces the price of the bank, and the export carries that one price.

#### Scenario: Correct the price of the bank

- **GIVEN** the bank delivered 40 units of "Musterwerke AG" with the purchase price 21,50 €
- **WHEN** the user enters 20,00 under "Purchase price:" and presses Return
- **THEN** the row shows the purchase price 20,00 €
- **AND** the complete export holds the purchase price 20,00 € for the position

### Requirement: A purchase price survives a refresh with the same quantity

The app SHALL keep the stored purchase price when a refresh delivers the same security in the same portfolio with the same quantity and either no purchase price or a purchase price in the same currency. It takes the purchase price of the bank when its currency differs, or when the position has no stored purchase price.

#### Scenario: Bank sends another price in the same currency

- **GIVEN** the user entered 20,00 € for 40 units of "Musterwerke AG"
- **WHEN** a refresh delivers 40 units with the purchase price 21,50 €
- **THEN** the row still shows the purchase price 20,00 €

#### Scenario: Bank sends no price

- **GIVEN** the user entered 20,00 € for 40 units of "Musterwerke AG"
- **WHEN** a refresh delivers 40 units without a purchase price
- **THEN** the row still shows the purchase price 20,00 €

#### Scenario: Bank sends a price in another currency

- **GIVEN** the user entered 88,00 € for 15 units of "Muster Inc."
- **WHEN** a refresh delivers 15 units with the purchase price 95,146858 USD
- **THEN** the row shows the purchase price 95,15 US$

#### Scenario: No stored price

- **GIVEN** 12,3456 units of "Beispiel Welt ETF" without a purchase price
- **WHEN** a refresh delivers 12,3456 units with the purchase price 90,00 €
- **THEN** the row shows the purchase price 90,00 €

#### Scenario: Bank corrects its own price

- **GIVEN** a refresh delivered 40 units of "Musterwerke AG" with the purchase price 21,50 €, and the user entered no price
- **WHEN** a refresh delivers 40 units with the purchase price 22,00 €
- **THEN** the row still shows the purchase price 21,50 €, because the app cannot tell a corrected price of the bank from a price that the user entered

### Requirement: Lots of one security keep their purchase prices

The app SHALL match each delivered position with a stored position of the same security and the same quantity first, and only then with another stored position of the same security, so that each lot keeps its ID, its comment, and its purchase price whatever order the bank sends the lots in.

#### Scenario: Lots in the other order

- **GIVEN** two lots of "Musterwerke AG": 10 units with the purchase price 20,00 € and the comment "Erste Tranche", and 20 units with the purchase price 30,00 €
- **WHEN** a refresh delivers the lot of 20 units first, then the lot of 10 units, both without a purchase price
- **THEN** the lot of 10 units shows 20,00 € and "Erste Tranche"
- **AND** the lot of 20 units shows 30,00 €

### Requirement: A new quantity takes the purchase price of the bank

The app SHALL take the purchase price that the refresh delivers, or none, when the quantity of the position changed, because a purchase or a sale changes the average price.

#### Scenario: Purchase

- **GIVEN** the user entered 20,00 € for 40 units of "Musterwerke AG"
- **WHEN** a refresh delivers 45 units with the purchase price 21,00 €
- **THEN** the row shows the purchase price 21,00 €

#### Scenario: Sale without a price

- **GIVEN** the user entered 20,00 € for 40 units of "Musterwerke AG"
- **WHEN** a refresh delivers 30 units without a purchase price
- **THEN** the row shows no purchase price

### Requirement: Filter by profit or loss

The app SHALL offer the filter "Profit/Loss" in the filter bar of a portfolio view with "Show All", "Gains", and "Losses". "Gains" shows the positions with a profit above 0, and "Losses" those with a loss. A position with a profit or loss that shows as 0,00, or without a purchase price, shows with neither.

#### Scenario: Gains

- **GIVEN** a portfolio with three positions in profit, one with a loss, and one without a purchase price
- **WHEN** the user selects "Gains" in the filter "Profit/Loss"
- **THEN** the list shows the three positions in profit

#### Scenario: Profit of zero

- **GIVEN** a position with the value 800,00 € and the purchase value 800,00 €
- **WHEN** the user selects "Gains" and then "Losses"
- **THEN** the list shows the position neither time

### Requirement: Filter by quote

The app SHALL offer the filter "Quote" in the filter bar of a portfolio view with "Show All" and "Outdated". "Outdated" shows the positions whose day of the last quote is older than the newest quote day of their portfolio, and the positions with a quote of 0.

#### Scenario: Old quote and quote of zero

- **GIVEN** a portfolio with three positions quoted on 27.11.2026, one quoted on 03.03.2022, and one quoted at 0,00 € on 27.11.2026
- **WHEN** the user selects "Outdated" in the filter "Quote"
- **THEN** the list shows the position quoted on 03.03.2022 and the position quoted at 0,00 €

### Requirement: Lines about the portfolio filters

The app SHALL show one line below the last position for each active portfolio filter, in the order of the filter bar: "An asset class filter is active; some entries might be hidden.", "A profit/loss filter is active; some entries might be hidden.", and "A quote filter is active; some entries might be hidden."

#### Scenario: Two filters

- **GIVEN** a portfolio with the filter "Profit/Loss" at "Gains" and the filter "Quote" at "Outdated"
- **WHEN** the user looks below the last row
- **THEN** the lines read "A profit/loss filter is active; some entries might be hidden." and "A quote filter is active; some entries might be hidden."

#### Scenario: No filter

- **GIVEN** a portfolio with every filter at "Show All"
- **WHEN** the user looks below the last row
- **THEN** no line about a filter shows

### Requirement: Count of a filtered portfolio

The app SHALL show in the status line the number of shown positions of all positions of the view while a filter hides positions, such as "3 of 5 Portfolio Items", with the sum of the shown positions.

#### Scenario: Gains of five positions

- **GIVEN** a portfolio with 5 positions, 3 of them in profit and worth 250.399,40 € together
- **WHEN** the user selects "Gains" in the filter "Profit/Loss"
- **THEN** the status line reads "3 of 5 Portfolio Items" with the sum 250.399,40 €

### Requirement: Portfolio filters across views

The app SHALL keep the filters "Profit/Loss" and "Quote" and the option "Group by asset class" when the user opens another portfolio or a group of portfolios.

#### Scenario: Another portfolio

- **GIVEN** the filter "Profit/Loss" is at "Losses" and "Group by asset class" is on in the portfolio "Depot"
- **WHEN** the user opens the portfolio "Zweitdepot"
- **THEN** the filter "Profit/Loss" reads "Losses" and "Group by asset class" is on

### Requirement: The pin keeps the portfolio filters

The app SHALL save the filters "Profit/Loss" and "Quote" and the option "Group by asset class" with the other filters while the pin of the filter bar is on. Turning the pin off sets both filters to "Show All" and turns "Group by asset class" off. The filter "Asset class" is never saved, because its entries depend on the view.

#### Scenario: Restart with the pin on

- **GIVEN** the pin is on, the filter "Quote" is at "Outdated", and "Group by asset class" is on
- **WHEN** the user quits the app and opens it again
- **THEN** the filter "Quote" reads "Outdated" and "Group by asset class" is on

#### Scenario: Unpin

- **GIVEN** the pin is on, the filter "Profit/Loss" is at "Gains", and "Group by asset class" is on
- **WHEN** the user turns the pin off
- **THEN** the filter "Profit/Loss" reads "Show All" and "Group by asset class" is off

#### Scenario: Restart with the pin off

- **GIVEN** the pin is off and the filter "Quote" is at "Outdated"
- **WHEN** the user quits the app and opens it again
- **THEN** the filter "Quote" reads "Show All"

### Requirement: Default colors of the asset classes

The app SHALL give each asset class a default color from the colors of the categories, one for each class in the order of the submenu "Asset Class", and show the ribbon of a class, its heading under "Group by asset class", and its share in the allocation in the muted color of the class.

#### Scenario: Ribbons of two classes

- **GIVEN** the position "Musterwerke AG" of the class "Stocks" and the position "Bund 2,1 % 2031" of the class "Bonds"
- **WHEN** the user opens the portfolio in dark mode
- **THEN** the ribbon "STOCKS" shows the muted blue and the ribbon "BONDS" the muted green of the colors of the categories

### Requirement: Change the color of an asset class

The app SHALL let the user choose any color for each asset class in the asset class settings. "Asset Class Settings..." at the end of the submenu "Asset Class" of the context menu of a position, and at the end of the menu of its ribbon, opens them, and no other place does. A chosen color applies in light and dark mode. The ribbon shows the chosen color muted toward gray with white text, also for a very light color, whose low contrast is the choice of the user.

#### Scenario: Change the color of a class

- **GIVEN** the class "Bonds" has its default color
- **WHEN** the user chooses "Asset Class Settings..." in the submenu "Asset Class" and chooses the green #2E7D32 for "Bonds"
- **THEN** every ribbon "BONDS" shows #2E7D32 muted toward gray with white text

#### Scenario: A light color

- **GIVEN** the class "Bonds" has its default color
- **WHEN** the user chooses the white #FFFFFF or the yellow #FFD60A for "Bonds" in the asset class settings
- **THEN** every ribbon "BONDS" shows that color muted toward gray, and its text stays white

### Requirement: Restore the default colors

The app SHALL give every asset class its default color again when the user chooses "Restore Default Colors" in the asset class settings.

#### Scenario: Restore the defaults

- **GIVEN** the user chose green for "Bonds"
- **WHEN** the user chooses "Restore Default Colors" in the asset class settings
- **THEN** the ribbon "BONDS" shows the default color of "Bonds"

### Requirement: Group by asset class

The app SHALL offer the option "Group by asset class" in the filter bar of a portfolio view. When it is on, the list shows a section for each class with positions, in the order of the submenu "Asset Class", under a heading with the name of the class, the number of its positions, their value, and their profit or loss. Each row keeps its ribbon. When it is off, the list shows all positions without sections.

#### Scenario: Two classes

- **GIVEN** a portfolio with 2 positions of the class "Stocks" worth 180.230,00 € with a profit of 24.877,38 €, and 1 position of the class "Bonds" worth 4.955,00 € with a profit of 30,00 €
- **WHEN** the user turns on "Group by asset class"
- **THEN** the list shows the heading "Stocks" with "2 Portfolio Items", 180.230,00 €, and "+24.877,38 €" above the two stock positions
- **AND** the heading "Bonds" with "1 Portfolio Item", 4.955,00 €, and "+30,00 €" above the bond position

#### Scenario: Back to the flat list

- **GIVEN** "Group by asset class" is on
- **WHEN** the user turns it off
- **THEN** the list shows the 3 positions without headings

### Requirement: Option to group as an icon in a narrow filter bar

The app SHALL show the option "Group by asset class" as an icon with the name in its help tag when the name does not fit in one line in the filter bar, as the filter bar of the transactions shows its pin.

#### Scenario: Narrowest window in German

- **GIVEN** the app runs in German, the window is 1000 points wide, the sidebar 328 points, and the filter "Anlageklasse" is at "Kryptowährungen"
- **WHEN** the user opens a portfolio
- **THEN** the option shows as an icon, and its help tag reads "Nach Anlageklasse gruppieren"
- **AND** the filter bar fits in the window, and no label of it wraps

#### Scenario: Default window in German

- **GIVEN** the app runs in German, the window is 1280 points wide, and the sidebar 328 points
- **WHEN** the user opens a portfolio
- **THEN** the option reads "Nach Anlageklasse gruppieren" in one line

### Requirement: Assign an asset class with the keyboard

The app SHALL open a picker of the eight asset classes and "Automatic" for the selected positions when the user presses ⌘K in a portfolio view. The choice works as the same entry of the submenu "Asset Class".

#### Scenario: Picker for two positions

- **GIVEN** the user selects two positions in a portfolio view
- **WHEN** the user presses ⌘K and chooses "ETFs"
- **THEN** both positions have the class "ETFs"

### Requirement: Drop positions on a class heading

The app SHALL give the dragged positions the class of a heading of the grouped list when the user drops them on it, as a choice of that class in the submenu "Asset Class".

#### Scenario: Drop a position

- **GIVEN** "Group by asset class" is on and the position "Weltindex UCITS ETF" is in the section "Others"
- **WHEN** the user drags it onto the heading "ETFs"
- **THEN** the position has the class "ETFs" and shows in the section "ETFs"

### Requirement: Allocation by asset class

The app SHALL show the allocation of a portfolio view by asset class in a popover when the user clicks the allocation button above the switch "D" and "M" of the history chart. The popover shows a stacked bar and one line for each class with positions: its color, its name, its share of the value, and its value. The shares of a bar have two decimal places and add up to 100,00 %. The view shows no allocation before the click.

#### Scenario: Three classes

- **GIVEN** a portfolio with 180.230,00 € in "Stocks", 115.344,00 € in "ETFs", and 4.955,00 € in "Bonds"
- **WHEN** the user clicks the allocation button
- **THEN** the popover shows "Stocks" with 59,97 % and 180.230,00 €, "ETFs" with 38,38 % and 115.344,00 €, and "Bonds" with 1,65 % and 4.955,00 €

#### Scenario: Three equal classes

- **GIVEN** a portfolio with 1.000,00 € each in "Stocks", "Bonds", and "ETFs"
- **WHEN** the user clicks the allocation button
- **THEN** the popover shows "Stocks" with 33,34 %, "Bonds" with 33,33 %, and "ETFs" with 33,33 %

#### Scenario: Empty portfolio

- **GIVEN** an empty portfolio
- **WHEN** the user clicks the allocation button
- **THEN** the popover says "No portfolio items."

### Requirement: The allocation shows every position of the view

The app SHALL count every position of the view in the allocation, whatever the filters "Asset class", "Profit/Loss", and "Quote" and the search show.

#### Scenario: Class filter at ETFs

- **GIVEN** the portfolio of the scenario "Three classes" with the filter "Asset class" at "ETFs"
- **WHEN** the user clicks the allocation button
- **THEN** the popover shows "Stocks", "ETFs", and "Bonds" with 59,97 %, 38,38 %, and 1,65 %

### Requirement: An allocation for each currency

The app SHALL show one stacked bar with its lines for each currency of the values in the view, and never convert a value into another currency.

#### Scenario: Two currencies

- **GIVEN** the group "Depots" with the portfolio "Depot" holding 3.000,00 € in "Stocks" and 1.000,00 € in "Bonds", and the portfolio "US Depot" holding 2.000,00 USD in "ETFs"
- **WHEN** the user clicks the allocation button in "Depots"
- **THEN** the popover shows a bar in euros with "Stocks" at 75,00 % and "Bonds" at 25,00 %
- **AND** a bar in US dollars with "ETFs" at 100,00 %

### Requirement: The allocation sets the class filter

The app SHALL set the filter "Asset class" to a class and close the popover when the user clicks the line of that class in the allocation.

#### Scenario: Click on a class

- **GIVEN** the allocation popover shows "Stocks", "ETFs", and "Bonds"
- **WHEN** the user clicks "ETFs"
- **THEN** the filter "Asset class" reads "ETFs" and the list shows only the ETF positions

### Requirement: View modes of a portfolio view

The app SHALL show in a portfolio view no chart in the mode "List" (⌘1) and the history chart in the mode "Bar Chart" (⌘2). The mode "Pie Chart" (⌘3) is disabled there, because the allocation popover shows the split by class. While the mode of the account views is "Pie Chart", a portfolio view shows the history chart and the View menu marks "Bar Chart".

#### Scenario: Pie chart in an account, then a portfolio

- **GIVEN** the user chose "Pie Chart" in the account "Giro"
- **WHEN** the user opens the portfolio "Depot"
- **THEN** the view shows the history chart above the list, the View menu marks "Bar Chart", and "Pie Chart" is disabled
- **AND** the account "Giro" shows its pie chart again when the user opens it

#### Scenario: List

- **GIVEN** the portfolio "Depot" shows the history chart
- **WHEN** the user presses ⌘1
- **THEN** the view shows the list without a chart

## MODIFIED Requirements

### Requirement: Position row content

The app SHALL show each position in a row of five columns with two lines each: the day of the last quote over the asset class ribbon, the name in bold over the ISIN and the security number, the quantity over its unit, the purchase price over the last quote, and the value in the size of the amount of a transaction over the profit or loss as an amount and a percentage. The row does not show the time of the quote.

#### Scenario: Row of a share

- **GIVEN** a position of 646 units of "Musterwerke AG" with the ISIN DE000MUST001, the security number MUST00, the class "Stocks", the purchase price 156,15 €, the last quote 77,60 € of 27.11.2026, and the value 50.129,60 €
- **WHEN** the user opens the portfolio
- **THEN** the first column shows "27.11.2026" over the ribbon "STOCKS"
- **AND** the second column shows "Musterwerke AG" in bold over "ISIN DE000MUST001  WKN MUST00"
- **AND** the third column shows "646" over "shares"
- **AND** the fourth column shows 156,15 € over 77,60 €
- **AND** the fifth column shows 50.129,60 € in 18 points over "−50.743,30 € · −50,30 %" in red

### Requirement: Quantities as units or as a nominal amount

The app SHALL show a quantity as a number of units with all decimal places that the source delivers and the word "shares" below it, for every kind of security, or as a nominal amount with its currency and the word "nominal" below it when the source marks the quantity as nominal.

#### Scenario: Fractional units

- **GIVEN** a fund position with the quantity 12.3456
- **WHEN** the user opens the portfolio
- **THEN** the row shows the quantity "12,3456" over "shares"

#### Scenario: Whole units

- **GIVEN** a position with the quantity 646
- **WHEN** the user opens the portfolio
- **THEN** the row shows the quantity "646" over "shares"

#### Scenario: Units of a cryptocurrency

- **GIVEN** an extension returns the security "Bitcoin" with the quantity 0.5
- **WHEN** the user opens the portfolio
- **THEN** the row shows the quantity "0,5" over "shares"

#### Scenario: Bond with a nominal amount

- **GIVEN** a bond position with the nominal amount 5000 in EUR and the quote 99,10 %
- **WHEN** the user opens the portfolio
- **THEN** the row shows the quantity 5.000,00 € over "nominal" and the last quote 99,10 %

### Requirement: Profit or loss

The app SHALL compute the profit or loss of a position as its value minus its purchase value, and the percentage as the profit or loss divided by the purchase value. A row shows the amount and the percentage in one line below the value, joined by "·", a profit in green with "+" and a loss in red with "−", without a word. An amount or a percentage that shows as zero has no sign and no color. A position without a purchase price shows no profit or loss.

#### Scenario: Profit

- **GIVEN** a position with the value 1.000,00 € and the purchase value 800,00 €
- **WHEN** the user opens the portfolio
- **THEN** the row shows "+200,00 € · +25,00 %" in green below the value

#### Scenario: Loss

- **GIVEN** a position with the value 800,00 € and the purchase value 1.000,00 €
- **WHEN** the user opens the portfolio
- **THEN** the row shows "−200,00 € · −20,00 %" in red below the value
- **AND** the row shows neither "Profit" nor "Loss"

#### Scenario: Profit that rounds to zero percent

- **GIVEN** a position with the value 800,01 € and the purchase value 800,00 €
- **WHEN** the user opens the portfolio
- **THEN** the row shows "+0,01 €" in green and "0,00 %" without a color

#### Scenario: No purchase price

- **GIVEN** a position for which neither the bank nor the user gave a purchase price
- **WHEN** the user opens the portfolio
- **THEN** the row shows the value and the last quote
- **AND** the fields for the purchase price and the profit or loss are empty

### Requirement: Order of positions

The app SHALL list positions by the name of the security in alphabetical order, without regard to case, until the user sorts by a header label. In a group view the order runs across all portfolios of the group.

#### Scenario: Three names

- **GIVEN** the positions "Musterwerke AG", "beispiel Fonds", and "Anleihe Musterland"
- **WHEN** the user opens the portfolio
- **THEN** the rows appear in the order "Anleihe Musterland", "beispiel Fonds", "Musterwerke AG"

### Requirement: Search positions

The app SHALL filter the positions of the current view while the user types in the search field. A position matches when the text occurs in its name, its ISIN, its security number, or its comment. Without a match the list shows "No matching portfolio items found."

#### Scenario: Search by ISIN

- **GIVEN** a portfolio with a position that has the ISIN DE0001234567
- **WHEN** the user types "DE000123" in the search field
- **THEN** the list shows only that position

#### Scenario: Search by comment

- **GIVEN** a portfolio with a position that has the comment "Sparplan 500 € am 1."
- **WHEN** the user types "sparplan" in the search field
- **THEN** the list shows only that position

#### Scenario: No match

- **WHEN** the user types "xyz" and no position matches
- **THEN** the list shows "No matching portfolio items found."

### Requirement: Filter by asset class

The app SHALL offer the filter "Asset class" in the filter bar above the positions, with "Show All" and one entry for each class that a position of the view has. While a class is selected, the list and the status line show only the positions of that class. When no position of the view has the selected class any more, the filter goes back to "Show All".

#### Scenario: Show one class

- **GIVEN** a portfolio with 2 positions of the class "Stocks" worth 3.000,00 € and 1 position of the class "Bonds" worth 1.000,00 €
- **WHEN** the user selects "Stocks" in the filter "Asset class"
- **THEN** the list shows the 2 stock positions
- **AND** the status line reads "2 of 3 Portfolio Items" with the sum 3.000,00 €
- **AND** a line below the last row says "An asset class filter is active; some entries might be hidden."

#### Scenario: Entries of the filter

- **GIVEN** a portfolio with positions of the classes "Stocks" and "Bonds"
- **WHEN** the user opens the filter "Asset class"
- **THEN** it lists "Show All", "Stocks", and "Bonds"

#### Scenario: The selected class loses its last position

- **GIVEN** a portfolio with 1 position of the class "Bonds" and 2 positions of the class "Stocks", and the filter "Asset class" at "Bonds"
- **WHEN** the user chooses "Stocks" in the submenu "Asset Class" of the bond position
- **THEN** the filter "Asset class" reads "Show All"
- **AND** the list shows 3 positions and no line about a filter

### Requirement: Sum of the selected positions

The app SHALL show the number and the sum of the selected positions in the status line when the user selects two or more positions, as the number of selected positions of the shown positions, such as "2 of 3 Portfolio Items". With one selected position or none, the status line shows the shown positions of the view, as the requirement "Count of a filtered portfolio" states.

#### Scenario: Select two positions

- **GIVEN** a portfolio with positions worth 1.000,00 €, 2.500,00 €, and 500,00 €
- **WHEN** the user selects the first two rows
- **THEN** the status line reads "2 of 3 Portfolio Items" with the sum 3.500,00 €

#### Scenario: Select one position

- **GIVEN** a portfolio with positions worth 1.000,00 €, 2.500,00 €, and 500,00 €
- **WHEN** the user selects the first row
- **THEN** the status line reads "3 Portfolio Items" with the sum 4.000,00 €

#### Scenario: Selection under a filter

- **GIVEN** a portfolio with 5 positions and the filter "Profit/Loss" at "Gains", which shows 3 of them
- **WHEN** the user selects two of the shown rows
- **THEN** the status line reads "2 of 3 Portfolio Items" with the sum of the two

## REMOVED Requirements

### Requirement: Asset class tag

**Reason**: The asset class shows as a ribbon in the first column, in the color of the class, as the category of a transaction does (owner decision of 27 November 2026).

**Migration**: See "Asset class ribbon".

### Requirement: Day of an old quote

**Reason**: Every row shows the day of its last quote in the first column, and an old day shows in the warning color (owner decision of 27 November 2026).

**Migration**: See "Day of the last quote".
