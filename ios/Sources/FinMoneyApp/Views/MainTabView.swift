import SwiftUI
import FinMoneyShared

/// 1:1 SwiftUI replica of Android's `MainScreen.kt` shell:
/// top header bar, Home/Lent/Analytics/Bills tabs, and centered Quick-Add (+) button.
public struct MainTabView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel

    public init() {}

    public var body: some View {
        ZStack(alignment: .bottom) {
            FinMoneyTheme.indBackground.ignoresSafeArea()

            VStack(spacing: 0) {
                if !viewModel.showProfile && !viewModel.showPendingTransactions {
                    headerBar
                }

                Group {
                    if viewModel.showProfile {
                        UserProfileView()
                    } else if viewModel.showPendingTransactions {
                        PendingTransactionsView()
                    } else {
                        switch viewModel.selectedTab {
                        case .home:
                            DashboardView()
                        case .lent:
                            LentBorrowedView()
                        case .accounts:
                            AccountsView()
                        case .analytics:
                            AnalyticsView()
                        case .bills:
                            BillsAndServicesView()
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .padding(.bottom, 74)

            bottomNavigationBar
        }
        .sheet(isPresented: $viewModel.showCommonEntry, onDismiss: {
            viewModel.editingDebit = nil
            viewModel.editingIncome = nil
        }) {
            CommonEntrySheet(
                editingDebit: viewModel.editingDebit,
                editingIncome: viewModel.editingIncome
            )
            .environmentObject(viewModel)
        }
    }

    private var headerBar: some View {
        AdaptiveScreenContainer {
            HStack(spacing: 12) {
                Button {
                    viewModel.showProfile = true
                } label: {
                    HStack(spacing: 10) {
                        Circle()
                            .fill(FinMoneyTheme.indBlueLight)
                            .frame(width: 40, height: 40)
                            .overlay(
                                Text(String(viewModel.userProfile.name.prefix(1)).uppercased())
                                    .font(.system(size: 16, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indBlue)
                            )
                        VStack(alignment: .leading, spacing: 1) {
                            HStack(spacing: 6) {
                                Text("FinMoney")
                                    .font(.system(size: 18, weight: .heavy))
                                    .foregroundColor(FinMoneyTheme.indNavyHeader)
                                Circle()
                                    .fill(FinMoneyTheme.indGreen)
                                    .frame(width: 7, height: 7)
                            }
                            Text(viewModel.monthTitle)
                                .font(.system(size: 12, weight: .medium))
                                .foregroundColor(FinMoneyTheme.indTextSecondary)
                        }
                    }
                }
                .buttonStyle(.plain)

                Spacer()

                Button {
                    viewModel.showCommonEntry = true
                } label: {
                    Circle()
                        .fill(FinMoneyTheme.indNavyHeader)
                        .frame(width: 40, height: 40)
                        .overlay(
                            Image(systemName: "plus")
                                .font(.system(size: 18, weight: .bold))
                                .foregroundColor(.white)
                        )
                        .frame(minWidth: 44, minHeight: 44)
                }
                .accessibilityLabel("Add Expense or Income")

                Button {
                    viewModel.showPendingTransactions = true
                } label: {
                    ZStack(alignment: .topTrailing) {
                        Circle()
                            .fill(viewModel.unreadNotificationCount > 0 ? FinMoneyTheme.indAmberLight : FinMoneyTheme.indCardSecondary)
                            .frame(width: 40, height: 40)
                            .overlay(Circle().stroke(FinMoneyTheme.indBorder, lineWidth: 1))
                            .overlay(
                                Image(systemName: viewModel.unreadNotificationCount > 0 ? "bell.badge.fill" : "bell")
                                    .font(.system(size: 17, weight: .semibold))
                                    .foregroundColor(viewModel.unreadNotificationCount > 0 ? FinMoneyTheme.indAmber : FinMoneyTheme.indNavyHeader)
                            )
                    }
                    .frame(minWidth: 44, minHeight: 44)
                }
                .accessibilityLabel("Notifications and Approvals")
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .background(FinMoneyTheme.indSurface)
        }
        .background(FinMoneyTheme.indSurface)
    }

    private var bottomNavigationBar: some View {
        VStack(spacing: 0) {
            AdaptiveScreenContainer {
                HStack(spacing: 2) {
                    tabButton(.home)
                    tabButton(.lent)

                    Button {
                        viewModel.showCommonEntry = true
                    } label: {
                        Circle()
                            .fill(FinMoneyTheme.midnightHeroGradient)
                            .frame(width: 48, height: 48)
                            .overlay(
                                Circle().stroke(Color.white.opacity(0.3), lineWidth: 1.5)
                            )
                            .overlay(
                                Image(systemName: "plus")
                                    .font(.system(size: 22, weight: .bold))
                                    .foregroundColor(.white)
                            )
                            .shadow(color: .black.opacity(0.18), radius: 8, y: 4)
                    }
                    .padding(.horizontal, 3)
                    .accessibilityLabel("Quick Add Entry")

                    tabButton(.accounts)
                    tabButton(.analytics)
                    tabButton(.bills)
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 8)
            }
        }
        .background(
            FinMoneyTheme.indSurface
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .shadow(color: .black.opacity(0.08), radius: 12, y: -2)
                .ignoresSafeArea(edges: .bottom)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .stroke(FinMoneyTheme.indBorder, lineWidth: 1)
                .ignoresSafeArea(edges: .bottom)
        )
    }

    private func tabButton(_ tab: FinMoneyTab) -> some View {
        let selected = viewModel.selectedTab == tab && !viewModel.showProfile && !viewModel.showPendingTransactions
        return Button {
            viewModel.showProfile = false
            viewModel.showPendingTransactions = false
            viewModel.selectedTab = tab
        } label: {
            VStack(spacing: 2) {
                Image(systemName: tab.systemImage)
                    .font(.system(size: 18, weight: selected ? .bold : .regular))
                    .foregroundColor(selected ? FinMoneyTheme.indNavyHeader : FinMoneyTheme.indTextSecondary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(selected ? FinMoneyTheme.indBlueLight : .clear)
                    .clipShape(RoundedRectangle(cornerRadius: 12))

                Text(tab.label)
                    .font(.system(size: 9.5, weight: selected ? .bold : .medium))
                    .foregroundColor(selected ? FinMoneyTheme.indNavyHeader : FinMoneyTheme.indTextSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity, minHeight: 52)
        }
        .buttonStyle(.plain)
    }
}
