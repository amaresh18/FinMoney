import crypto from "node:crypto";

export const FIREBASE_CERTS_URL =
  "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com";
export const DEFAULT_FIREBASE_PROJECT_ID = "gen-lang-client-0739188109";

export function isRealSecret(value) {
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

export function timingSafeEquals(a, b) {
  const bufA = Buffer.from(a);
  const bufB = Buffer.from(b);
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function base64UrlToBuffer(segment) {
  const normalized = segment.replace(/-/g, "+").replace(/_/g, "/");
  const padLen = (4 - (normalized.length % 4)) % 4;
  return Buffer.from(normalized + "=".repeat(padLen), "base64");
}

function parseJsonSegment(segment) {
  try {
    return JSON.parse(base64UrlToBuffer(segment).toString("utf8"));
  } catch {
    return null;
  }
}

function parseMaxAgeSeconds(cacheControlHeader) {
  const match = String(cacheControlHeader || "").match(/max-age=(\d+)/i);
  if (!match) return 3600;
  const secs = Number(match[1]);
  return Number.isFinite(secs) && secs > 0 ? Math.min(secs, 86400) : 3600;
}

/**
 * Cryptographic verifier for Firebase Auth ID Tokens (RS256 JWTs) using Google's
 * official public X.509 certificates. Requires zero service account secrets.
 */
export function createFirebaseTokenVerifier({
  projectIds,
  fetchImpl = fetch,
  nowMs = () => Date.now()
} = {}) {
  const allowedProjectIds = new Set(
    (projectIds || [])
      .map((id) => String(id || "").trim())
      .filter(Boolean)
  );

  let cachedCerts = null;
  let certsExpiresAtMs = 0;

  async function loadPublicCerts(forceRefresh = false) {
    const now = nowMs();
    if (!forceRefresh && cachedCerts && now < certsExpiresAtMs) {
      return cachedCerts;
    }
    const resp = await fetchImpl(FIREBASE_CERTS_URL, {
      method: "GET",
      headers: { Accept: "application/json" }
    });
    if (!resp.ok) {
      throw new Error(`Failed to fetch Firebase public keys (HTTP ${resp.status})`);
    }
    const certs = await resp.json();
    if (!certs || typeof certs !== "object") {
      throw new Error("Invalid Firebase public keys payload");
    }
    const maxAgeSec = parseMaxAgeSeconds(resp.headers?.get?.("cache-control"));
    cachedCerts = certs;
    certsExpiresAtMs = now + maxAgeSec * 1000;
    return certs;
  }

  return async function verifyFirebaseIdToken(token) {
    if (allowedProjectIds.size === 0) return null;
    if (typeof token !== "string") return null;

    const parts = token.split(".");
    if (parts.length !== 3) return null;

    const [encodedHeader, encodedPayload, encodedSignature] = parts;
    if (!encodedHeader || !encodedPayload || !encodedSignature) return null;

    const header = parseJsonSegment(encodedHeader);
    const payload = parseJsonSegment(encodedPayload);
    if (!header || !payload || typeof header !== "object" || typeof payload !== "object") {
      return null;
    }

    // Strict algorithm & key-id check (reject alg:none, HS256, etc.)
    if (header.alg !== "RS256" || typeof header.kid !== "string" || !header.kid.trim()) {
      return null;
    }

    // Validate claims before cryptographic verification
    const aud = typeof payload.aud === "string" ? payload.aud.trim() : "";
    if (!aud || !allowedProjectIds.has(aud)) {
      return null;
    }
    const expectedIssuer = `https://securetoken.google.com/${aud}`;
    if (payload.iss !== expectedIssuer) {
      return null;
    }
    if (typeof payload.sub !== "string" || payload.sub.length === 0 || payload.sub.length > 128) {
      return null;
    }

    const nowSec = Math.floor(nowMs() / 1000);
    const clockSkewSec = 60;
    if (typeof payload.exp !== "number" || payload.exp <= nowSec - clockSkewSec) {
      return null;
    }
    if (typeof payload.iat !== "number" || payload.iat > nowSec + 300) {
      return null;
    }
    if (payload.auth_time !== undefined && (typeof payload.auth_time !== "number" || payload.auth_time > nowSec + 300)) {
      return null;
    }

    let certs = await loadPublicCerts(false);
    let certPem = certs[header.kid];
    if (!certPem) {
      certs = await loadPublicCerts(true);
      certPem = certs[header.kid];
    }
    if (
      typeof certPem !== "string" ||
      (!certPem.includes("BEGIN CERTIFICATE") && !certPem.includes("BEGIN PUBLIC KEY"))
    ) {
      return null;
    }

    const signingInput = Buffer.from(`${encodedHeader}.${encodedPayload}`, "utf8");
    const signatureBuf = base64UrlToBuffer(encodedSignature);
    const isValidSignature = crypto.verify("RSA-SHA256", signingInput, certPem, signatureBuf);
    if (!isValidSignature) {
      return null;
    }

    return {
      uid: payload.sub,
      email: typeof payload.email === "string" ? payload.email : null,
      projectId: aud
    };
  };
}

function sanitizeBearerSecret(value) {
  let cleaned = String(value || "").trim();
  if (
    cleaned.length >= 2 &&
    ((cleaned.startsWith("\"") && cleaned.endsWith("\"")) ||
      (cleaned.startsWith("'") && cleaned.endsWith("'")))
  ) {
    cleaned = cleaned.slice(1, -1).trim();
  }
  if (/^bearer\s+/i.test(cleaned)) {
    cleaned = cleaned.replace(/^bearer\s+/i, "").trim();
  }
  return cleaned;
}

/**
 * Express auth middleware accepting EITHER:
 * 1. A matching `PROXY_SHARED_SECRET` bearer token (if configured), OR
 * 2. A cryptographically verified Firebase Auth ID Token for the configured Firebase project.
 */
export function createRequireClientAuth({
  proxySharedSecret = "",
  verifyFirebaseIdToken = null,
  firebaseAuthEnabled = true
} = {}) {
  const normalizedSharedSecret = sanitizeBearerSecret(proxySharedSecret);
  const hasSharedSecret = isRealSecret(normalizedSharedSecret);
  const canVerifyFirebase = Boolean(firebaseAuthEnabled && typeof verifyFirebaseIdToken === "function");

  return async function requireClientAuth(req, res, next) {
    if (!hasSharedSecret && !canVerifyFirebase) {
      return res.status(503).json({
        status_code: 503,
        status: false,
        message: "Proxy authentication is not configured (set PROXY_SHARED_SECRET or FIREBASE_PROJECT_ID).",
        data: null
      });
    }

    const authHeader = (req.get("authorization") || "").trim();
    const bearerMatch = authHeader.match(/^Bearer\s+(.+)$/i);
    const token = bearerMatch ? bearerMatch[1].trim() : "";

    if (!token) {
      return res.status(401).json({
        status_code: 401,
        status: false,
        message: "Unauthorized proxy request.",
        data: null
      });
    }

    // 1. Check static shared secret if configured
    if (hasSharedSecret && timingSafeEquals(token, normalizedSharedSecret)) {
      req.authContext = { method: "shared_secret" };
      return next();
    }

    // 2. Check Firebase Auth ID token (RS256 JWT) for signed-in FinMoney app users
    const looksLikeJwt = token.split(".").length === 3;
    if (canVerifyFirebase && looksLikeJwt) {
      try {
        const verified = await verifyFirebaseIdToken(token);
        if (verified) {
          req.authContext = { method: "firebase_id_token", ...verified };
          return next();
        }
      } catch (err) {
        console.error("[Proxy Firebase Auth Error]", err?.message || "Verification failed");
      }
    }

    console.warn(
      "[Proxy Auth 401]",
      JSON.stringify({
        path: req.path,
        looksLikeJwt,
        hasSharedSecret,
        canVerifyFirebase
      })
    );

    return res.status(401).json({
      status_code: 401,
      status: false,
      message: "Unauthorized proxy request.",
      data: null
    });
  };
}
