import Foundation
import Testing
@testable import Domain

@Suite("Day")
struct DayTests {
	@Test("A date that the calendar does not have does not read", arguments: [
		"31.02.2026", "29.02.2027", "31.04.2026", "2026-04-31", "29.02.2100",
	])
	func impossible(text: String) {
		#expect(Day(string: text) == nil)
	}

	@Test("February 29 reads in a leap year", arguments: [
		("29.02.2028", Day(year: 2028, month: 2, day: 29)),
		("2000-02-29", Day(year: 2000, month: 2, day: 29)),
		("30.04.2026", Day(year: 2026, month: 4, day: 30)),
	])
	func leapDay(text: String, day: Day) {
		#expect(Day(string: text) == day)
	}

	@Test("The next day follows the end of a month and of a year", arguments: [
		(Day(year: 2026, month: 11, day: 9), Day(year: 2026, month: 11, day: 10)),
		(Day(year: 2026, month: 4, day: 30), Day(year: 2026, month: 5, day: 1)),
		(Day(year: 2028, month: 2, day: 28), Day(year: 2028, month: 2, day: 29)),
		(Day(year: 2027, month: 2, day: 28), Day(year: 2027, month: 3, day: 1)),
		(Day(year: 2100, month: 2, day: 28), Day(year: 2100, month: 3, day: 1)),
		(Day(year: 2026, month: 12, day: 31), Day(year: 2027, month: 1, day: 1)),
	])
	func next(day: Day, expected: Day) {
		#expect(day.next == expected)
	}

	@Test("The next day is the day a calendar adds, for every day of two centuries")
	func nextMatchesCalendar() {
		var calendar = Calendar(identifier: .gregorian)
		calendar.timeZone = TimeZone(identifier: "Europe/Berlin")!
		var day = Day(year: 1950, month: 1, day: 1)
		var mismatches: [Day] = []
		while day.year < 2150 {
			let added = day.adding(days: 1, calendar: calendar)
			if day.next != added { mismatches.append(day) }
			day = added
		}
		#expect(mismatches.isEmpty)
	}
}
