import Testing
@testable import Domain

@Suite("Places of the bars of a scrolling chart")
struct BarStripTests {
	/// Ten years of days, with a chunk for each month, as the daily balance chart has them.
	private static let days: [Day] = {
		var days = [Day(year: 2017, month: 1, day: 1)]
		while days.last! < Day(year: 2026, month: 12, day: 31) { days.append(days.last!.adding(days: 1)) }
		return days
	}()
	private let strip = BarStrip(count: days.count, pitch: 6) { days[$0].day == 1 }

	@Test("The bar under a point is the bar that its chunk draws there, in the whole of a long history")
	func sameBar() {
		#expect(strip.chunks.count == 120)
		var next = 0
		for chunk in strip.chunks {
			#expect(chunk.bars.lowerBound == next)
			next = chunk.bars.upperBound
			for (i, bar) in chunk.bars.enumerated() {
				// Where `ChunkView` draws the bar, and the end of the gap behind it.
				let drawn = chunk.start + Double(i) * strip.pitch
				#expect(strip.bar(at: drawn) == bar)
				#expect(strip.bar(at: drawn + 5.9) == bar)
			}
		}
		#expect(next == Self.days.count)
		#expect(strip.width == Double(Self.days.count) * 6)
	}

	@Test("A point beside the row has no bar")
	func beside() {
		#expect(strip.bar(at: -0.5) == nil)
		#expect(strip.bar(at: strip.width) == nil)
	}

	@Test("The chart draws every chunk in view and one more on each side, at both ends and in the middle")
	func visibleChunks() {
		let newest = strip.chunks(from: strip.width - 900, to: strip.width)
		#expect(newest.last?.bars.upperBound == Self.days.count)
		#expect(newest.count == 6)
		#expect(strip.chunks(from: 0, to: 900).first?.bars.lowerBound == 0)
		for start in stride(from: 0, through: strip.width - 900, by: 37) {
			let drawn = strip.chunks(from: start, to: start + 900)
			#expect(drawn.first!.bars.lowerBound <= strip.bar(at: start)!)
			#expect(drawn.last!.bars.upperBound > strip.bar(at: start + 899.9)!)
			#expect(drawn.count <= 9)
		}
	}

	@Test("A row shorter than the view, one bar, and no bars")
	func short() {
		let one = BarStrip(count: 1, pitch: 48) { _ in false }
		#expect(one.chunks.map(\.bars) == [0..<1])
		// A short row stands at the trailing edge, so the view starts before it.
		#expect(one.chunks(from: -800, to: 48).count == 1)
		#expect(one.bar(at: 47) == 0)
		let none = BarStrip(count: 0, pitch: 48) { _ in true }
		#expect(none.chunks.isEmpty)
		#expect(none.chunks(from: 0, to: 900).isEmpty)
		#expect(none.bar(at: 0) == nil)
	}
}
