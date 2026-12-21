import UIKit
import shared

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var native: IosNativeImpl?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        let impl = IosNativeImpl()
        native = impl
        let root = IosPlatformKt.MainViewController(native: impl)
        let win = UIWindow(frame: UIScreen.main.bounds)
        win.rootViewController = root
        win.makeKeyAndVisible()
        window = win
        return true
    }
}
