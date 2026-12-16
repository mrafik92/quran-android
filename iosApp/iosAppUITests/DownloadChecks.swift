import XCTest

/// The download checks from AGENTS.md, a step per test so a script can stop the app between them. Each attaches to
/// the running app when there is one rather than relaunching it, so a step after `xcrun simctl terminate` and
/// `xcrun simctl launch` sees what the app picked up by itself. Screenshots go to `SHOTS_DIR`, as in `ScreenTour`.
///
/// 1. `testDownloadText` downloads Al-Muyassar and waits for it to finish.
/// 2. `testStartReciter` starts Alafasy and leaves it running; stop the app afterwards.
/// 3. `testReciterContinues` opens Downloads in the relaunched app and records the reciter going on.
/// 4. `testPauseReciter` pauses the queue, which keeps the stopped transfers' resume data, and `testResumeReciter`
///    goes on from it.
/// 5. `testDeleteReciter` cancels the reciter and deletes what it downloaded.
/// 6. `testClearCache` reads a tafseer online, which is saved automatically, and clears the saved copies.
final class DownloadChecks: XCTestCase {
    private let app = XCUIApplication()
    private var shots: URL!

    override func setUp() {
        continueAfterFailure = false
        let directory = ProcessInfo.processInfo.environment["SHOTS_DIR"] ?? NSTemporaryDirectory()
        shots = URL(fileURLWithPath: directory, isDirectory: true)
        try? FileManager.default.createDirectory(at: shots, withIntermediateDirectories: true)
        XCUIDevice.shared.orientation = .portrait
    }

    func testDownloadText() {
        openDownloads()
        scrollTo("التفسير الميسّر")
        tap("=تنزيل التفسير الميسّر")
        shot("downloads-01-text-running.png", after: 2)
        XCTAssertTrue(row("التفسير الميسّر", "منزّل ·").waitForExistence(timeout: 300))
        shot("downloads-02-text-complete.png")
    }

    func testStartReciter() {
        openDownloads()
        tap("=تنزيل مشاري راشد العفاسي")
        XCTAssertTrue(row("مشاري راشد العفاسي", "يجري التنزيل").waitForExistence(timeout: 20))
        shot("downloads-03-reciter-running.png", after: 15)
    }

    func testReciterContinues() {
        openDownloads()
        XCTAssertTrue(row("مشاري راشد العفاسي", "يجري التنزيل").waitForExistence(timeout: 30))
        shot("downloads-04-reciter-after-relaunch.png", after: 1)
        shot("downloads-05-reciter-continuing.png", after: 20)
    }

    func testPauseReciter() {
        openDownloads()
        tap("=إيقاف مؤقت")
        XCTAssertTrue(row("مشاري راشد العفاسي", "متوقف مؤقتًا").waitForExistence(timeout: 10))
        shot("downloads-06-reciter-paused.png", after: 2)
    }

    func testResumeReciter() {
        openDownloads()
        tap("=استئناف")
        XCTAssertTrue(row("مشاري راشد العفاسي", "يجري التنزيل").waitForExistence(timeout: 10))
    }

    func testDeleteReciter() {
        openDownloads()
        if element("=إلغاء تنزيل مشاري راشد العفاسي").exists { tap("=إلغاء تنزيل مشاري راشد العفاسي") }
        tap("=حذف مشاري راشد العفاسي")
        shot("downloads-07-delete-confirm.png", after: 1)
        tap("=حذف")
        XCTAssertTrue(row("مشاري راشد العفاسي", "غير منزّل").waitForExistence(timeout: 20))
        shot("downloads-08-reciter-deleted.png", after: 2)
    }

    func testClearCache() {
        attach()
        if element("=إغلاق").waitForExistence(timeout: 2) { tap("=إغلاق") }
        // The study view reads the English translation online, and saves it automatically.
        tap("=السور")
        tap("الفاتحة، السورة")
        let gotIt = element("=حسنًا")
        if gotIt.waitForExistence(timeout: 3) { gotIt.tap() }
        tap("الآية ٣،")
        Thread.sleep(forTimeInterval: 2)
        tap("=دراسة السورة")
        Thread.sleep(forTimeInterval: 8)
        back()
        back()
        tap("=الإعدادات")
        tap("=التنزيلات")
        shot("downloads-09-cache-before.png", after: 3)
        tap("=مسح")
        shot("downloads-10-clear-confirm.png", after: 1)
        let confirm = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "مسح"))
        confirm.element(boundBy: confirm.count - 1).tap()
        shot("downloads-11-cache-cleared.png", after: 3)
    }

    // MARK: - Helpers

    /// Attaches to the running app, or launches it when it isn't running.
    private func attach() {
        if app.state == .notRunning {
            app.launchArguments += ["-AppleLanguages", "(ar)"]
            app.launch()
        } else {
            app.activate()
        }
    }

    private func openDownloads() {
        attach()
        if !element("=إغلاق").waitForExistence(timeout: 2) {
            XCTAssertTrue(element("=الإعدادات").waitForExistence(timeout: 30))
            tap("=الإعدادات")
            tap("=التنزيلات")
        }
        // An earlier step may have left the list scrolled down to the tafseers.
        for _ in 0..<6 where !element("=التلاوات").waitForExistence(timeout: 2) {
            app.swipeDown()
        }
        XCTAssertTrue(element("=التلاوات").waitForExistence(timeout: 10))
    }

    /// A Downloads row, whose label joins the item's name and its status.
    private func row(_ name: String, _ status: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", name, status)).firstMatch
    }

    private func scrollTo(_ query: String) {
        for _ in 0..<6 where !element(query).isHittable {
            app.swipeUp()
        }
    }

    private func element(_ query: String) -> XCUIElement {
        let predicate = query.hasPrefix("=")
            ? NSPredicate(format: "label == %@", String(query.dropFirst()))
            : NSPredicate(format: "label CONTAINS %@", query)
        return app.descendants(matching: .any).matching(predicate).firstMatch
    }

    private func tap(_ query: String, timeout: TimeInterval = 10) {
        let target = element(query)
        XCTAssertTrue(target.waitForExistence(timeout: timeout), "Not found: \(query)")
        target.tap()
    }

    private func shot(_ name: String, after seconds: Double = 1.5) {
        Thread.sleep(forTimeInterval: seconds)
        let png = XCUIScreen.main.screenshot().pngRepresentation
        try? png.write(to: shots.appendingPathComponent(name))
    }

    /// The system back gesture: a swipe in from the screen's left edge.
    private func back() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.7, dy: 0.5)))
        Thread.sleep(forTimeInterval: 1.5)
    }
}
