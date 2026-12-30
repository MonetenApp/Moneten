import Domain
import SwiftUI

/// One bar of a `ScrollingBarChart`: a day, a month, a quarter, or a year.
struct StripBar: Identifiable, Equatable {
	let start: Day
	/// The first day after the bar.
	let end: Day
	let money: Money
	/// The name of the bar, or nil for the day of `start`, which `title` formats only when the pointer or VoiceOver
	/// asks: a balance chart has a bar for each day of a long history.
	private let titleText: String?
	/// The text at the top: the month or year that starts here, or the period of the bar.
	let label: String?
	/// A line at the leading edge marks the start of a month or a year.
	let startsGroup: Bool
	var id: Int { start.rawValue }
	var value: Double { Format.chartValue(money.minorUnits, money.currency) }
	/// The name of the bar for the pointer and VoiceOver, such as "3 Nov 2026".
	var title: String { titleText ?? Format.day(start) }

	init(start: Day, end: Day, money: Money, title: String?, label: String?, startsGroup: Bool) {
		self.start = start
		self.end = end
		self.money = money
		titleText = title
		self.label = label
		self.startsGroup = startsGroup
	}
}

/// A bar chart as MoneyMoney draws it: bars of a fixed width that do not stretch to the window, in a
/// row that scrolls sideways with the trackpad and starts at the newest bar on the right. The scale
/// covers every bar, so scrolling does not change it. The bars are drawn in chunks, and only the
/// chunks around the part in view are built, so ten years of days stay fast. Each chunk stands at its
/// place in `BarStrip`: a LazyHStack did not know the width of the chunks it had not built, so it drew
/// the newest months of a long history at another place than the pointer looked for them (issue #711).
struct ScrollingBarChart: View {
	enum Style {
		/// The balance chart: a line and a label where a month or a year starts, no amount axis.
		case separators
		/// The category chart: a label centered above each bar, and the highest amount, zero, and the
		/// lowest amount at the leading edge.
		case centered
	}

	let bars: [StripBar]
	let style: Style
	let barWidth: CGFloat
	let gap: CGFloat
	let positive: Color
	let negative: Color
	let select: (StripBar) -> Void
	/// Where each bar stands in the row.
	private let strip: BarStrip
	@State private var hovered: Int?
	/// The part of the row in view, so the value under the pointer stays inside it.
	@State private var visible = CGRect.zero
	/// The part in view in steps of `Span.step`, for which the chunks are built. Unlike `visible` it stays the same for
	/// most of a scroll, so the chart is not drawn again for each point. Nil before the first layout, which shows the newest bars.
	@State private var span: Span?
	@State private var position = ScrollPosition(edge: .trailing)

	/// A part of the row from one step to another.
	private struct Span: Equatable {
		static let step: CGFloat = 240
		let start: CGFloat
		let end: CGFloat

		init(_ rect: CGRect) {
			start = (rect.minX / Self.step).rounded(.down) * Self.step
			end = (rect.maxX / Self.step).rounded(.up) * Self.step
		}
	}

	/// `hovered` presets the bar under the pointer, for a snapshot of the debug harness.
	init(bars: [StripBar], style: Style, barWidth: CGFloat, gap: CGFloat, positive: Color, negative: Color, hovered: Int? = nil,
		select: @escaping (StripBar) -> Void) {
		self.bars = bars
		self.style = style
		self.barWidth = barWidth
		self.gap = gap
		self.positive = positive
		self.negative = negative
		self.select = select
		// Bars that start a month or year begin a chunk, so a label never crosses the edge of its chunk. Without such
		// starts, chunks hold twelve bars.
		strip = BarStrip(count: bars.count, pitch: Double(barWidth + gap)) { style == .separators ? bars[$0].startsGroup : $0 % 12 == 0 }
		_hovered = State(initialValue: hovered)
	}

	/// The strip of labels above the bars.
	nonisolated static let labelHeight: CGFloat = 22
	/// Room below the bars for the date and amount of the bar under the pointer, and the scroller.
	nonisolated static let bottomInset: CGFloat = 44

	private var pitch: CGFloat { barWidth + gap }

	var body: some View {
		let scale = Scale(values: bars.map(\.value))
		HStack(spacing: 0) {
			if style == .centered { AmountLabels(scale: scale) }
			GeometryReader { geometry in
				let width = CGFloat(strip.width)
				let shown = span ?? Span(CGRect(x: width - geometry.size.width, y: 0, width: geometry.size.width, height: 0))
				ScrollView(.horizontal) {
					ZStack(alignment: .topLeading) {
						Color.clear
						ForEach(strip.chunks(from: Double(shown.start), to: Double(shown.end))) { chunk in
							ChunkView(bars: bars[chunk.bars], style: style, barWidth: barWidth, gap: gap, scale: scale,
								positive: positive, negative: negative, hovered: hovered, height: geometry.size.height, select: select)
								.offset(x: CGFloat(chunk.start))
						}
					}
					.frame(width: width, alignment: .topLeading)
					// The value of the hovered bar lies over the row and leaves its width and place alone. In one stack
					// with the bars, a label left of a short row widened the stack and pushed the bars out of view.
					.overlay(alignment: .topLeading) {
						if let index = bars.firstIndex(where: { $0.id == hovered }) {
							valueLabel(bars[index], index: index, chartHeight: geometry.size.height, chartWidth: geometry.size.width)
						}
					}
					.contentShape(Rectangle())
					.onContinuousHover { phase in
						if case let .active(location) = phase { hovered = bar(at: location.x)?.id } else { hovered = nil }
					}
					.onTapGesture { location in
						if let bar = bar(at: location.x) { select(bar) }
					}
				}
				.defaultScrollAnchor(.trailing)
				.scrollPosition($position)
				.onScrollGeometryChange(for: CGRect.self, of: \.visibleRect) { _, rect in visible = rect }
				.onScrollGeometryChange(for: Span.self, of: { Span($0.visibleRect) }) { _, new in span = new }
				// Another period keeps the view, so the row jumps again when its newest bar changes.
				.onChange(of: bars.last?.id) { position.scrollTo(edge: .trailing) }
				.background {
					if style == .separators {
						// As in MoneyMoney: a dashed line at zero across the whole chart, behind the bars.
						Canvas { context, size in
							let y = scale.y(0, chartHeight: size.height) + 0.5
							let line = Path { $0.addLines([CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y)]) }
							context.stroke(line, with: .color(Palette.bandZero), style: StrokeStyle(lineWidth: 1, dash: [3, 1.5]))
						}
					}
				}
			}
		}
	}

	/// As in MoneyMoney: the date and the amount of the bar under the pointer, below the bars and
	/// just after the bar, or before it when the row ends there.
	private func valueLabel(_ bar: StripBar, index: Int, chartHeight: CGFloat, chartWidth: CGFloat) -> some View {
		let left = CGFloat(index) * pitch + (style == .centered ? gap / 2 : 0)
		let right = left + barWidth
		let total = CGFloat(strip.width)
		let limit = visible.width > 0 ? min(total, visible.maxX) : total
		// A row shorter than the chart stands at its trailing edge, so the room before the row is free for the label.
		let start = min(visible.width > 0 ? visible.minX : 0, total - chartWidth)
		// The label is placed from `start`, the leftmost place it may take, so it never reaches before the leading
		// edge of its stack, which the overlay aligns with the row.
		return ZStack(alignment: .topLeading) {
			Color.clear.frame(width: 0, height: 0)
			VStack(alignment: .leading, spacing: 0) {
				Text(bar.title)
				Text(Format.money(bar.money)).fontWeight(.bold).monospacedDigit()
			}
			.font(.system(size: 13))
			.foregroundStyle(Palette.onBand)
			.fixedSize()
			.alignmentGuide(.leading) { d in start - (right + 6 + d.width <= limit ? right + 6 : max(start, left - 6 - d.width)) }
		}
		.offset(x: start, y: chartHeight - Self.bottomInset + 6)
		.allowsHitTesting(false)
	}

	/// The bar under a point of the scrolling row.
	private func bar(at x: CGFloat) -> StripBar? {
		strip.bar(at: Double(x)).map { bars[$0] }
	}

	/// The values of the top and the bottom of the plot. Zero is always in it, and the longest bar
	/// keeps a little room to the edge.
	struct Scale {
		let lower: Double
		let upper: Double
		let maximum: Double
		let minimum: Double

		init(values: [Double]) {
			maximum = max(0, values.max() ?? 0)
			minimum = min(0, values.min() ?? 0)
			let room = max(maximum - minimum, 1) * 0.04
			upper = maximum > 0 ? maximum + room : (minimum < 0 ? room : 1)
			lower = minimum < 0 ? minimum - room : 0
		}

		/// The y of a value in a chart of `chartHeight`, between the labels and the room for the scroller.
		func y(_ value: Double, chartHeight: CGFloat) -> CGFloat {
			let top = ScrollingBarChart.labelHeight + 4
			let plot = chartHeight - top - ScrollingBarChart.bottomInset
			return top + CGFloat((upper - value) / (upper - lower)) * plot
		}
	}
}

/// The bars of one month, year, or twelve periods. A Canvas draws them in one pass.
private struct ChunkView: View {
	let bars: ArraySlice<StripBar>
	let style: ScrollingBarChart.Style
	let barWidth: CGFloat
	let gap: CGFloat
	let scale: ScrollingBarChart.Scale
	let positive: Color
	let negative: Color
	let hovered: Int?
	let height: CGFloat
	let select: (StripBar) -> Void

	var body: some View {
		let pitch = barWidth + gap
		let width = CGFloat(bars.count) * pitch
		Canvas { context, size in
			let zero = scale.y(0, chartHeight: size.height)
			for (i, bar) in bars.enumerated() {
				let x = CGFloat(i) * pitch + (style == .centered ? gap / 2 : 0)
				// As in MoneyMoney: a light column behind the bar under the pointer. It starts below the
				// labels, which it would make too faint in dark mode.
				if bar.id == hovered {
					let top = ScrollingBarChart.labelHeight
					context.fill(Path(CGRect(x: x, y: top, width: barWidth, height: size.height - top)), with: .color(Palette.bandHover))
				}
				let y = scale.y(bar.value, chartHeight: size.height)
				// A bar of zero or a few cents is a line, so every period shows where it is.
				var rect = CGRect(x: x, y: min(y, zero), width: barWidth, height: abs(y - zero))
				if rect.height < 1 { rect = CGRect(x: x, y: zero - (bar.value < 0 ? 0 : 1), width: barWidth, height: 1) }
				let color = bar.value < 0 ? negative : positive
				context.fill(Path(rect), with: .color(color))
				if style == .centered, let label = bar.label {
					context.draw(Text(label).font(.system(size: 12)).foregroundStyle(Palette.bandLabel),
						at: CGPoint(x: x + barWidth / 2, y: 3), anchor: .top)
				}
			}
			if style == .separators, let first = bars.first, first.startsGroup {
				context.fill(Path(CGRect(x: 0, y: 0, width: 1, height: size.height - ScrollingBarChart.bottomInset)), with: .color(Palette.bandLine))
				if let label = first.label {
					let text = context.resolve(Text(label).font(.system(size: 12)).foregroundStyle(Palette.bandLabel))
					// A label that does not fit before the next month or year is left out.
					if text.measure(in: size).width + 6 <= size.width {
						context.draw(text, at: CGPoint(x: 5, y: 3), anchor: .topLeading)
					}
				}
			}
		}
		.frame(width: width, height: height)
		.accessibilityElement(children: .contain)
		.accessibilityChildren {
			ForEach(bars) { bar in
				Rectangle()
					.accessibilityLabel("\(bar.title): \(Format.money(bar.money))")
					.accessibilityHint("Shows its transactions in the list")
					.accessibilityAddTraits(.isButton)
					.accessibilityAction { select(bar) }
			}
		}
	}
}

/// The highest amount, zero, and the lowest amount of a category chart, as MoneyMoney writes them
/// at the leading edge: whole units with a sign.
private struct AmountLabels: View {
	let scale: ScrollingBarChart.Scale

	var body: some View {
		GeometryReader { geometry in
			let values = [scale.maximum, 0, scale.minimum].filter { $0 != 0 } + [0]
			ForEach(Array(Set(values)).sorted(by: >), id: \.self) { value in
				Text(Self.text(value))
					.font(.system(size: 11))
					.foregroundStyle(Palette.bandLabel)
					.monospacedDigit()
					.fixedSize()
					.frame(width: geometry.size.width - 6, alignment: .trailing)
					.position(x: (geometry.size.width - 6) / 2, y: scale.y(value, chartHeight: geometry.size.height))
			}
		}
		.frame(width: 72)
		.accessibilityHidden(true)
	}

	static func text(_ value: Double) -> String {
		if value.rounded() == 0 { return "0" }
		let formatter = NumberFormatter()
		formatter.numberStyle = .decimal
		formatter.maximumFractionDigits = 0
		formatter.positivePrefix = "+"
		formatter.negativePrefix = "\u{2212}"
		return formatter.string(from: NSNumber(value: value.rounded())) ?? ""
	}
}
