package com.example.cloud

import android.util.Log
import com.example.data.model.UserProfile
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * User-scoped cloud documents under users/{firebaseUid}/...
 */
class UserCloudDataRepository(
    private val firestore: FirebaseFirestore = try {
        FirebaseFirestore.getInstance(FirestoreCollections.DATABASE_ID)
    } catch (_: Exception) {
        FirebaseFirestore.getInstance()
    }
) {

    suspend fun upsertUserProfileSnapshot(context: CloudUserContext, profile: UserProfile): Result<Unit> {
        if (!context.canSyncToCloud) {
            return Result.failure(IllegalStateException("Cloud sync requires a signed-in Firebase user."))
        }
        return try {
            val payload = hashMapOf<String, Any>(
                "userId" to context.userId,
                "name" to profile.name,
                "email" to context.email,
                "phone" to context.phone10,
                "phoneVerified" to profile.isOtpVerified,
                "emailVerified" to profile.isEmailVerified,
                "currencySymbol" to profile.currencySymbol,
                "monthlyBudget" to profile.monthlyBudget,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val merge = SetOptions.merge()
            firestore.collection(FirestoreCollections.USERS).document(context.userId).set(payload, merge).await()
            firestore.collection(FirestoreCollections.USERS).document(context.userId)
                .collection(FirestoreCollections.ACCOUNT)
                .document("profile")
                .set(payload, merge)
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Profile cloud upsert failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun writeUserDocument(
        context: CloudUserContext,
        subcollection: String,
        documentId: String,
        data: Map<String, Any?>,
        legacyCollections: List<String> = emptyList()
    ): Result<Unit> {
        if (!context.canSyncToCloud) {
            return Result.failure(IllegalStateException("Cloud sync requires a signed-in Firebase user."))
        }
        return try {
            val enriched = data.toMutableMap()
            enriched.putAll(context.ownerFields())
            enriched["cloudSyncedAt"] = System.currentTimeMillis()
            val merge = SetOptions.merge()
            firestore.collection(FirestoreCollections.USERS).document(context.userId)
                .collection(subcollection)
                .document(documentId)
                .set(enriched, merge)
                .await()
            for (legacy in legacyCollections) {
                firestore.collection(legacy).document(documentId).set(enriched, merge).await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "User cloud write failed ($subcollection/$documentId): ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteUserDocument(
        context: CloudUserContext,
        subcollection: String,
        documentId: String,
        legacyCollections: List<String> = emptyList()
    ): Result<Unit> {
        if (!context.canSyncToCloud) {
            return Result.failure(IllegalStateException("Cloud sync requires a signed-in Firebase user."))
        }
        return try {
            firestore.collection(FirestoreCollections.USERS).document(context.userId)
                .collection(subcollection)
                .document(documentId)
                .delete()
                .await()
            val tombstone = hashMapOf<String, Any>(
                "isDeleted" to true,
                "deletedAt" to System.currentTimeMillis()
            )
            firestore.collection(FirestoreCollections.USERS).document(context.userId)
                .collection(subcollection)
                .document(documentId)
                .set(tombstone, SetOptions.merge())
                .await()
            for (legacy in legacyCollections) {
                try {
                    firestore.collection(legacy).document(documentId).delete().await()
                } catch (_: Exception) {}
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "User cloud delete failed ($subcollection/$documentId): ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun writePhoneInbox(phone10: String, documentId: String, data: Map<String, Any?>): Result<Unit> {
        if (phone10.length != 10 || documentId.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid inbox address"))
        }
        return try {
            firestore.collection(FirestoreCollections.LOAN_INBOX_BY_PHONE)
                .document(phone10)
                .collection(FirestoreCollections.ITEMS)
                .document(documentId)
                .set(data, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Phone inbox write failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deletePhoneInboxItem(phone10: String, documentId: String): Result<Unit> {
        if (phone10.length != 10 || documentId.isBlank()) return Result.success(Unit)
        return try {
            firestore.collection(FirestoreCollections.LOAN_INBOX_BY_PHONE)
                .document(phone10)
                .collection(FirestoreCollections.ITEMS)
                .document(documentId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Phone inbox delete failed (***${phone10.takeLast(4)}/$documentId): ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun listUserSubcollection(userId: String, subcollection: String): List<Pair<String, Map<String, Any?>>> {
        if (userId.isBlank()) return emptyList()
        return try {
            val snap = firestore.collection(FirestoreCollections.USERS).document(userId)
                .collection(subcollection)
                .get()
                .await()
            snap.documents.map { doc -> doc.id to (doc.data ?: emptyMap()) }
        } catch (e: Exception) {
            Log.w(TAG, "List $subcollection failed: ${e.message}")
            emptyList()
        }
    }

    suspend fun listPhoneInbox(phone10: String): List<Map<String, Any?>> {
        if (phone10.length != 10) return emptyList()
        return try {
            val snap = firestore.collection(FirestoreCollections.LOAN_INBOX_BY_PHONE)
                .document(phone10)
                .collection(FirestoreCollections.ITEMS)
                .get()
                .await()
            snap.documents.map { doc ->
                val map = doc.data.orEmpty().toMutableMap()
                if (!map.containsKey("inviteId")) map["inviteId"] = doc.id
                map
            }
        } catch (e: Exception) {
            Log.w(TAG, "Phone inbox list failed: ${e.message}")
            emptyList()
        }
    }

    fun observePhoneInbox(phone10: String, onUpdate: () -> Unit): ListenerRegistration? {
        if (phone10.length != 10) return null
        return try {
            firestore.collection(FirestoreCollections.LOAN_INBOX_BY_PHONE)
                .document(phone10)
                .collection(FirestoreCollections.ITEMS)
                .addSnapshotListener { snap, error ->
                    if (error != null) {
                        Log.w(TAG, "Phone inbox listener error: ${error.message}")
                        return@addSnapshotListener
                    }
                    if (snap != null && !snap.isEmpty) {
                        onUpdate()
                    }
                }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to attach phone inbox listener: ${e.message}")
            null
        }
    }

    suspend fun deleteAllUserCloudData(uid: String): Result<Unit> {
        if (uid.isBlank()) return Result.success(Unit)
        return try {
            val userSubcollections = listOf(
                FirestoreCollections.ACCOUNT,
                FirestoreCollections.SALARY_RECORDS,
                FirestoreCollections.DEBIT_ITEMS,
                FirestoreCollections.EXPENSES,
                FirestoreCollections.INCOME_RECORDS,
                FirestoreCollections.INCOMES,
                FirestoreCollections.CUSTOM_CATEGORIES,
                FirestoreCollections.LOANS,
                FirestoreCollections.NOTIFICATIONS,
                FirestoreCollections.BANK_TRANSACTIONS,
                FirestoreCollections.CHIT_GROUPS,
                FirestoreCollections.CHITS
            )
            val userRef = firestore.collection(FirestoreCollections.USERS).document(uid)
            for (sub in userSubcollections) {
                try {
                    val snap = userRef.collection(sub).get().await()
                    for (doc in snap.documents) {
                        doc.reference.delete().await()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed clearing subcollection $sub during account deletion: ${e.message}")
                }
            }
            val legacyOwnedCollections = listOf(
                FirestoreCollections.LOANS,
                FirestoreCollections.NOTIFICATIONS,
                FirestoreCollections.DEBIT_ITEMS,
                FirestoreCollections.EXPENSES,
                FirestoreCollections.INCOME_RECORDS,
                FirestoreCollections.INCOMES,
                FirestoreCollections.SALARY_RECORDS,
                FirestoreCollections.CUSTOM_CATEGORIES,
                FirestoreCollections.BANK_TRANSACTIONS
            )
            for (col in legacyOwnedCollections) {
                try {
                    val snap = firestore.collection(col).whereEqualTo("userId", uid).get().await()
                    for (doc in snap.documents) {
                        doc.reference.delete().await()
                    }
                } catch (_: Exception) {}
            }
            try {
                firestore.collection(FirestoreCollections.CHITS)
                    .whereEqualTo("managerUid", uid)
                    .get()
                    .await()
                    .documents
                    .forEach { it.reference.delete().await() }
            } catch (_: Exception) {}
            try {
                firestore.collection(FirestoreCollections.IDENTITY_REGISTRY)
                    .document(FirestoreCollections.USERS)
                    .collection(FirestoreCollections.ENTRIES)
                    .document(uid)
                    .delete()
                    .await()
            } catch (_: Exception) {}
            userRef.delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Cloud account deletion failed: ${e.message}")
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "UserCloudDataRepository"
    }
}
