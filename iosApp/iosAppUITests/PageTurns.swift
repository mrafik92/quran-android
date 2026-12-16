import XCTest

/// Turns through many mushaf pages, to watch the app's memory while it does: each page has its own font, and the
/// reader must keep only a few of them. Run it with the simulator's process watched, for example with
/// `footprint -p <pid>` on the host, or under Instruments' Allocations. Pass `TEST_RUNNER_PAGE_TURNS` to xcodebuild
/// for the number of pages to turn and `TEST_RUNNER_PAGE_TURNS_HOLD` for seconds to keep the app open afterwards.
final class PageTurns: XCTestCase {
    func testTurnPages() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(ar)"]
        app.launch()
        let surah = element(app, "البقرة، السورة")
        if surah.waitForExistence(timeout: 20) {
            surah.tap()
        } else {
            // The app reopened at the last page read: go back to page 2.
            element(app, "اضغط للانتقال إلى صفحة أخرى").tap()
            Thread.sleep(forTimeInterval: 1)
            app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4) + "2")
            element(app, "انتقال").tap()
        }
        let gotIt = element(app, "حسنًا")
        if gotIt.waitForExistence(timeout: 3) { gotIt.tap() }
        let turns = Int(ProcessInfo.processInfo.environment["PAGE_TURNS"] ?? "") ?? 120
        // Pages run right to left, so a swipe to the right turns to the next page.
        let right = app.coordinate(withNormalizedOffset: CGVector(dx: 0.83, dy: 0.52))
        let left = app.coordinate(withNormalizedOffset: CGVector(dx: 0.18, dy: 0.52))
        for _ in 0..<turns {
            left.press(forDuration: 0.05, thenDragTo: right)
            Thread.sleep(forTimeInterval: 0.3)
        }
        XCTAssertEqual(app.state, .runningForeground)
        // Seconds to keep the app open afterwards, to inspect its memory.
        if let hold = Double(ProcessInfo.processInfo.environment["PAGE_TURNS_HOLD"] ?? "") {
            Thread.sleep(forTimeInterval: hold)
        }
    }

    private func element(_ app: XCUIApplication, _ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", label)).firstMatch
    }
}
