import crypto from "node:crypto";
import express from "express";
import helmet from "helmet";
import rateLimit from "express-rate-limit";

const app = express();

const PORT = Number(process.env.PORT || 8080);
const TRUST_PROXY_HOPS = Number(process.env.TRUST_PROXY_HOPS || 1);
const UPSTREAM_BASE = (process.env.MERCHANT247_UPSTREAM_BASE_URL || "https://live.merchant247.in/api/v1/external").replace(/\/+$/, "");
const CLIENT_ID = (process.env.MERCHANT247_CLIENT_ID || "").trim();
const CLIENT_SECRET = (process.env.MERCHANT247_CLIENT_SECRET || "").trim();
const PROXY_SHARED_SECRET = (process.env.PROXY_SHARED_SECRET || "").trim();
const ENFORCE_WEBHOOK_IP = (process.env.ENFORCE_WEBHOOK_IP || "true").toLowerCase() !== "false";
const ALLOWED_WEBHOOK_IPS = new Set(
  (process.env.MERCHANT247_WEBHOOK_ALLOWED_IPS || "13.204.248.112")
    .split(",")
    .map((ip) => ip.trim())
    .filter(Boolean)
);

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
app.use(express.json({ limit: "512kb" }));

const apiLimiter = rateLimit({
  windowMs: 60 * 1000,
  max: 120,
  standardHeaders: true,
  legacyHeaders: false
});

// In-memory Merchant247 1-hour Bearer token cache
let cachedToken = null;
let cachedExpiresAtMs = 0;

// In-memory recent webhook audit log (replace with Firestore/Postgres in multi-instance production)
const recentWebhookEvents = new Map();

function timingSafeEquals(a, b) {
  const bufA = Buffer.from(a);
  const bufB = Buffer.from(b);
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function requireClientAuth(req, res, next) {
  if (!PROXY_SHARED_SECRET || PROXY_SHARED_SECRET.startsWith("replace_")) {
    return res.status(503).json({
      status_code: 503,
      status: false,
      message: "Proxy server PROXY_SHARED_SECRET is not configured.",
      data: null
    });
  }
  const authHeader = req.get("authorization") || "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!token || !timingSafeEquals(token, PROXY_SHARED_SECRET)) {
    return res.status(401).json({
      status_code: 401,
      status: false,
      message: "Unauthorized proxy request.",
      data: null
    });
  }
  return next();
}

async function getMerchant247Token(forceRefresh = false) {
  const now = Date.now();
  if (!forceRefresh && cachedToken && now < cachedExpiresAtMs - 60_000) {
    return cachedToken;
  }
  if (!CLIENT_ID || !CLIENT_SECRET) {
    throw new Error("MERCHANT247_CLIENT_ID or MERCHANT247_CLIENT_SECRET is missing on server.");
  }
  const resp = await fetch(`${UPSTREAM_BASE}/authenticate`, {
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
    const err = new Error(json?.message || `Merchant247 authentication failed (HTTP ${resp.status})`);
    err.statusCode = resp.status;
    err.upstreamBody = json || { status_code: resp.status, status: false, message: text || "Auth failed", data: null };
    throw err;
  }
  cachedToken = json.data.access_token;
  const expiresInSec = Number(json.data.expires_in || 3600);
  cachedExpiresAtMs = Date.now() + expiresInSec * 1000;
  return cachedToken;
}

app.get("/health", (_req, res) => {
  res.status(200).json({ ok: true, service: "finmoney-merchant247-proxy" });
});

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
    return fetch(upstreamUrl, init);
  }

  try {
    let token = await getMerchant247Token(false);
    let upstreamResp = await forwardOnce(token);
    if (upstreamResp.status === 401) {
      token = await getMerchant247Token(true);
      upstreamResp = await forwardOnce(token);
    }
    const rawText = await upstreamResp.text();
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
app.post("/webhooks/merchant247", (req, res) => {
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

app.listen(PORT, () => {
  console.log(`FinMoney Merchant247 proxy listening on port ${PORT}`);
});
