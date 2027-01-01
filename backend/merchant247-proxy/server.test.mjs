import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import { createFirebaseTokenVerifier, createRequireClientAuth } from "./auth.js";
import { getAllowedProxyRoutes, getConvenienceFeeRates, getSharedContract } from "./contract.js";
import { createLegalHandlers } from "./legal.js";
import { calculateConvenienceFee, createWalletUpiHandlers } from "./walletUpi.js";

function toBase64Url(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(JSON.stringify(input), "utf8");
  return buf.toString("base64").replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function signRs256Jwt({ header, payload, privateKeyPem }) {
  const encodedHeader = toBase64Url(header);
  const encodedPayload = toBase64Url(payload);
  const signingInput = `${encodedHeader}.${encodedPayload}`;
  const sig = crypto.sign("RSA-SHA256", Buffer.from(signingInput, "utf8"), privateKeyPem);
  return `${signingInput}.${toBase64Url(sig)}`;
}

function createMockReqRes(authHeader) {
  const req = {
    get(name) {
      return name.toLowerCase() === "authorization" ? authHeader : "";
    }
  };
  const result = { nextCalled: false, statusCode: 200, body: null };
  const res = {
    status(code) {
      result.statusCode = code;
      return this;
    },
    json(payload) {
      result.body = payload;
      return this;
    }
  };
  const next = () => {
    result.nextCalled = true;
  };
  return { req, res, next, result };
}

const { privateKey: PRIV_KEY_1, publicKey: PUB_KEY_1 } = crypto.generateKeyPairSync("rsa", {
  modulusLength: 2048,
  publicKeyEncoding: { type: "spki", format: "pem" },
  privateKeyEncoding: { type: "pkcs8", format: "pem" }
});

const { privateKey: PRIV_KEY_2, publicKey: PUB_KEY_2 } = crypto.generateKeyPairSync("rsa", {
  modulusLength: 2048,
  publicKeyEncoding: { type: "spki", format: "pem" },
  privateKeyEncoding: { type: "pkcs8", format: "pem" }
});

const PROJECT_ID = "gen-lang-client-0739188109";

test("Firebase verifier accepts valid RS256 ID token and refreshes cache on rotated kid", async () => {
  let certFetchCount = 0;
  const nowSec = Math.floor(Date.now() / 1000);
  const verifier = createFirebaseTokenVerifier({
    projectIds: [PROJECT_ID],
    nowMs: () => nowSec * 1000,
    fetchImpl: async () => {
      certFetchCount++;
      const certs = certFetchCount === 1 ? { kid_1: PUB_KEY_1 } : { kid_1: PUB_KEY_1, kid_2: PUB_KEY_2 };
      return {
        ok: true,
        status: 200,
        headers: new Headers({ "cache-control": "public, max-age=3600" }),
        json: async () => certs
      };
    }
  });

  const validJwt = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_1", typ: "JWT" },
    payload: {
      aud: PROJECT_ID,
      iss: `https://securetoken.google.com/${PROJECT_ID}`,
      sub: "firebase_uid_12345",
      email: "user@example.com",
      iat: nowSec - 10,
      auth_time: nowSec - 10,
      exp: nowSec + 3600
    },
    privateKeyPem: PRIV_KEY_1
  });

  const verified1 = await verifier(validJwt);
  assert.equal(verified1?.uid, "firebase_uid_12345");
  assert.equal(verified1?.projectId, PROJECT_ID);
  assert.equal(certFetchCount, 1);

  // Second call with rotated kid_2 forces a single cert refresh and succeeds
  const rotatedJwt = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_2", typ: "JWT" },
    payload: {
      aud: PROJECT_ID,
      iss: `https://securetoken.google.com/${PROJECT_ID}`,
      sub: "firebase_uid_99999",
      iat: nowSec - 5,
      exp: nowSec + 1800
    },
    privateKeyPem: PRIV_KEY_2
  });
  const verified2 = await verifier(rotatedJwt);
  assert.equal(verified2?.uid, "firebase_uid_99999");
  assert.equal(certFetchCount, 2);
});

test("Firebase verifier rejects expired, alg:none, wrong aud/iss, tampered, and missing sub tokens", async () => {
  const nowSec = Math.floor(Date.now() / 1000);
  const verifier = createFirebaseTokenVerifier({
    projectIds: [PROJECT_ID],
    nowMs: () => nowSec * 1000,
    fetchImpl: async () => ({
      ok: true,
      status: 200,
      headers: new Headers({ "cache-control": "public, max-age=3600" }),
      json: async () => ({ kid_1: PUB_KEY_1 })
    })
  });

  const basePayload = {
    aud: PROJECT_ID,
    iss: `https://securetoken.google.com/${PROJECT_ID}`,
    sub: "uid_1",
    iat: nowSec - 60,
    exp: nowSec + 300
  };

  // 1. Expired token
  const expired = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_1" },
    payload: { ...basePayload, exp: nowSec - 120 },
    privateKeyPem: PRIV_KEY_1
  });
  assert.equal(await verifier(expired), null);

  // 2. Wrong audience / issuer (another project)
  const wrongAud = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_1" },
    payload: { ...basePayload, aud: "other-project", iss: "https://securetoken.google.com/other-project" },
    privateKeyPem: PRIV_KEY_1
  });
  assert.equal(await verifier(wrongAud), null);

  // 3. alg:none attack
  const algNone = `${toBase64Url({ alg: "none", kid: "kid_1" })}.${toBase64Url(basePayload)}.`;
  assert.equal(await verifier(algNone), null);

  // 4. Tampered payload with original signature
  const valid = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_1" },
    payload: basePayload,
    privateKeyPem: PRIV_KEY_1
  });
  const [h, , s] = valid.split(".");
  const tampered = `${h}.${toBase64Url({ ...basePayload, sub: "attacker_uid" })}.${s}`;
  assert.equal(await verifier(tampered), null);

  // 5. Missing sub
  const missingSub = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_1" },
    payload: { ...basePayload, sub: "" },
    privateKeyPem: PRIV_KEY_1
  });
  assert.equal(await verifier(missingSub), null);
});

test("requireClientAuth accepts valid Firebase ID token OR valid PROXY_SHARED_SECRET and rejects unauthorized requests", async () => {
  const nowSec = Math.floor(Date.now() / 1000);
  const verifier = createFirebaseTokenVerifier({
    projectIds: [PROJECT_ID],
    nowMs: () => nowSec * 1000,
    fetchImpl: async () => ({
      ok: true,
      status: 200,
      headers: new Headers({ "cache-control": "public, max-age=3600" }),
      json: async () => ({ kid_1: PUB_KEY_1 })
    })
  });

  const middleware = createRequireClientAuth({
    proxySharedSecret: "super_secret_shared_token_123",
    verifyFirebaseIdToken: verifier,
    firebaseAuthEnabled: true
  });

  // Positive 1: Shared secret works (case-insensitive Bearer scheme)
  const m1 = createMockReqRes("bearer super_secret_shared_token_123");
  await middleware(m1.req, m1.res, m1.next);
  assert.equal(m1.result.nextCalled, true);
  assert.equal(m1.req.authContext.method, "shared_secret");

  // Positive 2: Valid Firebase ID token works even when shared secret is set to something else
  const jwt = signRs256Jwt({
    header: { alg: "RS256", kid: "kid_1" },
    payload: {
      aud: PROJECT_ID,
      iss: `https://securetoken.google.com/${PROJECT_ID}`,
      sub: "android_user_42",
      iat: nowSec - 5,
      exp: nowSec + 300
    },
    privateKeyPem: PRIV_KEY_1
  });
  const m2 = createMockReqRes(`Bearer ${jwt}`);
  await middleware(m2.req, m2.res, m2.next);
  assert.equal(m2.result.nextCalled, true);
  assert.equal(m2.req.authContext.method, "firebase_id_token");
  assert.equal(m2.req.authContext.uid, "android_user_42");

  // Positive 3: Valid Firebase ID token works even when PROXY_SHARED_SECRET is NOT set on server
  const firebaseOnlyMiddleware = createRequireClientAuth({
    proxySharedSecret: "replace_with_long_random_token",
    verifyFirebaseIdToken: verifier,
    firebaseAuthEnabled: true
  });
  const m3 = createMockReqRes(`Bearer ${jwt}`);
  await firebaseOnlyMiddleware(m3.req, m3.res, m3.next);
  assert.equal(m3.result.nextCalled, true);

  // Negative 1: Missing header -> 401
  const n1 = createMockReqRes("");
  await middleware(n1.req, n1.res, n1.next);
  assert.equal(n1.result.nextCalled, false);
  assert.equal(n1.result.statusCode, 401);

  // Negative 2: Fake "Bearer proxy-session" -> 401
  const n2 = createMockReqRes("Bearer proxy-session");
  await middleware(n2.req, n2.res, n2.next);
  assert.equal(n2.result.nextCalled, false);
  assert.equal(n2.result.statusCode, 401);

  // Negative 3: Both auth methods disabled -> 503 fail-closed
  const disabledMiddleware = createRequireClientAuth({
    proxySharedSecret: "",
    verifyFirebaseIdToken: null,
    firebaseAuthEnabled: false
  });
  const n3 = createMockReqRes("Bearer anything");
  await disabledMiddleware(n3.req, n3.res, n3.next);
  assert.equal(n3.result.nextCalled, false);
  assert.equal(n3.result.statusCode, 503);
});

test("wallet/upi endpoints fail closed with HTTP 503 when Razorpay is not configured", async () => {
  const { initiateHandler, confirmHandler, statusHandler } = createWalletUpiHandlers({
    fetchUpstreamWalletBalance: async () => ({ ok: true, availableBalance: 0, wallet: { available_balance: "0.00" } })
  });

  function callHandler(handler, { body = {}, params = {}, uid = "user_uid_1" } = {}) {
    const req = { body, params, authContext: { uid } };
    const result = { statusCode: 200, body: null };
    const res = {
      status(code) {
        result.statusCode = code;
        return this;
      },
      json(payload) {
        result.body = payload;
        return this;
      }
    };
    return Promise.resolve(handler(req, res)).then(() => result);
  }

  const initRes = await callHandler(initiateHandler, { body: { amount: 299, service_type: "mobile_recharge" } });
  assert.equal(initRes.statusCode, 503);
  assert.equal(initRes.body.status, false);

  const confirmRes = await callHandler(confirmHandler, { body: { txn_ref: "FMUPI_123", status: "SUCCESS" } });
  assert.equal(confirmRes.statusCode, 503);
  assert.equal(confirmRes.body.status, false);

  const statusRes = await callHandler(statusHandler, { params: { orderId: "order_123" } });
  assert.equal(statusRes.statusCode, 503);
  assert.equal(statusRes.body.status, false);
});

test("Razorpay Standard Checkout verifies order creation, HMAC payment signature, and webhooks idempotently", async () => {
  const keyId = "rzp_test_1234567890";
  const keySecret = "rzp_test_secret_abc123";
  const webhookSecret = "whsec_rzp_xyz789";
  let upstreamBalance = 0;
  let walletHookCalls = 0;

  const mockFetch = async (url, init = {}) => {
    const u = String(url);
    if (u === "https://api.razorpay.com/v1/orders") {
      const body = JSON.parse(init.body || "{}");
      assert.equal(body.amount, 34900);
      assert.equal(body.currency, "INR");
      return {
        ok: true,
        status: 200,
        text: async () =>
          JSON.stringify({
            id: "order_RzpTest123",
            amount: 34900,
            currency: "INR",
            status: "created"
          })
      };
    }
    if (u === "https://api.razorpay.com/v1/orders/order_RzpTest123/payments") {
      return {
        ok: true,
        status: 200,
        json: async () => ({
          items: [
            {
              id: "pay_RzpTest456",
              status: "captured",
              acquirer_data: { rrn: "RRN998877" }
            }
          ]
        })
      };
    }
    if (u === "https://api.razorpay.com/v1/orders/order_RzpTest123") {
      return {
        ok: true,
        status: 200,
        text: async () =>
          JSON.stringify({
            id: "order_RzpTest123",
            amount: 34900,
            status: "paid"
          })
      };
    }
    if (u === "https://partner.finmoney.in/wallet-hook") {
      walletHookCalls++;
      upstreamBalance = 400;
      return { ok: true, status: 200, text: async () => '{"ok":true}' };
    }
    return { ok: false, status: 404, text: async () => "{}" };
  };

  const { initiateHandler, confirmHandler, statusHandler, razorpayWebhookHandler } = createWalletUpiHandlers({
    razorpayKeyId: keyId,
    razorpayKeySecret: keySecret,
    razorpayWebhookSecret: webhookSecret,
    walletLoadWebhookUrl: "https://partner.finmoney.in/wallet-hook",
    fetchImpl: mockFetch,
    fetchUpstreamWalletBalance: async () => ({
      ok: true,
      availableBalance: upstreamBalance,
      wallet: { available_balance: String(upstreamBalance) }
    })
  });

  function invoke(handler, { body = {}, rawBody = "", headers = {}, params = {}, uid = "user_uid_rzp" } = {}) {
    const req = {
      body,
      rawBody,
      params,
      authContext: { uid },
      get: (h) => headers[String(h).toLowerCase()] || ""
    };
    const result = { statusCode: 200, body: null };
    const res = {
      status(code) {
        result.statusCode = code;
        return this;
      },
      json(payload) {
        result.body = payload;
        return this;
      }
    };
    return Promise.resolve(handler(req, res)).then(() => result);
  }

  // 1. Initiate creates Razorpay order in paise and returns only public key_id (never secret)
  const initRes = await invoke(initiateHandler, { body: { amount: 349, service_type: "mobile_recharge" } });
  assert.equal(initRes.statusCode, 200);
  assert.equal(initRes.body.data.gateway_provider, "razorpay");
  assert.equal(initRes.body.data.razorpay_order_id, "order_RzpTest123");
  assert.equal(initRes.body.data.razorpay_key_id, keyId);
  assert.equal(initRes.body.data.amount_paise, 34900);
  assert.equal(JSON.stringify(initRes.body).includes(keySecret), false);
  const txnRef = initRes.body.data.txn_ref;

  // 2. Tampered checkout signature rejected with 400
  const badSigRes = await invoke(confirmHandler, {
    body: {
      txn_ref: txnRef,
      gateway_provider: "razorpay",
      razorpay_order_id: "order_RzpTest123",
      razorpay_payment_id: "pay_RzpTest456",
      razorpay_signature: "0000deadbeef"
    }
  });
  assert.equal(badSigRes.statusCode, 400);
  assert.equal(walletHookCalls, 0);

  // 3. Invalid webhook signature rejected with 401
  const whPayload = {
    event: "payment.captured",
    payload: {
      payment: {
        entity: {
          id: "pay_RzpTest456",
          order_id: "order_RzpTest123",
          acquirer_data: { rrn: "RRN998877" }
        }
      }
    }
  };
  const rawWh = JSON.stringify(whPayload);
  const badWh = await invoke(razorpayWebhookHandler, {
    body: whPayload,
    rawBody: rawWh,
    headers: { "x-razorpay-signature": "bad_wh_sig" }
  });
  assert.equal(badWh.statusCode, 401);
  assert.equal(walletHookCalls, 0);

  // 4. Valid confirm HMAC signature succeeds & verifies wallet balance
  const validPaySig = crypto
    .createHmac("sha256", keySecret)
    .update("order_RzpTest123|pay_RzpTest456", "utf8")
    .digest("hex");
  const okRes = await invoke(confirmHandler, {
    body: {
      txn_ref: txnRef,
      gateway_provider: "razorpay",
      razorpay_order_id: "order_RzpTest123",
      razorpay_payment_id: "pay_RzpTest456",
      razorpay_signature: validPaySig
    }
  });
  assert.equal(okRes.statusCode, 200);
  assert.equal(okRes.body.data.payment_verified, true);
  assert.equal(okRes.body.data.utr, "RRN998877");
  assert.equal(okRes.body.data.wallet_funded, true);
  assert.equal(walletHookCalls, 1);

  // 5. Valid webhook after confirm stays idempotent (does not double-fire wallet hook)
  const validWhSig = crypto.createHmac("sha256", webhookSecret).update(rawWh, "utf8").digest("hex");
  const goodWh = await invoke(razorpayWebhookHandler, {
    body: whPayload,
    rawBody: rawWh,
    headers: { "x-razorpay-signature": validWhSig }
  });
  assert.equal(goodWh.statusCode, 200);
  assert.equal(walletHookCalls, 1);

  const statusRes = await invoke(statusHandler, { params: { orderId: "order_RzpTest123" } });
  assert.equal(statusRes.statusCode, 200);
  assert.equal(statusRes.body.data.payment_verified, true);
  assert.equal(statusRes.body.data.wallet_funded, true);
});

test("Convenience fee catalog charges ₹0 for UPI, applies MDR+GST on cards, isolates wallet credit, and blocks CC-on-CC bills", async () => {
  const upiFee = calculateConvenienceFee(1000, "UPI");
  assert.equal(upiFee.is_free, true);
  assert.equal(upiFee.total_fee, 0);
  assert.equal(upiFee.total_payable_amount, 1000);

  const ccFee = calculateConvenienceFee(1000, "CREDIT_CARD");
  assert.equal(ccFee.is_free, false);
  assert.equal(ccFee.convenience_fee, 20);
  assert.equal(ccFee.fee_gst, 3.6);
  assert.equal(ccFee.total_fee, 23.6);
  assert.equal(ccFee.total_payable_amount, 1023.6);

  const dcFee = calculateConvenienceFee(1000, "DEBIT_CARD");
  assert.equal(dcFee.convenience_fee, 9);
  assert.equal(dcFee.fee_gst, 1.62);
  assert.equal(dcFee.total_fee, 10.62);
  assert.equal(dcFee.total_payable_amount, 1010.62);

  let capturedRzpOrderPaise = 0;
  let capturedWebhookBody = null;
  const keySecret = "rzp_test_secret_fee_123";
  const mockFetch = async (url, init = {}) => {
    const u = String(url);
    if (u === "https://api.razorpay.com/v1/orders") {
      const body = JSON.parse(init.body || "{}");
      capturedRzpOrderPaise = body.amount;
      return {
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ id: "order_RzpFee1", amount: body.amount, currency: "INR", status: "created" })
      };
    }
    if (u === "https://api.razorpay.com/v1/orders/order_RzpFee1/payments") {
      return {
        ok: true,
        status: 200,
        json: async () => ({ items: [{ id: "pay_RzpFee1", status: "captured", acquirer_data: { rrn: "RRNFEE1" } }] })
      };
    }
    if (u === "https://api.razorpay.com/v1/orders/order_RzpFee1") {
      return {
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ id: "order_RzpFee1", amount: capturedRzpOrderPaise, status: "paid" })
      };
    }
    if (u === "https://partner.finmoney.in/wallet-hook") {
      capturedWebhookBody = JSON.parse(init.body || "{}");
      return { ok: true, status: 200, text: async () => '{"ok":true}' };
    }
    return { ok: false, status: 404, text: async () => "{}" };
  };

  const { initiateHandler, confirmHandler } = createWalletUpiHandlers({
    razorpayKeyId: "rzp_test_fee",
    razorpayKeySecret: keySecret,
    walletLoadWebhookUrl: "https://partner.finmoney.in/wallet-hook",
    fetchImpl: mockFetch,
    fetchUpstreamWalletBalance: async () => ({ ok: true, availableBalance: 1000, wallet: { available_balance: "1000.00" } })
  });

  function invoke(handler, body) {
    const req = { body, params: {}, authContext: { uid: "fee_user" }, get: () => "" };
    const result = { statusCode: 200, body: null };
    const res = {
      status(code) { result.statusCode = code; return this; },
      json(payload) { result.body = payload; return this; }
    };
    return Promise.resolve(handler(req, res)).then(() => result);
  }

  // Paying Credit Card bill via Credit Card is blocked
  const ccBlocked = await invoke(initiateHandler, {
    amount: 1000,
    service_type: "bbps",
    note: "Wallet Load • HDFC Credit Card",
    payment_method: "CREDIT_CARD"
  });
  assert.equal(ccBlocked.statusCode, 422);

  // Paying Insurance bill via Credit Card adds fee to Razorpay order but credits only ₹1000 to wallet
  const ccInit = await invoke(initiateHandler, {
    amount: 1000,
    service_type: "bbps",
    note: "Wallet Load • ICICI Prudential Life",
    payment_method: "CREDIT_CARD"
  });
  assert.equal(ccInit.statusCode, 200);
  assert.equal(capturedRzpOrderPaise, 102360);
  assert.equal(ccInit.body.data.amount, 1000);
  assert.equal(ccInit.body.data.total_fee, 23.6);
  assert.equal(ccInit.body.data.total_payable_amount, 1023.6);

  const sig = crypto.createHmac("sha256", keySecret).update("order_RzpFee1|pay_RzpFee1", "utf8").digest("hex");
  const confirmRes = await invoke(confirmHandler, {
    txn_ref: ccInit.body.data.txn_ref,
    razorpay_order_id: "order_RzpFee1",
    razorpay_payment_id: "pay_RzpFee1",
    razorpay_signature: sig
  });
  assert.equal(confirmRes.statusCode, 200);
  assert.equal(confirmRes.body.data.wallet_funded, true);
  assert.equal(capturedWebhookBody?.amount, 1000);
  assert.equal(capturedWebhookBody?.total_payable_amount, 1023.6);
  assert.equal(capturedWebhookBody?.total_fee, 23.6);
});

test("contract.js drives allowlisted proxy routes and convenienceFeeRates from shared/api-contract/finmoney_contract.json", () => {
  const raw = JSON.parse(
    fs.readFileSync(path.resolve(process.cwd(), "shared/api-contract/finmoney_contract.json"), "utf8")
  );
  const loaded = getSharedContract();
  assert.equal(loaded.schemaVersion, raw.schemaVersion);
  assert.deepEqual(getConvenienceFeeRates(), raw.convenienceFeeRates);

  const routes = getAllowedProxyRoutes();
  assert.equal(routes.has("GET /wallet/balance"), true);
  assert.equal(routes.has("POST /bbps/bill/pay"), true);
  assert.equal(routes.has("GET /cibil/quote"), true);
  assert.equal(routes.has("POST /wallet/upi/initiate"), false);
});

test("contract and legal.js serve compliance metadata and Privacy, Terms, and Support HTML pages", () => {
  const contractJson = getSharedContract();
  assert.equal(contractJson.compliance?.supportsInAppAccountDeletion, true);
  assert.equal(contractJson.compliance?.privacyPath, "/legal/privacy");

  const { privacyHandler, termsHandler, supportHandler } = createLegalHandlers();
  for (const [handler, expectedText] of [
    [privacyHandler, "FinMoney Privacy Policy"],
    [termsHandler, "FinMoney Terms of Service"],
    [supportHandler, "Delete Your Account"]
  ]) {
    const out = { statusCode: 0, contentType: "", body: "" };
    const res = {
      status(code) { out.statusCode = code; return this; },
      type(ct) { out.contentType = ct; return this; },
      send(html) { out.body = html; return this; }
    };
    handler({}, res);
    assert.equal(out.statusCode, 200);
    assert.equal(out.contentType, "html");
    assert.equal(out.body.includes(expectedText), true);
  }
});
