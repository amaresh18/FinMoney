import fs from "node:fs";
import path from "node:path";

const root = process.cwd();
const read = (rel) => fs.readFileSync(path.join(root, rel), "utf8");

const contract = JSON.parse(read("shared/api-contract/finmoney_contract.json"));
const errors = [];

function checkContains(fileLabel, content, expected, context) {
  if (!content.includes(expected)) {
    errors.push(`[${fileLabel}] Missing ${context}: expected ${expected}`);
  }
}

// 1. Check Firestore databaseId & collections parity across Contract, Android, and iOS
const androidCollections = read("app/src/main/java/com/example/cloud/FirestoreCollections.kt");
const iosCollections = read("ios/Sources/FinMoneyShared/Networking/FirestorePaths.swift");

checkContains("Android FirestoreCollections.kt", androidCollections, contract.firebase.databaseId, "databaseId");
checkContains("iOS FirestorePaths.swift", iosCollections, contract.firebase.databaseId, "databaseId");

for (const [key, value] of Object.entries(contract.firebase.collections)) {
  checkContains("Android FirestoreCollections.kt", androidCollections, `"${value}"`, `collection ${key}`);
  checkContains("iOS FirestorePaths.swift", iosCollections, `"${value}"`, `collection ${key}`);
}

// 2. Check Convenience Fee rates parity across Contract, Backend (contract.js + walletUpi.js), Android, and iOS
const backendFees = read("backend/merchant247-proxy/walletUpi.js");
const backendContract = read("backend/merchant247-proxy/contract.js");
const androidFees = read("app/src/main/java/com/example/merchant247/ConvenienceFeeCatalog.kt");
const iosFees = read("ios/Sources/FinMoneyShared/Domain/ConvenienceFeeCatalog.swift");

checkContains("Backend walletUpi.js", backendFees, `getConvenienceFeeRates`, "contract.js fee loader");

for (const [method, cfg] of Object.entries(contract.convenienceFeeRates)) {
  checkContains("Backend contract.js", backendContract, `${method}:`, `fee method ${method}`);
  checkContains("Android ConvenienceFeeCatalog.kt", androidFees, `apiCode = "${method}"`, `fee method ${method}`);
  checkContains("iOS ConvenienceFeeCatalog.swift", iosFees, `"${method}"`, `fee method ${method}`);
  const rateStr = String(cfg.ratePercent);
  const contractRateStr = Number.isInteger(cfg.ratePercent) ? `${cfg.ratePercent}.0` : rateStr;
  checkContains("Backend contract.js", backendContract, contractRateStr, `rate ${contractRateStr} for ${method}`);
  checkContains("Android ConvenienceFeeCatalog.kt", androidFees, rateStr, `rate ${rateStr} for ${method}`);
  checkContains("iOS ConvenienceFeeCatalog.swift", iosFees, rateStr, `rate ${rateStr} for ${method}`);
}

// 3. Check core brand hex design tokens parity across Contract, Android, and iOS
const androidColors = read("app/src/main/java/com/example/ui/theme/Color.kt").toUpperCase();
const iosColors = read("ios/Sources/FinMoneyShared/Theme/FinMoneyTheme.swift").toUpperCase();

for (const token of ["indBlue", "indNavyHeader", "indBackground", "indSurface", "indGreen", "indRed", "indAmber"]) {
  const hex = contract.designTokens[token].replace("#", "").toUpperCase();
  checkContains("Android Color.kt", androidColors, `0XFF${hex}`, `color ${token}`);
  checkContains("iOS FinMoneyTheme.swift", iosColors, `0X${hex}`, `color ${token}`);
}

// 4. Check backend single-source contract endpoint & Dockerfile coverage
const serverJs = read("backend/merchant247-proxy/server.js");
checkContains("Backend server.js", serverJs, `"/config/contract"`, "shared contract endpoint");
checkContains("Backend server.js", serverJs, `getAllowedProxyRoutes`, "shared allowlisted routes");

for (const dockerfilePath of ["Dockerfile", "backend/merchant247-proxy/Dockerfile"]) {
  const df = read(dockerfilePath);
  checkContains(dockerfilePath, df, "contract.js", "contract.js COPY");
  checkContains(dockerfilePath, df, "legal.js", "legal.js COPY");
  checkContains(dockerfilePath, df, "walletUpi.js", "walletUpi.js COPY");
}

// 5. Check Android Firestore repositories use centralized FirestoreCollections constants
const chitRepo = read("app/src/main/java/com/example/data/remote/ChitFirestoreRepository.kt");
const bankSyncMgr = read("app/src/main/java/com/example/service/BankSyncManager.kt");
checkContains("ChitFirestoreRepository.kt", chitRepo, "FirestoreCollections.CHITS", "centralized CHITS collection");
checkContains("BankSyncManager.kt", bankSyncMgr, "FirestoreCollections.EXPENSES", "centralized EXPENSES collection");
for (const [label, code, literal] of [
  ["ChitFirestoreRepository.kt", chitRepo, `.collection("chits")`],
  ["BankSyncManager.kt", bankSyncMgr, `.collection("users")`],
  ["BankSyncManager.kt", bankSyncMgr, `.collection("expenses")`]
]) {
  if (code.includes(literal)) {
    errors.push(`[${label}] Hardcoded Firestore collection literal found: ${literal}`);
  }
}

// 6. Check App Store / Play Store compliance parity (legal pages, iOS manifest, account deletion)
checkContains("Backend server.js", serverJs, `"/legal/privacy"`, "privacy policy endpoint");
checkContains("Backend server.js", serverJs, `"/legal/terms"`, "terms endpoint");
checkContains("Backend server.js", serverJs, `"/legal/support"`, "support/account deletion endpoint");

const privacyManifest = read("ios/App/PrivacyInfo.xcprivacy");
const iosInfoPlist = read("ios/App/Info.plist");
const iosProjectYml = read("ios/project.yml");
checkContains("iOS PrivacyInfo.xcprivacy", privacyManifest, "CA92.1", "UserDefaults API reason");
checkContains("iOS Info.plist", iosInfoPlist, "ITSAppUsesNonExemptEncryption", "export compliance flag");
checkContains("iOS project.yml", iosProjectYml, contract.iosBundleId, "iOS bundle identifier");

const androidProfile = read("app/src/main/java/com/example/ui/screens/UserProfileScreen.kt");
const iosProfile = read("ios/Sources/FinMoneyApp/Views/UserProfileView.swift");
checkContains("Android UserProfileScreen.kt", androidProfile, "Delete Account & Cloud Data", "in-app account deletion");
checkContains("iOS UserProfileView.swift", iosProfile, "Delete Account & Cloud Data", "in-app account deletion");

// 7. Check Shared On-Device SLM Model JSON byte-for-byte parity & non-blocking hooks
const canonicalSlm = read("shared/ml-model/finmoney_sms_slm_v1.json");
const androidSlm = read("app/src/main/assets/finmoney_sms_slm_v1.json");
const iosSlm = read("ios/Sources/FinMoneyShared/Resources/finmoney_sms_slm_v1.json");
if (canonicalSlm !== androidSlm) {
  errors.push("[Android finmoney_sms_slm_v1.json] Differs from canonical shared/ml-model/finmoney_sms_slm_v1.json");
}
if (canonicalSlm !== iosSlm) {
  errors.push("[iOS finmoney_sms_slm_v1.json] Differs from canonical shared/ml-model/finmoney_sms_slm_v1.json");
}
const slmBytes = Buffer.byteLength(canonicalSlm, "utf8");
if (slmBytes > 64 * 1024) {
  errors.push(`[Shared SLM JSON] Unexpectedly large model footprint (${slmBytes} bytes > 64KB)`);
}
const iosPackage = read("ios/Package.swift");
checkContains("iOS Package.swift", iosPackage, `.process("Resources")`, "FinMoneyShared SLM Resources bundle");
const androidListener = read("app/src/main/java/com/example/service/BankNotificationListenerService.kt");
checkContains("Android BankNotificationListenerService.kt", androidListener, "BankSyncManager.enqueueNotification", "non-blocking notification dispatch");
const androidApp = read("app/src/main/java/com/example/FinMoneyApplication.kt");
checkContains("Android FinMoneyApplication.kt", androidApp, "OnDeviceMessageSlmEngine.onTrimMemory", "low-memory weight eviction hook");
checkContains("Android FinMoneyApplication.kt", androidApp, "OnDeviceGenAiLlmEngine.onTrimMemory", "Gemini Nano client trim/close hook");

const androidGenAiLlm = read("app/src/main/java/com/example/service/ai/OnDeviceGenAiLlmEngine.kt");
checkContains("Android OnDeviceGenAiLlmEngine.kt", androidGenAiLlm, "DecisionMaking.getClient()", "real on-device ML Kit GenAI Decision API");
checkContains("Android OnDeviceGenAiLlmEngine.kt", androidGenAiLlm, "Generation.getClient()", "real on-device ML Kit GenAI Prompt API");
checkContains("Android OnDeviceGenAiLlmEngine.kt", androidGenAiLlm, "judgeDuplicatePair", "on-device Gemini Nano semantic duplicate check");

const androidSlmEngine = read("app/src/main/java/com/example/service/ai/OnDeviceMessageSlmEngine.kt");
const iosSlmEngine = read("ios/Sources/FinMoneyShared/Domain/FinMoneyOnDeviceSlm.swift");
checkContains("Android OnDeviceMessageSlmEngine.kt", androidSlmEngine, "needsLlmReview", "high-recall LLM escalation flag");
checkContains("Android OnDeviceMessageSlmEngine.kt", androidSlmEngine, "isSecondaryConfirmation", "SLM secondary confirmation flag");
checkContains("iOS FinMoneyOnDeviceSlm.swift", iosSlmEngine, "needsLlmReview", "high-recall LLM escalation flag");
checkContains("iOS FinMoneyOnDeviceSlm.swift", iosSlmEngine, "isSecondaryConfirmation", "SLM secondary confirmation flag");
checkContains("iOS FinMoneyOnDeviceSlm.swift", iosSlmEngine, "FoundationModels", "Apple on-device FoundationModels integration");
checkContains("iOS FinMoneyOnDeviceSlm.swift", iosSlmEngine, "judgeSemanticDuplicate", "Apple FoundationModels semantic duplicate check");

// 8. Check Reusable Box-Only OTP & SMS Auto-Read Parity across Android and iOS
const androidOtpInput = read("app/src/main/java/com/example/ui/components/FinOtpCodeInput.kt");
const androidOtpAutoFill = read("app/src/main/java/com/example/util/SmsOtpAutoFillEffect.kt");
const androidAuthScreen = read("app/src/main/java/com/example/ui/screens/AuthScreen.kt");
const androidPhoneDialog = read("app/src/main/java/com/example/ui/components/PhoneVerificationDialog.kt");
const iosComponents = read("ios/Sources/FinMoneyShared/Theme/FinMoneyComponents.swift");

checkContains("Android FinOtpCodeInput.kt", androidOtpInput, "fun FinOtpCodeInput(", "reusable OTP box component");
checkContains("Android SmsOtpAutoFillEffect.kt", androidOtpAutoFill, "startSmsUserConsent", "zero-permission SMS User Consent autofill");
checkContains("Android AuthScreen.kt", androidAuthScreen, "FinOtpCodeInput(", "box-only OTP input in login screen");
checkContains("Android AuthScreen.kt", androidAuthScreen, "SmsOtpAutoFillEffect(", "SMS auto-read effect in login screen");
if (androidAuthScreen.includes(`placeholder = { Text("000000"`)) {
  errors.push("[Android AuthScreen.kt] Duplicate 000000 OutlinedTextField placeholder should remain removed");
}
checkContains("Android PhoneVerificationDialog.kt", androidPhoneDialog, "FinOtpCodeInput(", "box-only OTP input in verification dialog");
checkContains("Android PhoneVerificationDialog.kt", androidPhoneDialog, "SmsOtpAutoFillEffect(", "SMS auto-read effect in verification dialog");
checkContains("iOS FinMoneyComponents.swift", iosComponents, "public struct FinOtpCodeField", "reusable iOS OTP box component");
checkContains("iOS FinMoneyComponents.swift", iosComponents, ".textContentType(.oneTimeCode)", "iOS SMS QuickType oneTimeCode autofill");
checkContains("iOS UserProfileView.swift", iosProfile, "FinOtpCodeField(", "box-only OTP input in iOS profile verification");

// 9. Check CRED-style Bank/Card Logos, CardNetwork, Account Intelligence & Self-Learning Auto-Categorization Parity
const androidAcctEngine = read("app/src/main/java/com/example/ui/analytics/AnalyticsAccountIntelligenceEngine.kt");
const iosAcctEngine = read("ios/Sources/FinMoneyShared/Domain/AnalyticsAccountIntelligenceEngine.swift");
checkContains("Android AnalyticsAccountIntelligenceEngine.kt", androidAcctEngine, "enum class CardNetwork", "CardNetwork enum");
checkContains("Android AnalyticsAccountIntelligenceEngine.kt", androidAcctEngine, "detectCardNetwork", "card network detection");
checkContains("iOS AnalyticsAccountIntelligenceEngine.swift", iosAcctEngine, "public enum CardNetwork", "CardNetwork enum");
checkContains("iOS AnalyticsAccountIntelligenceEngine.swift", iosAcctEngine, "detectCardNetwork", "card network detection");

const androidAccountsUi = read("app/src/main/java/com/example/ui/analytics/AnalyticsAccountsAndP2pSection.kt");
const iosAccountsUi = read("ios/Sources/FinMoneyApp/Views/AnalyticsAccountsAndP2pSection.swift");
const iosBrandLogos = read("ios/Sources/FinMoneyShared/Theme/FinMoneyBrandLogos.swift");
checkContains("Android AnalyticsAccountsAndP2pSection.kt", androidAccountsUi, "CardNetworkLogoBadge", "CRED-style card network logo badge");
checkContains("Android AnalyticsAccountsAndP2pSection.kt", androidAccountsUi, "BrandLogoView", "authentic bank logo badge");
checkContains("iOS AnalyticsAccountsAndP2pSection.swift", iosAccountsUi, "CardNetworkLogoBadge", "CRED-style card network logo badge");
checkContains("iOS AnalyticsAccountsAndP2pSection.swift", iosAccountsUi, "FinBrandLogoView", "authentic bank logo badge");
checkContains("iOS FinMoneyBrandLogos.swift", iosBrandLogos, "public struct EmvMetallicChipView", "EMV metallic chip graphic");

const androidLearning = read("app/src/main/java/com/example/learning/AdaptiveLearningEngine.kt");
const iosLearning = read("ios/Sources/FinMoneyShared/Domain/AdaptiveLearningEngine.swift");
const androidEntry = read("app/src/main/java/com/example/ui/screens/CommonEntryScreen.kt");
const iosEntry = read("ios/Sources/FinMoneyApp/Views/CommonEntrySheet.swift");
for (const marker of ["suggestCategoryForTitleInput", "applyLearnedCategoryToNewDebit", "learnFromIncomeModification", "inferLearnedIncomeCategory"]) {
  checkContains("Android AdaptiveLearningEngine.kt", androidLearning, marker, `learning API ${marker}`);
  checkContains("iOS AdaptiveLearningEngine.swift", iosLearning, marker, `learning API ${marker}`);
}
checkContains("Android CommonEntryScreen.kt", androidEntry, "suggestCategoryForTitleInput", "live auto-categorization in entry form");
checkContains("iOS CommonEntrySheet.swift", iosEntry, "suggestCategoryForTitleInput", "live auto-categorization in entry form");

if (errors.length > 0) {
  console.error("Cross-platform parity check FAILED:");
  for (const err of errors) console.error(" - " + err);
  process.exit(1);
}

console.log(
  `Cross-platform parity OK: ${Object.keys(contract.firebase.collections).length} Firestore collections, ` +
  `${Object.keys(contract.convenienceFeeRates).length} fee rules, ` +
  `7 core theme tokens, contract.js, Dockerfiles, databaseId, /config/contract, ` +
  `shared SLM (${(slmBytes / 1024).toFixed(1)} KB), OTP boxes + SMS auto-fill, CRED-style bank/card logos, self-learning auto-categorization, and store compliance verified across Backend, Android, and iOS.`
);

