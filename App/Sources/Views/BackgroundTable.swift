import AppKit
import SwiftUI
import UniformTypeIdentifiers

extension NSView {
	/// The table that this view stands behind, for an AppKit view in the `.background` of a SwiftUI `Table`. SwiftUI
	/// puts the host of a background in front of the host of its content, in the same parent. The search reads the
	/// later siblings of each of a few parents, and the scroll view must cover this view with the same top, bottom,
	/// and right edge, so that a table that SwiftUI is about to remove does not count. The scroll view can reach under
	/// the sidebar on the left, so its left edge can differ. The search goes by place and not by class: the sidebar is
	/// an outline view, and on macOS 26 a SwiftUI `Table` is one too (issue #632).
	func tableInFront() -> NSTableView? {
		guard bounds.width > 0, bounds.height > 0 else { return nil }
		let frame = convert(bounds, to: nil)
		func search(_ view: NSView, depth: Int) -> NSTableView? {
			if let scroll = view as? NSScrollView, let table = scroll.documentView as? NSTableView {
				let scrollFrame = scroll.convert(scroll.bounds, to: nil)
				return scrollFrame.minX <= frame.minX + 2 && abs(scrollFrame.maxX - frame.maxX) < 2
					&& abs(scrollFrame.minY - frame.minY) < 2 && abs(scrollFrame.height - frame.height) < 2 ? table : nil
			}
			guard depth > 0 else { return nil }
			for sub in view.subviews { if let found = search(sub, depth: depth - 1) { return found } }
			return nil
		}
		var child: NSView = self
		for _ in 0..<4 {
			guard let parent = child.superview, let index = parent.subviews.firstIndex(of: child) else { return nil }
			for sibling in parent.subviews[(index + 1)...] { if let found = search(sibling, depth: 4) { return found } }
			child = parent
		}
		return nil
	}
}

/// The drag of the rows of the SwiftUI `Table` next to it, in its `.background`. The table itself starts the drag, as an
/// AppKit table does, so a click on every part of a row reaches the table. A `.draggable` on the cells took each
/// mouse-down on their texts, and a click on an amount selected nothing (issue #709), and one on the rows makes SwiftUI
/// build a view graph for every row (see `TransactionTable`).
struct RowDrags: NSViewRepresentable {
	/// Whether the rows can be dragged. A drag over rows that cannot extends the selection.
	var isOn = true
	/// How far the heading of a group reaches down in the cells of its first row, else 0. A heading does not drag its row.
	let heading: @MainActor (Int) -> CGFloat
	/// What a drag that starts at a row carries, also for the other selected rows, or nil for no drag.
	let item: @MainActor (Int) -> NSPasteboardItem?

	func makeNSView(context: Context) -> RowDragView { RowDragView() }

	func updateNSView(_ view: RowDragView, context: Context) {
		view.isOn = isOn
		view.heading = heading
		view.item = item
		view.connect()
	}
}

/// Hands the drag of `RowDrags` to the table that stands in front of it.
final class RowDragView: NSView {
	var isOn = false
	var heading: @MainActor (Int) -> CGFloat = { _ in 0 }
	var item: @MainActor (Int) -> NSPasteboardItem? = { _ in nil }
	/// The row under the mouse-down of the drag that starts. `clickedRow` of the table does not have it yet.
	var grabbedRow = -1
	private weak var table: NSTableView?

	/// Whether a mouse-down at `point` of `table` drags its row, which it then keeps in `grabbedRow`.
	func grabs(_ point: NSPoint, in table: NSTableView) -> Bool {
		let row = table.row(at: point)
		guard isOn, row >= 0, point.y - table.rect(ofRow: row).minY >= heading(row) else {
			grabbedRow = -1
			return false
		}
		grabbedRow = row
		return true
	}

	override func viewDidMoveToWindow() {
		super.viewDidMoveToWindow()
		// SwiftUI adds the table next to this view in the same update, so it is there a turn later.
		DispatchQueue.main.async { [weak self] in self?.connect() }
	}

	override func setFrameSize(_ newSize: NSSize) {
		super.setFrameSize(newSize)
		if table == nil { DispatchQueue.main.async { [weak self] in self?.connect() } }
	}

	/// Runs on each update, because SwiftUI can give the table a data source of another class.
	func connect() {
		guard window != nil, let found = tableInFront(), found.dataSource != nil else { return }
		table = found
		RowDragSource.connect(found, to: self)
	}
}

/// Answers for a SwiftUI table when AppKit asks whether its rows can be dragged, and what a dragged row carries. The table
/// and its data source are classes of SwiftUI, which have an answer only for rows with an item provider. So each class
/// gets another implementation of that one method, which asks the `RowDragView` of the table, and SwiftUI for every table
/// without one.
@MainActor
enum RowDragSource {
	private static var connected: Set<ObjectIdentifier> = []
	private static let views = NSMapTable<NSTableView, RowDragView>.weakToWeakObjects()

	static func connect(_ table: NSTableView, to view: RowDragView) {
		views.setObject(view, forKey: table)
		guard let source = table.dataSource else { return }
		// The class that `type(of:)` names, not the one of `object_getClass`: while something observes the table, that one is
		// a class of the observation, which goes with the last observer.
		let kind: AnyClass = type(of: table), sourceKind: AnyClass = type(of: source)
		if connected.insert(ObjectIdentifier(kind)).inserted { answerWhetherRowsDrag(kind) }
		guard connected.insert(ObjectIdentifier(sourceKind)).inserted else { return }
		// From macOS 26 on, a SwiftUI table is an outline view, whose data source gets the item of the row.
		let isOutline = table is NSOutlineView
		let name = isOutline ? #selector(NSOutlineViewDataSource.outlineView(_:pasteboardWriterForItem:))
			: #selector(NSTableViewDataSource.tableView(_:pasteboardWriterForRow:))
		let methods: Protocol = isOutline ? NSOutlineViewDataSource.self : NSTableViewDataSource.self
		let isNew = !source.responds(to: name)
		answerWhatRowCarries(name, sourceKind, types: protocol_getMethodDescription(methods, name, false, true).types)
		// AppKit asks a data source only once which methods it has. The table loses its selection with its data source.
		if isNew {
			let selected = table.selectedRowIndexes
			table.dataSource = nil
			table.dataSource = source
			table.selectRowIndexes(selected, byExtendingSelection: false)
		}
	}

	private static func answerWhetherRowsDrag(_ kind: AnyClass) {
		typealias Original = @convention(c) (NSTableView, Selector, NSIndexSet, NSPoint) -> Bool
		let name = #selector(NSTableView.canDragRows(with:at:))
		guard let method = class_getInstanceMethod(kind, name) else { return }
		let original = unsafeBitCast(method_getImplementation(method), to: Original.self)
		let answer: @MainActor @convention(block) (NSTableView, NSIndexSet, NSPoint) -> Bool = { table, rows, point in
			guard let view = views.object(forKey: table) else { return original(table, name, rows, point) }
			return view.grabs(point, in: table)
		}
		class_replaceMethod(kind, name, imp_implementationWithBlock(answer), method_getTypeEncoding(method))
	}

	/// The last argument of `name` is the item of an outline view or the number of a row, one word in both, so one
	/// implementation serves both.
	private static func answerWhatRowCarries(_ name: Selector, _ kind: AnyClass, types: UnsafePointer<CChar>?) {
		typealias Original = @convention(c) (AnyObject, Selector, NSTableView, Int) -> AnyObject?
		let method = class_getInstanceMethod(kind, name)
		let original = method.map { unsafeBitCast(method_getImplementation($0), to: Original.self) }
		let answer: @MainActor @convention(block) (AnyObject, NSTableView, Int) -> AnyObject? = { source, table, argument in
			guard let view = views.object(forKey: table) else { return original?(source, name, table, argument) }
			// AppKit asks for each selected row. The row under the mouse-down carries all of them in one item, and the others
			// are only compared with it, so a drag of the whole list stays fast: `row(forItem:)` for 50,000 rows takes half a second.
			let grabbed = view.grabbedRow
			guard grabbed >= 0 else { return nil }
			if let outline = table as? NSOutlineView {
				guard let item = outline.item(atRow: grabbed) else { return nil }
				guard Int(bitPattern: Unmanaged.passUnretained(item as AnyObject).toOpaque()) == argument else { return nil }
			} else if argument != grabbed {
				return nil
			}
			return view.item(grabbed)
		}
		class_replaceMethod(kind, name, imp_implementationWithBlock(answer), types)
	}
}

extension NSPasteboardItem {
	/// `value` in the format of a `CodableRepresentation` for `type`, so that a SwiftUI drop target can read it.
	convenience init?(_ value: some Encodable, type: UTType) {
		guard let data = try? JSONEncoder().encode(value) else { return nil }
		self.init()
		setData(data, forType: NSPasteboard.PasteboardType(type.identifier))
	}
}
