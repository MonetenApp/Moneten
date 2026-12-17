import Foundation
import Testing
@testable import Domain

/// The purchase price that the user enters in the editor of a position, and what a refresh does with a stored purchase price
/// (owner decision of 17 December 2026).
@Suite("Purchase prices of positions")
struct PurchasePriceTests {
	let depot = Account(position: 0, name: "Depot", kind: .portfolio, source: .bank)
	let now = Date(timeIntervalSince1970: 1_794_441_600)
	let bought = Day(year: 2024, month: 3, day: 1)

	static func decimal(_ text: String) -> Decimal { Decimal(string: text, locale: Locale(identifier: "en_US_POSIX"))! }

	func share(quantity: Decimal = 40, price: Quote? = nil, value: Money? = Money(minorUnits: 100_000, currency: "EUR")) -> Holding {
		Holding(accountID: depot.id, security: Security(name: "Musterwerke AG", isin: "DE0001234567"), quantity: quantity,
			quote: Quote(amount: 25, currency: "EUR"), marketValue: value, purchasePrice: price)
	}

	func bond(price: Quote? = nil, quote: Quote? = Quote(amount: Self.decimal("98.5"), currency: nil), nominalCurrency: String? = "EUR") -> Holding {
		Holding(accountID: depot.id, security: Security(name: "Anleihe Musterland 2030", isin: "DE0000000004"), quantity: 5000, isNominal: true,
			nominalCurrency: nominalCurrency, quote: quote, purchasePrice: price)
	}

	func refresh(_ delivered: [Holding], stored: [Holding]) -> [Holding] {
		let r = Domain.reconcile(.refresh(RefreshResult(balance: Money(minorUnits: 300_000, currency: "EUR"), transactions: nil, isPortfolio: true,
			holdings: delivered)), into: depot, stored: [], deleted: [], holdings: stored, rules: Categorizer(ledger: Ledger(accounts: [depot])), now: now)
		return r.holdings?.holdings ?? []
	}

	// MARK: The editor

	@Test("The editor of a share opens with the stored price and the price times the units, in the currency of the price")
	func opensWithPriceAndAmount() {
		let editor = PurchasePriceEditor(share(price: Quote(amount: 20, currency: "EUR", day: bought)), accountCurrency: "EUR")
		#expect(!editor.isRate)
		#expect(editor.unit == 20)
		#expect(editor.total == 800)
		#expect(editor.unitCurrency == "EUR")
		#expect(editor.totalCurrency == "EUR")
	}

	@Test("Without a purchase price both fields are empty, in the currency of the market value or else of the account")
	func opensEmpty() {
		let valued = PurchasePriceEditor(share(value: Money(minorUnits: 166_667, currency: "USD")), accountCurrency: "EUR")
		#expect(valued.unit == nil)
		#expect(valued.total == nil)
		#expect(valued.unitCurrency == "USD")
		#expect(PurchasePriceEditor(share(value: nil), accountCurrency: "CHF").unitCurrency == "CHF")
	}

	@Test("A stored price in another currency than the market value keeps its own currency and its amount")
	func storedPriceKeepsItsCurrency() {
		let usd = share(quantity: 15, price: Quote(amount: Self.decimal("95.146858"), currency: "USD"), value: Money(minorUnits: 166_667, currency: "EUR"))
		let editor = PurchasePriceEditor(usd, accountCurrency: "EUR")
		#expect(editor.unitCurrency == "USD")
		#expect(editor.totalCurrency == "USD")
		#expect(editor.unit == Self.decimal("95.146858"))
		#expect(editor.total == Self.decimal("1427.20287"))
	}

	@Test("A bond is a rate: the price in percent and the amount in the currency of the nominal amount, with the nominal amount divided by 100")
	func bondIsARate() {
		let editor = PurchasePriceEditor(bond(price: Quote(amount: 97, currency: nil)), accountCurrency: "EUR")
		#expect(editor.isRate)
		#expect(editor.unitCurrency == nil)
		#expect(editor.totalCurrency == "EUR")
		#expect(editor.unit == 97)
		#expect(editor.total == 4850)
	}

	@Test("A position is a rate with a price in percent, or without a price with a quote in percent or a nominal amount in a currency")
	func whichPositionsAreRates() {
		#expect(bond(price: Quote(amount: 97, currency: nil)).purchaseIsRate)
		#expect(bond().purchaseIsRate)
		#expect(bond(quote: nil).purchaseIsRate)
		#expect(bond(quote: Quote(amount: 98, currency: "EUR"), nominalCurrency: nil).purchaseIsRate == false)
		#expect(bond(price: Quote(amount: Self.decimal("0.80"), currency: "EUR")).purchaseIsRate == false)
		#expect(share().purchaseIsRate == false)
		#expect(share(price: Quote(amount: 20, currency: "EUR")).purchaseIsRate == false)
	}

	@Test("A price of one unit of zero or more is stored with the day of the stored price, a negative one or an empty field removes it")
	func closingWithTheUnitPrice() {
		let editor = PurchasePriceEditor(share(price: Quote(amount: 20, currency: "EUR", day: bought)), accountCurrency: "EUR")
		#expect(editor.closing(.unit, Self.decimal("22.5")) == Quote(amount: Self.decimal("22.5"), currency: "EUR", day: bought))
		#expect(editor.closing(.unit, 0) == Quote(amount: 0, currency: "EUR", day: bought))
		#expect(editor.closing(.unit, -5) == nil)
		#expect(editor.closing(.unit, nil) == nil)
		#expect(editor.closing(.unit, 20) == Quote(amount: 20, currency: "EUR", day: bought))
	}

	@Test("An amount is divided by the units, a negative one stores 0, and an unchanged one keeps the stored price")
	func closingWithTheAmount() {
		let stored = Quote(amount: Self.decimal("0.3"), currency: "EUR", day: bought)
		let editor = PurchasePriceEditor(share(quantity: 3, price: stored), accountCurrency: "EUR")
		#expect(editor.total == Self.decimal("0.9"))
		#expect(editor.closing(.total, Self.decimal("0.9")) == stored)
		#expect(editor.closing(.total, 900) == Quote(amount: 300, currency: "EUR", day: bought))
		#expect(editor.closing(.total, -1) == Quote(amount: 0, currency: "EUR", day: bought))
		#expect(editor.closing(.total, nil) == nil)
		let empty = PurchasePriceEditor(share(), accountCurrency: "EUR")
		#expect(empty.closing(.total, 900) == Quote(amount: Self.decimal("22.5"), currency: "EUR"))
		#expect(empty.closing(.total, nil) == nil)
	}

	@Test("The amount of a bond gives a rate in percent")
	func closingABond() {
		let editor = PurchasePriceEditor(bond(), accountCurrency: "EUR")
		#expect(editor.closing(.total, 4900) == Quote(amount: 98, currency: nil))
		#expect(editor.closing(.unit, Self.decimal("97.25")) == Quote(amount: Self.decimal("97.25"), currency: nil))
	}

	@Test("With the quantity 0 an amount changes nothing, and an empty field still removes the price")
	func quantityOfZero() {
		let stored = Quote(amount: 20, currency: "EUR")
		let editor = PurchasePriceEditor(share(quantity: 0, price: stored), accountCurrency: "EUR")
		#expect(editor.total == nil)
		#expect(editor.closing(.total, 500) == stored)
		#expect(editor.closing(.total, nil) == nil)
		#expect(editor.closing(.unit, 21) == Quote(amount: 21, currency: "EUR"))
	}

	@Test("A negative stored price leaves both fields empty")
	func negativeStoredPrice() {
		let editor = PurchasePriceEditor(share(price: Quote(amount: -1, currency: "EUR")), accountCurrency: "EUR")
		#expect(editor.unit == nil)
		#expect(editor.total == nil)
	}

	@Test("The fields open with the decimal mark of the region and without thousands separators, the total in the places of its currency")
	func openingTexts() {
		let german = Locale(identifier: "de_DE")
		let usd = PurchasePriceEditor(share(quantity: 15, price: Quote(amount: Self.decimal("95.146858"), currency: "USD")), accountCurrency: "EUR")
		#expect(usd.openingText(.unit, locale: german) == "95,146858")
		#expect(usd.openingText(.total, locale: german) == "1427,20")
		#expect(usd.openingText(.total, locale: Locale(identifier: "en_US")) == "1427.20")
		let rate = PurchasePriceEditor(bond(price: Quote(amount: 97, currency: nil)), accountCurrency: "EUR")
		#expect(rate.openingText(.unit, locale: german) == "97,00")
		#expect(rate.openingText(.total, locale: german) == "4850,00")
		#expect(PurchasePriceEditor(share(), accountCurrency: "EUR").openingText(.unit, locale: german) == "")
	}

	@Test("An unchanged text keeps the exact stored price, a typed text reads in either decimal mark, and an unreadable one changes nothing")
	func closingTexts() {
		let german = Locale(identifier: "de_DE")
		let stored = Quote(amount: Self.decimal("95.146858"), currency: "USD")
		let editor = PurchasePriceEditor(share(quantity: 15, price: stored), accountCurrency: "EUR")
		#expect(editor.closing(.total, text: "1427,20", locale: german) == stored)
		#expect(editor.closing(.unit, text: "95,146858", locale: german) == stored)
		#expect(editor.closing(.unit, text: "22,50 $", locale: german) == Quote(amount: Self.decimal("22.5"), currency: "USD"))
		#expect(editor.closing(.unit, text: "22.50", locale: german) == Quote(amount: Self.decimal("22.5"), currency: "USD"))
		#expect(editor.closing(.total, text: "1.500", locale: german) == Quote(amount: 100, currency: "USD"))
		#expect(editor.closing(.unit, text: "zwanzig", locale: german) == stored)
		#expect(editor.closing(.unit, text: " ", locale: german) == nil)
		#expect(PurchasePriceEditor(bond(), accountCurrency: "EUR").closing(.unit, text: "97,5 %", locale: german) == Quote(amount: Self.decimal("97.5"), currency: nil))
		#expect(PurchasePriceEditor.isReadable("22,50 €", currency: "EUR", locale: german))
		#expect(!PurchasePriceEditor.isReadable("zwanzig", currency: "EUR", locale: german))
	}

	@Test("The ledger changes the purchase price of one position only, and nil removes it")
	func ledgerSetsThePrice() {
		let a = share(price: Quote(amount: 20, currency: "EUR"))
		let b = bond()
		var ledger = Ledger(accounts: [depot], holdings: [a, b])
		ledger.setPurchasePrice(Quote(amount: 98, currency: nil), of: b.id)
		#expect(ledger.holding(b.id)?.purchasePrice == Quote(amount: 98, currency: nil))
		#expect(ledger.holding(a.id)?.purchasePrice == Quote(amount: 20, currency: "EUR"))
		ledger.setPurchasePrice(nil, of: a.id)
		#expect(ledger.holding(a.id)?.purchasePrice == nil)
	}

	// MARK: The refresh

	@Test("The same quantity keeps the stored price when the bank sends another one in the same currency, or none")
	func sameQuantityKeepsThePrice() {
		let stored = share(price: Quote(amount: 20, currency: "EUR", day: bought))
		#expect(refresh([share(price: Quote(amount: Self.decimal("21.5"), currency: "EUR"))], stored: [stored]).first?.purchasePrice
			== Quote(amount: 20, currency: "EUR", day: bought))
		#expect(refresh([share()], stored: [stored]).first?.purchasePrice == Quote(amount: 20, currency: "EUR", day: bought))
		let rate = bond(price: Quote(amount: 97, currency: nil))
		#expect(refresh([bond(price: Quote(amount: 96, currency: nil))], stored: [rate]).first?.purchasePrice == Quote(amount: 97, currency: nil))
	}

	@Test("The same quantity takes the price of the bank in another currency, or when no price is stored")
	func sameQuantityTakesTheBankPrice() {
		let euros = share(quantity: 15, price: Quote(amount: 88, currency: "EUR"))
		let dollars = Quote(amount: Self.decimal("95.146858"), currency: "USD")
		#expect(refresh([share(quantity: 15, price: dollars)], stored: [euros]).first?.purchasePrice == dollars)
		#expect(refresh([share(price: Quote(amount: 90, currency: "EUR"))], stored: [share()]).first?.purchasePrice == Quote(amount: 90, currency: "EUR"))
	}

	@Test("A new quantity takes the price of the bank, also none")
	func newQuantityTakesTheBankPrice() {
		let stored = share(price: Quote(amount: 20, currency: "EUR"))
		#expect(refresh([share(quantity: 45, price: Quote(amount: 21, currency: "EUR"))], stored: [stored]).first?.purchasePrice
			== Quote(amount: 21, currency: "EUR"))
		#expect(refresh([share(quantity: 30)], stored: [stored]).first?.purchasePrice == nil)
	}

	@Test("A new position keeps the price of the bank")
	func newPosition() {
		let fund = Holding(accountID: depot.id, security: Security(name: "Beispiel Welt ETF", isin: "LU0000000002"), quantity: Self.decimal("12.3456"),
			purchasePrice: Quote(amount: 90, currency: "EUR"))
		#expect(refresh([fund], stored: [share(price: Quote(amount: 20, currency: "EUR"))]).first?.purchasePrice == Quote(amount: 90, currency: "EUR"))
	}
}
