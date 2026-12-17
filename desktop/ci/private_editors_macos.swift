// Native NSTextViews and a unique pasteboard, never the general pasteboard.
import AppKit
import Foundation

@MainActor
func run() {
    _ = NSApplication.shared
    let board = NSPasteboard.withUniqueName()
    defer { board.releaseGlobally() }
    func put(_ value: String) {
        board.clearContents()
        precondition(board.setString(value, forType: .string))
    }
    func editor(_ text: String, _ selected: NSRange) -> NSTextView {
        let e = NSTextView(frame: NSRect(x: 0, y: 0, width: 300, height: 80))
        e.isRichText = false
        e.string = text
        e.setSelectedRange(selected)
        return e
    }
    let a = editor("before OLD after", NSRange(location: 7, length: 3))
    let selection = NSRange(location: 6, length: 4)
    let b = editor("other KEEP!", selection)
    let text = "Humming café"
    let sentinel = "fixture sentinel"
    put(sentinel)
    var seen: [String] = []
    for action in CommandLine.arguments.dropFirst() {
        switch action {
        case "paste:" + text:
            put(text)
            precondition(a.readSelection(from: board, type: .string))
            seen.append("paste")
        case "assert-original":
            precondition(a.string == "before " + text + " after")
            // Reset the private board for the next, independent switched-app case.
            put(sentinel)
            seen.append("original")
        case "assert-withheld":
            precondition(board.string(forType: .string) == sentinel)
            seen.append("withheld")
        case "copy:" + text:
            put(text)
            seen.append("copy")
        case "assert-copied":
            precondition(board.string(forType: .string) == text)
            seen.append("copied")
        default: fatalError("Unexpected fixture operation")
        }
        precondition(b.string == "other KEEP!" && b.selectedRange() == selection)
        precondition(a.string == "before " + text + " after")
    }
    precondition(seen == ["paste", "original", "withheld", "copy", "copied"])
}
MainActor.assumeIsolated { run() }
