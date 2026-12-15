import Shared
import SwiftUI

@main
struct QuranApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeView()
                // Draw under the status bar and home indicator, as the Android app does edge to edge. The shared
                // interface pads its own content with the safe-drawing insets.
                .ignoresSafeArea()
        }
    }
}

/// Hosts the shared Compose interface.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosProbeKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
