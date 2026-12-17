import Domain
import SwiftUI

/// The positions of the selected portfolios, in place of the filter bar, the transaction list, and its status
/// line. The search field of the window filters them by name, ISIN, security number, and comment.
struct HoldingsView: View {
	@Environment(AppModel.self) private var model
	/// `AppModel.tableKey`, from the parent, as for `TransactionTable` (issue #135).
	let key: TableKey
	/// The placeholder of `AppModel.replacingTable` stands in for the table.
	let holds: Bool
	let accountIDs: [UUID]
	@State private var selection: Set<UUID> = []
	/// The width that a classic scroll bar takes from the table, which the header leaves free at its right end.
	@State private var scrollerInset: CGFloat = 0
	@State private var commentLine = CommentLine()
	@State private var headerScroll = HeaderScroll()

	var body: some View {
		let all = model.ledger.holdings(of: accountIDs)
		// The search and the filters of the key, as for the transaction table. The parent starts this view over for a new
		// search or filter, instead of removing shown rows in place. A new order of the header starts the table over too:
		// `AppModel.sortPositions(by:)`.
		let ledger = model.ledger
		// Under "Group by asset class" the rows come by class, and the first row of each class carries its heading.
		let sections = key.filter.shownSections(of: all, sort: model.portfolioSort) { ledger.positionCurrency(of: $0) }
		let rows = sections.holdings
		let headings = sections.headings
		VStack(spacing: 0) {
			HoldingsFilterBar(entries: AssetClass.entries(of: all))
			HoldingsHeader(trailingInset: scrollerInset, scroll: headerScroll)
			// The table stays also without rows, with the empty state on top. The rows keep their IDs across a
			// refresh, so a refresh updates them in place. A refresh that drops a shown position starts the table
			// over (#135, #151), with the placeholder of `AppModel.replacingTable` in between.
			Group {
				if holds {
					Color.clear
				} else {
					// The days compare with every position of the portfolio, also those that the filters hide.
					HoldingsTable(key: key, rows: rows, headings: headings, oldQuoteDays: Holding.oldQuoteDays(in: all), selection: guardedSelection, commentLine: commentLine) { width in
						if scrollerInset != width { scrollerInset = width }
						if commentLine.scroller != width { commentLine.scroller = width }
					} scrolled: { [headerScroll] x in
						if headerScroll.x != x { headerScroll.x = x }
					}
						// One line below the last row for each active filter, on the table and not on its rows.
						.background(FilterHintsFooter(hints: key.filter.positionHints, rowCount: rows.count))
				}
			}
			.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { [commentLine] width in
				if commentLine.table != width { commentLine.table = width }
			}
			.overlay {
				if rows.isEmpty, !holds {
					Text(all.isEmpty ? "No portfolio items found." : "No matching portfolio items found.")
						.foregroundStyle(Palette.secondaryText)
				}
			}
			HoldingsStatusLine(rows: rows, total: all.count, selection: selection)
		}
		.onChange(of: selection, initial: true) { _, ids in if model.selectedPositions != ids { model.selectedPositions = ids } }
	}

	/// The selection, as long as the model shows this view: see `AppModel.shows(_:)`.
	private var guardedSelection: Binding<Set<UUID>> {
		let state = $selection
		return Binding(get: { state.wrappedValue }, set: { [model, key] in if model.shows(key) { state.wrappedValue = $0 } })
	}
}

/// The filter bar above the positions, built like the one of the transactions: "Asset class" with "Show All" and the
/// classes that the positions of the view have, "Profit/Loss", and "Quote".
struct HoldingsFilterBar: View {
	@Environment(AppModel.self) private var model
	let entries: [AssetClass]

	var body: some View {
		HStack(spacing: 6) {
			FilterMenu("Asset class:", title: model.filter.assetClass?.name ?? String(localized: "Show All")) {
				Button("Show All") { model.filter.assetClass = nil }
				Divider()
				ForEach(entries, id: \.self) { c in Button(c.name) { model.filter.assetClass = c } }
			}
			separator
			FilterMenu("Profit/Loss:", title: gainTitle) {
				Button("Show All") { model.filter.gain = .all }
				Divider()
				Button("Gains") { model.filter.gain = .gains }
				Button("Losses") { model.filter.gain = .losses }
			}
			separator
			FilterMenu("Quote:", title: model.filter.quote == .outdated ? String(localized: "Outdated") : String(localized: "Show All")) {
				Button("Show All") { model.filter.quote = .all }
				Divider()
				Button("Outdated") { model.filter.quote = .outdated }
			}
			separator
			// A switch and no filter: it hides nothing, so it gets no line below the list. Where its name does not fit in one
			// line, as in German in the narrowest window, it is an icon with the name in its help tag, as the pin and "Save
			// Search" of the transactions are.
			ViewThatFits(in: .horizontal) {
				Toggle("Group by asset class", isOn: groupsByAssetClass)
					.toggleStyle(.checkbox)
					.fixedSize()
					.padding(.leading, 6)
				Toggle(isOn: groupsByAssetClass) {
					Image(systemName: model.filter.groupsByAssetClass ? "square.grid.3x1.below.line.grid.1x2.fill" : "square.grid.3x1.below.line.grid.1x2")
						.frame(width: 22, height: 22)
						.contentShape(.rect)
				}
				.toggleStyle(.button)
				.buttonStyle(.borderless)
				.hoverHighlight()
				.help("Group by asset class")
				.accessibilityLabel("Group by asset class")
			}
			Spacer()
		}
		// As high as the filter bar of the transactions, whose pin is 22 points high, so the list does not move.
		.frame(minHeight: 22)
		.font(.callout)
		// The label of the first filter starts at the inset of the rows, after the 6 points of its hover highlight.
		.padding(.leading, PositionColumns.inset - 6)
		.padding(.trailing, 10)
		.padding(.vertical, 6)
		.background(Palette.filterBar)
	}

	private var separator: some View {
		Rectangle().fill(Palette.filterSeparator).frame(width: 1, height: 16)
	}

	private var groupsByAssetClass: Binding<Bool> {
		Binding(get: { model.filter.groupsByAssetClass }, set: { model.filter.groupsByAssetClass = $0 })
	}

	private var gainTitle: String {
		switch model.filter.gain {
		case .all: String(localized: "Show All")
		case .gains: String(localized: "Gains")
		case .losses: String(localized: "Losses")
		}
	}
}

/// The widths of the columns of the positions, which the table and `HoldingsHeader` share, so that the header stays in
/// line with the cells at every width. Only "Name" grows. The measures are those of the draft that the owner approved
/// on 27 November 2026 (design of `refine-portfolio-view`).
@MainActor
enum PositionColumns {
	/// Where the text of the rows, of the header, and of the filter bar starts.
	static let inset: CGFloat = 20
	/// The table starts the first cell this far from the edge of the row, `DateCell.cellInset`.
	static let cellInset: CGFloat = DateCell.cellInset
	/// The gap that the table leaves between two cells.
	static let gap: CGFloat = 2 * RowChrome.halfGap
	/// The day over the ribbon, as wide as the date of a transaction, so the ribbon of 113 points ends in the gap before
	/// the name as the category ribbon of a transaction does, and the name starts 118 points from the edge as there.
	static let quoteDay: CGFloat = DateCell.columnWidth
	/// The narrowest name column, which is also the narrowest comment line of an open position: `CommentLine.width`.
	static let minName: CGFloat = 160
	static let quantity: CGFloat = 70
	static let prices: CGFloat = 104
	/// The value over the profit or loss, with the 14 points that bring its end 20 points from the right edge.
	static let value: CGFloat = 146
	static let trailing: CGFloat = 14
	/// The space of the cells: 9 points above the first line and 10 below the second, less the 4 that the table leaves.
	static let top: CGFloat = 9 - RowChrome.inset
	static let bottom: CGFloat = 10 - RowChrome.inset
	/// The gap between the two lines of a cell, as in `TransactionCell`. A cell with a smaller second line or a larger first
	/// one has its own gap, so that every second line of a row stands on one baseline, and the row is as high as the row
	/// of a transaction, 55 points.
	static let lineGap: CGFloat = 4
	/// Between the quantity and its unit in `ListFont.small`.
	static let unitGap: CGFloat = 6
	/// Between the value in `ListFont.amount` and its profit or loss, as between the amount of a transaction and its balance.
	static let valueGap: CGFloat = 1
	/// Between the day of the quote and the ribbon, as in `DateCell`.
	static let dayGap: CGFloat = 5
	/// How far the asset class ribbon stands below the top of the cells of a row: the space above the day, the day of
	/// `QuoteDayCell` one point lower, its line of 15 points in `ListFont.day`, and the gap. The ribbon starts at the edge of
	/// the row.
	static let ribbonTop: CGFloat = top + 1 + 15 + dayGap
}

/// The header of the positions in one line, above the table, whose own header is hidden. A column with two values names
/// both, the value of the first line first (owner decision of 17 December 2026). A click on a label sorts the list by its
/// value, a second click reverses it, and the label shows the direction.
struct HoldingsHeader: View {
	@Environment(AppModel.self) private var model
	/// The width of a classic scroll bar, which the table loses at its right end and the header must lose too.
	let trailingInset: CGFloat
	let scroll: HeaderScroll

	/// The room between the two labels of a column: the dot, or the mark of the order of the first label in its place.
	private static let pairGap: CGFloat = 14

	var body: some View {
		HStack(alignment: .top, spacing: PositionColumns.gap) {
			label(.quoteDay, "Quote date")
				.padding(.leading, PositionColumns.inset - PositionColumns.cellInset)
				.frame(width: PositionColumns.quoteDay, alignment: .leading)
			// As narrow as the name column of the table at most, so that a table wider than the window keeps the header in
			// line with its cells.
			label(.name, "Name")
				.frame(minWidth: PositionColumns.minName, maxWidth: .infinity, alignment: .leading)
			label(.quantity, "Quantity")
				.frame(width: PositionColumns.quantity, alignment: .trailing)
			pair(label(.purchasePrice, "Purchase").help("Purchase price"), marksFirst: model.portfolioSort?.key == .purchasePrice,
				label(.lastQuote, "Quote").help("Last quote"))
				.frame(width: PositionColumns.prices, alignment: .trailing)
			pair(label(.value, "Value"), marksFirst: model.portfolioSort?.key == .value, label(.gain, "Profit/Loss"))
				.padding(.trailing, PositionColumns.trailing)
				.frame(width: PositionColumns.value, alignment: .trailing)
		}
		.font(ListFont.header)
		.padding(.horizontal, PositionColumns.cellInset)
		.padding(.trailing, trailingInset)
		.padding(.vertical, 5)
		// Moves with the table when it scrolls sideways, and leaves the width of the view to the table, which is wider than
		// the window only inside its scroll view.
		.offset(x: -scroll.x)
		.frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
		// The table draws the line below the header. The header stands on the neutral background of the list (#614).
		.background(Palette.list)
		.overlay(alignment: .top) { Palette.separator.frame(height: 1) }
		.clipped()
	}

	/// The two labels of a column with two values, apart by a dot. The mark of the order of the first label takes the place
	/// of the dot, so both labels keep their place.
	private func pair(_ first: some View, marksFirst: Bool, _ second: some View) -> some View {
		HStack(spacing: 0) {
			first
			Text(verbatim: "·")
				.foregroundStyle(Palette.detail)
				.frame(width: Self.pairGap)
				.opacity(marksFirst ? 0 : 1)
				.accessibilityHidden(true)
			second
		}
	}

	/// One label of the header, every label in one font and in the color of the labels of the filter bar (owner decision of
	/// 16 December 2026). The mark of the order stands right of the text, in the gap to the next column or to the next label,
	/// so the text keeps its place.
	private func label(_ key: PortfolioSort.Key, _ title: LocalizedStringKey) -> some View {
		let sort = model.portfolioSort
		let marked = sort?.key == key
		return Button {
			Task { await model.sortPositions(by: key) }
		} label: {
			Text(title)
				.foregroundStyle(Palette.detail)
				.lineLimit(1)
				.fixedSize()
				.overlay(alignment: .trailing) {
					if marked, let sort {
						Image(systemName: sort.isAscending ? "chevron.up" : "chevron.down")
							.font(.system(size: 8, weight: .bold))
							.foregroundStyle(Palette.detail)
							.fixedSize()
							.offset(x: 10)
					}
				}
				.contentShape(Rectangle())
		}
		.buttonStyle(.plain)
		.accessibilityAddTraits(marked ? .isSelected : [])
		.accessibilityValue(marked ? (sort?.isAscending == true ? Text("Ascending") : Text("Descending")) : Text(verbatim: ""))
	}
}

/// The rows of the positions in five columns of two lines each, without the header of the table: `HoldingsHeader` draws
/// it. The model comes from the table to every cell: AppKit can build a cell outside the environment of the window.
struct HoldingsTable: View {
	@Environment(AppModel.self) private var model
	let key: TableKey
	let rows: [Holding]
	/// The heading of each class of "Group by asset class", by the first position of the class. Empty for the flat list.
	let headings: [UUID: PortfolioSections.Heading]
	/// The day of each quote that is older than the newest of its portfolio: `Holding.oldQuoteDays(in:)`.
	let oldQuoteDays: [UUID: Day]
	@Binding var selection: Set<UUID>
	let commentLine: CommentLine
	/// Takes the width of a classic scroll bar for the header.
	let scrollerWidth: @MainActor (CGFloat) -> Void
	/// Takes how far the table is scrolled sideways, for the header.
	let scrolled: @MainActor (CGFloat) -> Void

	var body: some View {
		let ledger = model.ledger
		let colors = ledger.assetClassColors
		// Only the grouped list has headings to drop positions on, so only its rows can be dragged.
		let drags = !headings.isEmpty
		Table(rows, selection: $selection) {
			TableColumn("Quote date") { h in
				ClassHeading(model: model, heading: headings[h.id], column: .first, colors: colors, isSelected: headedSelection(h)) {
					QuoteDayCell(model: model, holding: h, isOld: oldQuoteDays[h.id] != nil, color: AssetClassColors.color(of: h.assetClass, chosen: colors))
						.positionCell(alignment: .topLeading).positionDrag(model, h.id, drags)
				}
			}
			.width(PositionColumns.quoteDay)
			TableColumn("Name") { h in
				ClassHeading(model: model, heading: headings[h.id], column: .name, colors: colors, isSelected: headedSelection(h)) {
					NameCell(model: model, key: key, holding: h, line: commentLine).positionCell(alignment: .topLeading).positionDrag(model, h.id, drags)
				}
			}
			.width(min: PositionColumns.minName, ideal: 360)
			TableColumn("Quantity") { h in
				ClassHeading(model: model, heading: headings[h.id], column: .middle, colors: colors, isSelected: headedSelection(h)) {
					VStack(alignment: .trailing, spacing: PositionColumns.unitGap) {
						Text(Format.quantity(h)).monospacedDigit().lineLimit(1)
						Text(Format.quantityUnit(h)).font(ListFont.small).foregroundStyle(Palette.secondaryText).lineLimit(1)
					}
					.positionCell(alignment: .topTrailing).positionDrag(model, h.id, drags)
				}
			}
			.width(PositionColumns.quantity)
			TableColumn("Purchase price") { h in
				ClassHeading(model: model, heading: headings[h.id], column: .middle, colors: colors, isSelected: headedSelection(h)) {
					VStack(alignment: .trailing, spacing: PositionColumns.lineGap) {
						Text(h.purchasePrice.map { Format.purchasePrice($0) } ?? " ").monospacedDigit().foregroundStyle(Palette.detail).lineLimit(1)
						TintedText(text: h.quote.map { Format.price($0) } ?? "", tint: oldQuoteDays[h.id] == nil ? nil : Palette.warning).monospacedDigit().lineLimit(1)
					}
					.positionCell(alignment: .topTrailing).positionDrag(model, h.id, drags)
					.purchasePriceEditor(model, h, key: key)
				}
			}
			.width(PositionColumns.prices)
			TableColumn("Value") { h in
				ClassHeading(model: model, heading: headings[h.id], column: .last, colors: colors, isSelected: headedSelection(h)) {
					ValueCell(value: h.value(in: ledger.positionCurrency(of: h)), gain: h.gain(in: ledger.positionCurrency(of: h)))
						.padding(.trailing, PositionColumns.trailing)
						.positionCell(alignment: .topTrailing).positionDrag(model, h.id, drags)
				}
			}
			.width(PositionColumns.value)
		}
		.tableStyle(.bordered(alternatesRowBackgrounds: false))
		.tableColumnHeaders(.hidden)
		// On the table and not on its rows. The table hands over the clicked or selected positions.
		.contextMenu(forSelectionType: UUID.self) { ids in
			let positions = rows.filter { ids.contains($0.id) }
			if !positions.isEmpty { AssetClassMenu(positions: positions) }
			// One position at a time, as `Store.setComment(_:ofHolding:)` stores it.
			if positions.count == 1, let position = positions.first {
				Button(position.comment == nil ? "Add Comment..." : "Edit Comment...") { model.sheet = .positionComment(position.id) }
				Button(Self.purchaseTitle(of: position)) { model.editPurchasePrice(position.id, in: key) }
			}
		}
		// A plain click opens a position and a second one closes it, behind the table and not on its rows.
		.background(PositionClicks(click: { [model, key, rows] row in
			if rows.indices.contains(row) { model.clickPosition(rows[row].id, in: key) }
		}, doubleClick: { [model, key] id in
			model.editPurchasePrice(id, in: key)
		}, position: { [rows] row in rows.indices.contains(row) ? rows[row].id : nil }, opens: { [rows, headings] row, point in
			guard rows.indices.contains(row) else { return true }
			// The heading of a class stands in the cells of the first row of the class, and a click on it opens nothing.
			let cells = headings[rows[row].id].map { ClassHeading<EmptyView>.depth(isFirst: $0.isFirst) }
			if let cells, point.y < cells { return false }
			// A click on the ribbon opens its menu and not the position. The place decides, because the pointer can rest
			// while a scroll moves a ribbon under it, and no hover event comes then.
			let ribbon = (cells ?? RowChrome.inset) + PositionColumns.ribbonTop
			return !((0..<Ribbon.width).contains(point.x) && (ribbon..<ribbon + Ribbon.height).contains(point.y))
		}, drags: { [model] in model.positionDrags }, scrollerWidth: scrollerWidth, scrolled: scrolled))
	}

	/// The command of the editor of the purchase price: a rate in percent for a bond, and "Add" while the position has no price.
	static func purchaseTitle(of position: Holding) -> LocalizedStringKey {
		switch (position.purchaseIsRate, position.purchasePrice == nil) {
		case (false, true): "Add Purchase Price..."
		case (false, false): "Edit Purchase Price..."
		case (true, true): "Add Purchase Rate..."
		case (true, false): "Edit Purchase Rate..."
		}
	}

	/// A selected first row of a class. Only those rows read the selection, so a change of it does not draw every cell again.
	private func headedSelection(_ h: Holding) -> Bool {
		headings[h.id] != nil && selection.contains(h.id)
	}
}

extension View {
	/// The drag of the position `id`, or of the selected positions when it is one of them, onto a heading of
	/// "Group by asset class". In the cell and not on the row (#519), and only while the list has headings.
	@ViewBuilder
	fileprivate func positionDrag(_ model: AppModel, _ id: UUID, _ enabled: Bool) -> some View {
		if enabled {
			draggable(model.startDrag(positions: model.selectedPositions.contains(id) ? model.selectedPositions : [id]))
		} else {
			self
		}
	}

	/// The popover of the editor of the purchase price at this cell, while `AppModel.purchasePriceEditor` names the position in
	/// the table of `key`. Closing it any way clears that, so the popover cannot stay open for a position of another view.
	fileprivate func purchasePriceEditor(_ model: AppModel, _ holding: Holding, key: TableKey) -> some View {
		let edited = OpenedPosition(id: holding.id, key: key)
		return popover(isPresented: Binding(get: { model.purchasePriceEditor == edited }, set: { shown in
			if !shown, model.purchasePriceEditor == edited { model.purchasePriceEditor = nil }
		}), arrowEdge: .bottom) {
			PurchasePricePopover(model: model, holding: holding)
		}
	}

	/// The frame and the line below a cell of a position, as `rowChrome` gives a cell of a transaction.
	fileprivate func positionCell(alignment: Alignment) -> some View {
		font(ListFont.text)
			.padding(.top, PositionColumns.top)
			.padding(.bottom, PositionColumns.bottom)
			.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: alignment)
			.background { RowChrome(pending: false) }
			.listRowSeparator(.hidden)
	}
}

/// The day of the last quote over the ribbon of the asset class. An old day shows in the warning color.
struct QuoteDayCell: View {
	let model: AppModel
	let holding: Holding
	let isOld: Bool
	/// The color of its class: `AssetClassColors.color(of:chosen:)`.
	let color: Color

	var body: some View {
		VStack(alignment: .leading, spacing: PositionColumns.dayGap) {
			TintedText(text: holding.quote?.day.map { Format.day($0) } ?? " ", tint: isOld ? Palette.warning : nil, base: Palette.detail)
				.font(ListFont.day)
				.monospacedDigit()
				.padding(.leading, PositionColumns.inset - PositionColumns.cellInset)
				.padding(.top, 1)
			// The ribbon starts at the edge of the row and reaches into the gap before the name. As an overlay it leaves the
			// cell as wide as its column, as the category ribbon of a transaction does.
			Color.clear
				.frame(height: Ribbon.height)
				.overlay(alignment: .leading) {
					AssetClassRibbon(model: model, holding: holding, color: color)
						.padding(.leading, -PositionColumns.cellInset)
				}
		}
	}
}

/// The asset class of a position as a ribbon that works as the category ribbon of a transaction: the pointer lights it,
/// and a click opens the entries of the submenu "Asset Class" at the pointer, for the selected positions when the row is
/// one of them (owner decision of 16 December 2026).
struct AssetClassRibbon: View {
	let model: AppModel
	let holding: Holding
	let color: Color

	var body: some View {
		let id = holding.id
		RibbonButton(help: String(localized: "Assign Asset Class")) {
			let selection = model.selectedPositions
			let ids = selection.contains(id) && selection.count > 1 ? selection : [id]
			AssetClassMenu.popUp(model: model, positions: ids.compactMap { model.ledger.holding($0) })
		} label: { hovered in
			Ribbon(text: holding.assetClass.name, color: color, isLit: hovered)
		}
		.accessibilityLabel(holding.assetClass.name)
		.accessibilityHint("Assign Asset Class")
	}
}

/// The name in bold with the speech bubble of a comment, over the ISIN and the WKN, each only when the source sends it.
///
/// An open position shows its comment below these two lines (design of `refine-portfolio-view`): after a gap of 7 points,
/// the speech bubble and the whole comment, from the start of the name to the end of the value, over the columns to the
/// right of this one. The table measures the higher row from its cells. The cell reads `AppModel.openedPosition` itself,
/// so a click redraws only the name cells and not the table.
struct NameCell: View {
	let model: AppModel
	let key: TableKey
	let holding: Holding
	let line: CommentLine

	var body: some View {
		let security = holding.security
		let opened = model.openedPosition
		VStack(alignment: .leading, spacing: PositionColumns.lineGap) {
			HStack(spacing: 6) {
				// The full name in the help tag, for a name that the column cuts.
				Text(security.name).font(ListFont.name).lineLimit(1).help(security.name)
				if let comment = holding.comment {
					CommentMark()
						.help(comment)
						.accessibilityLabel("Comment: \(comment)")
				}
			}
			// One text, so a narrow column cuts its end with an ellipsis, and it never runs into the next column.
			if let numbers = Self.numbers(of: security) { numbers.lineLimit(1) }
			if let comment = holding.comment, opened?.id == holding.id, opened?.key == key {
				HStack(alignment: .firstTextBaseline, spacing: 7) {
					CommentMark().accessibilityHidden(true)
					// A cell of a table shows one line unless it says otherwise.
					Text(comment)
						.lineLimit(nil)
						.lineSpacing(2)
						.fixedSize(horizontal: false, vertical: true)
				}
				// A width of its own: the table measures a row with the ideal width of its cells, which gives the text one line.
				.frame(width: line.width, alignment: .leading)
				.frame(maxWidth: .infinity, alignment: .leading)
				.padding(.top, 7 - PositionColumns.lineGap)
			}
		}
	}

	/// "ISIN DE0000000004   WKN 123456", each label in the color of the labels and its number in the color of the details.
	/// One space after a label and three between the two numbers, about the 3 and 10 points of the draft. Nil without either.
	private static func numbers(of security: Security) -> Text? {
		let parts: [Text] = [("ISIN" as LocalizedStringKey, security.isin), ("WKN", security.securityNumber)].compactMap { label, value in
			value.map { Text(label).foregroundStyle(Palette.secondaryText) + Text(verbatim: " " + $0).foregroundStyle(Palette.detail) }
		}
		guard let first = parts.first else { return nil }
		return parts.dropFirst().reduce(first) { $0 + Text(verbatim: "   ") + $1 }
	}
}

/// The width of the comment line of an open position, from the start of the name to the end of the value: the width of
/// the rows less the fixed columns and insets. Only the open row reads it, so a new width of the window redraws that row
/// and not the table.
@MainActor @Observable
final class CommentLine {
	/// The width of the table and of a classic scroll bar, which the rows lose.
	var table: CGFloat = 0
	var scroller: CGFloat = 0

	/// At least the narrowest name column, so a row that draws before the table has its width, or a table narrower than
	/// its columns, never measures the comment one word per line.
	var width: CGFloat {
		let before = 2 * PositionColumns.cellInset + PositionColumns.quoteDay + PositionColumns.gap + PositionColumns.trailing
		return max(PositionColumns.minName, table - scroller - before)
	}
}

/// How far the table of the positions is scrolled sideways. Only the header reads it, so a scroll moves the header and draws
/// nothing else again.
@MainActor @Observable
final class HeaderScroll {
	var x: CGFloat = 0
}

/// The speech bubble of a comment, in the note color.
struct CommentMark: View {
	var body: some View {
		Image(systemName: "ellipsis.bubble.fill")
			.foregroundStyle(Palette.note)
			.fixedSize()
	}
}

/// The value in the size of the amount of a transaction over the profit or loss as "amount · percent". The color and the
/// sign say profit or loss, so the row needs no word for it. A text that shows zero has neither, so "0,00 %" next to
/// "+0,01 €" has no color.
struct ValueCell: View {
	let value: Money?
	let gain: Holding.Gain?

	var body: some View {
		VStack(alignment: .trailing, spacing: PositionColumns.valueGap) {
			if let value { AmountText(money: value).font(ListFont.amount).lineLimit(1) } else { Text(verbatim: " ").font(ListFont.amount) }
			if let gain {
				HStack(spacing: 0) {
					TintedText(text: Format.gain(gain.amount), tint: Self.tint(Format.gainSign(gain.amount)))
					if let percent = gain.percent {
						Text(verbatim: " · ").foregroundStyle(Palette.secondaryText)
						TintedText(text: Format.gainPercent(percent), tint: Self.tint(Format.gainSign(percent: percent)))
					}
				}
				.font(ListFont.small)
				.monospacedDigit()
				.lineLimit(1)
			}
		}
	}

	static func tint(_ sign: Format.GainSign?) -> Color? {
		switch sign {
		case .profit: Palette.green
		case .loss: Palette.red
		case nil: nil
		}
	}
}

extension Ledger {
	/// The currency in which a position shows its value and its profit or loss, and by which it sorts: the currency of its account.
	func positionCurrency(of h: Holding) -> String {
		account(h.accountID)?.currency ?? h.marketValue?.currency ?? "EUR"
	}
}

/// Hands each plain click on a row of the table next to it to `click`, with the row, the width that a classic scroll
/// bar takes from the table to `scrollerWidth`, and how far the table is scrolled sideways to `scrolled`. The table reports no click on a row that is selected already, which a
/// second click on an open position is, so `PositionClickWatcher` reads the clicks of the window before the table gets them.
/// `drags` counts the drags of positions that started, `AppModel.positionDrags`, so a drag opens nothing.
struct PositionClicks: NSViewRepresentable {
	let click: @MainActor (Int) -> Void
	/// Takes the position of a double click, whose first click went to `click`.
	let doubleClick: @MainActor (UUID) -> Void
	/// The ID of the position in a row.
	let position: @MainActor (Int) -> UUID?
	/// Whether a click at this point of the row, from its top left corner, opens its position.
	let opens: @MainActor (Int, CGPoint) -> Bool
	let drags: @MainActor () -> Int
	let scrollerWidth: @MainActor (CGFloat) -> Void
	let scrolled: @MainActor (CGFloat) -> Void

	func makeNSView(context: Context) -> PositionClickWatcher {
		let watcher = PositionClickWatcher()
		watcher.click = click
		watcher.doubleClick = doubleClick
		watcher.position = position
		watcher.opens = opens
		watcher.drags = drags
		watcher.scrollerWidth = scrollerWidth
		watcher.scrolled = scrolled
		watcher.monitor = NSEvent.addLocalMonitorForEvents(matching: .leftMouseDown) { [weak watcher] event in
			MainActor.assumeIsolated { watcher?.handle(event) }
			return event
		}
		return watcher
	}

	func updateNSView(_ watcher: PositionClickWatcher, context: Context) {
		watcher.click = click
		watcher.doubleClick = doubleClick
		watcher.position = position
		watcher.opens = opens
		watcher.drags = drags
		watcher.scrollerWidth = scrollerWidth
		watcher.scrolled = scrolled
	}

	static func dismantleNSView(_ watcher: PositionClickWatcher, coordinator: ()) { watcher.stop() }
}

/// A view without content behind the table of positions, with the frame of the table. It watches the clicks of its window
/// and the scroll bar of its table. The debug harness finds it by its class and hands it its click, because a click that
/// the harness sends never passes the monitor of the window.
final class PositionClickWatcher: NSView {
	var click: @MainActor (Int) -> Void = { _ in }
	var doubleClick: @MainActor (UUID) -> Void = { _ in }
	var position: @MainActor (Int) -> UUID? = { _ in nil }
	var opens: @MainActor (Int, CGPoint) -> Bool = { _, _ in true }
	var drags: @MainActor () -> Int = { 0 }
	var scrollerWidth: @MainActor (CGFloat) -> Void = { _ in }
	var scrolled: @MainActor (CGFloat) -> Void = { _ in }
	var monitor: Any?
	/// The row of the last plain mouse-down, the number of drags then, and its time, until the button goes up. For the second
	/// click of a double click, also the position of the first click.
	private var pending: (row: Int, drags: Int, time: TimeInterval, double: UUID?)?
	/// The position of the last plain mouse-down that a click could open, which a second click with the click count 2 edits.
	private var firstClick: UUID?
	/// Waits for the button to go up when no tracking loop of the table took the mouse-up.
	private var upMonitor: Any?
	/// Found once, so a click costs no search through the views of the window.
	private weak var table: NSTableView?
	private var observers: [NSObjectProtocol] = []
	private var reportedWidth: CGFloat?
	private var reportedScroll: CGFloat?

	/// A plain click inside the table opens or closes the position of its row once the button goes up in the same row. A
	/// click with ⌘, ⇧, ⌃, or ⌥ changes only the selection or opens the context menu, so it opens nothing, and neither does
	/// a click on a scroll bar or a drag of the position onto a heading of "Group by asset class". The second click of a
	/// double click opens the editor of the purchase price of the position of the first click once the button goes up in the
	/// same row, without a drag, and leaves the position as the first click left it. The first click can close a comment line,
	/// so the second one may land on the next row.
	///
	/// The table tracks the mouse in a loop of its own until the button goes up or a drag starts, and a monitor of the
	/// window sees no event of that loop. So the watcher looks again when the run loop is back in its default mode, after
	/// that loop: a drag that started in between counted in `drags`, and else the button is up, unless no loop took the
	/// mouse, and then a monitor waits for the mouse-up.
	func handle(_ event: NSEvent) {
		guard event.window === window else { return }
		let first = firstClick
		firstClick = nil
		guard event.clickCount <= 2, event.modifierFlags.intersection([.command, .shift, .control, .option]).isEmpty,
			bounds.contains(convert(event.locationInWindow, from: nil)), let table = tableView() else { return }
		var hit = window?.contentView?.hitTest(event.locationInWindow)
		while let view = hit {
			if view is NSScroller { return }
			hit = view.superview
		}
		let point = table.convert(event.locationInWindow, from: nil)
		guard table.visibleRect.contains(point) else { return }
		let row = table.row(at: point)
		var double: UUID?
		if event.clickCount == 2 {
			guard let first else { return }
			double = first
		} else {
			guard row >= 0 else { return }
			// The table is flipped, so the height counts down from the top of the row.
			let frame = table.rect(ofRow: row)
			guard opens(row, CGPoint(x: point.x - frame.minX, y: point.y - frame.minY)) else { return }
			firstClick = position(row)
		}
		stopWaiting()
		pending = (row, drags(), event.timestamp, double)
		RunLoop.main.perform(inModes: [.default]) { [weak self] in
			MainActor.assumeIsolated { self?.afterMouseDown() }
		}
	}

	private func afterMouseDown() {
		guard let down = pending else { return }
		if NSEvent.pressedMouseButtons & 1 == 0 {
			// The tracking loop of the table leaves its last event, the mouse-up, as the current one. Without that loop the
			// current event can be the mouse-up of an earlier click elsewhere, which says nothing about this one.
			let up = NSApp.currentEvent.flatMap { $0.type == .leftMouseUp && $0.timestamp >= down.time ? $0 : nil }
			finish(at: up)
			return
		}
		upMonitor = NSEvent.addLocalMonitorForEvents(matching: .leftMouseUp) { [weak self] event in
			MainActor.assumeIsolated { self?.finish(at: event) }
			return event
		}
	}

	/// Opens or closes the position of the pending row, or edits the position of a double click, unless a drag started or the
	/// button went up over another row.
	private func finish(at up: NSEvent?) {
		guard let (row, count, _, double) = pending else { return }
		stopWaiting()
		guard drags() == count else { return }
		if let up, up.window === window, let table {
			let point = table.convert(up.locationInWindow, from: nil)
			guard table.row(at: point) == row else { return }
		}
		if let double { doubleClick(double) } else { click(row) }
	}

	private func stopWaiting() {
		pending = nil
		if let upMonitor { NSEvent.removeMonitor(upMonitor) }
		upMonitor = nil
	}

	override func viewDidMoveToWindow() {
		super.viewDidMoveToWindow()
		// SwiftUI adds the table next to this view in the same update, so it is there a turn later.
		DispatchQueue.main.async { [weak self] in self?.watchScroller() }
	}

	override func setFrameSize(_ newSize: NSSize) {
		super.setFrameSize(newSize)
		reportScroller()
	}

	func stop() {
		if let monitor { NSEvent.removeMonitor(monitor) }
		monitor = nil
		stopWaiting()
		observers.forEach(NotificationCenter.default.removeObserver)
		observers = []
	}

	/// A classic scroll bar, which a Mac with a mouse shows by default, comes and goes with the rows and narrows the clip
	/// view of the table, and the user can change the style of the scroll bars at any time.
	private func watchScroller() {
		guard window != nil, observers.isEmpty, let clip = tableView()?.enclosingScrollView?.contentView else { return }
		clip.postsFrameChangedNotifications = true
		clip.postsBoundsChangedNotifications = true
		let report: @Sendable (Notification) -> Void = { [weak self] _ in MainActor.assumeIsolated { self?.reportScroller() } }
		let scroll: @Sendable (Notification) -> Void = { [weak self] _ in MainActor.assumeIsolated { self?.reportScroll() } }
		observers = [
			NotificationCenter.default.addObserver(forName: NSView.frameDidChangeNotification, object: clip, queue: .main, using: report),
			NotificationCenter.default.addObserver(forName: NSScroller.preferredScrollerStyleDidChangeNotification, object: nil, queue: .main, using: report),
			NotificationCenter.default.addObserver(forName: NSView.boundsDidChangeNotification, object: clip, queue: .main, using: scroll),
		]
		reportScroller()
		reportScroll()
	}

	/// How far the table is scrolled sideways, which it is only when the window is narrower than its columns. A scroll up
	/// or down reports nothing. The scroll view reaches under the sidebar, so its content starts at the inset of its clip
	/// view.
	private func reportScroll() {
		guard let clip = table?.enclosingScrollView?.contentView else { return }
		let x = clip.bounds.minX + clip.contentInsets.left
		guard x != reportedScroll else { return }
		reportedScroll = x
		scrolled(x)
	}

	/// The width that the scroll bar takes from the table: the scroll view less its clip view, 0 for an overlay scroll bar.
	private func reportScroller() {
		guard let scroll = table?.enclosingScrollView else { return }
		let width = max(0, scroll.frame.width - scroll.contentView.frame.width - 2 * scroll.contentView.frame.minX)
		guard width != reportedWidth else { return }
		reportedWidth = width
		// After the layout of AppKit, not inside it, because the width changes the state of a SwiftUI view.
		DispatchQueue.main.async { [weak self] in self?.scrollerWidth(width) }
	}

	private func tableView() -> NSTableView? {
		if let table { return table }
		table = Self.table(near: self)
		return table
	}

	/// The table of the positions: the table whose scroll view covers the middle of this view, which stands behind the
	/// table with the same frame. The first table around this view can be another one, such as the list of the sidebar.
	private static func table(near view: NSView) -> NSTableView? {
		guard let root = view.window?.contentView else { return nil }
		let middle = view.convert(NSPoint(x: view.bounds.midX, y: view.bounds.midY), to: nil)
		func find(in v: NSView) -> NSTableView? {
			if let t = v as? NSTableView, let scroll = t.enclosingScrollView, scroll.convert(scroll.bounds, to: nil).contains(middle) { return t }
			for sub in v.subviews { if let t = find(in: sub) { return t } }
			return nil
		}
		return find(in: root)
	}
}

/// A cell of the first row of a class under "Group by asset class", with the heading of the class above its content, as
/// `AccountHeading` draws the heading of an account. Each cell draws its part: the name of the class with its color and the
/// number of its positions from the inset of the rows, and their value over their profit or loss in the last column. The
/// line below it runs across all columns. A heading below the rows of another class has 16 points of space above it. Each
/// part takes a drop of positions, which gives them the class of the heading, as its entry in the submenu "Asset Class".
struct ClassHeading<Content: View>: View {
	enum Column { case first, name, middle, last }

	let model: AppModel
	let heading: PortfolioSections.Heading?
	let column: Column
	let colors: [AssetClass: String]
	/// The row is selected, and the line above it goes.
	let isSelected: Bool
	@ViewBuilder let content: Content

	static var height: CGFloat { 34 }

	/// How far the heading reaches down from the top of its row: the space above it, the heading, and the line below it.
	static func depth(isFirst: Bool) -> CGFloat {
		RowChrome.inset + (isFirst ? 0 : 16) + height + 4 + 4
	}

	var body: some View {
		if let heading {
			VStack(alignment: .leading, spacing: 0) {
				VStack(alignment: .leading, spacing: 0) {
					// The parts of `depth(isFirst:)`.
					Color.clear.frame(height: heading.isFirst ? 0 : 16)
					Color.clear
						.frame(maxWidth: .infinity)
						.frame(height: Self.height)
						.overlay(alignment: column == .last ? .trailing : .leading) { label(heading) }
					// The line that AppKit draws below a row, 6 points in from both edges of the table.
					Color.clear
						.frame(height: 4)
						.overlay(alignment: .bottom) {
							if !isSelected {
								Palette.separator
									.frame(height: 1)
									.padding(.leading, column == .first ? 0 : -RowChrome.halfGap)
									.padding(.trailing, column == .last ? 0 : -RowChrome.halfGap)
							}
						}
						.accessibilityHidden(true)
				}
				// Across the gaps between the cells and up to the top of the row, lit while a drag of positions is over it.
				.background {
					Rectangle()
						.fill(model.positionDropTarget == heading.assetClass ? AnyShapeStyle(Color.accentColor.opacity(0.18)) : AnyShapeStyle(Palette.list))
						.padding(.horizontal, -RowChrome.halfGap)
						.padding(.top, -RowChrome.inset)
				}
				.contentShape(Rectangle())
				.dropDestination(for: DraggedPositions.self) { items, _ in
					model.drop(positions: Set(items.flatMap(\.ids)), on: heading.assetClass)
				} isTargeted: { over in
					model.dropTarget(heading.assetClass, isOver: over)
				}
				.environment(\.backgroundProminence, .standard)
				Color.clear.frame(height: 4)
				content
			}
		} else {
			content
		}
	}

	@ViewBuilder
	private func label(_ heading: PortfolioSections.Heading) -> some View {
		switch column {
		case .name:
			// The name starts at the inset of the rows, in the first column, and stands in this column, whose background
			// would otherwise cover it after the width of the first one, as the heading of an account does (#526).
			HStack(alignment: .firstTextBaseline, spacing: 6) {
				Circle().fill(RibbonFill(color: AssetClassColors.color(of: heading.assetClass, chosen: colors))).frame(width: 8, height: 8)
					.alignmentGuide(.firstTextBaseline) { $0[.bottom] - 0.5 }
				VStack(alignment: .leading, spacing: 3) {
					Text(heading.assetClass.name).font(ListFont.heading).foregroundStyle(Palette.detail)
					Text(Format.positionCount(selected: 0, shown: heading.count, of: heading.count))
						.font(ListFont.small).foregroundStyle(Palette.secondaryText)
				}
			}
			.lineLimit(1)
			.frame(maxWidth: .infinity, alignment: .leading)
			.padding(.leading, -(PositionColumns.quoteDay + PositionColumns.gap - (PositionColumns.inset - PositionColumns.cellInset)))
			.accessibilityElement(children: .combine)
			.accessibilityAddTraits(.isHeader)
		case .last:
			VStack(alignment: .trailing, spacing: 3) {
				Text(Format.sums(heading.value)).font(ListFont.heading).monospacedDigit()
				if !heading.gain.isEmpty {
					HStack(spacing: 8) {
						ForEach(heading.gain.amounts, id: \.currency) { gain in
							TintedText(text: Format.gain(gain), tint: ValueCell.tint(Format.gainSign(gain)))
						}
					}
					.font(ListFont.small)
					.monospacedDigit()
				}
			}
			.lineLimit(1)
			.padding(.trailing, PositionColumns.trailing)
		case .first, .middle:
			EmptyView()
		}
	}
}

/// A text in a color of its own, such as a profit in green. A selected table row shows it in the color of the row text,
/// where the color would be hard to read on the accent color, as `AmountText` does with a negative amount.
struct TintedText: View {
	let text: String
	let tint: Color?
	/// The style without a tint.
	var base = AnyShapeStyle(.primary)
	@Environment(\.backgroundProminence) private var prominence

	var body: some View {
		Text(text).foregroundStyle(tint.flatMap { prominence == .increased ? nil : AnyShapeStyle($0) } ?? base)
	}
}

/// The submenu "Asset Class" of the selected positions: "Automatic" and the eight classes, with a mark at the user's
/// choice that all of them share, or at "Automatic" when none of them has a choice.
struct AssetClassMenu: View {
	@Environment(AppModel.self) private var model
	let positions: [Holding]

	var body: some View {
		let ids = Set(positions.map(\.id))
		let shared = Self.sharedChoice(of: positions)
		Menu("Asset Class") {
			Toggle("Automatic", isOn: chosen(shared == .some(nil)) { model.setAssetClass(nil, of: ids) })
			Divider()
			ForEach(AssetClass.allCases, id: \.self) { c in
				Toggle(c.name, isOn: chosen(shared == .some(c)) { model.setAssetClass(c, of: ids) })
			}
			Divider()
			// The one place of the settings, because the classes have no row in the sidebar.
			Button("Asset Class Settings...") { model.sheet = .assetClassSettings }
		}
	}

	/// A mark that chooses its entry on every click, also on a marked one, as a menu item does.
	private func chosen(_ isMarked: Bool, choose: @escaping () -> Void) -> Binding<Bool> {
		Binding(get: { isMarked }, set: { _ in choose() })
	}

	/// The user's choice that all the positions share, nil inside for "Automatic", or nil when they differ, so no entry
	/// has a mark.
	static func sharedChoice(of positions: [Holding]) -> AssetClass?? {
		let choices = Set(positions.map(\.userAssetClass))
		return choices.count == 1 ? choices.first : nil
	}

	/// The same entries as a menu at the pointer, for the ribbon of a position, as `CategoryChoices.popUp` for the
	/// category ribbon. The menu is built on the click, so the rows build no menu.
	@MainActor
	static func popUp(model: AppModel, positions: [Holding]) {
		let ids = Set(positions.map(\.id))
		let shared = sharedChoice(of: positions)
		let menu = NSMenu()
		let automatic = ActionMenuItem(title: String(localized: "Automatic")) { model.setAssetClass(nil, of: ids) }
		automatic.state = shared == .some(nil) ? .on : .off
		menu.addItem(automatic)
		menu.addItem(.separator())
		for c in AssetClass.allCases {
			let item = ActionMenuItem(title: c.name) { model.setAssetClass(c, of: ids) }
			item.state = shared == .some(c) ? .on : .off
			menu.addItem(item)
		}
		menu.addItem(.separator())
		menu.addItem(ActionMenuItem(title: String(localized: "Asset Class Settings...")) { model.sheet = .assetClassSettings })
		menu.popUp(positioning: nil, at: NSEvent.mouseLocation, in: nil)
	}
}

/// The number of positions and their sum, or of the selected ones, as the status line of the transactions shows them.
/// While the filters or the search hide positions, the number counts the shown ones of all.
struct HoldingsStatusLine: View {
	@Environment(AppModel.self) private var model
	let rows: [Holding]
	/// The number of positions of the view, also those that the filters and the search hide.
	let total: Int
	let selection: Set<UUID>

	var body: some View {
		let selected = rows.filter { selection.contains($0.id) }
		let shown = selected.count > 1 ? selected : rows
		let sums = shown.reduce(into: MoneySums()) { sums, h in
			if let value = h.value(in: model.ledger.account(h.accountID)?.currency ?? "EUR") { sums.add(value) }
		}
		// An empty sum takes the currency of the portfolio, as the status line of the transactions does.
		let firstRowCurrency = model.ledger.sumCurrency(of: shown, portfolios: model.selectedPortfolios ?? [])
		HStack(spacing: 12) {
			Group {
				if let status = model.refreshStatus {
					HStack(spacing: 6) {
						ProgressView().controlSize(.mini)
						Text(status).lineLimit(1)
					}
					.foregroundStyle(Palette.secondaryText)
				} else if let problem = model.backgroundProblem {
					BackgroundProblemButton(problem: problem)
				}
			}
			.frame(maxWidth: .infinity, alignment: .leading)
			HStack(spacing: 12) {
				Text(Format.positionCount(selected: selected.count, shown: rows.count, of: total))
					.foregroundStyle(Palette.detail)
				Text("Sum: \(Format.sums(sums.shownAmounts(viewCurrency: model.selectedCurrency, firstRowCurrency: firstRowCurrency)))")
					.monospacedDigit()
					.textSelection(.enabled)
			}
			.fixedSize()
			Color.clear.frame(maxWidth: .infinity, maxHeight: 0)
		}
		.font(.system(size: 11))
		.padding(.horizontal, 16)
		.frame(height: StatusLine.height)
	}
}

/// The total profit or loss of the positions of the selected portfolios, for the upper right corner of the header.
struct TotalGainText: View {
	@Environment(AppModel.self) private var model
	let accountIDs: [UUID]

	var body: some View {
		let gain = model.ledger.totalGain(of: accountIDs)
		if !gain.isEmpty {
			let amounts = gain.amounts
			let label = amounts.allSatisfy { !$0.isNegative } ? String(localized: "Profit") : amounts.allSatisfy(\.isNegative) ? String(localized: "Loss") : String(localized: "Profit/Loss")
			Text("\(label): \(Format.sums(gain))").font(.subheadline).monospacedDigit().foregroundStyle(Palette.detail)
		}
	}
}
