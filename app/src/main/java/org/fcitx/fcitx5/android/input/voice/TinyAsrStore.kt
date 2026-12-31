/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.voice

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.fcitx.fcitx5.android.utils.appContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

internal object TinyAsrStore {
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()

    val dir: File get() = File(appContext.filesDir, "tinyasr_model").apply { mkdirs() }
    val asrFile: File get() = File(dir, "model.tzf")
    val vadFile: File get() = File(dir, "silero_vad.onnx")

    val isReady: Boolean
        get() = asrFile.isFile && asrFile.length() > 1024 * 1024 && vadFile.isFile && vadFile.length() > 10 * 1024

    fun statusSummary(): String = if (isReady) {
        val totalMb = (asrFile.length() + vadFile.length()) / (1024.0 * 1024.0)
        String.format("已就绪 (%.1f MiB: model.tzf + silero_vad.onnx)", totalMb)
    } else {
        val hasAsr = asrFile.isFile && asrFile.length() > 1024 * 1024
        val hasVad = vadFile.isFile && vadFile.length() > 10 * 1024
        when {
            !hasAsr && !hasVad -> "未导入模型（需导入 .tzf 模型与 silero_vad.onnx，或包含两者的 .zip）"
            !hasAsr -> "缺少主模型文件 (.tzf)"
            else -> "缺少 VAD 文件 (silero_vad.onnx)"
        }
    }

    fun importFromUris(ctx: Context, uris: List<Uri>): Result<String> = runCatching {
        var gotAsr = false
        var gotVad = false
        for (uri in uris) {
            val name = queryFileName(ctx, uri).lowercase()
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                when {
                    name.endsWith(".zip") -> ZipInputStream(input).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val en = entry.name.substringAfterLast('/').lowercase()
                                if (en.endsWith(".tzf")) { copyStreamTo(zip, asrFile); gotAsr = true }
                                else if (en.endsWith(".onnx") && en.contains("vad")) { copyStreamTo(zip, vadFile); gotVad = true }
                            }
                            zip.closeEntry(); entry = zip.nextEntry
                        }
                    }
                    name.endsWith(".tzf") -> { copyStreamTo(input, asrFile); gotAsr = true }
                    name.endsWith(".onnx") -> { copyStreamTo(input, vadFile); gotVad = true }
                    else -> {
                        val tmp = File(dir, "tmp_${System.nanoTime()}")
                        copyStreamTo(input, tmp)
                        if (tmp.length() > 8 * 1024 * 1024) { tmp.renameTo(asrFile); gotAsr = true }
                        else if (tmp.length() in 100_000L..6_000_000L) { tmp.renameTo(vadFile); gotVad = true }
                        else tmp.delete()
                    }
                }
            }
        }
        _revision.value += 1
        VoiceEngine.resetTinyAsr()
        when {
            isReady -> "导入成功！TinyASR 模型已就绪"
            gotAsr -> "已导入主模型 (.tzf)，请继续导入 silero_vad.onnx"
            gotVad -> "已导入 silero_vad.onnx，请继续导入主模型 (.tzf)"
            else -> throw IllegalArgumentException("未识别到有效的 .tzf 或 silero_vad.onnx 文件")
        }
    }

    private fun copyStreamTo(input: InputStream, dest: File) {
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        FileOutputStream(tmp).use { input.copyTo(it) }
        if (dest.exists()) dest.delete()
        tmp.renameTo(dest)
    }

    private fun queryFileName(ctx: Context, uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: ""
        }
        return uri.lastPathSegment ?: ""
    }
}
