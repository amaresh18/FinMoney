import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import { createFirebaseTokenVerifier, createRequireClientAuth } from "./auth.js";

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
