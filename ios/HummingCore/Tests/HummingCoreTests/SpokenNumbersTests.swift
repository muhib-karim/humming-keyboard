import Foundation
import XCTest
@testable import HummingCore

final class SpokenNumbersTests: XCTestCase {
    private func loadVectorData() -> Data? {
        var dir = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        for _ in 0..<8 {
            let file = dir.appendingPathComponent("core/testdata/spoken_numbers_vectors.json")
            if FileManager.default.fileExists(atPath: file.path) {
                return try? Data(contentsOf: file)
            }
            dir = dir.deletingLastPathComponent()
        }
        return nil
    }

    func testSharedSpokenNumberVectors() throws {
        guard let data = loadVectorData() else {
            // Inline fallback checks when core/testdata/spoken_numbers_vectors.json is absent.
            XCTAssertEqual(SpokenNumbers.apply("twenty five"), "25")
        XCTAssertEqual(SpokenNumbers.apply("twenty five."), "25.")
            XCTAssertEqual(SpokenNumbers.apply("fifteen thousand"), "15,000")
            XCTAssertEqual(SpokenNumbers.apply("eight thousand"), "8000")
            return
        }
        let raw = try JSONSerialization.jsonObject(with: data)
        let items: [[String: Any]]
        if let arr = raw as? [[String: Any]] {
            items = arr
        } else if let dict = raw as? [String: Any],
                  let arr = (dict["vectors"] as? [[String: Any]]) ?? (dict["cases"] as? [[String: Any]]) {
            items = arr
        } else {
            XCTFail("Unexpected spoken_numbers_vectors.json schema")
            return
        }

        XCTAssertEqual(items.count, 57)
        for item in items {
            let input = (item["input"] as? String) ?? ""
            let expect = (item["expected"] as? String) ?? (item["expect"] as? String) ?? ""
            let protected = (item["protected_terms"] as? [String])
                ?? (item["protectedTerms"] as? [String])
                ?? []
            XCTAssertEqual(
                SpokenNumbers.apply(input, protectedTerms: protected),
                expect,
                "spoken_numbers_vectors mismatch for input=\(input)"
            )
        }
    }

    func testCompoundsThousandsAndCommas() {
        XCTAssertEqual(SpokenNumbers.apply("twenty five"), "25")
        XCTAssertEqual(SpokenNumbers.apply("twenty five."), "25.")
        XCTAssertEqual(SpokenNumbers.apply("three hundred and twelve"), "312")
        XCTAssertEqual(SpokenNumbers.apply("fifteen thousand"), "15,000")
        XCTAssertEqual(SpokenNumbers.apply("eight thousand"), "8000")
        XCTAssertEqual(SpokenNumbers.apply("a hundred and fifty"), "150")
        XCTAssertEqual(SpokenNumbers.apply("one hundred and twenty five thousand"), "125,000")
        XCTAssertEqual(SpokenNumbers.apply("two thousand and five"), "2005")
        XCTAssertEqual(SpokenNumbers.apply("fifteen hundred"), "1500")
    }

    func testDecimalsVersionsPercentagesAndScales() {
        XCTAssertEqual(SpokenNumbers.apply("five point five"), "5.5")
        XCTAssertEqual(SpokenNumbers.apply("zero point two"), "0.2")
        XCTAssertEqual(SpokenNumbers.apply("three point one point four"), "3.1.4")
        XCTAssertEqual(SpokenNumbers.apply("twenty percent"), "20%")
        XCTAssertEqual(SpokenNumbers.apply("one point two million"), "1.2 million")
        XCTAssertEqual(SpokenNumbers.apply("one point twenty one"), "1.21")
        XCTAssertEqual(SpokenNumbers.apply("two point oh five"), "2.05")
    }

    func testMoneyYearsTimesAndDates() {
        XCTAssertEqual(SpokenNumbers.apply("five dollars"), "$5")
        XCTAssertEqual(SpokenNumbers.apply("fifteen dollars and forty cents"), "$15.40")
        XCTAssertEqual(SpokenNumbers.apply("fifteen dollars and five cents"), "$15.05")
        XCTAssertEqual(SpokenNumbers.apply("minus forty dollars"), "-$40")
        XCTAssertEqual(SpokenNumbers.apply("one dollar"), "$1")
        XCTAssertEqual(SpokenNumbers.apply("(five dollars)"), "($5)")
        XCTAssertEqual(SpokenNumbers.apply("nineteen ninety nine"), "1999")
        XCTAssertEqual(SpokenNumbers.apply("twenty twenty six"), "2026")
        XCTAssertEqual(SpokenNumbers.apply("two thousand twenty six"), "2026")
        XCTAssertEqual(SpokenNumbers.apply("six am"), "6 AM")
        XCTAssertEqual(SpokenNumbers.apply("seven fifteen pm"), "7:15 PM")
        XCTAssertEqual(SpokenNumbers.apply("nine o'clock"), "9 o'clock")
        XCTAssertEqual(SpokenNumbers.apply("six forty five pm"), "6:45 PM")
        XCTAssertEqual(SpokenNumbers.apply("seven oh five pm"), "7:05 PM")
        XCTAssertEqual(SpokenNumbers.apply("November twenty second"), "November 22nd")
        XCTAssertEqual(SpokenNumbers.apply("the fourth of July"), "the 4th of July")
        XCTAssertEqual(SpokenNumbers.apply("October first"), "October 1st")
        XCTAssertEqual(SpokenNumbers.apply("March third"), "March 3rd")
    }

    func testUnitsRangesDigitRunsAndNegatives() {
        XCTAssertEqual(SpokenNumbers.apply("two dogs"), "2 dogs")
        XCTAssertEqual(SpokenNumbers.apply("four options"), "4 options")
        XCTAssertEqual(SpokenNumbers.apply("six foot"), "6 foot")
        XCTAssertEqual(SpokenNumbers.apply("one mile"), "1 mile")
        XCTAssertEqual(SpokenNumbers.apply("five to ten minutes"), "5 to 10 minutes")
        XCTAssertEqual(SpokenNumbers.apply("five foot six"), "5 foot 6")
        XCTAssertEqual(SpokenNumbers.apply("one in ten"), "1 in 10")
        XCTAssertEqual(SpokenNumbers.apply("four seven two nine"), "4729")
        XCTAssertEqual(SpokenNumbers.apply("oh four seven two"), "0472")
        XCTAssertEqual(SpokenNumbers.apply("five five five one two three four five six seven"), "555-123-4567")
        XCTAssertEqual(SpokenNumbers.apply("minus five"), "-5")
        XCTAssertEqual(SpokenNumbers.apply("negative twelve"), "-12")
    }

    func testGuardsProperNounsProtectedTermsArithmeticAndDigits() {
        XCTAssertEqual(SpokenNumbers.apply("one of them"), "one of them")
        XCTAssertEqual(SpokenNumbers.apply("no one"), "no one")
        XCTAssertEqual(SpokenNumbers.apply("Twenty One Pilots"), "Twenty One Pilots")
        XCTAssertEqual(SpokenNumbers.apply("five guys", protectedTerms: ["Five Guys"]), "five guys")
        XCTAssertEqual(SpokenNumbers.apply("$4.99"), "$4.99")
        XCTAssertEqual(SpokenNumbers.apply("2,400"), "2,400")
        XCTAssertEqual(SpokenNumbers.apply("finished first"), "finished first")
        XCTAssertEqual(SpokenNumbers.apply("ten minus five is five"), "ten minus five is five")
        XCTAssertEqual(SpokenNumbers.apply("I have a dog"), "I have a dog")
        XCTAssertEqual(SpokenNumbers.apply("oh two"), "oh two")
        XCTAssertEqual(SpokenNumbers.apply(""), "")
    }

    func testTextCleanupIntegrationAndProtectedDictionaryTerms() {
        XCTAssertEqual(TextCleanup.apply("um meet at seven fifteen pm"), "Meet at 7:15pm.")
        XCTAssertEqual(TextCleanup.apply("um it costs fifteen dollars and forty cents"), "It costs $15.40.")
        XCTAssertEqual(
            TextCleanup.apply("visit five guys", dictionary: ["Five Guys"]),
            "Visit Five Guys."
        )
    }
}
