package com.example.sms

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

/**
 * Resolves 1-based SIM slot ("1", "2", etc.) via SubscriptionManager or SMS intent extras,
 * gracefully falling back to "1" when single-SIM or permission is unavailable.
 */
object SimSlotResolver {

    fun resolveFromIntent(context: Context, intent: Intent): String {
        val extras = intent.extras ?: return "1"
        val subId = extras.getInt("android.telephony.extra.SUBSCRIPTION_INDEX", -1)
            .takeIf { it >= 0 }
            ?: extras.getInt("subscription", -1).takeIf { it >= 0 }
            ?: extras.getInt("sub_id", -1).takeIf { it >= 0 }

        if (subId != null) {
            resolveFromSubscriptionId(context, subId)?.let { return it }
        }

        val directSlot = extras.getInt("slot", -1)
            .takeIf { it >= 0 }
            ?: extras.getInt("simSlot", -1).takeIf { it >= 0 }
            ?: extras.getInt("simId", -1).takeIf { it >= 0 }
            ?: extras.getInt("phone", -1).takeIf { it >= 0 }

        if (directSlot != null) {
            return (directSlot + 1).toString()
        }

        return "1"
    }

    fun resolveFromSubscriptionId(context: Context, subscriptionId: Int): String? {
        if (subscriptionId < 0) return null
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return null

        return try {
            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                ?: return null
            @Suppress("DEPRECATION")
            val info = subManager.getActiveSubscriptionInfo(subscriptionId) ?: return null
            if (info.simSlotIndex >= 0) {
                (info.simSlotIndex + 1).toString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
