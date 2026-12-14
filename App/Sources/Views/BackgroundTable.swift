import AppKit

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
