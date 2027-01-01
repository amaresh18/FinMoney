import SwiftUI
import FinMoneyShared

/// SwiftUI replica of Android's `UserProfileScreen.kt` (retaining Rate FinMoney and
/// excluding the removed Gmail sync, Google & YouTube Hub, tutorials, and search rows).
public struct UserProfileView: View {
    @EnvironmentObject private var viewModel: FinMoneyViewModel
    @State private var phoneInput: String = ""
    @State private var showDeleteAccountAlert = false

    public init() {}

    public var body: some View {
        VStack(spacing: 0) {
            FinTopBar(title: "Profile & Settings") {
                viewModel.showProfile = false
            }

            ScrollView {
                AdaptiveScreenContainer {
                    VStack(alignment: .leading, spacing: 14) {
                        FinCard(padding: 16) {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(viewModel.userProfile.name)
                                    .font(.system(size: 20, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indNavyHeader)
                                if !viewModel.userProfile.email.isEmpty {
                                    Text(viewModel.userProfile.email)
                                        .font(.system(size: 13))
                                        .foregroundColor(FinMoneyTheme.indTextSecondary)
                                }
                                Text(viewModel.userProfile.isOtpVerified ? "Mobile Verified" : "Mobile Not Verified")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundColor(viewModel.userProfile.isOtpVerified ? FinMoneyTheme.indGreenDark : FinMoneyTheme.indAmber)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }

                        FinCard(padding: 16) {
                            VStack(alignment: .leading, spacing: 12) {
                                Text("Mobile Verification")
                                    .font(.system(size: 15, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indNavyHeader)

                                if !viewModel.isOtpSent {
                                    TextField("10-digit mobile number", text: $phoneInput)
                                        .padding(12)
                                        .background(FinMoneyTheme.indCardSecondary)
                                        .clipShape(RoundedRectangle(cornerRadius: 12))
                                        #if os(iOS)
                                        .keyboardType(.phonePad)
                                        .textContentType(.telephoneNumber)
                                        #endif

                                    FinPrimaryButton(title: viewModel.isSendingOtp ? "Sending OTP..." : "Get OTP") {
                                        Task { await viewModel.requestPhoneOtp(phoneInput: phoneInput) }
                                    }
                                    .disabled(viewModel.isSendingOtp)
                                } else {
                                    HStack {
                                        Text("OTP sent to +91 \(String(phoneInput.filter(\.isNumber).suffix(10)))")
                                            .font(.system(size: 13, weight: .semibold))
                                            .foregroundColor(FinMoneyTheme.indNavyHeader)
                                        Spacer()
                                        Button("Edit") {
                                            viewModel.resetOtpFlow()
                                        }
                                        .font(.system(size: 12, weight: .bold))
                                        .foregroundColor(FinMoneyTheme.indBlue)
                                    }

                                    FinOtpCodeField(
                                        code: $viewModel.otpCodeInput,
                                        enabled: !viewModel.isVerifyingOtp
                                    ) { completedCode in
                                        Task { await viewModel.verifyOtpCode(completedCode, phoneInput: phoneInput) }
                                    }
                                    .frame(maxWidth: .infinity, alignment: .center)

                                    FinPrimaryButton(title: viewModel.isVerifyingOtp ? "Verifying..." : "Verify OTP") {
                                        Task { await viewModel.verifyOtpCode(phoneInput: phoneInput) }
                                    }
                                    .disabled(viewModel.isVerifyingOtp)
                                }

                                if let status = viewModel.otpStatusMessage {
                                    Text(status)
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundColor(FinMoneyTheme.indGreenDark)
                                }

                                if let err = viewModel.otpErrorMessage {
                                    Text(err)
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundColor(FinMoneyTheme.indRed)
                                }

                                Text("Verify your mobile number via SMS OTP to unlock mutual Lent & Borrow approvals.")
                                    .font(.system(size: 12))
                                    .foregroundColor(FinMoneyTheme.indTextMuted)
                            }
                        }

                        FinCard(padding: 16) {
                            VStack(alignment: .leading, spacing: 12) {
                                Text("Privacy, Legal & Support")
                                    .font(.system(size: 15, weight: .bold))
                                    .foregroundColor(FinMoneyTheme.indNavyHeader)

                                if let privacyUrl = viewModel.legalURL(path: viewModel.sharedContract?.compliance?.privacyPath ?? "/legal/privacy") {
                                    Link("Privacy Policy", destination: privacyUrl)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(FinMoneyTheme.indBlue)
                                }
                                if let termsUrl = viewModel.legalURL(path: viewModel.sharedContract?.compliance?.termsPath ?? "/legal/terms") {
                                    Link("Terms of Service", destination: termsUrl)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(FinMoneyTheme.indBlue)
                                }
                                if let supportUrl = viewModel.legalURL(path: viewModel.sharedContract?.compliance?.supportPath ?? "/legal/support") {
                                    Link("Support & Account Deletion Info", destination: supportUrl)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(FinMoneyTheme.indBlue)
                                } else if let mailtoUrl = URL(string: "mailto:\(viewModel.supportEmail)") {
                                    Link("Contact Support (\(viewModel.supportEmail))", destination: mailtoUrl)
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundColor(FinMoneyTheme.indBlue)
                                }

                                Text(viewModel.financialDisclosureText)
                                    .font(.system(size: 11.5))
                                    .foregroundColor(FinMoneyTheme.indTextMuted)

                                Divider()

                                Button(role: .destructive) {
                                    showDeleteAccountAlert = true
                                } label: {
                                    HStack(spacing: 8) {
                                        Image(systemName: "trash")
                                        Text("Delete Account & Cloud Data")
                                            .fontWeight(.bold)
                                    }
                                    .font(.system(size: 14))
                                    .foregroundColor(FinMoneyTheme.indRed)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                }
                            }
                        }

                        FinCard(padding: 16) {
                            HStack(spacing: 12) {
                                FinIconBadge(
                                    systemImage: "star.fill",
                                    foreground: FinMoneyTheme.indAmber,
                                    background: FinMoneyTheme.indAmberLight,
                                    size: 40,
                                    cornerRadius: 10
                                )
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("Rate FinMoney")
                                        .font(.system(size: 15, weight: .bold))
                                        .foregroundColor(FinMoneyTheme.indTextPrimary)
                                    Text("Share feedback to help us improve")
                                        .font(.system(size: 12))
                                        .foregroundColor(FinMoneyTheme.indTextSecondary)
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .foregroundColor(FinMoneyTheme.indTextMuted)
                            }
                        }
                    }
                    .padding(16)
                }
            }
            .background(FinMoneyTheme.indBackground)
        }
        .onAppear {
            phoneInput = viewModel.userProfile.phoneNumber
        }
        .alert("Delete Account & Data?", isPresented: $showDeleteAccountAlert) {
            Button("Delete Permanently", role: .destructive) {
                Task { await viewModel.deleteAccount() }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This permanently removes your profile, synced ledgers, and expenses. This action cannot be undone.")
        }
    }
}
