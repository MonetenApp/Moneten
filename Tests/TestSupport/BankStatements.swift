import Foundation

/// A made-up statement of `Fixtures/bank-statements`, whose README names the source of each format.
public func bankStatement(_ name: String) throws -> Data {
	try Data(contentsOf: URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../Fixtures/bank-statements/\(name)").standardized)
}
