import SwiftUI

@main
struct PhotoPorterMacApp: App {
    var body: some Scene {
        WindowGroup {
            ReceiveScreen()
                .frame(minWidth: 420, minHeight: 560)
        }
        .windowResizability(.contentSize)
    }
}
