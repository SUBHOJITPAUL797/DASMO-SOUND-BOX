package com.example.data.remote

import android.os.Build
import androidx.annotation.Keep
import com.example.BuildConfig
import com.example.util.AppShareHelper
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import java.util.Locale

object AccessStatus {
    const val ACTIVE = "ACTIVE"
    const val BLOCKED = "BLOCKED"
}

object UserRole {
    const val USER = "USER"
    const val ADMIN = "ADMIN"
}

object SessionEventType {
    const val SIGN_IN = "SIGN_IN"
    const val APP_OPEN = "APP_OPEN"
    const val SHARE_APP = "SHARE_APP"
    const val UPDATE_PROMPT_SHOWN = "UPDATE_PROMPT_SHOWN"
}

object ShareMethod {
    const val LINK = "LINK"
    const val APK = "APK"
    const val COPY_LINK = "COPY_LINK"
}

data class FeatureFlagDefinition(
    val key: String,
    val label: String,
    val description: String
)

object AppFeatureFlags {
    const val KIOSK_MODE = "kiosk_mode"
    const val APP_LOCK = "app_lock"
    const val ANALYTICS_EXPORT = "analytics_export"
    const val CUSTOM_VOICE = "custom_voice"
    const val KHATA_LEDGER = "khata_ledger"
    const val SMS_DETECTION = "sms_detection"

    val all: List<FeatureFlagDefinition> = listOf(
        FeatureFlagDefinition(KIOSK_MODE, "Kiosk Stand", "Full-screen counter mode"),
        FeatureFlagDefinition(APP_LOCK, "App Lock", "PIN/Pattern lock & intruder selfie"),
        FeatureFlagDefinition(ANALYTICS_EXPORT, "Reports & CSV", "Sales analytics & export"),
        FeatureFlagDefinition(CUSTOM_VOICE, "Custom Voice", "Custom phrases & TTS studio"),
        FeatureFlagDefinition(KHATA_LEDGER, "Khata Ledger", "Customer credit & debit ledger"),
        FeatureFlagDefinition(SMS_DETECTION, "SMS Detection", "Bank credit SMS parsing")
    )
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val deviceManufacturer: String = "",
    val deviceModel: String = "",
    val deviceBrand: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val locale: String = "",
    val shopName: String = "",
    val accessStatus: String = AccessStatus.ACTIVE,
    val blockedReason: String? = null,
    val role: String = UserRole.USER,
    val lockedFeatures: List<String> = emptyList(),
    val loginCount: Long = 1L,
    val createdAt: Timestamp? = null,
    val lastSeenAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun deviceSummary(): String {
        val mfg = deviceManufacturer.trim()
        val model = deviceModel.trim()
        return when {
            mfg.isNotBlank() && model.startsWith(mfg, ignoreCase = true) -> model
            mfg.isNotBlank() && model.isNotBlank() -> "$mfg $model"
            model.isNotBlank() -> model
            else -> "Android Device"
        }.take(120)
    }

    fun isBlocked(): Boolean = accessStatus.equals(AccessStatus.BLOCKED, ignoreCase = true)

    fun isFeatureLocked(featureKey: String): Boolean = lockedFeatures.contains(featureKey)
}

@Keep
@IgnoreExtraProperties
data class UserSessionLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val deviceSummary: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val eventType: String = SessionEventType.APP_OPEN,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppReleaseConfig(
    @DocumentId val id: String = "",
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionName: String = BuildConfig.VERSION_NAME,
    val minSupportedVersionCode: Int = 1,
    val forceUpdateEnabled: Boolean = false,
    val appEnabled: Boolean = true,
    val discontinuedVersions: List<Int> = emptyList(),
    val updateTitle: String = "Update Required",
    val updateMessage: String = "A newer version of Dasmo SoundBox is ready with important security and reliability improvements. Please update to continue.",
    val shareUrl: String = AppShareHelper.DEFAULT_SHARE_URL,
    val apkDownloadUrl: String = "",
    val updatedBy: String = "",
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ShareEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val shareMethod: String = ShareMethod.LINK,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val createdAt: Timestamp? = null
)

data class DeviceSnapshot(
    val manufacturer: String,
    val model: String,
    val brand: String,
    val androidVersion: String,
    val sdkInt: Int,
    val appVersionName: String,
    val appVersionCode: Int,
    val locale: String
) {
    fun summary(): String {
        val cleanMfg = manufacturer.trim()
        val cleanModel = model.trim()
        val device = when {
            cleanMfg.isNotBlank() && cleanModel.startsWith(cleanMfg, ignoreCase = true) -> cleanModel
            cleanMfg.isNotBlank() && cleanModel.isNotBlank() -> "$cleanMfg $cleanModel"
            cleanModel.isNotBlank() -> cleanModel
            else -> "Android Device"
        }
        return "$device • Android $androidVersion".take(160)
    }
}

object DeviceInfoHelper {
    fun capture(): DeviceSnapshot {
        val manufacturer = (Build.MANUFACTURER ?: "Unknown").trim().take(80)
        val model = (Build.MODEL ?: "Unknown").trim().take(120)
        val brand = (Build.BRAND ?: "Unknown").trim().take(80)
        val androidVersion = (Build.VERSION.RELEASE ?: "Unknown").trim().take(40)
        val sdkInt = Build.VERSION.SDK_INT.coerceIn(1, 100)
        val versionName = BuildConfig.VERSION_NAME.trim().ifBlank { "1.0.0" }.take(40)
        val versionCode = BuildConfig.VERSION_CODE.coerceIn(1, 100000)
        val locale = Locale.getDefault().toLanguageTag().ifBlank { "en-IN" }.take(32)
        return DeviceSnapshot(
            manufacturer = manufacturer,
            model = model,
            brand = brand,
            androidVersion = androidVersion,
            sdkInt = sdkInt,
            appVersionName = versionName,
            appVersionCode = versionCode,
            locale = locale
        )
    }
}

sealed interface AppAccessDecision {
    data object Allow : AppAccessDecision
    data object AccountUnavailable : AppAccessDecision
    data object Maintenance : AppAccessDecision
    data class ForceUpdateRequired(
        val config: AppReleaseConfig,
        val isDiscontinued: Boolean
    ) : AppAccessDecision
}

/**
 * Pure policy evaluator so access enforcement logic is deterministic and unit-testable.
 */
object ReleaseEnforcementEvaluator {
    fun evaluate(
        isAdmin: Boolean,
        userAccount: UserAccount?,
        releaseConfig: AppReleaseConfig?,
        currentVersionCode: Int
    ): AppAccessDecision {
        // Admin account always bypasses blocks, maintenance, and version discontinuation
        if (isAdmin) return AppAccessDecision.Allow

        if (userAccount != null && userAccount.isBlocked()) {
            return AppAccessDecision.AccountUnavailable
        }

        if (releaseConfig != null) {
            if (!releaseConfig.appEnabled) {
                return AppAccessDecision.Maintenance
            }

            val isDiscontinued = releaseConfig.discontinuedVersions.contains(currentVersionCode)
            if (isDiscontinued) {
                return AppAccessDecision.ForceUpdateRequired(
                    config = releaseConfig,
                    isDiscontinued = true
                )
            }

            val belowMinimum = releaseConfig.minSupportedVersionCode > 0 &&
                currentVersionCode < releaseConfig.minSupportedVersionCode
            val forceOutdated = releaseConfig.forceUpdateEnabled &&
                releaseConfig.latestVersionCode > currentVersionCode

            if (belowMinimum || forceOutdated) {
                return AppAccessDecision.ForceUpdateRequired(
                    config = releaseConfig,
                    isDiscontinued = false
                )
            }
        }

        return AppAccessDecision.Allow
    }
}
