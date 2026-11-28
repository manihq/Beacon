package com.maniramesh.beacon.internal

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.maniramesh.beacon.BuildConfig
import org.json.JSONObject
import java.util.Locale

/** Device and app details sent once per batch rather than with every event. */
internal object DeviceContext {

    fun toJson(context: Context): String = JSONObject().apply {
        put("library", JSONObject().put("name", "beacon-android").put("version", BuildConfig.SDK_VERSION))
        put("os", JSONObject().put("name", "Android").put("version", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT))
        put("device", JSONObject().put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL))
        put("locale", Locale.getDefault().toLanguageTag())
        appInfo(context)?.let { put("app", it) }
    }.toString()

    private fun appInfo(context: Context): JSONObject? = try {
        @Suppress("DEPRECATION") // the flags overload needs API 33
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        JSONObject()
            .put("package", context.packageName)
            .put("version", info.versionName)
            .put("build", PackageInfoCompat.getLongVersionCode(info))
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
