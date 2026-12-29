/// Where the bars of a scrolling bar chart stand: one after the other, each `pitch` points after the one before, and in
/// chunks that the chart draws as one piece. The chart places the chunks it draws with `start`, and looks for the bar
/// under the pointer with `bar(at:)`, so both always mean the same place (issue #711).
public struct BarStrip: Sendable {
	/// The bars that the chart draws as one piece.
	public struct Chunk: Identifiable, Equatable, Sendable {
		/// The indexes of its bars.
		public let bars: Range<Int>
		/// The distance from the start of the row to its first bar.
		public let start: Double
		public var id: Int { bars.lowerBound }
	}

	/// The width of a bar and the gap to the next one.
	public let pitch: Double
	public let chunks: [Chunk]
	/// The width of all bars.
	public let width: Double

	/// `startsChunk` tells whether a bar begins a chunk. The first bar always does.
	public init(count: Int, pitch: Double, startsChunk: (Int) -> Bool) {
		self.pitch = pitch
		width = Double(count) * pitch
		var starts: [Int] = count > 0 ? [0] : []
		starts += (0..<count).dropFirst().filter(startsChunk)
		chunks = starts.indices.map { (i: Int) -> Chunk in
			let first = starts[i]
			let end = i + 1 < starts.count ? starts[i + 1] : count
			return Chunk(bars: first..<end, start: Double(first) * pitch)
		}
	}

	/// The index of the bar at `x` points from the start of the row, whose gap counts as a part of it.
	public func bar(at x: Double) -> Int? {
		x >= 0 && x < width ? min(Int(x / pitch), Int((width / pitch).rounded()) - 1) : nil
	}

	/// The chunks between two places in the row, with one more on each side, so that a scroll finds the next chunk drawn.
	public func chunks(from start: Double, to end: Double) -> ArraySlice<Chunk> {
		let first = chunks.lastIndex { $0.start <= start } ?? 0
		let last = chunks.firstIndex { $0.start >= end } ?? chunks.count
		return chunks[max(0, min(first, last) - 1)..<min(chunks.count, last + 1)]
	}
}
