import Foundation

/// Exact Firestore database ID & collection names matching `shared/api-contract/finmoney_contract.json`,
/// Android `FirestoreCollections.kt`, and `firestore.rules`.
public enum FirestoreCollections {
    public static let databaseId = "ai-studio-android-e20fef11-4f95-4b1d-be45-fa8c63567bfb"

    public static let users = "users"
    public static let account = "account"
    public static let salaryRecords = "salary_records"
    public static let debitItems = "debit_items"
    public static let expenses = "expenses"
    public static let incomeRecords = "income_records"
    public static let incomes = "incomes"
    public static let customCategories = "custom_categories"
    public static let loans = "loans"
    public static let loanInboxByPhone = "loan_inbox_by_phone"
    public static let items = "items"
    public static let notifications = "notifications"
    public static let chitGroups = "chit_groups"
    public static let chits = "chits"
    public static let bankTransactions = "bank_transactions"
    public static let identityRegistry = "identity_registry"
    public static let entries = "entries"
}

/// Platform-agnostic cloud persistence contract for iOS.
/// Bind the concrete `FirebaseFirestore` Swift SDK adapter in the Xcode app target.
public protocol FinMoneyCloudRepository {
    func fetchUserProfile(userId: String) async throws -> UserProfile?
    func fetchDebits(userPhone: String, month: Int, year: Int) async throws -> [DebitItem]
    func saveDebit(_ item: DebitItem, userPhone: String) async throws
    func deleteDebit(cloudId: String) async throws
    func fetchLoans(userPhone: String) async throws -> [LoanTransaction]
    func saveLoan(_ loan: LoanTransaction) async throws
    func fetchNotifications(targetPhone: String) async throws -> [AppNotification]
    func markNotificationRead(cloudId: String) async throws
    func deleteAccountData(userId: String) async throws
}

/// Platform-agnostic SMS Phone OTP verification contract for iOS.
/// Bind the concrete `FirebaseAuth.PhoneAuthProvider` adapter in the Xcode app target.
public protocol FinMoneyPhoneAuthProvider {
    func sendVerificationCode(phoneNumber10Digits: String) async throws -> String
    func verifyCode(verificationId: String, smsCode: String) async throws
}

