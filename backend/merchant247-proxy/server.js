import dns from "node:dns";
import path from "node:path";
import { pathToFileURL } from "node:url";
import express from "express";
import helmet from "helmet";
import rateLimit from "express-rate-limit";
import {
  DEFAULT_FIREBASE_PROJECT_ID,
  createFirebaseTokenVerifier,
  createRequireClientAuth,
  isRealSecret
} from "./auth.js";
import { createWalletUpiHandlers } from "./walletUpi.js";

// Ensure outbound requests to Merchant247 always use Cloud NAT IPv4 static address.
dns.setDefaultResultOrder("ipv4first");

export { createFirebaseTokenVerifier, createRequireClientAuth, createWalletUpiHandlers };

export function createProxyApp(env = process.env, overrides = {}) {
  const app = express();

  const TRUST_PROXY_HOPS = Number(env.TRUST_PROXY_HOPS || 1);
  const UPSTREAM_BASE = (
    env.MERCHANT247_UPSTREAM_BASE_URL || "https://live.merchant247.in/api/v1/external"
  ).replace(/\/+$/, "");
  const CLIENT_ID = (env.MERCHANT247_CLIENT_ID || "").trim();
  const CLIENT_SECRET = (env.MERCHANT247_CLIENT_SECRET || "").trim();
  const PROXY_SHARED_SECRET = (env.PROXY_SHARED_SECRET || "").trim();
  const FIREBASE_AUTH_ENABLED = (env.FIREBASE_AUTH_ENABLED || "true").toLowerCase() !== "false";
  const ALLOWED_FIREBASE_PROJECTS = [
    ...(env.FIREBASE_PROJECT_ID || "").split(","),
    env.GOOGLE_CLOUD_PROJECT || "",
    env.GCLOUD_PROJECT || "",
    DEFAULT_FIREBASE_PROJECT_ID
  ]
    .map((p) => p.trim())
    .filter(Boolean);
  const ENFORCE_WEBHOOK_IP = (env.ENFORCE_WEBHOOK_IP || "true").toLowerCase() !== "false";
  const ALLOWED_WEBHOOK_IPS = new Set(
    (env.MERCHANT247_WEBHOOK_ALLOWED_IPS || "13.204.248.112")
      .split(",")
      .map((ip) => ip.trim())
      .filter(Boolean)
  );
  const PAYEE_NAME = (env.RAZORPAY_PAYEE_NAME || "FinMoney Pay").trim() || "FinMoney Pay";
  const WALLET_LOAD_WEBHOOK_URL = (env.MERCHANT247_WALLET_LOAD_WEBHOOK_URL || "").trim();
  const WALLET_LOAD_TOKEN = (env.MERCHANT247_WALLET_LOAD_TOKEN || "").trim();
  const RAZORPAY_KEY_ID = (env.RAZORPAY_KEY_ID || "").trim();
  const RAZORPAY_KEY_SECRET = (env.RAZORPAY_KEY_SECRET || "").trim();
  const RAZORPAY_WEBHOOK_SECRET = (env.RAZORPAY_WEBHOOK_SECRET || "").trim();

  const fetchImpl = overrides.fetchImpl || fetch;
  const verifyFirebaseIdToken =
    overrides.verifyFirebaseIdToken ||
    createFirebaseTokenVerifier({
      projectIds: ALLOWED_FIREBASE_PROJECTS,
      fetchImpl
    });

  const requireClientAuth = createRequireClientAuth({
    proxySharedSecret: PROXY_SHARED_SECRET,
    verifyFirebaseIdToken,
    firebaseAuthEnabled: FIREBASE_AUTH_ENABLED
  });

  // Strictly allowlist only the exact assigned Merchant247 External API v1 routes to prevent SSRF/arbitrary proxying.
  const ALLOWED_ROUTES = new Set([
    "GET /wallet/balance",
    "GET /mobile-recharge/operators",
    "POST /mobile-recharge/plans",
    "POST /mobile-recharge/payment",
    "POST /mobile-recharge/status",
    "GET /bbps/categories",
    "GET /bbps/billers",
    "GET /bbps/billers/info",
    "POST /bbps/bill/fetch",
    "POST /bbps/bill/pay",
    "GET /bbps/transactions",
    "GET /offline-bbps/categories",
    "GET /offline-bbps/providers",
    "GET /offline-bbps/providers/params",
    "POST /offline-bbps/bill/fetch",
    "POST /offline-bbps/bill/pay",
    "POST /offline-bbps/bill/status",
    "GET /offline-bbps/transactions",
    "GET /cibil/quote",
    "POST /cibil/fetch",
    "POST /cibil/status"
  ]);

  app.set("trust proxy", TRUST_PROXY_HOPS);
  app.use(helmet());
  app.use(
    express.json({
      limit: "512kb",
      verify: (req, _res, buf) => {
        req.rawBody = buf.toString("utf8");
      }
    })
  );

  const apiLimiter = rateLimit({
    windowMs: 60 * 1000,
    max: 120,
    standardHeaders: true,
    legacyHeaders: false
  });

  const webhookLimiter = rateLimit({
    windowMs: 60 * 1000,
    max: 120,
    standardHeaders: true,
    legacyHeaders: false
  });

  // In-memory Merchant247 1-hour Bearer token cache
  let cachedToken = null;
  let cachedExpiresAtMs = 0;

  // In-memory recent webhook audit log
  const recentWebhookEvents = new Map();

  async function detectEgressIp() {
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 3000);
      const resp = await fetchImpl("https://api.ipify.org?format=json", { signal: controller.signal });
      clearTimeout(timer);
      if (!resp.ok) return null;
      const data = await resp.json();
      return typeof data?.ip === "string" ? data.ip : null;
    } catch {
      return null;
    }
  }

  async function getMerchant247Token(forceRefresh = false) {
    const now = Date.now();
    if (!forceRefresh && cachedToken && now < cachedExpiresAtMs - 60_000) {
      return cachedToken;
    }
    if (!CLIENT_ID || !CLIENT_SECRET) {
      throw new Error("MERCHANT247_CLIENT_ID or MERCHANT247_CLIENT_SECRET is missing on server.");
    }
    const resp = await fetchImpl(`${UPSTREAM_BASE}/authenticate`, {
      method: "POST",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        client_id: CLIENT_ID,
        client_secret: CLIENT_SECRET
      })
    });
    const text = await resp.text();
    let json = null;
    try {
      json = JSON.parse(text);
    } catch {
      json = null;
    }
    if (!resp.ok || !json?.data?.access_token) {
      let message = json?.message || `Merchant247 authentication failed (HTTP ${resp.status})`;
      if (resp.status === 403) {
        const egressIp = await detectEgressIp();
        console.error("[Merchant247 Auth 403]", JSON.stringify({ message, egressIp, upstream: UPSTREAM_BASE }));
        if (egressIp) {
          message = `${message} (Proxy outbound IP: ${egressIp})`;
        }
      }
      const err = new Error(message);
      err.statusCode = resp.status;
      err.upstreamBody = json
        ? { ...json, message }
        : { status_code: resp.status, status: false, message: text || message, data: null };
      throw err;
    }
    cachedToken = json.data.access_token;
    const expiresInSec = Number(json.data.expires_in || 3600);
    cachedExpiresAtMs = Date.now() + expiresInSec * 1000;
    return cachedToken;
  }

  async function fetchUpstreamWalletBalance() {
    try {
      const token = await getMerchant247Token(false);
      const resp = await fetchImpl(`${UPSTREAM_BASE}/wallet/balance`, {
        method: "GET",
        headers: {
          Accept: "application/json",
          Authorization: `Bearer ${token}`
        }
      });
      if (!resp.ok) {
        return { ok: false, availableBalance: null, wallet: null };
      }
      const json = await resp.json();
      const wallet = json?.data || null;
      const rawBal = String(wallet?.available_balance ?? wallet?.balance ?? "")
        .replace(/,/g, "")
        .trim();
      const parsed = rawBal ? Number(rawBal) : NaN;
      return {
        ok: Number.isFinite(parsed),
        availableBalance: Number.isFinite(parsed) ? parsed : null,
        wallet
      };
    } catch {
      return { ok: false, availableBalance: null, wallet: null };
    }
  }

  app.get("/health", (_req, res) => {
    res.status(200).json({
      ok: true,
      service: "finmoney-merchant247-proxy",
      auth_modes: {
        firebase_id_token: FIREBASE_AUTH_ENABLED,
        shared_secret: isRealSecret(PROXY_SHARED_SECRET)
      }
    });
  });

  app.get("/egress-ip", apiLimiter, requireClientAuth, async (_req, res) => {
    const egressIp = await detectEgressIp();
    res.status(200).json({
      ok: Boolean(egressIp),
      egress_ip: egressIp
    });
  });

  const {
    initiateHandler,
    confirmHandler,
    statusHandler,
    razorpayWebhookHandler
  } = createWalletUpiHandlers({
    payeeName: PAYEE_NAME,
    walletLoadWebhookUrl: WALLET_LOAD_WEBHOOK_URL,
    walletLoadToken: WALLET_LOAD_TOKEN,
    razorpayKeyId: RAZORPAY_KEY_ID,
    razorpayKeySecret: RAZORPAY_KEY_SECRET,
    razorpayWebhookSecret: RAZORPAY_WEBHOOK_SECRET,
    fetchImpl,
    fetchUpstreamWalletBalance
  });

  // Initiate a Razorpay Standard Checkout order for funding wallet before executing bill/recharge
  app.post("/api/v1/external/wallet/upi/initiate", apiLimiter, requireClientAuth, initiateHandler);

  // Confirm / verify Razorpay payment signature + check Merchant247 wallet balance
  app.post("/api/v1/external/wallet/upi/confirm", apiLimiter, requireClientAuth, confirmHandler);

  // Poll authoritative Razorpay order status & wallet readiness (handles ActivityResult loss/resume)
  app.get("/api/v1/external/wallet/upi/status/:orderId", apiLimiter, requireClientAuth, statusHandler);

  // Razorpay Payment Gateway Server-to-Server Webhook Receiver (HMAC-SHA256 verified)
  app.post("/webhooks/razorpay", webhookLimiter, razorpayWebhookHandler);

  // Proxy all assigned Merchant247 External APIs v1 endpoints
  app.all("/api/v1/external/*", apiLimiter, requireClientAuth, async (req, res) => {
    const subPath = "/" + (req.params[0] || "").replace(/^\/+|\/+$/g, "");
    const routeKey = `${req.method.toUpperCase()} ${subPath}`;
    if (!ALLOWED_ROUTES.has(routeKey)) {
      return res.status(404).json({
        status_code: 404,
        status: false,
        message: `Endpoint not allowlisted on proxy: ${routeKey}`,
        data: null
      });
    }

    const queryIndex = req.originalUrl.indexOf("?");
    const querySuffix = queryIndex >= 0 ? req.originalUrl.slice(queryIndex) : "";
    const upstreamUrl = `${UPSTREAM_BASE}${subPath}${querySuffix}`;

    async function forwardOnce(bearerToken) {
      const headers = {
        Accept: "application/json",
        Authorization: `Bearer ${bearerToken}`
      };
      const idempKey = req.get("idempotency-key");
      if (idempKey) headers["Idempotency-Key"] = idempKey;

      const init = {
        method: req.method.toUpperCase(),
        headers
      };
      if (init.method !== "GET" && init.method !== "HEAD") {
        headers["Content-Type"] = "application/json";
        init.body = JSON.stringify(req.body ?? {});
      }
      return fetchImpl(upstreamUrl, init);
    }

    try {
      let token = await getMerchant247Token(false);
      let upstreamResp = await forwardOnce(token);
      if (upstreamResp.status === 401) {
        token = await getMerchant247Token(true);
        upstreamResp = await forwardOnce(token);
      }
      const rawText = await upstreamResp.text();
      if (upstreamResp.status === 403) {
        const egressIp = await detectEgressIp();
        console.error("[Merchant247 API 403]", JSON.stringify({ routeKey, egressIp, rawText: rawText.slice(0, 300) }));
        if (egressIp) {
          try {
            const parsed = JSON.parse(rawText);
            parsed.message = `${parsed.message || "Forbidden"} (Proxy outbound IP: ${egressIp})`;
            return res.status(403).json(parsed);
          } catch {
            // fall through to raw response
          }
        }
      }
      const contentType = upstreamResp.headers.get("content-type") || "application/json";
      res.status(upstreamResp.status).set("Content-Type", contentType).send(rawText);
    } catch (err) {
      const code = Number(err.statusCode || 502);
      res.status(code).json(
        err.upstreamBody || {
          status_code: code,
          status: false,
          message: err.message || "Upstream Merchant247 request failed.",
          data: null
        }
      );
    }
  });

  // Merchant247 Webhook Receiver (register https://<your-domain>/webhooks/merchant247 in Merchant247 Dashboard)
  app.post("/webhooks/merchant247", webhookLimiter, (req, res) => {
    const rawIp = (req.ip || "").replace(/^::ffff:/, "");
    if (ENFORCE_WEBHOOK_IP && !ALLOWED_WEBHOOK_IPS.has(rawIp)) {
      return res.status(403).json({ status: false, message: "Source IP not allowed." });
    }

    const event = req.body || {};
    if (event.event !== "transaction.status" || !event.transaction_id) {
      return res.status(400).json({ status: false, message: "Invalid webhook payload." });
    }

    const sanitized = {
      event: String(event.event),
      transaction_id: String(event.transaction_id),
      order_id: event.order_id ? String(event.order_id) : null,
      service: event.service ? String(event.service) : null,
      status: event.status ? String(event.status) : "unknown",
      amount: event.amount ?? null,
      reference_id: event.reference_id ? String(event.reference_id) : null,
      settled_at: event.settled_at ? String(event.settled_at) : null,
      received_at: new Date().toISOString()
    };

    recentWebhookEvents.set(sanitized.transaction_id, sanitized);
    console.log("[Merchant247 Webhook]", JSON.stringify(sanitized));

    // Merchant247 expects any 2xx response to mark delivery successful.
    return res.status(200).json({ received: true });
  });

  return app;
}

const isMainModule =
  typeof process !== "undefined" &&
  Boolean(process.argv[1]) &&
  import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href;

if (isMainModule) {
  const PORT = Number(process.env.PORT || 8080);
  const app = createProxyApp(process.env);
  app.listen(PORT, () => {
    console.log(`FinMoney Merchant247 proxy listening on port ${PORT}`);
  });
}
