package com.example.merchant247

import java.util.Locale
import kotlin.math.roundToLong

enum class CheckoutPaymentMethod(
    val apiCode: String,
    val displayName: String,
    val rateLabel: String,
    val subtitle: String,
    val ratePercent: Double,
    val gstPercent: Double,
    val isFree: Boolean
) {
    UPI(
        apiCode = "UPI",
        displayName = "UPI (GPay, PhonePe, Paytm)",
        rateLabel = "FREE • ₹0 fee",
        subtitle = "Zero convenience fee • Instant UPI authorization",
        ratePercent = 0.0,
        gstPercent = 0.0,
        isFree = true
    ),
    DEBIT_CARD(
        apiCode = "DEBIT_CARD",
        displayName = "Debit Card",
        rateLabel = "0.90% + GST",
        subtitle = "Visa / Mastercard Debit • Use UPI to pay ₹0 fee",
        ratePercent = 0.90,
        gstPercent = 18.0,
        isFree = false
    ),
    CREDIT_CARD(
        apiCode = "CREDIT_CARD",
        displayName = "Credit Card",
        rateLabel = "2.00% + GST",
        subtitle = "Visa / Mastercard / RuPay / Amex",
        ratePercent = 2.00,
        gstPercent = 18.0,
        isFree = false
    ),
    NETBANKING(
        apiCode = "NETBANKING",
        displayName = "NetBanking / Wallets",
        rateLabel = "1.50% + GST",
        subtitle = "50+ Indian banks & digital wallets",
        ratePercent = 1.50,
        gstPercent = 18.0,
        isFree = false
    );

    companion object {
        fun fromApiCode(code: String?): CheckoutPaymentMethod {
            val clean = code?.trim()?.uppercase(Locale.US).orEmpty()
            return entries.firstOrNull { it.apiCode == clean } ?: UPI
        }
    }
}

data class ConvenienceFeeBreakdown(
    val paymentMethod: CheckoutPaymentMethod,
    val baseAmount: Double,
    val baseFee: Double,
    val gstAmount: Double,
    val totalFee: Double,
    val totalPayable: Double
) {
    val isFree: Boolean get() = totalFee <= 0.0
}

object ConvenienceFeeCatalog {

    fun round2(value: Double): Double {
        if (value.isNaN() || value.isInfinite()) return 0.0
        return (value * 100.0).roundToLong() / 100.0
    }

    fun calculate(
        baseAmount: Double,
        method: CheckoutPaymentMethod
    ): ConvenienceFeeBreakdown {
        val cleanBase = round2(baseAmount.coerceAtLeast(0.0))
        if (method.isFree || method.ratePercent <= 0.0 || cleanBase <= 0.0) {
            return ConvenienceFeeBreakdown(
                paymentMethod = method,
                baseAmount = cleanBase,
                baseFee = 0.0,
                gstAmount = 0.0,
                totalFee = 0.0,
                totalPayable = cleanBase
            )
        }
        val baseFee = round2(cleanBase * (method.ratePercent / 100.0))
        val gst = round2(baseFee * (method.gstPercent / 100.0))
        val totalFee = round2(baseFee + gst)
        val totalPayable = round2(cleanBase + totalFee)
        return ConvenienceFeeBreakdown(
            paymentMethod = method,
            baseAmount = cleanBase,
            baseFee = baseFee,
            gstAmount = gst,
            totalFee = totalFee,
            totalPayable = totalPayable
        )
    }

    /**
     * NPCI / card network rule: paying a Credit Card bill using another Credit Card is not supported.
     */
    fun isMethodBlockedForPayment(
        method: CheckoutPaymentMethod,
        pending: PendingProviderPayment
    ): Boolean {
        if (method != CheckoutPaymentMethod.CREDIT_CARD) return false
        val hay = "${pending.categoryHint} ${pending.brandName} ${pending.displayTitle}".lowercase(Locale.US)
        return hay.contains("credit card") || hay.contains("cc bill")
    }
}
