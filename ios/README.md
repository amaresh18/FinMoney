# FinMoney iOS Replica

Native SwiftUI replica of the FinMoney Android app sharing the exact same Node.js backend (`backend/merchant247-proxy/`) and Firebase Firestore schema (`firebase-blueprint.json` + `firestore.rules`).

## Build & Run on macOS (Xcode 15+ / iOS 16+)

1. Open `ios/Package.swift` in Xcode on macOS (or add as a local Swift Package inside your `.xcodeproj`).
2. Copy `ios/Config/FinMoney.xcconfig.example` to `ios/Config/FinMoney.xcconfig` and set `MERCHANT247_BASE_URL` to your deployed `backend/merchant247-proxy` HTTPS URL.
3. Add `GoogleService-Info.plist` from the same Firebase project used by Android, uncomment `firebase-ios-sdk` and `GoogleSignIn-iOS` in `Package.swift`, and implement `FinMoneyCloudRepository` using `FirebaseFirestore`.
4. Run parity unit tests on macOS:
   ```bash
   swift test --package-path ios
   ```

## CI Build (Codemagic Free Tier)

The `ios-parity-check` workflow in `codemagic.yaml` runs `swift test` on `instance_type: mac_mini_m2`.

## Known iOS Platform Differences

- **SMS / Bank Notification Auto-Capture**: Apple iOS does not allow third-party apps to read other apps' bank SMS or push notifications in the background. On iOS, users track transactions via manual entry, statement/CSV import, or server-side Gmail sync.
- **Biometrics**: Uses Face ID / Touch ID (`LocalAuthentication`) instead of Android `BiometricPrompt`.
- **Payments**: Calls the same `backend/merchant247-proxy` endpoints for Razorpay order creation, BBPS fetch/pay, Mobile Recharge, and CIBIL quotes.
