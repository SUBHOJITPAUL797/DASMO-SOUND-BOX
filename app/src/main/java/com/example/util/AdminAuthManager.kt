package com.example.util

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser

object AdminAuthManager {
    const val ADMIN_EMAIL = "subhojitpaul26042004@gmail.com"

    /**
     * Strict client-side admin check matching Firestore security rules.
     * Requires a non-blank verified Google email that exactly matches [ADMIN_EMAIL].
     */
    fun isAdmin(email: String?, emailVerified: Boolean): Boolean {
        if (!emailVerified || email.isNullOrBlank()) return false
        return email.trim().equals(ADMIN_EMAIL, ignoreCase = true)
    }

    fun isAdmin(user: FirebaseUser?): Boolean {
        if (user == null) return false
        return isAdmin(user.email, user.isEmailVerified)
    }

    fun isCurrentUserAdmin(): Boolean {
        val currentUser = try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Exception) {
            null
        }
        return isAdmin(currentUser)
    }
}
