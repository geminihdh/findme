package com.family.findme

// 조용할 때는 음성 인식기를 쉬게 해서 배터리를 아끼는 장치예요.
// 소리가 커지면 그 직전 0.3초부터 인식기에 보내고, 말이 끝나고 0.8초 조용하면 한 구간을 마쳐요.
sealed class Cmd {
    class Feed(val pcm: ByteArray) : Cmd()   // 인식기에 보낼 소리 (16비트, 16kHz)
    object End : Cmd()                       // 한 구간이 끝났어요
}

class Gate(private val frameSamples: Int = 320 /* 20ms */, private val hangoverFrames: Int = 40, private val preRollFrames: Int = 15, private val maxFrames: Int = 600) {
    private val ring = ArrayDeque<ByteArray>()
    private var speaking = false
    private var loud = 0
    private var quiet = 0
    private var frames = 0
    var noiseDb = -60.0; private set
    var lastDb = -90.0; private set
    var inSpeech: Boolean = false; private set
    private val carry = ArrayList<Short>()

    private fun dbOf(f: ShortArray, n: Int): Double {
        var s = 0.0; for (i in 0 until n) { val v = f[i] / 32768.0; s += v * v }
        return 20.0 * Math.log10(Math.sqrt(s / Math.max(1, n)) + 1e-9)
    }
    private fun bytes(f: ShortArray, n: Int): ByteArray { val b = ByteArray(n * 2); for (i in 0 until n) { b[2 * i] = (f[i].toInt() and 0xFF).toByte(); b[2 * i + 1] = ((f[i].toInt() shr 8) and 0xFF).toByte() }; return b }
    fun speechThresholdDb(): Double = Math.max(noiseDb + 10.0, -46.0)

    // 마이크에서 온 소리 조각을 계속 넣어 주세요. 20ms 단위로 잘라서 처리해요.
    fun push(pcm: ShortArray, n: Int, out: (Cmd) -> Unit) {
        for (i in 0 until n) carry.add(pcm[i])
        while (carry.size >= frameSamples) {
            val f = ShortArray(frameSamples) { carry[it] }; repeat(frameSamples) { carry.removeAt(0) }
            frame(f, out)
        }
    }

    private fun frame(f: ShortArray, out: (Cmd) -> Unit) {
        val db = dbOf(f, f.size); lastDb = db
        val thr = speechThresholdDb()
        if (!speaking) {
            if (db < thr) noiseDb = 0.97 * noiseDb + 0.03 * Math.max(db, -80.0)   // 조용할 때 주변 소음 크기를 배워요
            ring.addLast(bytes(f, f.size)); while (ring.size > preRollFrames) ring.removeFirst()
            loud = if (db > thr) loud + 1 else 0
            if (loud >= 3) { speaking = true; inSpeech = true; quiet = 0; frames = 0; while (ring.isNotEmpty()) out(Cmd.Feed(ring.removeFirst())) }   // 소리가 3프레임(60ms) 이어지면 말 시작으로 봐요
        } else {
            out(Cmd.Feed(bytes(f, f.size))); frames++
            quiet = if (db < thr - 3.0) quiet + 1 else 0
            if (quiet >= hangoverFrames || frames >= maxFrames) { speaking = false; inSpeech = false; loud = 0; out(Cmd.End) }
        }
    }
}
