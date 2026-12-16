import Domain
import SwiftUI

/// The ribbon of a row: the category of a transaction and the asset class of a position look the same. It starts at the
/// edge of the row, 113 points wide and 14 high, with the name in capitals in white on the color muted toward gray, as
/// the ribbons of MoneyMoney. The text stays white for every color, also a very light one that the user chose, by the
/// owner's decision of 28 November 2026.
struct Ribbon: View {
	static let width: CGFloat = 113
	static let height: CGFloat = 14

	let text: String
	let color: Color
	/// Lighter under the pointer, so that a ribbon that is a control reads as one.
	var isLit = false

	var body: some View {
		Text(text.uppercased())
			.font(.system(size: 10, weight: .bold))
			.kerning(0.2)
			.foregroundStyle(.white.opacity(0.95))
			.lineLimit(1)
			.padding(.leading, 4)
			.padding(.trailing, 10)
			.frame(width: Self.width, height: Self.height, alignment: .leading)
			.background(RibbonFill(color: color), in: RibbonShape())
			.overlay { RibbonShape().fill(.white.opacity(isLit ? 0.18 : 0)) }
	}
}

/// A ribbon in a row that is a control: the category of a transaction and the asset class of a position. The pointer
/// lights it, and a click runs `action`, which opens the choices at the pointer. `hovers` hears when the pointer enters
/// and leaves it.
struct RibbonButton<Label: View>: View {
	let help: String
	var hovers: (Bool) -> Void = { _ in }
	let action: () -> Void
	@ViewBuilder let label: (_ hovered: Bool) -> Label
	@State private var hovered = false

	var body: some View {
		Button(action: action) {
			label(hovered).contentShape(Rectangle())
		}
		.buttonStyle(.plain)
		.fixedSize()
		.onHover { hovered = $0; hovers($0) }
		.animation(.easeOut(duration: 0.15), value: hovered)
		.help(help)
	}
}

/// The fill of a ribbon, and of everything else that stands for a class, such as its dot in a heading and its share in the
/// allocation, so a class looks the same everywhere: `RibbonColor.fill(of:)` of the color as it resolves in light or dark
/// mode, which is `color.mix(with: Color(white: 0.6), by: 0.5)`.
struct RibbonFill: ShapeStyle {
	let color: Color

	func resolve(in environment: EnvironmentValues) -> Color {
		Color(RibbonColor.fill(of: SRGBColor(color.resolve(in: environment))))
	}
}

extension SRGBColor {
	init(_ resolved: Color.Resolved) {
		self.init(red: Double(resolved.red), green: Double(resolved.green), blue: Double(resolved.blue))
	}
}

extension Color {
	init(_ srgb: SRGBColor) {
		self.init(.sRGB, red: srgb.red, green: srgb.green, blue: srgb.blue)
	}
}

/// A band with a notch at its trailing end.
struct RibbonShape: Shape {
	func path(in rect: CGRect) -> Path {
		let notch: CGFloat = 7
		var path = Path()
		path.move(to: CGPoint(x: rect.minX, y: rect.minY))
		path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
		path.addLine(to: CGPoint(x: rect.maxX - notch, y: rect.midY))
		path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
		path.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
		path.closeSubpath()
		return path
	}
}
