import XCTest

/// Walks the app through the screens the Android parity tour captures and saves a screenshot of each to the
/// directory in the `SHOTS_DIR` environment variable (pass it to xcodebuild as `TEST_RUNNER_SHOTS_DIR`). The app's
/// screens are Compose, which UIKit's accessibility exposes by their labels, as TalkBack reads them on Android.
final class ScreenTour: XCTestCase {
    private let app = XCUIApplication()
    private var shots: URL!

    override func setUp() {
        continueAfterFailure = true
        let directory = ProcessInfo.processInfo.environment["SHOTS_DIR"] ?? NSTemporaryDirectory()
        shots = URL(fileURLWithPath: directory, isDirectory: true)
        try? FileManager.default.createDirectory(at: shots, withIntermediateDirectories: true)
        XCUIDevice.shared.orientation = .portrait
    }

    /// The same screens, in the same order, as the Android tour, so the two sets compare side by side.
    func testTour() {
        app.launchArguments += ["-AppleLanguages", "(ar)"]
        app.launch()
        wait("=السور", timeout: 30)
        shot("01-index-surahs.png", after: 3)
        tap("=الأجزاء")
        shot("02-index-juz.png")
        tap("=العلامات")
        shot("03-index-bookmarks-empty.png")
        tap("=السور")
        tap("البقرة، السورة")
        shot("04-page2-hint.png", after: 2)
        tap("=حسنًا")
        shot("05-page2.png")
        tap("البقرة")
        shot("06-surah-panel.png", after: 2)
        dumpIf("06")
        back()
        tap("الآية ٣،")
        Thread.sleep(forTimeInterval: 2)
        swipe(from: (0.5, 0.53), to: (0.5, 0.08), duration: 0.05)
        wait("الذين يُصَدِّقون", timeout: 60)
        shot("07-ayah-sheet-tafseer.png", after: 2)
        dumpIf("07")
        tap("=حفظ علامة")
        tap("=دراسة السورة")
        wait("those who believe", timeout: 60)
        shot("08-study.png", after: 2)
        dumpIf("08")
        back()
        point(0.574, 0.435).press(forDuration: 1.2)
        wait("تفسير الآية", timeout: 60)
        shot("09-word-card.png", after: 2)
        tap("=تمّ")
        tap("=الإعدادات")
        shot("10-settings.png", after: 2)
        dumpIf("10")
        tap("دليل ألوان التجويد")
        shot("11-tajweed-legend.png", after: 2)
        tap("=تمّ")
        tap("=التنزيلات")
        shot("12-downloads.png", after: 3)
        // The Downloads screen is a full-screen dialog, which the iOS back gesture doesn't reach.
        tap("=إغلاق")
        tap("اضغط للانتقال إلى صفحة أخرى")
        Thread.sleep(forTimeInterval: 1)
        app.typeText("49")
        tap("=انتقال")
        shot("13-page49.png", after: 2)
        swipe(from: (0.18, 0.52), to: (0.83, 0.52), duration: 0.05)
        shot("14-page50-light.png", after: 2)
        tap("=الإعدادات"); tap("المظهر الداكن"); dismissSheet()
        shot("15-page50-dark.png", after: 2)
        tap("=الإعدادات"); tap("المظهر الداكن"); tap("تكبير النص"); dismissSheet()
        shot("16-large-text.png", after: 2)
        tap("=الإعدادات"); tap("تكبير النص"); dismissSheet()
        tap("الآية ٣،")
        Thread.sleep(forTimeInterval: 2)
        tap("=إخفاء الكلمات للمراجعة من هذه الآية")
        shot("17-recall.png", after: 2)
        back()
        XCUIDevice.shared.orientation = .landscapeLeft
        shot("18-landscape-ayah.png", after: 4)
        XCUIDevice.shared.orientation = .portrait
        Thread.sleep(forTimeInterval: 3)
        back()
        tap("=بحث")
        Thread.sleep(forTimeInterval: 1)
        app.typeText("kahf")
        shot("19-search.png", after: 2)
        clearSearch()
        app.typeText("الرحمن")
        shot("19b-search-rahman.png", after: 2)
        back(); back()
        tap("=العلامات")
        shot("20-index-bookmarks.png")
        // PlaybackTour covers the player; here it only has to start and stop.
        tap("=السور")
        tap("البقرة، السورة")
        tap("الآية ٣،")
        tap("=تشغيل التلاوة")
        shot("21-player.png", after: 4)
        tap("=إيقاف التلاوة")
        // A reciter starts downloading; the tour cancels it and deletes what arrived.
        tap("=الإعدادات")
        tap("=التنزيلات")
        tap("=تنزيل مشاري راشد العفاسي")
        shot("22-download-running.png", after: 4)
        tap("=إلغاء تنزيل مشاري راشد العفاسي")
        if tap("=حذف مشاري راشد العفاسي", timeout: 5) { tap("=حذف") }
        tap("=إغلاق")
    }

    /// Closes a bottom sheet by tapping the dimmed page above it.
    private func dismissSheet() {
        point(0.5, 0.12).tap()
        Thread.sleep(forTimeInterval: 1.5)
    }

    private func clearSearch() {
        for _ in 0..<6 { app.typeText(XCUIKeyboardKey.delete.rawValue) }
    }

    /// Prints the screen's accessibility tree when `TOUR_DUMP` names [step], to find labels for the tour.
    private func dumpIf(_ step: String) {
        guard let steps = ProcessInfo.processInfo.environment["TOUR_DUMP"], steps.split(separator: ",").contains(Substring(step)) else { return }
        print("TREE \(step)\n" + app.debugDescription)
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

    /// A point at a fraction of the screen's width and height.
    private func point(_ x: Double, _ y: Double) -> XCUICoordinate {
        app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y))
    }

    private func swipe(from start: (Double, Double), to end: (Double, Double), duration: TimeInterval = 0.05) {
        point(start.0, start.1).press(forDuration: duration, thenDragTo: point(end.0, end.1))
    }

    /// The system back gesture: a swipe in from the screen's left edge.
    private func back() {
        swipe(from: (0.01, 0.5), to: (0.7, 0.5), duration: 0.05)
        Thread.sleep(forTimeInterval: 1.5)
    }
}
