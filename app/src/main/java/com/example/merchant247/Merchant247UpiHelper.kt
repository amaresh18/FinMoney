package com.example.merchant247

/**
 * Payment order model for Razorpay Standard Checkout wallet top-ups.
 * All orders are created and verified exclusively on the backend proxy.
 */
data class UpiPaymentOrder(
    val txnRef: String,
    val payeeName: String = "FinMoney Pay",
    val amount: Double,
    val note: String,
    val createdOnServer: Boolean = true,
    val gatewayProvider: String = "razorpay",
    val razorpayOrderId: String = "",
    val razorpayKeyId: String = "",
    val amountPaise: Long = 0L,
    val currency: String = "INR",
    val paymentMethod: CheckoutPaymentMethod = CheckoutPaymentMethod.UPI,
    val convenienceFee: Double = 0.0,
    val feeGst: Double = 0.0,
    val totalFee: Double = 0.0,
    val totalPayableAmount: Double = amount
) {
    val isRazorpayBacked: Boolean
        get() = gatewayProvider.equals("razorpay", ignoreCase = true) &&
            razorpayOrderId.isNotBlank() &&
            razorpayKeyId.isNotBlank()

    val effectivePayableRupees: Double
        get() = when {
            totalPayableAmount > 0.0 -> totalPayableAmount
            amountPaise > 0L -> amountPaise / 100.0
            else -> amount
        }
}

sealed class UpiCallbackResult {
    data class Success(
        val txnRef: String,
        val upiTxnId: String,
        val approvalRef: String,
        val responseCode: String,
        val rawResponse: String
    ) : UpiCallbackResult()

    data class RazorpaySuccess(
        val txnRef: String,
        val razorpayOrderId: String,
        val razorpayPaymentId: String,
        val razorpaySignature: String
    ) : UpiCallbackResult()

    data class Failed(
        val message: String,
        val responseCode: String = "",
        val rawResponse: String = ""
    ) : UpiCallbackResult()

    data class Cancelled(
        val message: String = "Payment was cancelled."
    ) : UpiCallbackResult()
}
