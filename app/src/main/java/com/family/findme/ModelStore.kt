package com.family.findme

import android.content.Context
import java.io.File

// 앱 안에 들어 있는 한국어 음성 인식 모델을 폰 저장 공간으로 한 번 복사해요 (처음 한 번만).
object ModelStore {
    private const val ASSET = "model-ko"
    private const val VERSION = "vosk-small-ko-0.22"
    fun dir(ctx: Context) = File(ctx.filesDir, "model-ko")
    private fun marker(ctx: Context) = File(ctx.filesDir, "model-ko.ok")
    fun ready(ctx: Context): Boolean = marker(ctx).exists() && marker(ctx).readText() == VERSION && File(dir(ctx), "am").exists()
    fun bundled(ctx: Context): Boolean = try { (ctx.assets.list(ASSET) ?: emptyArray()).isNotEmpty() } catch (e: Exception) { false }

    // 시간이 걸려서 별도 스레드에서 불러야 해요. progress: 0~100
    fun unpack(ctx: Context, progress: (Int) -> Unit) {
        val target = dir(ctx); marker(ctx).delete(); target.deleteRecursively(); target.mkdirs()
        val files = ArrayList<String>()
        fun walk(path: String) { val l = ctx.assets.list(path) ?: emptyArray(); if (l.isEmpty()) files.add(path) else l.forEach { walk("$path/$it") } }
        walk(ASSET)
        files.forEachIndexed { i, f ->
            val out = File(target, f.removePrefix("$ASSET/")); out.parentFile?.mkdirs()
            ctx.assets.open(f).use { ins -> out.outputStream().use { ins.copyTo(it, 64 * 1024) } }
            progress(((i + 1) * 100) / Math.max(1, files.size))
        }
        marker(ctx).writeText(VERSION)
    }
}
