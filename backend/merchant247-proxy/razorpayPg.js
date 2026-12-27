import crypto from "node:crypto";

export const RAZORPAY_API_BASE_URL = "https://api.razorpay.com/v1";

export function isNonPlaceholderCredential(value) {
  const trimmed = String(value || "").trim();
  if (!trimmed) return false;
  const lower = trimmed.toLowerCase();
  return (
    !lower.startsWith("replace_") &&
    !lower.startsWith("your_") &&
    !lower.startsWith("default_") &&
    !lower.startsWith("placeholder") &&
    lower !== "null" &&
    lower !== "changeme"
  );
}

/**
 * Constant-time hex HMAC-SHA256 verification helper.
 */
function timingSafeHexEqual(expectedHex, actualHex) {
  const expected = String(expectedHex || "").trim().toLowerCase();
  const actual = String(actualHex || "").trim().toLowerCase();
  if (!expected || !actual) return false;
  const expectedBuf = Buffer.from(expected, "utf8");
  const actualBuf = Buffer.from(actual, "utf8");
  if (expectedBuf.length !== actualBuf.length) return false;
  return crypto.timingSafeEqual(expectedBuf, actualBuf);
}

/**
 * Verifies Razorpay Checkout signature:
 * HMAC_SHA256(keySecret, `${orderId}|${paymentId}`) encoded as lowercase hex.
 */
export function verifyRazorpayPaymentSignature({
  orderId,
  paymentId,
  signature,
  keySecret
}) {
  const cleanOrderId = String(orderId || "").trim();
  const cleanPaymentId = String(paymentId || "").trim();
  const cleanSig = String(signature || "").trim();
  const cleanSecret = String(keySecret || "").trim();
  if (!cleanOrderId || !cleanPaymentId || !cleanSig || !cleanSecret) {
    return false;
  }
  const expected = crypto
    .createHmac("sha256", cleanSecret)
    .update(`${cleanOrderId}|${cleanPaymentId}`, "utf8")
    .digest("hex");
  return timingSafeHexEqual(expected, cleanSig);
}

/**
 * Verifies Razorpay Webhook HMAC-SHA256 signature against exact raw request body.
 */
export function verifyRazorpayWebhookSignature({
  rawBody,
  signature,
  webhookSecret
}) {
  const cleanSecret = String(webhookSecret || "").trim();
  const cleanSig = String(signature || "").trim();
  if (!cleanSecret || !cleanSig || typeof rawBody !== "string") {
    return false;
  }
  const expected = crypto
    .createHmac("sha256", cleanSecret)
    .update(rawBody, "utf8")
    .digest("hex");
  return timingSafeHexEqual(expected, cleanSig);
}

/**
 * Server-to-Server Razorpay Orders & Payments API client.
 * Keeps RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET strictly server-side.
 */
export function createRazorpayClient({
  keyId = "",
  keySecret = "",
  webhookSecret = "",
  fetchImpl = fetch
} = {}) {
  const cleanKeyId = String(keyId || "").trim();
  const cleanKeySecret = String(keySecret || "").trim();
  const cleanWebhookSecret = String(webhookSecret || "").trim();

  function isConfigured() {
    return isNonPlaceholderCredential(cleanKeyId) && isNonPlaceholderCredential(cleanKeySecret);
  }

  function isWebhookConfigured() {
    return isNonPlaceholderCredential(cleanWebhookSecret);
  }

  function authHeaders() {
    const basic = Buffer.from(`${cleanKeyId}:${cleanKeySecret}`, "utf8").toString("base64");
    return {
      Accept: "application/json",
      "Content-Type": "application/json",
      Authorization: `Basic ${basic}`
    };
  }

  async function parseJsonResponse(resp, fallbackMsg) {
    const rawText = await resp.text();
    let json = null;
    try {
      json = JSON.parse(rawText);
    } catch {
      json = null;
    }
    if (!resp.ok) {
      const msg =
        json?.error?.description ||
        json?.message ||
        `${fallbackMsg} (HTTP ${resp.status})`;
      const err = new Error(msg);
      err.statusCode = resp.status;
      err.gatewayBody = json;
      throw err;
    }
    return json || {};
  }

  async function createOrder({ receipt, amount, notes = {} }) {
    if (!isConfigured()) {
      const err = new Error("Razorpay credentials are not configured on proxy.");
      err.statusCode = 503;
      throw err;
    }

    const amountPaise = Math.round(Number(amount) * 100);
    if (!Number.isFinite(amountPaise) || amountPaise < 100) {
      const err = new Error("Razorpay order amount must be at least ₹1.00.");
      err.statusCode = 422;
      throw err;
    }

    const payload = {
      amount: amountPaise,
      currency: "INR",
      receipt: String(receipt || "").slice(0, 40),
      notes
    };

    const resp = await fetchImpl(`${RAZORPAY_API_BASE_URL}/orders`, {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify(payload)
    });
    const orderJson = await parseJsonResponse(resp, "Razorpay create order failed");
    const razorpayOrderId = String(orderJson.id || "").trim();
    if (!razorpayOrderId) {
      const err = new Error("Razorpay did not return an order id.");
      err.statusCode = 502;
      throw err;
    }

    return {
      razorpay_order_id: razorpayOrderId,
      key_id: cleanKeyId,
      amount_paise: Number(orderJson.amount || amountPaise),
      currency: String(orderJson.currency || "INR"),
      status: String(orderJson.status || "created").toUpperCase()
    };
  }

  async function fetchOrderAndPayments(razorpayOrderId) {
    if (!isConfigured()) {
      const err = new Error("Razorpay credentials are not configured on proxy.");
      err.statusCode = 503;
      throw err;
    }

    const orderResp = await fetchImpl(
      `${RAZORPAY_API_BASE_URL}/orders/${encodeURIComponent(razorpayOrderId)}`,
      { method: "GET", headers: authHeaders() }
    );
    const orderJson = await parseJsonResponse(orderResp, "Razorpay fetch order status failed");

    let paymentsList = [];
    try {
      const payResp = await fetchImpl(
        `${RAZORPAY_API_BASE_URL}/orders/${encodeURIComponent(razorpayOrderId)}/payments`,
        { method: "GET", headers: authHeaders() }
      );
      if (payResp.ok) {
        const parsed = await payResp.json();
        if (Array.isArray(parsed?.items)) {
          paymentsList = parsed.items;
        }
      }
    } catch {
      paymentsList = [];
    }

    const capturedPayment =
      paymentsList.find((p) => String(p?.status || "").toLowerCase() === "captured") ||
      paymentsList.find((p) => String(p?.status || "").toLowerCase() === "authorized") ||
      paymentsList[0] ||
      null;

    const orderStatus = String(orderJson.status || "created").toUpperCase();
    const paymentStatus = String(capturedPayment?.status || "").toUpperCase();
    const isPaid = orderStatus === "PAID" || paymentStatus === "CAPTURED";
    const acquirerData = capturedPayment?.acquirer_data || {};
    const utr = String(
      acquirerData.rrn || acquirerData.upi_transaction_id || acquirerData.bank_transaction_id || ""
    ).trim();

    return {
      razorpay_order_id: String(orderJson.id || razorpayOrderId),
      order_status: isPaid ? "PAID" : orderStatus,
      amount_paise: Number(orderJson.amount || 0),
      is_paid: isPaid,
      payment_id: capturedPayment?.id ? String(capturedPayment.id) : "",
      payment_status: paymentStatus,
      utr,
      error_description: capturedPayment?.error_description
        ? String(capturedPayment.error_description)
        : ""
    };
  }

  return {
    isConfigured,
    isWebhookConfigured,
    keyId: cleanKeyId,
    createOrder,
    fetchOrderAndPayments,
    verifyPaymentSignature({ orderId, paymentId, signature }) {
      return verifyRazorpayPaymentSignature({
        orderId,
        paymentId,
        signature,
        keySecret: cleanKeySecret
      });
    },
    verifyWebhookSignature(rawBody, signature) {
      return verifyRazorpayWebhookSignature({
        rawBody,
        signature,
        webhookSecret: cleanWebhookSecret
      });
    }
  };
}
