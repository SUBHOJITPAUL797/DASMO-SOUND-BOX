package com.example.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val wireName: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

object FirestoreErrorHandler {
    private const val TAG = "FirestoreError"

    fun handleFirestoreError(
        exception: Exception,
        operationType: OperationType,
        path: String
    ): String {
        val auth = try {
            FirebaseAuth.getInstance()
        } catch (_: Exception) {
            null
        }
        val user = auth?.currentUser
        val providerArray = JSONArray()
        user?.providerData?.forEach { info ->
            providerArray.put(
                JSONObject().apply {
                    put("providerId", info.providerId)
                    put("displayName", info.displayName ?: JSONObject.NULL)
                    put("email", info.email ?: JSONObject.NULL)
                }
            )
        }

        val payload = JSONObject().apply {
            put("error", exception.message ?: exception.javaClass.simpleName)
            put("operationType", operationType.wireName)
            put("path", path)
            put(
                "authInfo",
                JSONObject().apply {
                    put("userId", user?.uid ?: JSONObject.NULL)
                    put("email", user?.email ?: JSONObject.NULL)
                    put("emailVerified", user?.isEmailVerified ?: false)
                    put("providerInfo", providerArray)
                }
            )
        }.toString()

        Log.e(TAG, payload, exception)
        return payload
    }
}
