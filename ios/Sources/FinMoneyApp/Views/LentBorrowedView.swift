import SwiftUI
import FinMoneyShared

/// 1:1 SwiftUI replica of Android's `LentBorrowedScreen.kt` including the
/// verified mobile number gate ("Verify Mobile Number with OTP").
public struct LentBorrowedView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel

    public init() {}

    public var body: some View {
        ScrollView {
            AdaptiveScreenContainer {
                if !viewModel.userProfile.isOtpVerified {
                    verificationGate
                } else {
                    ledgerContent
                }
            }
            .padding(16)
        }
        .background(FinMoneyTheme.indBackground)
    }

    private var verificationGate: some View {
        FinCard(padding: 24, cornerRadius: 20) {
            VStack(spacing: 16) {
                FinIconBadge(
                    systemImage: "phone.badge.checkmark",
                    foreground: FinMoneyTheme.indBlue,
                    background: FinMoneyTheme.indBlueLight,
                    size: 68,
                    iconSize: 30
                )

                Text("Verify Mobile Number")
                    .font(.system(size: 20, weight: .bold))
                    .foregroundColor(FinMoneyTheme.indNavyHeader)

                Text("Verify your mobile number to create, approve, and settle mutual Lent & Borrow records with other FinMoney users.")
                    .font(.system(size: 14))
                    .foregroundColor(FinMoneyTheme.indTextSecondary)
                    .multilineTextAlignment(.center)

                FinPrimaryButton(title: "Verify Mobile Number with OTP") {
                    viewModel.showProfile = true
                }

                Button {
                    viewModel.selectedTab = .home
                } label: {
                    Text("Return to Dashboard")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(FinMoneyTheme.indBlue)
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
            }
        }
    }

    private var ledgerContent: some View {
        let toReceive = viewModel.loans
            .filter { $0.type == .lent || $0.type == .given }
            .reduce(0.0) { $0 + LoanLedgerMath.outstanding(principal: $1.totalAmount, entries: viewModel.loanLedgerEntries.filter { e in e.loanId == $1.id }) }
        let toPay = viewModel.loans
            .filter { $0.type == .borrowed || $0.type == .taken }
            .reduce(0.0) { $0 + LoanLedgerMath.outstanding(principal: $1.totalAmount, entries: viewModel.loanLedgerEntries.filter { e in e.loanId == $1.id }) }

        return VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                netCard(title: "To receive", amount: toReceive, color: FinMoneyTheme.indGreenDark, bg: FinMoneyTheme.indGreenLight)
                netCard(title: "To pay", amount: toPay, color: FinMoneyTheme.indRed, bg: FinMoneyTheme.indRedLight)
            }

            if viewModel.loans.isEmpty {
                FinEmptyStateCard(message: "No Lent & Borrow records yet.")
            } else {
                ForEach(viewModel.loans) { loan in
                    loanCard(loan)
                }
            }
        }
    }

    private func netCard(title: String, amount: Double, color: Color, bg: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.system(size: 12, weight: .semibold))
                .foregroundColor(color)
                .lineLimit(1)
            AutoSizeAmountText(
                text: FinMoneyFormatter.currency(amount, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                color: color,
                baseSize: 18,
                minScaleFactor: 0.62,
                weight: .heavy,
                alignment: .leading
            )
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(bg)
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func loanCard(_ loan: LoanTransaction) -> some View {
        let isLent = loan.type == .lent || loan.type == .given
        let entries = viewModel.loanLedgerEntries.filter { $0.loanId == loan.id }
        let outstanding = (loan.status == .settled || loan.status == .rejected)
            ? loan.totalAmount
            : LoanLedgerMath.outstanding(principal: loan.totalAmount, entries: entries)

        return FinCard {
            FinBoundedAmountRow(maxTrailingFraction: 0.44, minTrailingWidth: 92) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(loan.personName.isEmpty ? loan.counterpartyName : loan.personName)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundColor(FinMoneyTheme.indTextPrimary)
                        .lineLimit(1)
                    AutoSizeAmountText(
                        text: FinMoneyFormatter.currency(outstanding, symbol: viewModel.currencySymbol, visible: viewModel.isPrivacyVisible),
                        color: isLent ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indRed,
                        baseSize: 17,
                        minScaleFactor: 0.62,
                        weight: .heavy,
                        alignment: .leading
                    )
                }
            } trailing: {
                FinStatusPill(
                    label: loan.status == .settled && loan.deletePending ? "Closed · Delete Pending" : loan.status.label,
                    tone: loan.status == .settled && loan.deletePending ? .error : (loan.status == .rejected ? .error : (loan.status == .settled ? .settled : (loan.status == .mutualApproved || loan.status == .approved ? .success : .pending)))
                )
            }
        }
    }
}
