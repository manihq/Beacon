package com.maniramesh.beacon.internal

import android.util.Log
import com.maniramesh.beacon.BeaconConfig.LogLevel

internal interface Logger {
    fun debug(message: String)
    fun warn(message: String)
    fun error(message: String, throwable: Throwable? = null)
}

internal class LogcatLogger(private val level: LogLevel) : Logger {
    override fun debug(message: String) {
        if (level >= LogLevel.Debug) Log.d(TAG, message)
    }

    override fun warn(message: String) {
        if (level >= LogLevel.Warn) Log.w(TAG, message)
    }

    override fun error(message: String, throwable: Throwable?) {
        if (level >= LogLevel.Error) Log.e(TAG, message, throwable)
    }

    private companion object {
        const val TAG = "Beacon"
    }
}
