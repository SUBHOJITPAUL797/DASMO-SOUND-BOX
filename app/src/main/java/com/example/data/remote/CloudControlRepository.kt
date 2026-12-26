package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import com.example.BuildConfig
import com.example.util.AdminAuthManager
import com.example.util.AppShareHelper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import java.util.UUID

class CloudControlRepository(private val context: Context) {

    private val databaseId: String by lazy { resolveDatabaseId() }

    @SuppressLint("DiscouragedApi")
    private fun resolveDatabaseId(): String {
        val resId = context.resources.getIdentifier(
            "firestore_database_id",
            "string",
            context.packageName
        )
        if (resId == 0) {
            throw IllegalStateException("Firebase database configuration is missing.")
        }
        return context.getString(resId)
    }

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(databaseId)
    }

    private val auth: FirebaseAuth
        get() = FirebaseAuth.getInstance()

    companion object {
        const val USERS_COLLECTION = "users"
        const val SESSIONS_SUBCOLLECTION = "sessions"
        const val APP_CONFIG_COLLECTION = "app_config"
        const val RELEASE_CONFIG_DOC_ID = "release"
        const val SHARE_EVENTS_COLLECTION = "share_events"
    }

    private fun requireAdmin(): Result<String> {
        val currentUser = auth.currentUser
        if (!AdminAuthManager.isAdmin(currentUser)) {
            return Result.failure(SecurityException("Access denied."))
        }
        return Result.success(currentUser?.email ?: AdminAuthManager.ADMIN_EMAIL)
    }

    /**
     * Upserts the signed-in user's device profile and logs a session event.
     * Never modifies accessStatus, role, blockedReason, or lockedFeatures on existing docs
     * so Firestore rules always accept owner updates cleanly.
     */
    suspend fun syncCurrentUser(
        eventType: String = SessionEventType.APP_OPEN,
        shopName: String = ""
    ): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        val docPath = "$USERS_COLLECTION/$uid"
        val userRef = firestore.collection(USERS_COLLECTION).document(uid)
        val device = DeviceInfoHelper.capture()
        val email = (user.email ?: "").trim().take(254)
        val displayName = (user.displayName ?: email.substringBefore("@")).ifBlank { "User" }.take(120)
        val photoUrl = user.photoUrl?.toString()?.takeIf { it.isNotBlank() }?.take(500)
        val cleanShop = shopName.trim().take(120)
        val isAdminUser = AdminAuthManager.isAdmin(user)

        return try {
            val existing = userRef.get().await()
            if (!existing.exists()) {
                val createPayload = mutableMapOf<String, Any?>(
                    "uid" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "deviceManufacturer" to device.manufacturer,
                    "deviceModel" to device.model,
                    "deviceBrand" to device.brand,
                    "androidVersion" to device.androidVersion,
                    "sdkInt" to device.sdkInt,
                    "appVersionName" to device.appVersionName,
                    "appVersionCode" to device.appVersionCode,
                    "locale" to device.locale,
                    "shopName" to cleanShop.ifBlank { null },
                    "accessStatus" to AccessStatus.ACTIVE,
                    "role" to if (isAdminUser) UserRole.ADMIN else UserRole.USER,
                    "lockedFeatures" to emptyList<String>(),
                    "loginCount" to 1L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                userRef.set(createPayload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any?>(
                    "email" to email,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "deviceManufacturer" to device.manufacturer,
                    "deviceModel" to device.model,
                    "deviceBrand" to device.brand,
                    "androidVersion" to device.androidVersion,
                    "sdkInt" to device.sdkInt,
                    "appVersionName" to device.appVersionName,
                    "appVersionCode" to device.appVersionCode,
                    "locale" to device.locale,
                    "shopName" to cleanShop.ifBlank { null },
                    "loginCount" to FieldValue.increment(1L),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                userRef.update(updatePayload).await()
            }

            // Record immutable session event under /users/{uid}/sessions/{sessionId}
            val sessionId = "s_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
            val sessionPath = "$USERS_COLLECTION/$uid/$SESSIONS_SUBCOLLECTION/$sessionId"
            try {
                val sessionPayload = mapOf(
                    "userId" to uid,
                    "email" to email,
                    "deviceSummary" to device.summary(),
                    "deviceModel" to device.model,
                    "androidVersion" to device.androidVersion,
                    "sdkInt" to device.sdkInt,
                    "appVersionName" to device.appVersionName,
                    "appVersionCode" to device.appVersionCode,
                    "eventType" to eventType,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                userRef.collection(SESSIONS_SUBCOLLECTION).document(sessionId).set(sessionPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FirestoreErrorHandler.handleFirestoreError(e, OperationType.CREATE, sessionPath)
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Logs a share interaction (link, APK, or copy) into /share_events.
     */
    suspend fun logShareEvent(method: String): Result<Unit> {
        val user = auth.currentUser ?: return Result.success(Unit)
        val safeMethod = when (method) {
            ShareMethod.LINK, ShareMethod.APK, ShareMethod.COPY_LINK -> method
            else -> ShareMethod.LINK
        }
        val eventId = "sh_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val path = "$SHARE_EVENTS_COLLECTION/$eventId"
        return try {
            val payload = mapOf(
                "userId" to user.uid,
                "email" to (user.email ?: "").trim().take(254),
                "shareMethod" to safeMethod,
                "appVersionName" to BuildConfig.VERSION_NAME.take(40),
                "appVersionCode" to BuildConfig.VERSION_CODE.coerceIn(1, 100000),
                "createdAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(SHARE_EVENTS_COLLECTION).document(eventId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Observes the currently signed-in user's account document for real-time access control
     * (blocks, future per-user feature locks) with ESTIMATE server timestamps.
     */
    fun observeCurrentUser(uid: String): Flow<UserAccount?> {
        if (uid.isBlank()) return flowOf(null)
        val path = "$USERS_COLLECTION/$uid"
        return callbackFlow {
            val registration = firestore.collection(USERS_COLLECTION)
                .document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handleFirestoreError(error, OperationType.GET, path)
                        trySend(null)
                        return@addSnapshotListener
                    }
                    val account = snapshot?.toObject(
                        UserAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    trySend(account)
                }
            awaitClose { registration.remove() }
        }
    }

    /**
     * Observes global app release & maintenance configuration (/app_config/release).
     */
    fun observeReleaseConfig(): Flow<AppReleaseConfig?> {
        val path = "$APP_CONFIG_COLLECTION/$RELEASE_CONFIG_DOC_ID"
        return callbackFlow {
            val registration = firestore.collection(APP_CONFIG_COLLECTION)
                .document(RELEASE_CONFIG_DOC_ID)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handleFirestoreError(error, OperationType.GET, path)
                        trySend(null)
                        return@addSnapshotListener
                    }
                    val config = snapshot?.toObject(
                        AppReleaseConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    trySend(config)
                }
            awaitClose { registration.remove() }
        }
    }

    // ==================== ADMIN-ONLY OPERATIONS ====================

    fun observeAllUsers(): Flow<List<UserAccount>> {
        if (!AdminAuthManager.isCurrentUserAdmin()) return flowOf(emptyList())
        return callbackFlow {
            val registration = firestore.collection(USERS_COLLECTION)
                .orderBy("lastSeenAt", Query.Direction.DESCENDING)
                .limit(200)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handleFirestoreError(
                            error, OperationType.LIST, USERS_COLLECTION
                        )
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(
                            UserAccount::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.orEmpty()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeUserSessions(targetUid: String): Flow<List<UserSessionLog>> {
        if (!AdminAuthManager.isCurrentUserAdmin() || targetUid.isBlank()) {
            return flowOf(emptyList())
        }
        val path = "$USERS_COLLECTION/$targetUid/$SESSIONS_SUBCOLLECTION"
        return callbackFlow {
            val registration = firestore.collection(USERS_COLLECTION)
                .document(targetUid)
                .collection(SESSIONS_SUBCOLLECTION)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, path)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(
                            UserSessionLog::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.orEmpty()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeShareEvents(): Flow<List<ShareEvent>> {
        if (!AdminAuthManager.isCurrentUserAdmin()) return flowOf(emptyList())
        return callbackFlow {
            val registration = firestore.collection(SHARE_EVENTS_COLLECTION)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(150)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        FirestoreErrorHandler.handleFirestoreError(
                            error, OperationType.LIST, SHARE_EVENTS_COLLECTION
                        )
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(
                            ShareEvent::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.orEmpty()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    suspend fun setUserAccessStatus(
        targetUid: String,
        blocked: Boolean,
        internalReason: String = ""
    ): Result<Unit> {
        requireAdmin().onFailure { return Result.failure(it) }
        val path = "$USERS_COLLECTION/$targetUid"
        return try {
            val updates = mapOf<String, Any>(
                "accessStatus" to if (blocked) AccessStatus.BLOCKED else AccessStatus.ACTIVE,
                "blockedReason" to if (blocked) internalReason.trim().take(200) else "",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(USERS_COLLECTION).document(targetUid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateUserLockedFeatures(
        targetUid: String,
        lockedFeatures: List<String>
    ): Result<Unit> {
        requireAdmin().onFailure { return Result.failure(it) }
        val path = "$USERS_COLLECTION/$targetUid"
        val cleanList = lockedFeatures.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(25)
        return try {
            val updates = mapOf<String, Any>(
                "lockedFeatures" to cleanList,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(USERS_COLLECTION).document(targetUid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveReleaseConfig(config: AppReleaseConfig): Result<Unit> {
        val adminEmail = requireAdmin().getOrElse { return Result.failure(it) }
        val path = "$APP_CONFIG_COLLECTION/$RELEASE_CONFIG_DOC_ID"
        val cleanDiscontinued = config.discontinuedVersions
            .filter { it >= 1 && it <= 100000 }
            .distinct()
            .sorted()
            .take(50)
        return try {
            val payload = mapOf<String, Any>(
                "latestVersionCode" to config.latestVersionCode.coerceIn(1, 100000),
                "latestVersionName" to config.latestVersionName.trim().ifBlank { BuildConfig.VERSION_NAME }.take(40),
                "minSupportedVersionCode" to config.minSupportedVersionCode.coerceIn(0, 100000),
                "forceUpdateEnabled" to config.forceUpdateEnabled,
                "appEnabled" to config.appEnabled,
                "discontinuedVersions" to cleanDiscontinued,
                "updateTitle" to config.updateTitle.trim().ifBlank { "Update Required" }.take(120),
                "updateMessage" to config.updateMessage.trim().take(500),
                "shareUrl" to config.shareUrl.trim().ifBlank { AppShareHelper.DEFAULT_SHARE_URL }.take(300),
                "apkDownloadUrl" to config.apkDownloadUrl.trim().take(400),
                "updatedBy" to adminEmail.take(254),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(APP_CONFIG_COLLECTION)
                .document(RELEASE_CONFIG_DOC_ID)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }
}
