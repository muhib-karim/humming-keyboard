import Foundation
import XCTest
@testable import HummingCore

/// Verifies `BanglaPhonetic` parity with `rust/humming-core/src/bangla.rs`, Android `BanglaPhonetic.kt`,
/// and (when present) `core/testdata/bangla_vectors.json`.
final class BanglaPhoneticTests: XCTestCase {
    private func t(_ latin: String) -> String { BanglaPhonetic.transliterate(latin) }

    private func loadVectorData(_ filename: String) -> Data? {
        var dir = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        for _ in 0..<8 {
            let file = dir.appendingPathComponent("core/testdata/\(filename)")
            if FileManager.default.fileExists(atPath: file.path) {
                return try? Data(contentsOf: file)
            }
            dir = dir.deletingLastPathComponent()
        }
        return nil
    }

    func testSharedBanglaVectors() throws {
        guard let data = loadVectorData("bangla_vectors.json") else {
            // Inline fallback assertions when shared JSON vectors are absent from the checkout.
            XCTAssertEqual(t("bangladesh"), "বাংলাদেশ")
            XCTAssertEqual(t("ami tomake bhalobashi"), "আমি তোমাকে ভালবাশি")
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
            XCTFail("Unexpected bangla_vectors.json schema")
            return
        }

        XCTAssertFalse(items.isEmpty)
        for item in items {
            let input = (item["input"] as? String) ?? (item["latin"] as? String) ?? ""
            let expect = (item["expect"] as? String)
                ?? (item["expected"] as? String)
                ?? (item["bangla"] as? String)
                ?? ""
            XCTAssertEqual(t(input), expect, "bangla_vectors mismatch for input=\(input)")
        }
    }

    func testEverydayWords() {
        XCTAssertEqual("আমি", t("ami"))
        XCTAssertEqual("তুমি", t("tumi"))
        XCTAssertEqual("কেমন", t("kemon"))
        XCTAssertEqual("আমার", t("amar"))
        XCTAssertEqual("এক", t("ek"))
        XCTAssertEqual("ভালবাশি", t("bhalobashi"))
    }

    func testAnusvaraAndNgaBeforeAVowel() {
        XCTAssertEqual("বাংলা", t("bangla"))
        XCTAssertEqual("বাংলাদেশ", t("bangladesh"))
        XCTAssertEqual("বাঙালি", t("bangali"))
    }

    func testConsonantsInARowJoinWithHasanta() {
        XCTAssertEqual("কর্তে", t("korte"))
        XCTAssertEqual("প্রেম", t("prem"))
        XCTAssertEqual("ব্যবহার", t("byobohar"))
        XCTAssertEqual("স্বামী", t("swamI"))
        XCTAssertEqual("বিজ্ঞান", t("biggan"))
        XCTAssertEqual("ক্ষমা", t("kkhoma"))
    }

    func testJoiningResetsAfterVowelsSeparatorsAndPhalas() {
        XCTAssertEqual("ক্ত", t("kt"))
        XCTAssertEqual("ব্ঘ", t("bgh"))
        XCTAssertEqual("কা ত", t("ka t"))
        XCTAssertEqual("কত", t("kot"))
        XCTAssertEqual("ব্যক", t("byk"))
        XCTAssertEqual("স্বক", t("swk"))
    }

    func testInherentVowelAndDiphthongs() {
        XCTAssertEqual("বই", t("boi"))
        XCTAssertEqual("বউ", t("bou"))
        XCTAssertEqual("ঐ", t("oi"))
        XCTAssertEqual("বৈ", t("bOI"))
        XCTAssertEqual("আই", t("ai"))
        XCTAssertEqual("অনেক", t("onek"))
    }

    func testStandaloneWBeforeAVowelUsesAvroGlide() {
        XCTAssertEqual("ওয়া", t("wa"))
        XCTAssertEqual("ওয়া", t("Wa"))
        XCTAssertEqual("ওয়ি", t("wi"))
        XCTAssertEqual("ওয়ে", t("we"))
        XCTAssertEqual("ওয়ী", t("wI"))
        XCTAssertEqual("ওয়ৈ", t("wOI"))
        XCTAssertEqual("হাওয়া", t("hawa"))
        XCTAssertEqual("ও", t("w"))
        XCTAssertEqual("ওক", t("wk"))
        XCTAssertEqual("স্বামী", t("swamI"))
    }

    func testCapitalsCarryAvroMeaningOthersFoldToLowercase() {
        XCTAssertEqual("টাকা", t("Taka"))
        XCTAssertEqual("ডাল", t("Dal"))
        XCTAssertEqual("কারণ", t("karoN"))
        XCTAssertEqual("আমি", t("Ami"))
        XCTAssertEqual("বাড়ি", t("baRi"))
    }

    func testDigitsAndUnknownPassThrough() {
        XCTAssertEqual("১২৩", t("123"))
        XCTAssertEqual("আমি, তুমি", t("ami, tumi"))
        XCTAssertEqual("", t(""))
    }

    func testAdditionalDigraphsAndVowels() {
        XCTAssertEqual("কৃষি", t("krriShi"))
        XCTAssertEqual("বৌ", t("bOU"))
        XCTAssertEqual("নীল", t("neel"))
        XCTAssertEqual("দূর", t("dUr"))
        XCTAssertEqual("ছবি", t("chhobi"))
        XCTAssertEqual("আষাঢ়", t("aShaRh"))
        XCTAssertEqual("ব্যাঙ", t("byaNg"))
        XCTAssertEqual("মিঞা", t("miNGa"))
        XCTAssertEqual("আমি আমি 😀", t("ami আমি 😀"))
    }

    func testOnlyPlainLatinWordsAreConverted() {
        XCTAssertTrue(BanglaPhonetic.isPhoneticInput("ami"))
        XCTAssertTrue(BanglaPhonetic.isPhoneticInput("Taka"))
        XCTAssertFalse(BanglaPhonetic.isPhoneticInput("আমি"))
        XCTAssertFalse(BanglaPhonetic.isPhoneticInput("a1"))
        XCTAssertFalse(BanglaPhonetic.isPhoneticInput(""))
        XCTAssertFalse(BanglaPhonetic.isPhoneticInput("don't"))
    }
}
