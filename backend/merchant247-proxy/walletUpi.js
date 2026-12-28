import { createRazorpayClient, isNonPlaceholderCredential } from "./razorpayPg.js";

export function isSafeHttpsUrl(rawUrl) {
  try {
    const parsed = new URL(rawUrl);
    const host = (parsed.hostname || "").toLowerCase();
    return (
      parsed.protocol === "https:" &&
      host.length > 0 &&
      host !== "localhost" &&
      host !== "127.0.0.1" &&
      host !== "169.254.169.254" &&
      !host.startsWith("10.") &&
      !host.startsWith("192.168.")
    );
  } catch {
    return false;
  }
}

const PAYMENT_METHOD_RATES = {
  UPI: { ratePercent: 0.0, gstPercent: 0.0 },
  DEBIT_CARD: { ratePercent: 0.9, gstPercent: 18.0 },
  CREDIT_CARD: { ratePercent: 2.0, gstPercent: 18.0 },
  NETBANKING: { ratePercent: 1.5, gstPercent: 18.0 }
};

export function round2(value) {
  const num = Number(value);
  if (!Number.isFinite(num)) return 0;
  return Math.round(num * 100) / 100;
}

export function calculateConvenienceFee(baseAmount, rawPaymentMethod = "UPI") {
  const cleanBase = round2(Math.max(0, Number(baseAmount) || 0));
  const cleanMethod = String(rawPaymentMethod || "UPI").trim().toUpperCase();
  const method = Object.prototype.hasOwnProperty.call(PAYMENT_METHOD_RATES, cleanMethod)
    ? cleanMethod
    : "UPI";
  const cfg = PAYMENT_METHOD_RATES[method];
  if (cfg.ratePercent <= 0 || cleanBase <= 0) {
    return {
      payment_method: method,
      base_amount: cleanBase,
      convenience_fee: 0,
      fee_gst: 0,
      total_fee: 0,
      total_payable_amount: cleanBase,
      is_free: true
    };
  }
  const convenienceFee = round2(cleanBase * (cfg.ratePercent / 100));
  const feeGst = round2(convenienceFee * (cfg.gstPercent / 100));
  const totalFee = round2(convenienceFee + feeGst);
  const totalPayable = round2(cleanBase + totalFee);
  return {
    payment_method: method,
    base_amount: cleanBase,
    convenience_fee: convenienceFee,
    fee_gst: feeGst,
    total_fee: totalFee,
    total_payable_amount: totalPayable,
    is_free: totalFee <= 0
  };
}

/**
 * Pure route handlers for Razorpay Standard Checkout wallet funding initiation,
 * server-side HMAC-SHA256 signature verification, authoritative order status polling,
 * and webhook processing. Zero external dependencies for direct Node unit testing.
 * Personal direct-UPI VPA and Cashfree flows have been removed.
 */
export function createWalletUpiHandlers({
  payeeName = "FinMoney Pay",
  walletLoadWebhookUrl = "",
  walletLoadToken = "",
  razorpayKeyId = "",
  razorpayKeySecret = "",
  razorpayWebhookSecret = "",
  fetchImpl = fetch,
  fetchUpstreamWalletBalance
} = {}) {
  const cleanPayeeName = String(payeeName || "FinMoney Pay").trim() || "FinMoney Pay";
  const cleanWebhookUrl = String(walletLoadWebhookUrl || "").trim();
  const cleanWebhookToken = String(walletLoadToken || "").trim();

  const razorpay = createRazorpayClient({
    keyId: razorpayKeyId,
    keySecret: razorpayKeySecret,
    webhookSecret: razorpayWebhookSecret,
    fetchImpl
  });

  const ordersByTxnRef = new Map();
  const razorpayOrderIdToTxnRef = new Map();

  async function forwardWalletLoadWebhookIdempotent(order, callerUid, appPackage = "") {
    if (!order || order.webhook_forwarded) {
      return Boolean(order?.webhook_forwarded);
    }
    if (!cleanWebhookUrl || !isSafeHttpsUrl(cleanWebhookUrl)) {
      return false;
    }
    try {
      const headers = { Accept: "application/json", "Content-Type": "application/json" };
      if (isNonPlaceholderCredential(cleanWebhookToken)) {
        headers.Authorization = `Bearer ${cleanWebhookToken}`;
      }
      const hookResp = await fetchImpl(cleanWebhookUrl, {
        method: "POST",
        headers,
        body: JSON.stringify({
          event: "razorpay.wallet.topup",
          gateway_provider: "razorpay",
          order_id: order.order_id,
          razorpay_order_id: order.razorpay_order_id || "",
          razorpay_payment_id: order.razorpay_payment_id || "",
          txn_ref: order.txn_ref,
          upi_txn_id: order.utr || order.razorpay_payment_id || "",
          utr: order.utr || "",
          approval_ref: order.utr || order.razorpay_payment_id || "",
          response_code: "00",
          amount: order.amount,
          payment_method: order.payment_method || "UPI",
          convenience_fee: order.convenience_fee || 0,
          fee_gst: order.fee_gst || 0,
          total_fee: order.total_fee || 0,
          total_payable_amount: order.total_payable_amount || order.amount,
          app_package: appPackage,
          uid: callerUid || order.uid
        })
      });
      if (hookResp.ok) {
        order.webhook_forwarded = true;
      }
      return Boolean(hookResp.ok);
    } catch (err) {
      console.error("[Wallet Load Webhook Error]", err?.message || err);
      return false;
    }
  }

  async function checkMerchant247Wallet(requiredAmount) {
    let walletCheck = { ok: false, availableBalance: null, wallet: null };
    if (typeof fetchUpstreamWalletBalance === "function") {
      try {
        walletCheck = await fetchUpstreamWalletBalance();
      } catch {
        walletCheck = { ok: false, availableBalance: null, wallet: null };
      }
    }
    const walletFunded =
      walletCheck.ok &&
      walletCheck.availableBalance !== null &&
      walletCheck.availableBalance + 0.001 >= requiredAmount &&
      requiredAmount > 0;
    return { walletCheck, walletFunded };
  }

  async function initiateHandler(req, res) {
    const rawAmount = Number(req.body?.amount);
    if (!Number.isFinite(rawAmount) || rawAmount < 1 || rawAmount > 1000000) {
      return res.status(422).json({
        status_code: 422,
        status: false,
        message: "Amount must be between ₹1 and ₹10,00,000.",
        data: null
      });
    }

    if (!razorpay.isConfigured()) {
      return res.status(503).json({
        status_code: 503,
        status: false,
        message: "Razorpay payment gateway is not configured on the backend proxy yet.",
        data: null
      });
    }

    const amount = round2(rawAmount);
    const txnRef = `FMRZP${Date.now()}${Math.floor(1000 + Math.random() * 9000)}`;
    const serviceLabel = String(req.body?.service_type || "wallet_topup").slice(0, 48);
    const note = String(req.body?.note || "FinMoney Wallet Top-Up").trim().slice(0, 80);
    const fee = calculateConvenienceFee(amount, req.body?.payment_method);
    if (
      fee.payment_method === "CREDIT_CARD" &&
      /credit\s*card|cc\s*bill/i.test(`${serviceLabel} ${note} ${req.body?.category_hint || ""}`)
    ) {
      return res.status(422).json({
        status_code: 422,
        status: false,
        message: "Credit Card bill payments cannot be paid using another Credit Card. Choose UPI (FREE) or Debit Card.",
        data: null
      });
    }
    const ownerUid = req.authContext?.uid || "shared_secret_client";

    try {
      const rzpOrder = await razorpay.createOrder({
        receipt: txnRef,
        amount: fee.total_payable_amount,
        notes: {
          txn_ref: txnRef,
          service_type: serviceLabel,
          payment_method: fee.payment_method,
          wallet_credit_amount: String(amount),
          total_fee: String(fee.total_fee),
          uid: ownerUid
        }
      });

      const orderRecord = {
        order_id: txnRef,
        txn_ref: txnRef,
        razorpay_order_id: rzpOrder.razorpay_order_id,
        razorpay_key_id: rzpOrder.key_id,
        amount_paise: rzpOrder.amount_paise,
        currency: rzpOrder.currency,
        gateway_provider: "razorpay",
        order_status: rzpOrder.status,
        uid: ownerUid,
        payee_name: cleanPayeeName,
        amount,
        payment_method: fee.payment_method,
        convenience_fee: fee.convenience_fee,
        fee_gst: fee.fee_gst,
        total_fee: fee.total_fee,
        total_payable_amount: fee.total_payable_amount,
        service_type: serviceLabel,
        note,
        status: rzpOrder.status,
        gateway_paid: false,
        webhook_forwarded: false,
        razorpay_payment_id: "",
        utr: "",
        created_at: new Date().toISOString()
      };
      ordersByTxnRef.set(orderRecord.order_id, orderRecord);
      razorpayOrderIdToTxnRef.set(orderRecord.razorpay_order_id, orderRecord.order_id);

      return res.status(200).json({
        status_code: 200,
        status: true,
        message: "Razorpay payment order initiated.",
        data: orderRecord
      });
    } catch (err) {
      const code = Number(err.statusCode || 502);
      return res.status(code >= 400 && code < 600 ? code : 502).json({
        status_code: code >= 400 && code < 600 ? code : 502,
        status: false,
        message: err?.message || "Could not create Razorpay payment order.",
        data: null
      });
    }
  }

  async function resolveRazorpayOrderStatus(
    orderId,
    existing,
    callerUid,
    appPackage = "",
    paymentId = "",
    signature = ""
  ) {
    const rzpOrderId = String(existing?.razorpay_order_id || (orderId.startsWith("order_") ? orderId : "")).trim();
    if (!rzpOrderId) {
      return {
        httpCode: 404,
        body: {
          status_code: 404,
          status: false,
          message: "Razorpay order mapping not found.",
          data: null
        }
      };
    }

    if (existing?.gateway_paid) {
      await forwardWalletLoadWebhookIdempotent(existing, callerUid, appPackage);
      const { walletCheck, walletFunded } = await checkMerchant247Wallet(existing.amount);
      return {
        httpCode: 200,
        body: {
          status_code: 200,
          status: true,
          message: walletFunded
            ? "Razorpay payment verified and wallet balance confirmed."
            : "Razorpay payment verified. Checking Merchant247 wallet settlement.",
          data: {
            gateway_provider: "razorpay",
            order_id: existing.order_id,
            txn_ref: existing.txn_ref,
            razorpay_order_id: existing.razorpay_order_id,
            razorpay_payment_id: existing.razorpay_payment_id || paymentId,
            upi_txn_id: existing.utr || existing.razorpay_payment_id || paymentId,
            utr: existing.utr || "",
            approval_ref: existing.utr || existing.razorpay_payment_id || paymentId,
            order_status: "PAID",
            amount: existing.amount,
            payment_method: existing.payment_method || "UPI",
            convenience_fee: existing.convenience_fee || 0,
            fee_gst: existing.fee_gst || 0,
            total_fee: existing.total_fee || 0,
            total_payable_amount: existing.total_payable_amount || existing.amount,
            payment_verified: true,
            gateway_paid: true,
            webhook_forwarded: existing.webhook_forwarded,
            wallet_funded: walletFunded,
            available_balance: walletCheck.availableBalance,
            wallet: walletCheck.wallet
          }
        }
      };
    }

    const signatureValid =
      Boolean(paymentId && signature) &&
      razorpay.verifyPaymentSignature({
        orderId: rzpOrderId,
        paymentId,
        signature
      });

    if (paymentId && signature && !signatureValid) {
      return {
        httpCode: 400,
        body: {
          status_code: 400,
          status: false,
          message: "Invalid Razorpay payment signature.",
          data: { txn_ref: orderId, payment_verified: false, wallet_funded: false }
        }
      };
    }

    let rzpState = null;
    if (!signatureValid) {
      rzpState = await razorpay.fetchOrderAndPayments(rzpOrderId);
    } else {
      try {
        rzpState = await razorpay.fetchOrderAndPayments(rzpOrderId);
      } catch {
        rzpState = {
          razorpay_order_id: rzpOrderId,
          order_status: "PAID",
          amount_paise: existing?.amount_paise || 0,
          is_paid: true,
          payment_id: paymentId,
          payment_status: "CAPTURED",
          utr: ""
        };
      }
    }

    const isPaid = signatureValid || rzpState.is_paid;
    const effectiveAmount = existing?.amount ?? (rzpState.amount_paise > 0 ? rzpState.amount_paise / 100 : 0);
    const effectivePaymentId = rzpState.payment_id || paymentId;

    if (existing) {
      existing.razorpay_payment_id = effectivePaymentId || existing.razorpay_payment_id;
      existing.utr = rzpState.utr || existing.utr;
      existing.order_status = isPaid ? "PAID" : rzpState.order_status;
      existing.status = isPaid ? "PAID" : rzpState.order_status;
      if (isPaid) {
        existing.gateway_paid = true;
        existing.upi_txn_id = existing.utr || effectivePaymentId;
        existing.approval_ref = existing.utr || effectivePaymentId;
      }
    }

    const webhookForwarded = isPaid && existing
      ? await forwardWalletLoadWebhookIdempotent(existing, callerUid, appPackage)
      : false;
    const { walletCheck, walletFunded } = isPaid
      ? await checkMerchant247Wallet(effectiveAmount)
      : { walletCheck: { ok: false, availableBalance: null, wallet: null }, walletFunded: false };

    return {
      httpCode: 200,
      body: {
        status_code: 200,
        status: true,
        message: isPaid
          ? walletFunded
            ? "Razorpay payment verified and wallet balance confirmed."
            : "Razorpay payment verified. Awaiting Merchant247 wallet settlement."
          : `Razorpay order status: ${rzpState.order_status}.`,
        data: {
          gateway_provider: "razorpay",
          order_id: existing?.order_id || orderId,
          txn_ref: existing?.txn_ref || orderId,
          razorpay_order_id: rzpOrderId,
          razorpay_payment_id: effectivePaymentId,
          upi_txn_id: rzpState.utr || effectivePaymentId,
          utr: rzpState.utr || "",
          approval_ref: rzpState.utr || effectivePaymentId,
          order_status: isPaid ? "PAID" : rzpState.order_status,
          amount: effectiveAmount,
          payment_method: existing?.payment_method || "UPI",
          convenience_fee: existing?.convenience_fee || 0,
          fee_gst: existing?.fee_gst || 0,
          total_fee: existing?.total_fee || 0,
          total_payable_amount: existing?.total_payable_amount || effectiveAmount,
          payment_verified: isPaid,
          gateway_paid: isPaid,
          webhook_forwarded: webhookForwarded,
          wallet_funded: isPaid && walletFunded,
          available_balance: walletCheck.availableBalance,
          wallet: walletCheck.wallet
        }
      }
    };
  }

  async function confirmHandler(req, res) {
    const txnRef = String(req.body?.txn_ref || req.body?.order_id || "").trim();
    const appPackage = String(req.body?.app_package || "").trim().slice(0, 120);
    const reqAmount = Number(req.body?.amount);

    if (!txnRef || txnRef.length > 64) {
      return res.status(422).json({
        status_code: 422,
        status: false,
        message: "Valid txn_ref is required.",
        data: null
      });
    }

    if (!razorpay.isConfigured()) {
      return res.status(503).json({
        status_code: 503,
        status: false,
        message: "Razorpay payment gateway is not configured on the backend proxy yet.",
        data: null
      });
    }

    const existing = ordersByTxnRef.get(txnRef) ||
      (req.body?.razorpay_order_id
        ? ordersByTxnRef.get(razorpayOrderIdToTxnRef.get(String(req.body.razorpay_order_id).trim()))
        : undefined);
    const callerUid = req.authContext?.uid || "shared_secret_client";
    if (existing && existing.uid !== callerUid) {
      return res.status(403).json({
        status_code: 403,
        status: false,
        message: "Order belongs to a different account.",
        data: null
      });
    }

    try {
      const paymentId = String(req.body?.razorpay_payment_id || req.body?.upi_txn_id || "").trim();
      const signature = String(req.body?.razorpay_signature || "").trim();
      const result = await resolveRazorpayOrderStatus(
        txnRef,
        existing || {
          order_id: txnRef,
          txn_ref: txnRef,
          razorpay_order_id: String(req.body?.razorpay_order_id || "").trim(),
          amount: Number.isFinite(reqAmount) ? reqAmount : 0,
          gateway_provider: "razorpay",
          uid: callerUid
        },
        callerUid,
        appPackage,
        paymentId,
        signature
      );
      return res.status(result.httpCode).json(result.body);
    } catch (err) {
      const code = Number(err.statusCode || 502);
      return res.status(code >= 400 && code < 600 ? code : 502).json({
        status_code: code >= 400 && code < 600 ? code : 502,
        status: false,
        message: err?.message || "Failed to verify Razorpay payment status.",
        data: null
      });
    }
  }

  async function statusHandler(req, res) {
    const orderId = String(req.params?.orderId || req.query?.order_id || "").trim();
    if (!orderId || orderId.length > 64) {
      return res.status(422).json({
        status_code: 422,
        status: false,
        message: "Valid orderId is required.",
        data: null
      });
    }

    if (!razorpay.isConfigured()) {
      return res.status(503).json({
        status_code: 503,
        status: false,
        message: "Razorpay payment gateway is not configured on the backend proxy yet.",
        data: null
      });
    }

    const mappedTxnRef = razorpayOrderIdToTxnRef.get(orderId);
    const existing = ordersByTxnRef.get(orderId) || (mappedTxnRef ? ordersByTxnRef.get(mappedTxnRef) : undefined);
    const callerUid = req.authContext?.uid || "shared_secret_client";
    if (existing && existing.uid !== callerUid) {
      return res.status(403).json({
        status_code: 403,
        status: false,
        message: "Order belongs to a different account.",
        data: null
      });
    }

    try {
      const result = await resolveRazorpayOrderStatus(orderId, existing, callerUid);
      return res.status(result.httpCode).json(result.body);
    } catch (err) {
      const code = Number(err.statusCode || 502);
      return res.status(code >= 400 && code < 600 ? code : 502).json({
        status_code: code >= 400 && code < 600 ? code : 502,
        status: false,
        message: err?.message || "Failed to fetch Razorpay order status.",
        data: null
      });
    }
  }

  async function razorpayWebhookHandler(req, res) {
    if (!razorpay.isWebhookConfigured()) {
      return res.status(503).json({ status: false, message: "Razorpay webhook secret not configured." });
    }
    const signature = typeof req.get === "function" ? req.get("x-razorpay-signature") : "";
    const rawBody = typeof req.rawBody === "string" ? req.rawBody : JSON.stringify(req.body || {});

    if (!razorpay.verifyWebhookSignature(rawBody, signature)) {
      return res.status(401).json({ status: false, message: "Invalid Razorpay webhook signature." });
    }

    const payload = req.body || {};
    const eventType = String(payload.event || "").toLowerCase();
    const paymentEntity = payload.payload?.payment?.entity || {};
    const orderEntity = payload.payload?.order?.entity || {};
    const rzpOrderId = String(paymentEntity.order_id || orderEntity.id || "").trim();
    const mappedTxnRef = rzpOrderId ? razorpayOrderIdToTxnRef.get(rzpOrderId) : null;
    const existing = mappedTxnRef ? ordersByTxnRef.get(mappedTxnRef) : undefined;

    if (existing) {
      const paymentId = String(paymentEntity.id || "").trim();
      const acquirerData = paymentEntity.acquirer_data || {};
      const utr = String(
        acquirerData.rrn || acquirerData.upi_transaction_id || acquirerData.bank_transaction_id || ""
      ).trim();

      if (paymentId) existing.razorpay_payment_id = paymentId;
      if (utr) existing.utr = utr;

      if (eventType === "payment.captured" || eventType === "order.paid") {
        existing.gateway_paid = true;
        existing.order_status = "PAID";
        existing.status = "PAID";
        existing.upi_txn_id = utr || paymentId;
        existing.approval_ref = utr || paymentId;
        await forwardWalletLoadWebhookIdempotent(existing, existing.uid);
      } else if (eventType === "payment.failed") {
        existing.order_status = "FAILED";
        existing.status = "FAILED";
      }
    }

    return res.status(200).json({ received: true });
  }

  return {
    initiateHandler,
    confirmHandler,
    statusHandler,
    razorpayWebhookHandler
  };
}
