package com.family.findme

// 작은 목소리(멀리서 부른 소리)를 인식기가 알아듣기 좋은 크기로 키워 줘요. 말소리가 들리는 동안에만 키우고, 조용한 잡음은 키우지 않아요.
class Agc(private val targetDb: Double = -22.0, private val maxGainDb: Double = 30.0, private val floorDb: Double = -58.0) {
    var gain = 1.0; private set
    fun apply(pcm: ByteArray): ByteArray {
        val n = pcm.size / 2; if (n == 0) return pcm
        val x = ShortArray(n) { ((pcm[2 * it].toInt() and 0xFF) or (pcm[2 * it + 1].toInt() shl 8)).toShort() }
        var s = 0.0; for (v in x) { val f = v / 32768.0; s += f * f }
        val db = 20 * Math.log10(Math.sqrt(s / n) + 1e-9)
        if (db > floorDb) {
            val want = Math.min(Math.pow(10.0, (targetDb - db) / 20), Math.pow(10.0, maxGainDb / 20)).coerceAtLeast(1.0)
            gain = if (want < gain) want else gain + (want - gain) * 0.25      // 커질 땐 빨리 줄이고, 작아질 땐 천천히 키워요
        }
        if (gain <= 1.001) return pcm
        val out = ByteArray(pcm.size)
        for (i in 0 until n) { val v = Math.round(x[i] * gain).toInt().coerceIn(-32768, 32767); out[2 * i] = (v and 0xFF).toByte(); out[2 * i + 1] = ((v shr 8) and 0xFF).toByte() }
        return out
    }
}
