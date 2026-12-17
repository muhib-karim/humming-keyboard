import Foundation
import XCTest
@testable import HummingCore

/// Verifies `DevVocab` parity with `core/src/vocab.rs` and (when present) `core/testdata/dev_vocab_vectors.json`.
final class DevVocabTests: XCTestCase {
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

    func testSharedDevVocabVectors() throws {
        guard let data = loadVectorData("dev_vocab_vectors.json") else {
            // Inline fallback parity checks run when shared JSON vectors are absent from the bundle/checkout.
            XCTAssertEqual(
                DevVocab.clean("use visual studio code with tailwind css and hugging face"),
                "use VS Code with Tailwind CSS and Hugging Face"
            )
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
            XCTFail("Unexpected dev_vocab_vectors.json schema")
            return
        }

        XCTAssertFalse(items.isEmpty)
        for item in items {
            let input = (item["input"] as? String) ?? ""
            let expect = (item["expect"] as? String) ?? (item["expected"] as? String) ?? ""
            let devPack = (item["dev_pack"] as? Bool) ?? (item["devPack"] as? Bool) ?? true
            let threshold = Float(
                (item["fuzzy_threshold"] as? Double)
                    ?? (item["fuzzyThreshold"] as? Double)
                    ?? (item["threshold"] as? Double)
                    ?? 0.25
            )
            let excluded = (item["excluded_lowercase"] as? [String])
                ?? (item["excludedLowercase"] as? [String])
                ?? (item["excluded"] as? [String])
                ?? []

            var entries: [DictionaryEntry] = []
            if let dictStrings = (item["dictionary"] as? [String])
                ?? (item["custom_words"] as? [String])
                ?? (item["custom"] as? [String])
            {
                entries = dictStrings.map { DictionaryEntry(written: $0) }
            } else if let rawEntries = (item["user_entries"] as? [[String: Any]]) ?? (item["userEntries"] as? [[String: Any]]) {
                entries = rawEntries.compactMap { e in
                    guard let written = e["written"] as? String else { return nil }
                    return DictionaryEntry(spoken: (e["spoken"] as? String) ?? "", written: written)
                }
            }

            let got = DevVocab.clean(
                input,
                userEntries: entries,
                devPack: devPack,
                fuzzyThreshold: threshold,
                excludedLowercase: excluded
            )
            XCTAssertEqual(got, expect, "dev_vocab_vectors mismatch for input=\(input)")
        }
    }

    func testSoundexHandlesEmptyUnicodeAndPhonetics() {
        XCTAssertEqual(DevVocab.soundexCode(""), [0, 0, 0, 0])
        XCTAssertEqual(DevVocab.soundexCode("😀"), [0, 0, 0, 0])
        XCTAssertEqual(DevVocab.soundexCode("Kubernetes"), DevVocab.soundexCode("Kuberneties"))
        XCTAssertEqual(DevVocab.soundexCode("TypeScript"), DevVocab.soundexCode("Typescrypt"))
    }

    func testPhraseFusionHandlesCompoundDevSpeech() {
        XCTAssertEqual(
            DevVocab.clean("push git hub changes via cube cuddle to post gres"),
            "push GitHub changes via kubectl to PostgreSQL"
        )
        XCTAssertEqual(
            DevVocab.clean("open visual studio code with tailwind css and hugging face"),
            "open VS Code with Tailwind CSS and Hugging Face"
        )
        XCTAssertEqual(
            DevVocab.clean("run sherpa onnx and whisper c p p with type script and json rpc"),
            "run sherpa-onnx and whisper.cpp with TypeScript and JSON-RPC"
        )
        XCTAssertEqual(
            DevVocab.clean("deploy next j s with super base and ci cd plus c i c d and dot env"),
            "deploy Next.js with Supabase and CI/CD plus CI/CD and .env"
        )
        XCTAssertEqual(
            DevVocab.clean("compile web assembly fast a p i pie torch and tensor flow on humming keyboard"),
            "compile WebAssembly FastAPI PyTorch and TensorFlow on Humming Keyboard"
        )
    }

    func testFuzzyVocabFixesMisheardTermsAndPreservesPunctuation() {
        let entries = [DictionaryEntry(spoken: "", written: "Anthropic")]
        let out = DevVocab.clean("Using (kuberneties) and anthropik!", userEntries: entries)
        XCTAssertEqual(out, "Using (Kubernetes) and Anthropic!")
    }

    func testCommonEnglishWordsAreNeverCorrupted() {
        let prose = "The doctor said the four rustic houses held swift flasks and transformed metal cargo near the helm."
        XCTAssertEqual(DevVocab.clean(prose), prose)
    }

    func testMultibyteEmojiAndCJKPunctuationNeverPanic() {
        let entries = [DictionaryEntry(spoken: "", written: "Humming")]
        XCTAssertEqual(DevVocab.clean("「huming」😀", userEntries: entries), "「Humming」😀")
    }

    func testPluralEnglishAndOAuth2PhrasesStayExact() {
        let line = "Launch the containers using Docker Compose and inspect the health check."
        XCTAssertEqual(DevVocab.clean(line), line)
        XCTAssertEqual(
            DevVocab.clean("Authenticate using an OAuth 2 bearer token"),
            "Authenticate using an OAuth2 bearer token"
        )
    }

    func testTextCleanupWiresDevVocabAndDisablesEnglishCleanupForNonEnglishLocales() {
        XCTAssertEqual(
            TextCleanup.apply("um push git hub via cube cuddle", devVocab: true, locale: "en-US"),
            "Push GitHub via kubectl."
        )
        XCTAssertEqual(
            TextCleanup.apply("um ami git hub", devVocab: true, locale: "bn-BD"),
            "um ami git hub"
        )
        var transcript = ""
        XCTAssertEqual(
            TextCleanup.appendChunk("um ami", to: &transcript, clean: true, dictionary: ["Humming"], devVocab: true, locale: "bn"),
            "um ami"
        )
        XCTAssertEqual(
            TextCleanup.appendChunk("um humming", to: &transcript, clean: true, dictionary: ["Humming"], devVocab: true, locale: "bn"),
            "um ami um Humming"
        )
    }
}
