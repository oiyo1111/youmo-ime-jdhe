/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.voice

import org.fcitx.fcitx5.android.engine.rs.ffi.RsHeard
import org.fcitx.fcitx5.android.engine.rs.ffi.RsSegment
import org.fcitx.fcitx5.android.engine.rs.ffi.RsVoiceEvent
import org.json.JSONArray
import timber.log.Timber

internal object TinyAsrNative {
    val available: Boolean by lazy {
        try {
            System.loadLibrary("tinyasr")
            System.loadLibrary("youmo_tinyasr_jni")
            true
        } catch (t: Throwable) {
            Timber.w(t, "tinyasr native load failed")
            false
        }
    }

    @JvmStatic external fun nativeLoad(asrPath: String, vadPath: String, errOut: Array<String?>): Long
    @JvmStatic external fun nativeFree(ptr: Long)
    @JvmStatic external fun nativeSessionNew(modelPtr: Long, lang: String, errOut: Array<String?>): Long
    @JvmStatic external fun nativeSessionPush(sessionPtr: Long, pcm: FloatArray): String
    @JvmStatic external fun nativeSessionFinish(sessionPtr: Long): String
    @JvmStatic external fun nativeSessionFree(sessionPtr: Long)
}

internal class TinyAsrModelHandle(val ptr: Long) {
    fun release() { if (ptr != 0L) TinyAsrNative.nativeFree(ptr) }
}

internal class TinyAsrDecoding(model: TinyAsrModelHandle) {
    private var sessionPtr: Long = TinyAsrNative.nativeSessionNew(model.ptr, "zh", arrayOfNulls(1))
    private val committed = StringBuilder()

    init { check(sessionPtr != 0L) { "TinyASR session init failed" } }

    fun feed(samples: FloatArray): List<RsVoiceEvent> =
        if (sessionPtr == 0L) emptyList() else parseEvents(TinyAsrNative.nativeSessionPush(sessionPtr, samples), false)

    fun finish(padding: Int): List<RsVoiceEvent> {
        if (sessionPtr == 0L) return emptyList()
        if (padding > 0) TinyAsrNative.nativeSessionPush(sessionPtr, FloatArray(padding))
        return parseEvents(TinyAsrNative.nativeSessionFinish(sessionPtr), true)
    }

    fun release() {
        val ptr = sessionPtr; sessionPtr = 0L
        if (ptr != 0L) TinyAsrNative.nativeSessionFree(ptr)
    }

    private fun parseEvents(jsonStr: String, isFinal: Boolean): List<RsVoiceEvent> {
        val events = ArrayList<RsVoiceEvent>(2)
        var partialText: String? = null
        var changed = false
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                when (obj.optString("type")) {
                    "commit" -> joinWords(obj.optJSONArray("words")).takeIf { it.isNotEmpty() }?.let { committed.append(it); changed = true }
                    "replace" -> { committed.clear(); committed.append(joinWords(obj.optJSONArray("words"))); changed = true }
                    "partial" -> partialText = joinWords(obj.optJSONArray("open")) + joinWords(obj.optJSONArray("tail"))
                }
            }
        } catch (e: Exception) { Timber.w(e, "tinyasr json") }
        val cur = committed.toString() + (partialText ?: "")
        if (isFinal) {
            val fin = committed.toString().ifEmpty { cur }
            events += RsVoiceEvent.Final(RsSegment(fin, null), RsHeard(listOf(fin), listOf(0f), fin))
        } else if (changed || partialText != null) {
            events += RsVoiceEvent.Partial(cur)
        }
        return events
    }

    private fun joinWords(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val t = w.optString("text")
            if (t.isEmpty()) continue
            if (sb.isNotEmpty() && !w.optBoolean("join", false) && sb.last().isLetterOrDigit() && sb.last().code < 128 && t.first().isLetterOrDigit() && t.first().code < 128) sb.append(' ')
            sb.append(t)
        }
        return sb.toString()
    }
}
