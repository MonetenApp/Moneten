import Foundation

/// What a drag from this app carries: rows of the transaction list, a category, a group or an account of the sidebar,
/// or positions on their way to a heading of "Group by asset class".
public enum RowDrag: Equatable, Sendable {
	case transactions(Set<UUID>)
	case category(UUID)
	case treeItem(UUID)
	case positions(Set<UUID>)
}

extension RowDrag? {
	/// Ends the drag in progress with the drop of `dropped`, and returns what it moves. Nil when the drop is not the one of
	/// this drag: nobody tells the app that a drag was cancelled, so the drag in progress can be an old one, while the drop
	/// comes from a second copy of the app.
	public mutating func take(dropped: RowDrag?) -> RowDrag? {
		defer { self = nil }
		return self == dropped ? self : nil
	}
}
