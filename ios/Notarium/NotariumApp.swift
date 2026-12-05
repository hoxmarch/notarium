import SwiftUI

@main
struct NotariumApp: App {
    @StateObject private var store = NotariumStore()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(store)
                .preferredColorScheme(store.palette.isDark ? .dark : .light)
                .tint(store.palette.accent)
        }
    }
}
