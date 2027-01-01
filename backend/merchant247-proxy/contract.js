import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const CANDIDATE_PATHS = [
  path.resolve(__dirname, "../../shared/api-contract/finmoney_contract.json"),
  path.resolve(__dirname, "./shared/api-contract/finmoney_contract.json")
];

const DEFAULT_CONTRACT = {
  schemaVersion: "1.1.0",
  appName: "FinMoney",
  compliance: {
    supportEmail: "g.amaresh18@gmail.com",
    privacyPath: "/legal/privacy",
    termsPath: "/legal/terms",
    supportPath: "/legal/support",
    supportsInAppAccountDeletion: true,
    financialPartnerDisclosure:
      "Bill payments, recharges, and financial products are processed via regulated payment gateways (Razorpay) and BBPS / NBFC / banking partners."
  },
  convenienceFeeRates: {
    UPI: { ratePercent: 0.0, gstPercent: 0.0, isFree: true },
    DEBIT_CARD: { ratePercent: 0.9, gstPercent: 18.0, isFree: false },
    CREDIT_CARD: { ratePercent: 2.0, gstPercent: 18.0, isFree: false },
    NETBANKING: { ratePercent: 1.5, gstPercent: 18.0, isFree: false }
  },
  sharedBackend: {
    endpoints: [
      "GET /api/v1/external/wallet/balance",
      "GET /api/v1/external/mobile-recharge/operators",
      "POST /api/v1/external/mobile-recharge/plans",
      "POST /api/v1/external/mobile-recharge/payment",
      "POST /api/v1/external/mobile-recharge/status",
      "GET /api/v1/external/bbps/categories",
      "GET /api/v1/external/bbps/billers",
      "GET /api/v1/external/bbps/billers/info",
      "POST /api/v1/external/bbps/bill/fetch",
      "POST /api/v1/external/bbps/bill/pay",
      "GET /api/v1/external/bbps/transactions",
      "GET /api/v1/external/offline-bbps/categories",
      "GET /api/v1/external/offline-bbps/providers",
      "GET /api/v1/external/offline-bbps/providers/params",
      "POST /api/v1/external/offline-bbps/bill/fetch",
      "POST /api/v1/external/offline-bbps/bill/pay",
      "POST /api/v1/external/offline-bbps/bill/status",
      "GET /api/v1/external/offline-bbps/transactions",
      "GET /api/v1/external/cibil/quote",
      "POST /api/v1/external/cibil/fetch",
      "POST /api/v1/external/cibil/status"
    ]
  }
};

let cachedContract = null;

export function getSharedContract() {
  if (cachedContract) return cachedContract;
  for (const candidate of CANDIDATE_PATHS) {
    try {
      if (fs.existsSync(candidate)) {
        cachedContract = JSON.parse(fs.readFileSync(candidate, "utf8"));
        return cachedContract;
      }
    } catch {
      // Try next candidate or fallback
    }
  }
  cachedContract = DEFAULT_CONTRACT;
  return cachedContract;
}

export function getConvenienceFeeRates() {
  const rates = getSharedContract()?.convenienceFeeRates;
  return rates && typeof rates === "object" ? rates : DEFAULT_CONTRACT.convenienceFeeRates;
}

export function getAllowedProxyRoutes() {
  const endpoints = getSharedContract()?.sharedBackend?.endpoints || DEFAULT_CONTRACT.sharedBackend.endpoints;
  const routes = new Set();
  for (const entry of endpoints) {
    const [method, fullPath] = String(entry).split(/\s+/, 2);
    if (!method || !fullPath) continue;
    const prefix = "/api/v1/external";
    if (!fullPath.startsWith(prefix)) continue;
    const subPath = fullPath.slice(prefix.length);
    if (subPath.startsWith("/wallet/upi")) continue;
    routes.add(`${method.toUpperCase()} ${subPath}`);
  }
  return routes;
}
