import SwiftUI

@main
struct PhoneXferMain: App {
    @StateObject private var model = SendModel()

    var body: some Scene {
        WindowGroup {
            SendScreen(model: model)
        }
    }
}
