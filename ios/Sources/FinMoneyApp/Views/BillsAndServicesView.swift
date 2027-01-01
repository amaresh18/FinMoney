import SwiftUI
import FinMoneyShared

/// SwiftUI replica of Android's Bills & Recharges hub (`Merchant247HubScreen` + `MyBillsScreen`).
/// Talks directly to the exact same `backend/merchant247-proxy` endpoints as Android.
public struct BillsAndServicesView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel
    @State private var selectedSection = 0
    @State private var previewMethod: CheckoutPaymentMethod = .upi

    public init() {}

    public var body: some View {
        ScrollView {
            AdaptiveScreenContainer {
                VStack(alignment: .leading, spacing: 14) {
                    Picker("Section", selection: $selectedSection) {
                        Text("Bills & Recharges").tag(0)
                        Text("Loans & Cards").tag(1)
                    }
                    .pickerStyle(.segmented)

                    if selectedSection == 0 {
                        billsHubContent
                    } else {
                        loansAndCardsContent
                    }
                }
                .padding(16)
            }
        }
        .background(FinMoneyTheme.indBackground)
        .task {
            if viewModel.walletBalance == nil {
                await viewModel.refreshWalletBalance()
            }
            if viewModel.sharedContract == nil {
                await viewModel.loadSharedContract()
            }
        }
    }

    private var billsHubContent: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("Partner Wallet Balance")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(.white.opacity(0.85))
                    Spacer()
                    Button {
                        Task { await viewModel.refreshWalletBalance() }
                    } label: {
                        if viewModel.isLoadingWallet {
                            ProgressView().tint(.white)
                        } else {
                            Image(systemName: "arrow.clockwise")
                                .foregroundColor(.white)
                                .frame(width: 44, height: 44)
                        }
                    }
                    .accessibilityLabel("Refresh wallet balance")
                }
                AutoSizeAmountText(
                    text: viewModel.walletBalance.map {
                        FinMoneyFormatter.currency($0.availableAmount, symbol: viewModel.currencySymbol, visible: true)
                    } ?? "—",
                    color: .white,
                    baseSize: 26,
                    minScaleFactor: 0.6,
                    weight: .heavy,
                    alignment: .leading
                )
                if let msg = viewModel.apiStatusMessage {
                    Text(msg)
                        .font(.system(size: 11.5))
                        .foregroundColor(.white.opacity(0.8))
                }
            }
            .padding(18)
            .background(FinMoneyTheme.midnightHeroGradient)
            .clipShape(RoundedRectangle(cornerRadius: 20))

            Text("Bill & Recharge Services")
                .font(.system(size: 16, weight: .bold))
                .foregroundColor(FinMoneyTheme.indNavyHeader)

            ForEach(Merchant247ServiceType.allCases) { service in
                FinCard {
                    HStack(spacing: 12) {
                        FinIconBadge(systemImage: service.systemImage)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(service.title)
                                .font(.system(size: 15, weight: .bold))
                                .foregroundColor(FinMoneyTheme.indTextPrimary)
                                .lineLimit(1)
                            Text(service.subtitle)
                                .font(.system(size: 12))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                                .lineLimit(1)
                        }
                        Spacer()
                        Image(systemName: "chevron.right")
                            .foregroundColor(FinMoneyTheme.indTextMuted)
                    }
                }
            }

            Text("Checkout Fee Estimator (₹1,000 Bill)")
                .font(.system(size: 14, weight: .bold))
                .foregroundColor(FinMoneyTheme.indNavyHeader)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(CheckoutPaymentMethod.allCases) { method in
                        FinFilterChip(
                            title: method.displayName,
                            selected: previewMethod == method
                        ) {
                            previewMethod = method
                        }
                    }
                }
            }

            FinCheckoutFeePreview(
                breakdown: ConvenienceFeeCatalog.calculate(
                    baseAmount: 1000,
                    method: previewMethod,
                    remoteRates: viewModel.sharedContract?.convenienceFeeRates
                ),
                currencySymbol: viewModel.currencySymbol
            )
        }
    }

    private var loansAndCardsContent: some View {
        FinCard(padding: 16) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Financial Services")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundColor(FinMoneyTheme.indNavyHeader)
                Text(viewModel.financialDisclosureText)
                    .font(.system(size: 13))
                    .foregroundColor(FinMoneyTheme.indTextSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
