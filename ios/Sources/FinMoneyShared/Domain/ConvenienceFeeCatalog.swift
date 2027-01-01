import Foundation

/// Live fee rate entry matching `convenienceFeeRates` in `/config/contract`.
public struct RemoteConvenienceFeeRate: Codable, Equatable {
    public let ratePercent: Double
    public let gstPercent: Double
    public let isFree: Bool

    public init(ratePercent: Double, gstPercent: Double, isFree: Bool) {
        self.ratePercent = ratePercent
        self.gstPercent = gstPercent
        self.isFree = isFree
    }
}

/// Compliance and legal metadata served from `/config/contract`.
public struct RemoteComplianceInfo: Codable, Equatable {
    public let supportEmail: String?
    public let privacyPath: String?
    public let termsPath: String?
    public let supportPath: String?
    public let supportsInAppAccountDeletion: Bool?
    public let financialPartnerDisclosure: String?

    public init(
        supportEmail: String? = nil,
        privacyPath: String? = nil,
        termsPath: String? = nil,
        supportPath: String? = nil,
        supportsInAppAccountDeletion: Bool? = nil,
        financialPartnerDisclosure: String? = nil
    ) {
        self.supportEmail = supportEmail
        self.privacyPath = privacyPath
        self.termsPath = termsPath
        self.supportPath = supportPath
        self.supportsInAppAccountDeletion = supportsInAppAccountDeletion
        self.financialPartnerDisclosure = financialPartnerDisclosure
    }
}

/// Shared contract payload served by `backend/merchant247-proxy` at `GET /config/contract`.
public struct FinMoneySharedContract: Codable, Equatable {
    public let schemaVersion: String
    public let appName: String
    public let convenienceFeeRates: [String: RemoteConvenienceFeeRate]?
    public let compliance: RemoteComplianceInfo?
}

/// Exact Swift parity port of Android `ConvenienceFeeCatalog.kt` and backend `walletUpi.js`.
/// Optionally hydrates rates dynamically from `GET /config/contract` while falling back to synced defaults offline.
public enum CheckoutPaymentMethod: String, Codable, CaseIterable, Identifiable {
    case upi = "UPI"
    case debitCard = "DEBIT_CARD"
    case creditCard = "CREDIT_CARD"
    case netBanking = "NETBANKING"

    public var id: String { rawValue }

    public var displayName: String {
        switch self {
        case .upi: return "UPI (GPay, PhonePe, Paytm)"
        case .debitCard: return "Debit Card"
        case .creditCard: return "Credit Card"
        case .netBanking: return "NetBanking / Wallets"
        }
    }

    public var ratePercent: Double {
        switch self {
        case .upi: return 0.0
        case .debitCard: return 0.90
        case .creditCard: return 2.00
        case .netBanking: return 1.50
        }
    }

    public var gstPercent: Double {
        switch self {
        case .upi: return 0.0
        case .debitCard, .creditCard, .netBanking: return 18.0
        }
    }

    public var isFree: Bool { self == .upi }

    public static func fromApiCode(_ code: String?) -> CheckoutPaymentMethod {
        let clean = (code ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return Self.allCases.first { $0.rawValue == clean } ?? .upi
    }
}

public struct ConvenienceFeeBreakdown: Equatable {
    public let paymentMethod: CheckoutPaymentMethod
    public let baseAmount: Double
    public let baseFee: Double
    public let gstAmount: Double
    public let totalFee: Double
    public let totalPayable: Double

    public var isFree: Bool { totalFee <= 0.0 }
}

public enum ConvenienceFeeCatalog {
    public static func round2(_ value: Double) -> Double {
        guard value.isFinite else { return 0.0 }
        return (value * 100.0).rounded() / 100.0
    }

    public static func calculate(
        baseAmount: Double,
        method: CheckoutPaymentMethod,
        remoteRates: [String: RemoteConvenienceFeeRate]? = nil
    ) -> ConvenienceFeeBreakdown {
        let cleanBase = round2(max(0.0, baseAmount))
        let remote = remoteRates?[method.rawValue]
        let effectiveRate = remote?.ratePercent ?? method.ratePercent
        let effectiveGst = remote?.gstPercent ?? method.gstPercent
        let effectiveFree = remote?.isFree ?? method.isFree

        if effectiveFree || effectiveRate <= 0.0 || cleanBase <= 0.0 {
            return ConvenienceFeeBreakdown(
                paymentMethod: method,
                baseAmount: cleanBase,
                baseFee: 0.0,
                gstAmount: 0.0,
                totalFee: 0.0,
                totalPayable: cleanBase
            )
        }
        let baseFee = round2(cleanBase * (effectiveRate / 100.0))
        let gst = round2(baseFee * (effectiveGst / 100.0))
        let totalFee = round2(baseFee + gst)
        return ConvenienceFeeBreakdown(
            paymentMethod: method,
            baseAmount: cleanBase,
            baseFee: baseFee,
            gstAmount: gst,
            totalFee: totalFee,
            totalPayable: round2(cleanBase + totalFee)
        )
    }

    /// NPCI / card network rule: paying a Credit Card bill using another Credit Card is blocked.
    public static func isMethodBlocked(method: CheckoutPaymentMethod, categoryHint: String, title: String) -> Bool {
        guard method == .creditCard else { return false }
        let hay = "\(categoryHint) \(title)".lowercased()
        return hay.contains("credit card") || hay.contains("cc bill")
    }
}
