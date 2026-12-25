package com.example

import com.example.data.remote.AccessStatus
import com.example.data.remote.AppAccessDecision
import com.example.data.remote.AppReleaseConfig
import com.example.data.remote.ReleaseEnforcementEvaluator
import com.example.data.remote.UserAccount
import com.example.util.AdminAuthManager
import com.example.util.AppShareHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudAccessControlTest {

    @Test
    fun adminCheck_requiresVerifiedExactEmail() {
        assertFalse(AdminAuthManager.isAdmin(null, true))
        assertFalse(AdminAuthManager.isAdmin("", true))
        assertFalse(AdminAuthManager.isAdmin("   ", true))
        assertFalse(AdminAuthManager.isAdmin("other@gmail.com", true))
        assertFalse(AdminAuthManager.isAdmin(AdminAuthManager.ADMIN_EMAIL, false))
        assertTrue(AdminAuthManager.isAdmin(AdminAuthManager.ADMIN_EMAIL, true))
        assertTrue(AdminAuthManager.isAdmin("  SUBHOJITPAUL26042004@GMAIL.COM  ", true))
    }

    @Test
    fun evaluator_adminAlwaysBypassesBlocksMaintenanceAndUpdates() {
        val blockedUser = UserAccount(uid = "a", accessStatus = AccessStatus.BLOCKED)
        val killedConfig = AppReleaseConfig(
            appEnabled = false,
            forceUpdateEnabled = true,
            latestVersionCode = 999,
            minSupportedVersionCode = 999,
            discontinuedVersions = listOf(14)
        )
        val decision = ReleaseEnforcementEvaluator.evaluate(
            isAdmin = true,
            userAccount = blockedUser,
            releaseConfig = killedConfig,
            currentVersionCode = 14
        )
        assertEquals(AppAccessDecision.Allow, decision)
    }

    @Test
    fun evaluator_blocksFlaggedRegularUser() {
        val blockedUser = UserAccount(uid = "u1", accessStatus = AccessStatus.BLOCKED)
        val decision = ReleaseEnforcementEvaluator.evaluate(
            isAdmin = false,
            userAccount = blockedUser,
            releaseConfig = AppReleaseConfig(appEnabled = true),
            currentVersionCode = 14
        )
        assertEquals(AppAccessDecision.AccountUnavailable, decision)
    }

    @Test
    fun evaluator_enforcesMaintenanceMode() {
        val decision = ReleaseEnforcementEvaluator.evaluate(
            isAdmin = false,
            userAccount = UserAccount(uid = "u1", accessStatus = AccessStatus.ACTIVE),
            releaseConfig = AppReleaseConfig(appEnabled = false),
            currentVersionCode = 14
        )
        assertEquals(AppAccessDecision.Maintenance, decision)
    }

    @Test
    fun evaluator_enforcesDiscontinuedVersion() {
        val config = AppReleaseConfig(
            appEnabled = true,
            discontinuedVersions = listOf(12, 13),
            latestVersionCode = 14,
            minSupportedVersionCode = 10
        )
        val decision = ReleaseEnforcementEvaluator.evaluate(
            isAdmin = false,
            userAccount = UserAccount(uid = "u1", accessStatus = AccessStatus.ACTIVE),
            releaseConfig = config,
            currentVersionCode = 13
        )
        assertTrue(decision is AppAccessDecision.ForceUpdateRequired)
        assertTrue((decision as AppAccessDecision.ForceUpdateRequired).isDiscontinued)
    }

    @Test
    fun evaluator_enforcesMinSupportedAndForceUpdate() {
        val minConfig = AppReleaseConfig(
            appEnabled = true,
            minSupportedVersionCode = 15,
            latestVersionCode = 15,
            forceUpdateEnabled = false
        )
        val minDecision = ReleaseEnforcementEvaluator.evaluate(false, null, minConfig, 14)
        assertTrue(minDecision is AppAccessDecision.ForceUpdateRequired)
        assertFalse((minDecision as AppAccessDecision.ForceUpdateRequired).isDiscontinued)

        val forceConfig = AppReleaseConfig(
            appEnabled = true,
            minSupportedVersionCode = 1,
            latestVersionCode = 20,
            forceUpdateEnabled = true
        )
        val forceDecision = ReleaseEnforcementEvaluator.evaluate(false, null, forceConfig, 14)
        assertTrue(forceDecision is AppAccessDecision.ForceUpdateRequired)
    }

    @Test
    fun evaluator_allowsUpToDateActiveUser() {
        val config = AppReleaseConfig(
            appEnabled = true,
            minSupportedVersionCode = 14,
            latestVersionCode = 14,
            forceUpdateEnabled = true,
            discontinuedVersions = listOf(12)
        )
        val decision = ReleaseEnforcementEvaluator.evaluate(
            isAdmin = false,
            userAccount = UserAccount(uid = "u1", accessStatus = AccessStatus.ACTIVE),
            releaseConfig = config,
            currentVersionCode = 14
        )
        assertEquals(AppAccessDecision.Allow, decision)
    }

    @Test
    fun shareHelper_buildsMessageWithVersionAndFallbackUrl() {
        val msg = AppShareHelper.buildShareMessage("")
        assertTrue(msg.contains(AppShareHelper.DEFAULT_SHARE_URL))
        assertTrue(msg.contains(BuildConfig.VERSION_NAME))
    }
}
