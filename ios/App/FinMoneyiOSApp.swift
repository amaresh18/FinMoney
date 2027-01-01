import SwiftUI
import FinMoneyApp
import FinMoneyShared

@main
struct FinMoneyiOSApp: App {
    @StateObject private var viewModel: FinMoneyViewModel

    init() {
        let rawBaseUrl = (Bundle.main.object(forInfoDictionaryKey: "MERCHANT247_BASE_URL") as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let apiClient: Merchant247ApiClient?
        if let url = URL(string: rawBaseUrl),
           url.scheme?.lowercased() == "https",
           let host = url.host,
           !host.isEmpty,
           !host.contains("example.com") {
            apiClient = Merchant247ApiClient(
                config: Merchant247ProxyConfig(baseURL: url, authTokenProvider: { nil })
            )
        } else {
            apiClient = nil
        }
        _viewModel = StateObject(wrappedValue: FinMoneyViewModel(apiClient: apiClient))
    }

    var body: some Scene {
        WindowGroup {
            RootTabView()
                .environmentObject(viewModel)
        }
    }
}
