import UIKit
import SwiftUI
import Shared

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Self.Context) -> UIViewController {
        let launchView = UIStoryboard(name: "LaunchScreen", bundle: nil).instantiateInitialViewController()?.view
        let controller = MainViewControllerKt.MainViewController(onFirstFrame: { launchView?.removeFromSuperview() })
        if let launchView {
            // Compose needs up to a second for its first frame and is see-through until then.
            launchView.frame = controller.view.bounds
            launchView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            controller.view.insertSubview(launchView, at: 0)
        }
        return controller
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
    }
}