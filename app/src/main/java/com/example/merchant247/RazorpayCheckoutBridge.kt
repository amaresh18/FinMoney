package com.example.merchant247

import android.app.Activity
import com.razorpay.Checkout
import com.razorpay.PaymentData
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

/**
 * Leak-safe bridge connecting the hosting Activity (PaymentResultWithDataListener)
 * to the active Merchant247ViewModel for Razorpay Standard Checkout.
 */
object RazorpayCheckoutBridge {

    interface ResultCallback {
        fun onSuccess(razorpayPaymentId: String, razorpayOrderId: String, razorpaySignature: String)
        fun onError(code: Int, description: String)
    }

    private var activityRef: WeakReference<Activity>? = null
    private var activeCallback: ResultCallback? = null

    fun attachActivity(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun detachActivity(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    fun openCheckout(
        order: UpiPaymentOrder,
        customerName: String,
        customerEmail: String,
        customerPhone: String,
        callback: ResultCallback
    ): Result<Unit> {
        val activity = activityRef?.get()
            ?: return Result.failure(IllegalStateException("Unable to open Razorpay checkout right now. Please try again."))

        if (order.razorpayKeyId.isBlank() || order.razorpayOrderId.isBlank()) {
            return Result.failure(IllegalStateException("Razorpay order details are incomplete."))
        }

        return try {
            activeCallback = callback
            val checkout = Checkout()
            checkout.setKeyID(order.razorpayKeyId)

            val amountPaise = if (order.amountPaise > 0) {
                order.amountPaise
            } else {
                Math.round(order.effectivePayableRupees * 100.0)
            }

            val hiddenMethods = when (order.paymentMethod) {
                CheckoutPaymentMethod.UPI -> listOf("card", "netbanking", "wallet", "emi", "paylater")
                CheckoutPaymentMethod.DEBIT_CARD,
                CheckoutPaymentMethod.CREDIT_CARD -> listOf("upi", "netbanking", "wallet", "emi", "paylater")
                CheckoutPaymentMethod.NETBANKING -> listOf("upi", "card", "emi", "paylater")
            }

            val options = JSONObject().apply {
                put("name", order.payeeName.ifBlank { "FinMoney Pay" })
                put("description", order.note.ifBlank { "Bill & Recharge Wallet Top-Up" }.take(120))
                put("currency", order.currency.ifBlank { "INR" })
                put("amount", amountPaise)
                put("order_id", order.razorpayOrderId)
                put("retry", JSONObject().apply {
                    put("enabled", true)
                    put("max_count", 2)
                })
                put(
                    "config",
                    JSONObject().apply {
                        put(
                            "display",
                            JSONObject().apply {
                                put(
                                    "hide",
                                    JSONArray().apply {
                                        hiddenMethods.forEach { methodName ->
                                            put(JSONObject().apply { put("method", methodName) })
                                        }
                                    }
                                )
                                put(
                                    "preferences",
                                    JSONObject().apply {
                                        put("show_default_blocks", true)
                                    }
                                )
                            }
                        )
                    }
                )
                val prefill = JSONObject()
                val digits = customerPhone.filter { it.isDigit() }.takeLast(10)
                if (digits.length == 10) prefill.put("contact", "+91$digits")
                if (customerEmail.contains("@")) prefill.put("email", customerEmail.trim())
                if (customerName.isNotBlank()) prefill.put("name", customerName.trim().take(80))
                if (prefill.length() > 0) put("prefill", prefill)
                put("notes", JSONObject().apply {
                    put("txn_ref", order.txnRef)
                    put("payment_method", order.paymentMethod.apiCode)
                    put("convenience_fee", order.totalFee)
                })
                put("theme", JSONObject().apply {
                    put("color", "#0D47A1")
                })
            }

            checkout.open(activity, options)
            Result.success(Unit)
        } catch (e: Exception) {
            activeCallback = null
            Result.failure(e)
        }
    }

    fun dispatchSuccess(paymentId: String?, paymentData: PaymentData?) {
        val cb = activeCallback
        activeCallback = null
        val rzpPaymentId = paymentData?.paymentId?.takeIf { it.isNotBlank() } ?: paymentId.orEmpty()
        val rzpOrderId = paymentData?.orderId.orEmpty()
        val rzpSignature = paymentData?.signature.orEmpty()
        cb?.onSuccess(rzpPaymentId, rzpOrderId, rzpSignature)
    }

    fun dispatchError(code: Int, description: String?) {
        val cb = activeCallback
        activeCallback = null
        val cleanMessage = description?.trim().takeIf { !it.isNullOrBlank() }
            ?: if (code == Checkout.PAYMENT_CANCELED) "Payment cancelled." else "Payment failed (code $code)."
        cb?.onError(code, cleanMessage)
    }

    fun clearCallback() {
        activeCallback = null
    }
}
