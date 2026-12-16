import Shared
import UIKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        // The app is Arabic throughout, as the Android app forces Arabic for its own and the system's controls.
        // Compose reads the language from the preferred languages, so set them before the first screen.
        UserDefaults.standard.set(["ar"], forKey: "AppleLanguages")
        // Picks up the background download session, which may have finished files while the app was closed.
        IosDownloads.shared.start()
        return true
    }

    /// iOS launches or wakes the app when the background download session has events for it.
    func application(
        _ application: UIApplication,
        handleEventsForBackgroundURLSession identifier: String,
        completionHandler: @escaping () -> Void
    ) {
        IosDownloads.shared.handleBackgroundEvents(identifier: identifier, completion: completionHandler)
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = KeyWindow(windowScene: scene)
        window.rootViewController = RootViewController()
        window.makeKeyAndVisible()
        self.window = window
    }
}

/// Takes Escape, Page Up and Page Down as key commands. They sit on the window because Compose puts a dialog's or a
/// sheet's layer straight in the window, outside `RootViewController`, so the window is the one responder every
/// focused layer passes them through. The arrows and Space go to the shared reader as Compose key events, so a text
/// field keeps them while editing.
final class KeyWindow: UIWindow {
    override var keyCommands: [UIKeyCommand]? {
        [
            command(UIKeyCommand.inputEscape, #selector(escape), "رجوع"),
            command(UIKeyCommand.inputPageDown, #selector(pageDown), "الصفحة التالية"),
            command(UIKeyCommand.inputPageUp, #selector(pageUp), "الصفحة السابقة"),
        ]
    }

    private func command(_ input: String, _ action: Selector, _ title: String) -> UIKeyCommand {
        let command = UIKeyCommand(title: title, action: action, input: input)
        command.wantsPriorityOverSystemBehavior = true
        return command
    }

    @objc private func escape() { _ = HardwareKeys.shared.escape() }
    @objc private func pageDown() { _ = HardwareKeys.shared.pageDown() }
    @objc private func pageUp() { _ = HardwareKeys.shared.pageUp() }
}

/// Hosts the shared Compose app full screen, under the status bar and the home indicator as the Android app draws
/// edge to edge, and sets the status bar for the app's own light or dark theme.
final class RootViewController: UIViewController, IosWindow {
    private var dark = false
    private var barsHidden = false

    override func viewDidLoad() {
        super.viewDidLoad()
        let app = MainViewControllerKt.MainViewController(window: self)
        addChild(app)
        app.view.frame = view.bounds
        app.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        app.view.backgroundColor = .clear
        view.addSubview(app.view)
        app.didMove(toParent: self)
    }

    func themeChanged(dark: Bool, paper: UIColor) {
        self.dark = dark
        view.backgroundColor = paper
        view.window?.backgroundColor = paper
        setNeedsStatusBarAppearanceUpdate()
    }

    func systemBarsHidden(hidden: Bool) {
        barsHidden = hidden
        setNeedsStatusBarAppearanceUpdate()
        setNeedsUpdateOfHomeIndicatorAutoHidden()
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { dark ? .lightContent : .darkContent }
    override var prefersStatusBarHidden: Bool { barsHidden }
    override var prefersHomeIndicatorAutoHidden: Bool { barsHidden }
    override var preferredStatusBarUpdateAnimation: UIStatusBarAnimation { .fade }
    override var childForStatusBarStyle: UIViewController? { nil }
    override var childForStatusBarHidden: UIViewController? { nil }
    override var childForHomeIndicatorAutoHidden: UIViewController? { nil }
}
