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
    val currency: String = "INR"
) {
    val isRazorpayBacked: Boolean
        get() = gatewayProvider.equals("razorpay", ignoreCase = true) &&
            razorpayOrderId.isNotBlank() &&
            razorpayKeyId.isNotBlank()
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
