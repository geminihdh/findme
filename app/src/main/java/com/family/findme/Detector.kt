package com.family.findme

// 음성 인식기가 알려 주는 글자를 보고 "불렀는지", "멈추라고 했는지" 판단해요.
interface Asr {
    fun accept(pcm: ByteArray): Boolean   // 말 한 마디가 끝났다고 인식기가 판단하면 true
    fun partial(): String                 // 지금까지 알아들은 글자(JSON)
    fun result(): String                  // 끝난 말의 글자(JSON)
    fun finalResult(): String             // 억지로 마친 말의 글자(JSON)
    fun reset()
}

interface DetectorListener {
    fun onHeard(text: String, final: Boolean, best: Hit?)
    fun onCalled(hit: Hit)
    fun onStopWord()
}

object AsrJson {
    private val re = Regex("\"(partial|text)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    fun text(json: String): String {
        val m = re.find(json) ?: return ""
        return cleanHeard(m.groupValues[2].replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", " "))
    }
}

class Detector(private val asr: Asr, val matcher: Matcher, private val listener: DetectorListener, private val now: () -> Long = { System.currentTimeMillis() }) {
    val gate = Gate()
    @Volatile var ringing = false
    private var cooldownUntil = 0L
    private var lastPartial = ""

    fun onAudio(pcm: ShortArray, n: Int) {
        gate.push(pcm, n) { cmd ->
            when (cmd) {
                is Cmd.Feed -> {
                    val end = asr.accept(cmd.pcm)
                    if (end) handle(AsrJson.text(asr.result()), true) else { val p = AsrJson.text(asr.partial()); if (p.isNotEmpty() && p != lastPartial) { lastPartial = p; handle(p, false) } }
                }
                Cmd.End -> { val t = AsrJson.text(asr.finalResult()); if (t.isNotEmpty()) handle(t, true); asr.reset(); lastPartial = "" }
            }
        }
    }

    private fun handle(text: String, final: Boolean) {
        if (text.isEmpty()) return
        if (ringing) { listener.onHeard(text, final, null); if (matcher.isStop(text)) { listener.onStopWord(); asr.reset(); lastPartial = "" }; return }
        val best = matcher.best(text); listener.onHeard(text, final, best)
        if (now() < cooldownUntil) return
        val hit = matcher.check(text)
        if (hit != null) { cooldownUntil = now() + 3000; listener.onCalled(hit); asr.reset(); lastPartial = "" }
    }
    fun resetAfterRing() { cooldownUntil = now() + 2000; lastPartial = ""; asr.reset() }
}
