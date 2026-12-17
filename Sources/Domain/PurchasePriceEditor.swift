import Foundation

/// The arithmetic of the editor of a purchase price: what its two fields show when it opens, and what it stores when it
/// closes. The fields do not follow each other while the user types, so the field that the user chose decides alone.
public struct PurchasePriceEditor: Sendable {
	public enum Field: Sendable { case unit, total }

	/// What closing the editor does: nothing, or store a price, nil to remove it. An untouched field is `unchanged` and not
	/// the price of the opening, so it never writes that price over one that a refresh brought meanwhile.
	public enum Entry: Equatable, Sendable {
		case unchanged
		case price(Quote?)
	}

	/// Whether the price of one unit is a percentage of the nominal amount.
	public let isRate: Bool
	/// The currency of the price of one unit, nil for a rate.
	public let unitCurrency: String?
	public let totalCurrency: String
	/// The values of the two fields when the editor opened, nil for an empty field.
	public let unit: Decimal?
	public let total: Decimal?
	private let stored: Quote?
	/// What the price of one unit is multiplied by to give the total: the number of units, or the nominal amount divided by 100.
	private let factor: Decimal
	/// The position as the editor opened, which a new price must still fit.
	private let opened: Holding
	private let accountCurrency: String

	/// A stored price in another currency than the market value keeps its currency, so the field shows the stored amount and
	/// closing the editor never reads 95 US dollars as 95 euros.
	public init(_ holding: Holding, accountCurrency: String) {
		opened = holding
		self.accountCurrency = accountCurrency
		stored = holding.purchasePrice
		isRate = holding.purchaseIsRate
		let currency = stored?.currency ?? holding.marketValue?.currency ?? accountCurrency
		unitCurrency = isRate ? nil : currency
		totalCurrency = isRate ? holding.nominalCurrency ?? accountCurrency : currency
		let factor = isRate ? holding.quantity / 100 : holding.quantity
		let unit = stored.map(\.amount).flatMap { $0 >= 0 ? $0 : nil }
		self.factor = factor
		self.unit = unit
		total = unit.flatMap { factor > 0 ? $0 * factor : nil }
	}

	/// Whether `holding` still has the quantity, the currencies, and the purchase price that the editor opened with. Only then
	/// does an entry made from the values of the opening mean the same for it: a total divided by an old quantity would not.
	public func isCurrent(_ holding: Holding, accountCurrency: String) -> Bool {
		let now = PurchasePriceEditor(holding, accountCurrency: accountCurrency)
		return now.stored == stored && now.factor == factor && now.isRate == isRate && now.unitCurrency == unitCurrency
			&& now.totalCurrency == totalCurrency
	}

	/// What the editor does when it closes with `field` chosen and `value` in it, nil for an empty field. A value of the opening
	/// and a price whose amounts do not fit change nothing.
	public func closing(_ field: Field, _ value: Decimal?) -> Entry {
		entry(field, value) ?? .unchanged
	}

	/// As `closing(_:_:)`, but nil for a price whose purchase value or profit no amount can hold, as every source checks with
	/// `Holding.amountsFit(in:)`, so such a price never hides the profit of the row.
	private func entry(_ field: Field, _ value: Decimal?) -> Entry? {
		guard let value else { return .price(nil) }
		func price(_ amount: Decimal) -> Entry? {
			var priced = opened
			priced.purchasePrice = Quote(amount: amount, currency: unitCurrency, day: stored?.day)
			return priced.amountsFit(in: accountCurrency) ? .price(priced.purchasePrice) : nil
		}
		switch field {
		case .unit:
			if value == unit { return .unchanged }
			return value >= 0 ? price(value) : .price(nil)
		case .total:
			if value == total || factor <= 0 { return .unchanged }
			return price(value >= 0 ? value / factor : 0)
		}
	}

	/// The text of `field` when the editor opens, for a text field: no currency sign and no thousands separators, in the decimal
	/// mark of `locale`, such as "20,00" or "95,146858". The price of one unit keeps its places up to 8 and shows at least 2,
	/// the total the places of its currency. Empty without a value.
	public func openingText(_ field: Field, locale: Locale) -> String {
		switch field {
		case .unit: unit.map { Self.text($0, places: min(8, max(2, max(0, -$0.exponent))), locale: locale) } ?? ""
		case .total: total.map { Self.text($0, places: Currency.exponent(of: totalCurrency), locale: locale) } ?? ""
		}
	}

	/// What the editor does when it closes with `text` in `field`: as `closing(_:_:)`, and nothing for an unchanged text, so a
	/// rounded total or a long price that the user did not touch changes nothing. A text that does not read as a number, or
	/// whose amounts do not fit, changes nothing either.
	public func closing(_ field: Field, text: String, locale: Locale) -> Entry {
		reading(field, text: text, locale: locale) ?? .unchanged
	}

	/// Whether the editor would close with `text` in `field`, so the field can mark a text that it would not store.
	public func isReadable(_ text: String, in field: Field, locale: Locale) -> Bool {
		reading(field, text: text, locale: locale) != nil
	}

	private func reading(_ field: Field, text: String, locale: Locale) -> Entry? {
		let trimmed = text.trimmingCharacters(in: .whitespaces)
		if trimmed == openingText(field, locale: locale) { return .unchanged }
		if trimmed.isEmpty { return entry(field, nil) }
		guard let value = Self.value(of: trimmed, currency: field == .unit ? unitCurrency : totalCurrency, region: DecimalMark(region: locale)) else { return nil }
		return entry(field, value)
	}

	/// The number in `text`, without the sign of the currency or the percent sign. A text that reads with either decimal mark
	/// takes the mark of the region, so "1.250" is 1250 in Germany.
	private static func value(of text: String, currency: String?, region: DecimalMark) -> Decimal? {
		let bare = currency.map { Currency.removingSigns(of: $0, from: text) } ?? text.replacingOccurrences(of: "%", with: "")
		return AmountParser.decimal(from: bare) ?? AmountParser.decimal(from: bare, decimalMark: region)
	}

	private static func text(_ value: Decimal, places: Int, locale: Locale) -> String {
		var exact = value
		var rounded = Decimal()
		NSDecimalRound(&rounded, &exact, places, .plain)
		return rounded.formatted(Decimal.FormatStyle(locale: locale).grouping(.never).precision(.fractionLength(places)))
	}
}

extension Holding {
	/// Whether the purchase price of the position is a rate in percent of the nominal amount: a stored price in percent, or
	/// without a price a quote in percent or a nominal amount in a currency, as of a bond.
	public var purchaseIsRate: Bool {
		if let purchasePrice { return purchasePrice.currency == nil }
		return quote.map { $0.currency == nil } ?? false || isNominal && nominalCurrency != nil
	}
}
