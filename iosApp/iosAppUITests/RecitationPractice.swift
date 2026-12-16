import XCTest

/// Recites from memory in recall practice with a recording in place of the microphone, which a debug build reads
/// from the `-RecitationClip` launch argument, and saves screenshots to `SHOTS_DIR`. Pass the recording's path as
/// `TEST_RUNNER_RECITATION_CLIP`, for example Alafasy's surah 112 as a WAV or MP3 file. Reset the microphone
/// permission first (`xcrun simctl privacy <device> reset microphone io.github.mrafik92.quran`) to see the
/// explanation and the system prompt.
final class RecitationPractice: XCTestCase {
    private let app = XCUIApplication()
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    private var shots: URL!

    override func setUpWithError() throws {
        continueAfterFailure = true
        let environment = ProcessInfo.processInfo.environment
        let clip = try XCTUnwrap(environment["RECITATION_CLIP"], "Set TEST_RUNNER_RECITATION_CLIP to a recording")
        shots = URL(fileURLWithPath: environment["SHOTS_DIR"] ?? NSTemporaryDirectory(), isDirectory: true)
        try? FileManager.default.createDirectory(at: shots, withIntermediateDirectories: true)
        XCUIDevice.shared.orientation = .portrait
        app.launchArguments += ["-AppleLanguages", "(ar)", "-RecitationClip", clip]
        if environment["RECITATION_DEBUG"] != nil { app.launchArguments += ["-RecitationDebug", "YES"] }
    }

    /// Hides the page from 112:1, recites the clip, and waits for the summary once the surah is recited.
    func testReciteSurah112() {
        openRecall()
        shot("01-recall-hidden.png")
        startReciting()
        shot("04-listening.png", after: 4)
        let summary = wait("=نتيجة التسميع", timeout: 90)
        XCTAssertTrue(summary, "No summary after the clip")
        shot("05-summary.png", after: 1)
        dump("summary")
        tap("=تمّ")
        shot("06-revealed.png", after: 1)
    }

    /// Listening stops when the app goes to the background, and the microphone button is off on return.
    func testStopsInBackground() {
        openRecall()
        startReciting()
        Thread.sleep(forTimeInterval: 3)
        XCTAssertTrue(element("=إيقاف التسميع").exists, "Not listening")
        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 3)
        app.activate()
        Thread.sleep(forTimeInterval: 2)
        shot("07-after-background.png")
        XCTAssertTrue(element("=تسميع من الحفظ").exists, "Still listening after the background")
        XCTAssertFalse(element("=إيقاف التسميع").exists, "Still listening after the background")
    }

    /// Turns on the recitation debug panel in the settings, which shows what the recognizer hears while reciting.
    func testDebugPanel() {
        openRecall()
        tap("=الإعدادات")
        Thread.sleep(forTimeInterval: 1.5)
        shot("08-settings-recite-debug.png")
        tap("نافذة تشخيص التسميع")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap()
        Thread.sleep(forTimeInterval: 1.5)
        startReciting()
        shot("09-debug-panel-listening.png", after: 5)
        wait("=نتيجة التسميع", timeout: 90)
        tap("=تمّ")
        shot("10-debug-panel-after.png", after: 1)
        // Leave the setting off for the other tests.
        tap("=الإعدادات")
        tap("نافذة تشخيص التسميع")
    }

    /// Opens Al-Ikhlas on page 604 and hides its words from 112:1.
    private func openRecall() {
        app.launch()
        // The app opens on the page last read, if any.
        if element("=الفهرس").waitForExistence(timeout: 15) { tap("=الفهرس") }
        wait("=السور", timeout: 30)
        tap("=السور")
        // Al-Ikhlas is near the end of the surah list.
        for _ in 0..<30 where !element("الإخلاص، السورة").isHittable { app.swipeUp(velocity: .fast) }
        tap("الإخلاص، السورة")
        tap("=حسنًا", timeout: 4)
        Thread.sleep(forTimeInterval: 2)
        dump("page")
        tap("الآية ١، قُلْ هُوَ")
        Thread.sleep(forTimeInterval: 2)
        tap("=إخفاء الكلمات للمراجعة من هذه الآية")
        Thread.sleep(forTimeInterval: 2)
    }

    /// Taps the microphone, and goes through the explanation and the system prompt when they appear.
    private func startReciting() {
        tap("=تسميع من الحفظ")
        if element("=الميكروفون للتسميع").waitForExistence(timeout: 3) {
            shot("02-mic-explanation.png", after: 1)
            tap("=متابعة")
            let alert = springboard.alerts.firstMatch
            if alert.waitForExistence(timeout: 5) {
                shot("03-mic-system-prompt.png", after: 1)
                let allow = alert.buttons.matching(NSPredicate(format: "label IN %@", ["Allow", "OK", "السماح", "موافق"])).firstMatch
                if allow.exists { allow.tap() } else { alert.buttons.element(boundBy: alert.buttons.count - 1).tap() }
            }
        }
    }

    // MARK: - Helpers

    private func element(_ query: String) -> XCUIElement {
        let predicate = query.hasPrefix("=")
            ? NSPredicate(format: "label == %@", String(query.dropFirst()))
            : NSPredicate(format: "label CONTAINS %@", query)
        return app.descendants(matching: .any).matching(predicate).firstMatch
    }

    @discardableResult
    private func tap(_ query: String, timeout: TimeInterval = 10) -> Bool {
        let target = element(query)
        guard target.waitForExistence(timeout: timeout) else {
            print("RECITE not found: \(query)")
            return false
        }
        target.tap()
        print("RECITE tapped: \(query)")
        return true
    }

    @discardableResult
    private func wait(_ query: String, timeout: TimeInterval) -> Bool {
        let found = element(query).waitForExistence(timeout: timeout)
        print("RECITE \(found ? "found" : "timed out waiting for"): \(query)")
        return found
    }

    /// Prints the accessibility tree when `RECITE_DUMP` is set, to find labels.
    private func dump(_ step: String) {
        guard ProcessInfo.processInfo.environment["RECITE_DUMP"] != nil else { return }
        print("TREE \(step)\n" + app.debugDescription)
    }

    private func shot(_ name: String, after seconds: Double = 1.5) {
        Thread.sleep(forTimeInterval: seconds)
        let png = XCUIScreen.main.screenshot().pngRepresentation
        do {
            try png.write(to: shots.appendingPathComponent(name))
            print("RECITE saved \(name)")
        } catch {
            let attachment = XCTAttachment(data: png, uniformTypeIdentifier: "public.png")
            attachment.name = name
            attachment.lifetime = .keepAlways
            add(attachment)
            print("RECITE attached \(name): \(error)")
        }
    }
}
