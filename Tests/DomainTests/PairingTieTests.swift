import Foundation
import Testing
@testable import Domain

/// "Candidate eligibility and ties" (issue #703): a stored row with a file identity counts by its rank in the history, and one
/// without by its place in the input, so two equal rows can get the same number. The stable stored position then decides.
///
/// Each test holds 64 such pairs in one merge. An answer that follows the order of a `Set` gets one pair right by chance, but
/// never all of them, whatever the hash seed of the launch is.
extension ReconcileTests {
	/// The row with the rank `rank`, equal to the other one of its pair in all that the merge compares.
	private func tied(_ rank: Int, fromFile: Bool) -> Transaction {
		let pair = rank / 2
		var t = row(1 + pair % 28, -1_000 - Int64(pair), "Kiosk", "Zeitung \(pair)", month: 9 + pair / 28)
		t.createdAt = Date(timeIntervalSince1970: Double(rank))
		if fromFile { t.fileIdentity = t.originalFileIdentity }
		return t
	}

	@Test("Of two equal stored rows with the same position, a refresh takes the one that is first by booking day, creation time, and ID",
		arguments: [true, false])
	func tiedStoredRows(olderIsFromFile: Bool) {
		let pairs = (0..<64).map { (older: tied(2 * $0, fromFile: olderIsFromFile), younger: tied(2 * $0 + 1, fromFile: !olderIsFromFile)) }
		// The row without a file identity stands at the rank of the other one.
		let r = merge(refresh(pairs.map { fresh($0.older) }, from: day(1, month: 9)), stored: pairs.flatMap { [$0.younger, $0.older] })
		#expect(r.added.isEmpty)
		#expect(r.updated.map(\.id) == pairs.map(\.older.id))
	}

	@Test("Of two equal deleted rows with the same position, a migration takes the one that is first by its fields")
	func tiedDeletedRows() {
		let pairs = (0..<64).map { n in [true, false].map { DeletedTransaction(tied(2 * n, fromFile: $0), deletedAt: now) } }
		let rows = (0..<64).map { n in
			var t = fresh(tied(2 * n, fromFile: false))
			t.sourceID = "\(Transaction.migrationIDPrefix)\(n)"
			return t
		}
		let r = merge(.migration(rows), deleted: pairs.flatMap { $0 })
		#expect(r.added.isEmpty)
		#expect(r.relinked.map(\.row) == pairs.map { $0[1] })
	}
}
