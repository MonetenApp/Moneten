import Foundation
import Testing
@testable import Domain

@Suite("Drops of dragged rows")
struct RowDragTests {
	@Test("Only the drop of the drag in progress counts, and a drop ends that drag")
	func onlyTheDragInProgress() {
		let own = RowDrag.transactions([UUID(), UUID()])
		// The user cancelled a drag, and the drop comes from a second copy of the app.
		var drag: RowDrag? = own
		#expect(drag.take(dropped: .transactions([UUID()])) == nil)
		#expect(drag == nil)
		drag = own
		#expect(drag.take(dropped: .category(UUID())) == nil)
		// A drop whose data cannot be read is no drop of this drag.
		drag = own
		#expect(drag.take(dropped: nil) == nil)
		drag = own
		#expect(drag.take(dropped: own) == own)
		#expect(drag.take(dropped: own) == nil)
	}
}
