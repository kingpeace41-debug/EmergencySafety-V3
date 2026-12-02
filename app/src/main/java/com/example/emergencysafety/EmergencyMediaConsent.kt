package com.example.emergencysafety

import android.content.Context

internal object EmergencyMediaConsent {
    private const val PREFS = "EmergencyMediaConsent"
    private const val ACCOUNT = "accepted_account"
    private const val VERSION = "notice_version"
    private const val ACCEPTED_AT = "accepted_at"
    private const val CURRENT_NOTICE = 1

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean {
        val account = SecureSessionStore.getUserId(context) ?: return false
        val choices = prefs(context)
        return choices.getString(ACCOUNT, null) == account &&
            choices.getInt(VERSION, 0) == CURRENT_NOTICE && choices.getLong(ACCEPTED_AT, 0) > 0L
    }

    fun accept(context: Context, account: String): Boolean {
        if (SecureSessionStore.getUserId(context) != account) return false
        prefs(context).edit().putString(ACCOUNT, account)
            .putInt(VERSION, CURRENT_NOTICE).putLong(ACCEPTED_AT, System.currentTimeMillis()).apply()
        return true
    }

    fun revoke(context: Context) {
        prefs(context).edit().remove(ACCOUNT).remove(VERSION).remove(ACCEPTED_AT).apply()
    }
}
