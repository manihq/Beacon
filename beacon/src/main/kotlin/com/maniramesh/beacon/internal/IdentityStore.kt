package com.maniramesh.beacon.internal

import android.content.Context
import androidx.core.content.edit
import java.util.UUID

/**
 * Keeps the anonymous install id and the identified user id across launches.
 */
internal class IdentityStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    var anonymousId: String = prefs.getString(KEY_ANONYMOUS_ID, null) ?: newAnonymousId()
        private set

    @Volatile
    var userId: String? = prefs.getString(KEY_USER_ID, null)
        set(value) {
            field = value
            prefs.edit { putString(KEY_USER_ID, value) }
        }

    /** Forgets the user and starts a fresh anonymous id, e.g. on logout. */
    fun reset() {
        userId = null
        anonymousId = newAnonymousId()
    }

    private fun newAnonymousId(): String =
        UUID.randomUUID().toString().also { prefs.edit { putString(KEY_ANONYMOUS_ID, it) } }

    private companion object {
        const val PREFS_NAME = "beacon_identity"
        const val KEY_ANONYMOUS_ID = "anonymous_id"
        const val KEY_USER_ID = "user_id"
    }
}
