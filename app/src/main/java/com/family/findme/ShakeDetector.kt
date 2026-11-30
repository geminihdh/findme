package com.family.findme

// 폰을 흔들었는지 알아봐요. 센서 값(가속도)을 계속 넣어 주면, 1.5초 안에 세게 3번 이상 흔들렸을 때 true 를 돌려줘요.
// 가만히 들고 있거나 걸을 때, 한 번 떨어뜨릴 때는 반응하지 않아요.
class ShakeDetector(private val thresholdG: Double = 2.2, private val needed: Int = 3, private val windowMs: Long = 1500, private val gapMs: Long = 120) {
    private val peaks = ArrayList<Long>()
    private var lastPeak = -1000L
    fun onSample(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
        val g = Math.sqrt((x * x + y * y + z * z).toDouble()) / 9.81
        if (g > thresholdG && nowMs - lastPeak >= gapMs) { lastPeak = nowMs; peaks.add(nowMs) }
        peaks.removeAll { nowMs - it > windowMs }
        if (peaks.size >= needed) { peaks.clear(); return true }
        return false
    }
}
