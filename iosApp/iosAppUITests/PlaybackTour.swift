import XCTest

/// Plays recitation through the player bar as the AGENTS.md smoke test does: from a non-first ayah, at another speed,
/// switching reciter mid-ayah, a repeat range that loops, and Play after Stop without the loop. It saves the player
/// bar's screenshots to `SHOTS_DIR` (pass `TEST_RUNNER_SHOTS_DIR` to xcodebuild). It needs network, and the
/// simulator plays the audio through the Mac's speakers, about a minute in all.
final class PlaybackTour: XCTestCase {
    private let app = XCUIApplication()
    private var shots: URL!

    override func setUp() {
        continueAfterFailure = false
        let directory = ProcessInfo.processInfo.environment["SHOTS_DIR"] ?? NSTemporaryDirectory()
        shots = URL(fileURLWithPath: directory, isDirectory: true)
        try? FileManager.default.createDirectory(at: shots, withIntermediateDirectories: true)
        XCUIDevice.shared.orientation = .portrait
    }

    override func tearDown() {
        // Leave nothing playing through the Mac's speakers.
        let stop = element("=إيقاف التلاوة")
        if stop.exists { stop.tap() }
        let stopRepeat = element("=إيقاف التكرار")
        if stopRepeat.exists { stopRepeat.tap() }
    }

    func testPlayback() {
        app.launchArguments += ["-AppleLanguages", "(ar)"]
        app.launch()
        openPage2()

        // Play from a non-first ayah with Alafasy.
        tap("الآية ٣،")
        Thread.sleep(forTimeInterval: 1.5)
        tap("=تشغيل التلاوة")
        XCTAssertTrue(wait("=البقرة، الآية ٣", timeout: 30))
        XCTAssertTrue(wait("=إيقاف مؤقت", timeout: 30), "Recitation never started playing")
        // A run that failed midway may have left Husary chosen.
        if !element("مشاري راشد العفاسي").exists {
            tap("القارئ")
            tap("=مشاري راشد العفاسي")
        }
        XCTAssertTrue(wait("مشاري راشد العفاسي", timeout: 5))
        XCTAssertTrue(wait("=إيقاف مؤقت", timeout: 30))
        shot("01-playing-2-3-alafasy.png")
        dumpIf("01")

        // Speed 1.5 keeps the ayah playing.
        tap("سرعة التلاوة")
        Thread.sleep(forTimeInterval: 1)
        dumpIf("02")
        tap("١٫٥")
        XCTAssertTrue(wait("سرعة التلاوة ١٫٥", timeout: 5))
        XCTAssertTrue(element("=إيقاف مؤقت").exists)
        shot("02-speed-1.5.png")

        // Switching reciter mid-ayah starts the same ayah again with the new reciter, still playing.
        // At 1.5x Alafasy may have reached 2:4 by now: the switch keeps whichever ayah is playing.
        let ayah = element("البقرة، الآية").label
        tap("مشاري راشد العفاسي")
        Thread.sleep(forTimeInterval: 1)
        dumpIf("03")
        tap("=محمود خليل الحصري")
        XCTAssertTrue(wait("محمود خليل الحصري", timeout: 10))
        XCTAssertTrue(element("=" + ayah).exists, "Switching reciter left \(ayah)")
        XCTAssertTrue(wait("=إيقاف مؤقت", timeout: 30), "The new reciter never started playing")
        shot("03-switched-to-husary.png")

        tap("=إيقاف التلاوة")
        XCTAssertTrue(waitForAbsence("=البقرة، الآية ٣", timeout: 5))

        // Repeat from here: 2:3 to 2:5 loops back to 2:3 after 2:5.
        tap("الآية ٣،")
        Thread.sleep(forTimeInterval: 1.5)
        tap("=التكرار من هنا")
        Thread.sleep(forTimeInterval: 1)
        tap("الآية ٥،")
        XCTAssertTrue(wait("تكرار الآيات", timeout: 10))
        XCTAssertTrue(wait("=إيقاف مؤقت", timeout: 30))
        shot("04-repeat-2-3-to-2-5.png")
        dumpIf("04")
        tap("=الآية التالية")
        XCTAssertTrue(wait("=البقرة، الآية ٤", timeout: 10))
        tap("=الآية التالية")
        XCTAssertTrue(wait("=البقرة، الآية ٥", timeout: 10))
        shot("05-repeat-at-2-5.png", after: 1)
        // 2:5 ends and the loop returns to 2:3, not on to 2:6.
        XCTAssertTrue(wait("=البقرة، الآية ٣", timeout: 60), "The repeat range did not loop")
        XCTAssertFalse(element("=البقرة، الآية ٦").exists)
        shot("06-repeat-looped-to-2-3.png", after: 0.5)

        // Stop, then Play runs without a loop.
        tap("=إيقاف التكرار")
        XCTAssertTrue(waitForAbsence("تكرار الآيات", timeout: 5))
        tap("الآية ٥،")
        Thread.sleep(forTimeInterval: 1.5)
        tap("=تشغيل التلاوة")
        XCTAssertTrue(wait("=البقرة، الآية ٥", timeout: 30))
        XCTAssertTrue(wait("=إيقاف مؤقت", timeout: 30))
        XCTAssertFalse(element("تكرار الآيات").exists)
        XCTAssertTrue(element("=إيقاف التلاوة").exists)
        shot("07-play-after-stop-no-loop.png")

        // Pause, and Previous at the queue's start adds the ayah before it.
        tap("=إيقاف مؤقت")
        XCTAssertTrue(wait("=استئناف التلاوة", timeout: 5))
        tap("=الآية السابقة")
        XCTAssertTrue(wait("=البقرة، الآية ٤", timeout: 10))
        shot("08-paused-previous-2-4.png")
        tap("=إيقاف التلاوة")

        // Put the speed and reciter back for the next run.
        resetChoices()
    }

    /// The reader's page 2, from the surah list or from wherever the app reopened.
    private func openPage2() {
        let surah = element("البقرة، السورة")
        if surah.waitForExistence(timeout: 20) {
            surah.tap()
        } else {
            tap("اضغط للانتقال إلى صفحة أخرى")
            Thread.sleep(forTimeInterval: 1)
            app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4) + "2")
            tap("=انتقال")
        }
        let gotIt = element("=حسنًا")
        if gotIt.waitForExistence(timeout: 3) { gotIt.tap() }
        Thread.sleep(forTimeInterval: 1)
    }

    private func resetChoices() {
        tap("الآية ٣،")
        Thread.sleep(forTimeInterval: 1.5)
        tap("=تشغيل التلاوة")
        guard wait("=البقرة، الآية ٣", timeout: 30) else { return }
        tap("=إيقاف مؤقت")
        tap("سرعة التلاوة")
        tap("=١×")
        tap("محمود خليل الحصري")
        tap("=مشاري راشد العفاسي")
        tap("=إيقاف التلاوة")
    }

    // MARK: - Helpers

    private func dumpIf(_ step: String) {
        guard let steps = ProcessInfo.processInfo.environment["TOUR_DUMP"], steps.split(separator: ",").contains(Substring(step)) else { return }
        print("TREE \(step)\n" + app.debugDescription)
    }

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
            print("TOUR not found: \(query)")
            return false
        }
        target.tap()
        print("TOUR tapped: \(query)")
        return true
    }

    @discardableResult
    private func wait(_ query: String, timeout: TimeInterval) -> Bool {
        let found = element(query).waitForExistence(timeout: timeout)
        print("TOUR \(found ? "found" : "timed out waiting for"): \(query)")
        return found
    }

    private func waitForAbsence(_ query: String, timeout: TimeInterval) -> Bool {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: element(query))
        return XCTWaiter.wait(for: [gone], timeout: timeout) == .completed
    }

    private func shot(_ name: String, after seconds: Double = 1.5) {
        Thread.sleep(forTimeInterval: seconds)
        let png = XCUIScreen.main.screenshot().pngRepresentation
        do {
            try png.write(to: shots.appendingPathComponent(name))
            print("TOUR saved \(name)")
        } catch {
            let attachment = XCTAttachment(data: png, uniformTypeIdentifier: "public.png")
            attachment.name = name
            attachment.lifetime = .keepAlways
            add(attachment)
            print("TOUR attached \(name): \(error)")
        }
    }
}
