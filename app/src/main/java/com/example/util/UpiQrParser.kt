package com.example.util

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class ParsedUpiQr(
    val rawValue: String,
    val isUpi: Boolean,
    val upiId: String? = null,
    val payeeName: String? = null,
    val amount: String? = null,
    val note: String? = null
)

object UpiQrParser {

    fun parse(raw: String): ParsedUpiQr {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("upi://pay", ignoreCase = true)) {
            return ParsedUpiQr(rawValue = trimmed, isUpi = false)
        }

        val queryPart = trimmed.substringAfter("?", "")
        val params = mutableMapOf<String, String>()
        if (queryPart.isNotBlank()) {
            queryPart.split("&").forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val key = pair.substring(0, idx).lowercase()
                    val value = pair.substring(idx + 1)
                    params[key] = runCatching {
                        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
                    }.getOrDefault(value)
                }
            }
        }

        return ParsedUpiQr(
            rawValue = trimmed,
            isUpi = true,
            upiId = params["pa"]?.takeIf { it.isNotBlank() },
            payeeName = params["pn"]?.takeIf { it.isNotBlank() },
            amount = params["am"]?.takeIf { it.isNotBlank() },
            note = params["tn"]?.takeIf { it.isNotBlank() }
        )
    }
}
