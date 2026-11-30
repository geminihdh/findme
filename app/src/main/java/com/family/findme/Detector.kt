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
    fun onPersonal(percent: Int, matched: Boolean) {}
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

// 글자 인식을 쓰지 않을 때(내 목소리 등록만 쓸 때) 쓰는 빈 인식기: 아무것도 알아듣지 않아요
object NullAsr : Asr {
    override fun accept(pcm: ByteArray) = false
    override fun partial() = "{\"partial\":\"\"}"
    override fun result() = "{\"text\":\"\"}"
    override fun finalResult() = "{\"text\":\"\"}"
    override fun reset() {}
}

class Detector(private val asr: Asr, val matcher: Matcher, private val listener: DetectorListener, private val now: () -> Long = { System.currentTimeMillis() }) {
    var gate = Gate(); private set
    @Volatile var ringing = false
    @Volatile var personal: PersonalModel? = null     // 내 목소리 등록 (있으면 함께 비교해요)
    @Volatile var personalMult = 1.0
    var fastEnd: Boolean = false
        set(v) { field = v; if (v) gate = Gate(hangoverFrames = 22) }   // 말이 끝나고 0.44초 조용하면 한 구간으로 봐요
    private val seg = java.io.ByteArrayOutputStream()
    private val agc = Agc()
    @Volatile var stopWindow = true          // 울리는 동안에는 소리가 쉬는 틈에만 멈춤 말을 들어요
    @Volatile private var windowAt = 0L
    private var cooldownUntil = 0L
    private var lastPartial = ""

    // 소리가 쉬기 시작하면 true, 다시 울리기 시작하면 false. 쉬기 시작한 직후 0.45초는 알람 소리 울림이 남아 있어서 건너뛰어요.
    private fun newGate() = if (fastEnd) Gate(hangoverFrames = 22) else Gate()
    private val queue = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    fun setWindow(open: Boolean) { stopWindow = open; windowAt = now(); queue.add { gate = newGate(); seg.reset(); asr.reset(); lastPartial = "" } }   // 인식기는 듣는 스레드에서만 만져요

    fun onAudio(pcm: ShortArray, n: Int) {
        while (true) { val f = queue.poll() ?: break; f() }
        if (ringing && (!stopWindow || now() - windowAt < 450)) return
        gate.push(pcm, n) { cmd ->
            when (cmd) {
                is Cmd.Feed -> {
                    if (personal != null && seg.size() < 16000 * 2 * 8) seg.write(cmd.pcm)
                    val end = asr.accept(agc.apply(cmd.pcm))
                    if (end) handle(AsrJson.text(asr.result()), true) else { val p = AsrJson.text(asr.partial()); if (p.isNotEmpty() && p != lastPartial) { lastPartial = p; handle(p, false) } }
                }
                Cmd.End -> {
                    val t = AsrJson.text(asr.finalResult()); if (t.isNotEmpty()) handle(t, true); asr.reset(); lastPartial = ""
                    checkPersonal()
                }
            }
        }
    }

    // 한 구간의 말이 끝나면, 등록해 둔 내 목소리와 비슷한지 비교해요
    private fun checkPersonal() {
        val m = personal; val bytes = seg.toByteArray(); seg.reset()
        if (m == null || ringing || bytes.size < 16000 * 2 / 3) return
        val pcm = ShortArray(bytes.size / 2) { ((bytes[2 * it].toInt() and 0xFF) or (bytes[2 * it + 1].toInt() shl 8)).toShort() }
        val e = Personal.evaluate(m, pcm) ?: return
        val ok = Personal.isMatch(m, e, personalMult)
        listener.onPersonal(Personal.percent(m, e, personalMult), ok)
        if (ok && now() >= cooldownUntil) { cooldownUntil = now() + 3000; listener.onCalled(Hit(Target(m.phrase, ""), 1.0)); asr.reset(); lastPartial = "" }
    }

    private fun handle(text: String, final: Boolean) {
        if (text.isEmpty()) return
        if (ringing) { listener.onHeard(text, final, null); if (matcher.isStop(text)) { listener.onStopWord(); asr.reset(); lastPartial = "" }; return }
        if (personal != null && !matcher.targets.any { Jamo.normalize(it.display).length >= 3 }) return
        val best = matcher.best(text); listener.onHeard(text, final, best)
        if (now() < cooldownUntil) return
        val hit = matcher.check(text)
        if (hit != null) { cooldownUntil = now() + 3000; listener.onCalled(hit); asr.reset(); lastPartial = "" }
    }
    fun resetAfterRing() { cooldownUntil = now() + 2000; queue.add { gate = newGate(); seg.reset(); lastPartial = ""; asr.reset() } }
}
