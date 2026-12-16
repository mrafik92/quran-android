import XCTest

/// Runs the steps in the `STEPS` environment variable (pass it to xcodebuild as `TEST_RUNNER_STEPS`), for checking
/// one screen by hand without writing a test for it. `scripts/run-steps.sh` sets the reader's saved settings first
/// and passes the steps. Steps are separated by `|`:
///
/// - `tap:<label>` taps the first element whose label contains the text, or equals it after `=`; `tap?:` skips a
///   missing one.
/// - `wait:<label>` waits up to a minute for it.
/// - `press:<x>,<y>` long-presses and `click:<x>,<y>` taps that point, as fractions of the screen; `rclick:<x>,<y>`
///   is a secondary click, as a Mac's right button or an iPad's two-finger trackpad click.
/// - `key:<name>` types a hardware key: left, right, up, down, pageup, pagedown, space, escape, or one character.
/// - `back` swipes in from the left edge, `swipe:<x1>,<y1>,<x2>,<y2>` swipes between two points.
/// - `rotate:portrait|left|right` turns the device, `background` and `activate` leave and reopen the app.
/// - `sleep:<seconds>`, `shot:<name>` saves a screenshot to `SHOTS_DIR`, and `dump` prints the accessibility tree.
final class Steps: XCTestCase {
    private let app = XCUIApplication()

    func testSteps() throws {
        let environment = ProcessInfo.processInfo.environment
        let steps = try XCTUnwrap(environment["STEPS"], "Set TEST_RUNNER_STEPS").split(separator: "|").map(String.init)
        let shots = URL(fileURLWithPath: environment["SHOTS_DIR"] ?? NSTemporaryDirectory(), isDirectory: true)
        try? FileManager.default.createDirectory(at: shots, withIntermediateDirectories: true)
        continueAfterFailure = true
        XCUIDevice.shared.orientation = .portrait
        app.launch()
        for step in steps {
            let (name, argument) = split(step)
            print("STEP \(step)")
            switch name {
            case "tap", "tap?":
                let target = element(argument)
                if target.waitForExistence(timeout: 10) {
                    target.tap()
                } else if name == "tap" {
                    XCTFail("Not found: \(argument)")
                }
            case "wait":
                if !element(argument).waitForExistence(timeout: 60) { XCTFail("Timed out waiting for \(argument)") }
            case "press":
                point(argument).press(forDuration: 1.2)
            case "click":
                point(argument).tap()
            case "rclick":
                point(argument).rightClick()
            case "key":
                app.typeKey(key(argument), modifierFlags: [])
            case "back":
                swipe(from: (0.01, 0.5), to: (0.7, 0.5))
                Thread.sleep(forTimeInterval: 1.5)
            case "swipe":
                let values = argument.split(separator: ",").compactMap { Double($0) }
                swipe(from: (values[0], values[1]), to: (values[2], values[3]))
            case "rotate":
                XCUIDevice.shared.orientation = ["left": .landscapeLeft, "right": .landscapeRight][argument] ?? .portrait
                Thread.sleep(forTimeInterval: 3)
            case "background":
                XCUIDevice.shared.press(.home)
                Thread.sleep(forTimeInterval: 2)
            case "activate":
                app.activate()
                Thread.sleep(forTimeInterval: 2)
            case "sleep":
                Thread.sleep(forTimeInterval: Double(argument) ?? 1)
            case "shot":
                Thread.sleep(forTimeInterval: 1.5)
                try XCUIScreen.main.screenshot().pngRepresentation.write(to: shots.appendingPathComponent("\(argument).png"))
            case "dump":
                print(app.debugDescription)
            default:
                XCTFail("Unknown step \(step)")
            }
        }
    }

    private func split(_ step: String) -> (String, String) {
        guard let colon = step.firstIndex(of: ":") else { return (step, "") }
        return (String(step[..<colon]), String(step[step.index(after: colon)...]))
    }

    private func element(_ query: String) -> XCUIElement {
        let predicate = query.hasPrefix("=")
            ? NSPredicate(format: "label == %@", String(query.dropFirst()))
            : NSPredicate(format: "label CONTAINS %@", query)
        return app.descendants(matching: .any).matching(predicate).firstMatch
    }

    private func point(_ argument: String) -> XCUICoordinate {
        let values = argument.split(separator: ",").compactMap { Double($0) }
        return app.coordinate(withNormalizedOffset: CGVector(dx: values[0], dy: values[1]))
    }

    private func swipe(from start: (Double, Double), to end: (Double, Double)) {
        app.coordinate(withNormalizedOffset: CGVector(dx: start.0, dy: start.1))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: end.0, dy: end.1)))
    }

    private func key(_ name: String) -> XCUIKeyboardKey {
        switch name {
        case "left": return .leftArrow
        case "right": return .rightArrow
        case "up": return .upArrow
        case "down": return .downArrow
        case "pageup": return .pageUp
        case "pagedown": return .pageDown
        case "space": return .space
        case "escape": return .escape
        default: return XCUIKeyboardKey(rawValue: name)
        }
    }
}
