import Domain
import SwiftUI

/// The editor of the purchase price of one position, in a popover at its purchase price (owner decision of 17 December 2026).
/// Two radio buttons choose the price of one unit or the total, and only the chosen field takes input. The fields do not
/// follow each other, and a change of the radio button shows the values of the opening again. Return and a click outside
/// store the entry when the popover closes, through `AppModel.purchaseEntry`. Escape stores nothing: without a cancel button, it
/// is the one way out. A refresh that changes the quantity, the currency, or the price of the position closes the popover
/// without storing, because its fields show values that the position no longer has.
struct PurchasePricePopover: View {
	let model: AppModel
	let id: UUID
	/// Made once, so a refresh while the popover shows does not change what closing it compares with.
	@State private var editor: PurchasePriceEditor
	@State private var field: PurchasePriceEditor.Field = .unit
	@State private var unit: String
	@State private var total: String
	@FocusState private var focus: PurchasePriceEditor.Field?

	init(model: AppModel, holding: Holding) {
		self.model = model
		id = holding.id
		let editor = PurchasePriceEditor(holding, accountCurrency: model.ledger.positionCurrency(of: holding))
		_editor = State(initialValue: editor)
		_unit = State(initialValue: editor.openingText(.unit, locale: .current))
		_total = State(initialValue: editor.openingText(.total, locale: .current))
	}

	var body: some View {
		Grid(alignment: .leading, horizontalSpacing: 8, verticalSpacing: 10) {
			line(.unit, editor.isRate ? "Purchase rate:" : "Purchase price:", text: $unit, currency: editor.unitCurrency)
			line(.total, "Purchase amount:", text: $total, currency: editor.totalCurrency)
		}
		.padding(16)
		.onAppear { focus = .unit }
		.onChange(of: field) { _, chosen in
			unit = editor.openingText(.unit, locale: .current)
			total = editor.openingText(.total, locale: .current)
			focus = chosen
			keepEntry()
		}
		.onChange(of: isCurrent) { _, current in
			if !current {
				model.purchaseEntry = nil
				close()
			}
		}
		.onChange(of: unit) { keepEntry() }
		.onChange(of: total) { keepEntry() }
		.onExitCommand {
			model.purchaseEntry = nil
			close()
		}
	}

	/// A radio button of its own in each line, so the label, the field, and the sign line up in the grid. A radio group with
	/// one entry shows it chosen while the selection is its tag, and a click on it chooses it.
	private func line(_ kind: PurchasePriceEditor.Field, _ label: LocalizedStringKey, text: Binding<String>, currency: String?) -> some View {
		GridRow {
			Picker(selection: $field) { Text(label).tag(kind) } label: { Text(label) }
				.pickerStyle(.radioGroup)
				.labelsHidden()
			TextField(label, text: text, prompt: Text(verbatim: Format.emptyAmount()))
				.labelsHidden()
				.multilineTextAlignment(.trailing)
				.monospacedDigit()
				.frame(width: 110)
				.disabled(field != kind)
				.focused($focus, equals: kind)
				.foregroundStyle(editor.isReadable(text.wrappedValue, in: kind, locale: .current) ? Color.primary : Palette.red)
				.onSubmit(close)
			Text(verbatim: Self.sign(of: currency)).foregroundStyle(Palette.secondaryText)
		}
	}

	/// Whether the position still has the values that the editor opened with.
	private var isCurrent: Bool {
		let ledger = model.ledger
		return ledger.holding(id).map { editor.isCurrent($0, accountCurrency: ledger.positionCurrency(of: $0)) } ?? false
	}

	/// What closing stores, kept in the model, which stores it however the popover closes.
	private func keepEntry() {
		model.purchaseEntry = (id, editor, editor.closing(field, text: field == .unit ? unit : total, locale: .current))
	}

	private func close() {
		if model.purchasePriceEditor?.id == id { model.purchasePriceEditor = nil }
	}

	/// The sign after a field: the symbol of the currency in the region of the Mac, such as "€" or "$", or "%" for a rate.
	static func sign(of currency: String?) -> String {
		guard let currency else { return "%" }
		let formatter = NumberFormatter()
		formatter.numberStyle = .currency
		formatter.currencyCode = currency
		return formatter.currencySymbol
	}
}
