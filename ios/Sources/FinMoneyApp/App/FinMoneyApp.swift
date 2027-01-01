import SwiftUI
import FinMoneyShared

@main
public struct FinMoneyApp: App {
    @StateObject private var viewModel = FinMoneyViewModel()

    public init() {}

    public var body: some Scene {
        WindowGroup {
            MainTabView()
                .environmentObject(viewModel)
                .preferredColorScheme(.light)
                .task {
                    _ = await viewModel.reconcileAccountsWithAi()
                }
        }
    }
}
