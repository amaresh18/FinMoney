# FinMoney Android ↔ iOS Parity Checklist

Update this checklist whenever making a change so both apps stay in sync.

| Area | Shared Source | Android (`app/`) | iOS (`ios/`) | Notes |
| --- | --- | --- | --- | --- |
| Proxy API (BBPS, Recharge, CIBIL, Wallet) | `backend/merchant247-proxy/` | `Merchant247ApiService.kt` | `Merchant247ApiClient.swift` | One server fix applies to both |
| Firestore Schema & Rules | `firestore.rules`, `firebase-blueprint.json` | `UserCloudDataRepository.kt` | `FirestorePaths.swift` | Bind `FirebaseFirestore` Swift SDK on Xcode |
| Design Tokens & Theme | `shared/api-contract/finmoney_contract.json` | `ui/theme/Color.kt` | `FinMoneyTheme.swift` | Pearl White + Midnight Navy + Emerald |
| Auto-Sizing Currency Text | `AutoSizeAmountText` pattern | `AppComponents.kt` | `AutoSizeAmountText` in `FinMoneyTheme.swift` | Prevents title letter-stacking |
| Loan Ledger Math | `domainInvariants` | `LoanLedgerMath.kt` | `LoanLedgerMath.swift` | Verified by parity tests |
| Loan Party Auth & Lifecycle | `domainInvariants` | `ValidateLoanLifecycleUseCase.kt` | `ValidateLoanLifecycle.swift` | Creator vs counterparty rules |
| Budget Health Calculation | `domainInvariants` | `CalculateBudgetHealthUseCase.kt` | `CalculateBudgetHealth.swift` | Safe daily spend & savings rate |
| Bottom Navigation (Home, Lent, +, Analytics, Bills) | `navigationTabs` | `MainScreen.kt` | `MainTabView.swift` | Same 4 tabs + centered Quick-Add `+` |
| Dashboard Screen | — | `DashboardScreen.kt` | `DashboardView.swift` | Hero card, filters, Group by / List view |
| Lent & Borrowed + Phone OTP Gate | — | `LentBorrowedScreen.kt` | `LentBorrowedView.swift` | Phone verification gate + net balances |
| Analytics Screen | — | `AnalyticsScreen.kt` | `AnalyticsView.swift` | Budget health + category breakdown |
| Bills & Recharges Hub | `backend/merchant247-proxy/` | `Merchant247HubScreen.kt`, `MyBillsScreen.kt` | `BillsAndServicesView.swift` | BBPS, Offline BBPS, Recharge, CIBIL |
| Common Entry Sheet (Expense/Income) | — | `CommonEntryScreen.kt` | `CommonEntrySheet.swift` | Create & edit expenses/income |
| Pending Transactions & Approvals | — | `PendingTransactionsScreen.kt` | `PendingTransactionsView.swift` | Pending inbox & loan alerts |
| Profile & Settings | — | `UserProfileScreen.kt` | `UserProfileView.swift` | Keeps Rate FinMoney; excludes removed hub/links |
| Biometric Lock | — | `BiometricPrompt` | `LocalAuthentication` (Face ID / Touch ID) | Native platform equivalent |
| Bank Transaction Auto-Capture | — | NotificationListenerService + Gmail | Gmail / CSV / Manual Entry | iOS disallows reading other apps' SMS/notifications |
