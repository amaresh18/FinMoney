# FinMoney Cross-Platform Architecture (Android + iOS + Shared Backend)

This repository uses a single shared backend and contract so fixing a backend bug, Firestore rule, or business rule resolves issues on **both Android and iOS**.

## Repository Layout

- `backend/merchant247-proxy/` — **Single shared server backend** (Node.js/Express static-IP proxy, Firebase Auth token verification, Merchant247 BBPS/Recharge/CIBIL routes, Razorpay wallet load, webhooks). Both Android and iOS call these exact endpoints.
- `firestore.rules` & `firebase-blueprint.json` — **Single shared cloud database schema & zero-trust security rules**.
- `shared/api-contract/finmoney_contract.json` — Canonical contract for endpoints, Firestore collections, design tokens, tabs, and loan/budget invariants.
- `app/` — Android app (Kotlin + Jetpack Compose).
- `ios/` — Native iOS replica (Swift + SwiftUI, mirroring Android's MVVM structure, colors, screens, and domain logic).

## Single-Fix Rule for Both Devices

1. **Server / Payments / BBPS / Webhooks**: Fix inside `backend/merchant247-proxy/`. Both apps inherit the fix immediately after redeploying the proxy.
2. **Database Access / Sync Schema**: Fix inside `firestore.rules` and `firebase-blueprint.json`, then mirror field additions in `app/.../FinModels.kt` and `ios/Sources/FinMoneyShared/Models/FinModels.swift`.
3. **Domain Rules (Loan Math, Lifecycle Auth, Budget Health)**: Update both `app/src/main/java/com/example/domain/usecase/` and `ios/Sources/FinMoneyShared/Domain/` together and run both unit test suites (`SleekTransactionCardTest` / `LoanLedgerMath` tests on Android and `DomainParityTests` on iOS).
4. **UI & Features**: Update `app/src/main/java/com/example/ui/` and the matching SwiftUI view in `ios/Sources/FinMoneyApp/Views/` together. Track status in `SHARED_PARITY_CHECKLIST.md`.

## Future Optional Upgrade: Kotlin Multiplatform (KMP)

When you are ready to compile `domain/usecase/` once into both Android and iOS binaries on a macOS machine (or Codemagic `mac_mini_m2`), extract the pure-Kotlin files (`LoanLedgerMath`, `LoanPartyAuth`, `ValidateLoanLifecycleUseCase`, `CalculateBudgetHealthUseCase`, `BbpsBillHelpers`, `ConvenienceFeeCatalog`, `BbpsErrorMessages`) into a KMP `:shared` module producing an `.xcframework` imported directly by `ios/`.
