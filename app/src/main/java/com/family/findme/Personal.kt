package com.family.findme

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

// "내 목소리로 등록" 방식: 내가 부르는 말을 몇 번 녹음해 두고, 들리는 말이 그 소리와 비슷한지 비교해요.
// 글자로 알아듣는 게 아니라서 이름이 특이해도 돼요. 대신 등록한 사람의 목소리에 맞춰져요.
class PersonalModel(val phrase: String, val near: List<Array<FloatArray>>, val far: List<Array<FloatArray>>, val neg: List<Array<FloatArray>>, val thrNear: Double, val thrFar: Double)
class Eval(val dNear: Double, val dFar: Double, val dNeg: Double)

object Personal {
    // 어떤 말이 들렸는지 비교해요. null 이면 너무 짧아서 비교할 수 없어요.
    fun evaluate(m: PersonalModel, pcm: ShortArray): Eval? {
        val f = Mfcc.features(pcm) ?: return null
        val dn = m.near.minOf { Dtw.distance(it, f) }
        val df = if (m.far.isEmpty()) 99.0 else m.far.minOf { Dtw.distance(it, f) }
        val dg = if (m.neg.isEmpty()) 99.0 else m.neg.minOf { Dtw.distance(it, f) }
        return Eval(dn, df, dg)
    }
    // 가까이서 부른 소리와 가깝거나, 멀리서 부른 소리(등록한 소리를 멀리서 들리게 바꾼 것)와 가까우면 맞다고 봐요. 일부러 등록한 "다른 말"에 더 가까우면 아니에요.
    // mult: 민감도에 따른 배율 (1보다 크면 더 쉽게 반응해요)
    // (멀리서 부른 소리로 인정하려면, 가까이서 부른 소리보다 멀리서 부른 소리와 확실히 더 비슷해야 해요. 그래야 가까이서 말한 비슷한 말이 섞여 들어오지 않아요.)
    fun isMatch(m: PersonalModel, e: Eval, mult: Double): Boolean = (e.dNear <= m.thrNear * mult || (e.dFar <= m.thrFar * mult && e.dFar < e.dNear * 0.95)) && e.dNeg >= Math.min(e.dNear, e.dFar)
    // 화면에 보여 줄 "일치도": 기준에 딱 맞으면 50%, 훨씬 가까우면 100%
    fun percent(m: PersonalModel, e: Eval, mult: Double): Int { val r = Math.min(e.dNear / (m.thrNear * mult), e.dFar / (m.thrFar * mult)); return Math.round(100 * ((1.35 - r) / 0.7).coerceIn(0.0, 1.0)).toInt() }
    fun multFor(sens: Int): Double = doubleArrayOf(0.88, 0.95, 1.0, 1.1, 1.22)[sens.coerceIn(1, 5) - 1]

    class Report(val model: PersonalModel?, val ok: Boolean, val message: String, val marginPct: Int)

    // 녹음한 소리들로 모델을 만들어요. near: 부르는 말 녹음들, others: 일부러 다른 말을 한 녹음들
    fun build(phrase: String, nearPcm: List<ShortArray>, others: List<ShortArray>, progress: (String) -> Unit = {}): Report {
        val srcs = nearPcm.filter { Mfcc.features(it) != null }
        if (srcs.size < 3) return Report(null, false, "쓸 수 있는 녹음이 3개보다 적어요. 조용한 곳에서 또박또박 다시 녹음해 주세요.", -1)
        val near = srcs.map { Mfcc.features(it)!! }
        progress("멀리서 들리는 소리를 만드는 중이에요…")
        val far = ArrayList<Array<FloatArray>>(); val farOwner = ArrayList<Int>()
        srcs.forEachIndexed { i, pcm -> for ((rt, snr) in listOf(0.25 to 15.0, 0.4 to 10.0)) Mfcc.features(Augment.far(pcm, rt, snr, 1000L * i + (rt * 100).toLong()))?.let { far.add(it); farOwner.add(i) } }
        progress("기준을 정하는 중이에요…")
        // 하나를 빼고 나머지와 비교해서 내 목소리가 얼마나 들쭉날쭉한지 봐요 (빠진 소리에서 만든 먼 소리도 같이 뺌)
        val nearMax = near.indices.maxOf { i -> near.indices.filter { it != i }.minOf { j -> Dtw.distance(near[j], near[i]) } }
        val farMax = far.indices.maxOf { t -> far.indices.filter { farOwner[it] != farOwner[t] }.minOf { j -> Dtw.distance(far[j], far[t]) } }
        val negF = others.mapNotNull { Mfcc.features(it) }
        val negNear = if (negF.isEmpty()) 99.0 else negF.minOf { n -> near.minOf { Dtw.distance(it, n) } }
        val negFar = if (negF.isEmpty()) 99.0 else negF.minOf { n -> far.minOf { Dtw.distance(it, n) } }
        var thrN = nearMax * 1.10; var thrF = farMax * 1.10
        var ok = true
        if (negNear < 90) { thrN = Math.min(thrN, negNear * 0.95); thrF = Math.min(thrF, negFar * 0.95); if (thrN < nearMax * 1.02) { ok = false; thrN = nearMax * 1.02 } }
        val margin = if (negNear < 90) Math.round((negNear - nearMax) / nearMax * 100).toInt() else -1
        val msg = if (!ok) "등록은 했지만, 부르는 말과 다른 말이 비슷하게 들려서 잘못 울리거나 못 알아들을 수 있어요. 조용한 곳에서 더 또박또박 다시 등록해 보세요."
                  else "등록했어요." + (if (margin >= 0) " 다른 말과 구분되는 여유는 약 ${margin}%예요." + (if (margin < 15) " (여유가 적어서 비슷한 말에 울릴 수 있어요)" else "") else "")
        return Report(PersonalModel(phrase, near, far, negF, thrN, thrF), ok, msg, margin)
    }
}

// 등록한 소리를 폰에 저장해요 (이 파일은 폰 밖으로 나가지 않아요)
object PersonalStore {
    private fun file(dir: File) = File(dir, "my-voice.bin")
    fun exists(dir: File) = file(dir).exists()
    fun delete(dir: File) { file(dir).delete() }
    fun save(dir: File, m: PersonalModel) {
        DataOutputStream(file(dir).outputStream().buffered()).use { o ->
            o.writeInt(0x464D3032); o.writeUTF(m.phrase); o.writeDouble(m.thrNear); o.writeDouble(m.thrFar)
            fun w(list: List<Array<FloatArray>>) { o.writeInt(list.size); for (t in list) { o.writeInt(t.size); o.writeInt(if (t.isEmpty()) 0 else t[0].size); for (fr in t) for (v in fr) o.writeFloat(v) } }
            w(m.near); w(m.far); w(m.neg)
        }
    }
    fun load(dir: File): PersonalModel? = try {
        if (!file(dir).exists()) null else DataInputStream(file(dir).inputStream().buffered()).use { i ->
            if (i.readInt() != 0x464D3032) return null
            val phrase = i.readUTF(); val tn = i.readDouble(); val tf = i.readDouble()
            fun r(): List<Array<FloatArray>> = List(i.readInt()) { val n = i.readInt(); val d = i.readInt(); Array(n) { FloatArray(d) { i.readFloat() } } }
            val nr = r(); val fr = r(); val ng = r(); PersonalModel(phrase, nr, fr, ng, tn, tf)
        }
    } catch (e: Exception) { null }
}

// 등록한 소리를 "멀리서 들리는 소리"처럼 바꿔요 (울림 + 높은 소리 줄이기 + 잡음). 멀리서 불러도 비슷하게 알아듣게 하려는 거예요.
object Augment {
    fun far(pcm: ShortArray, rt60: Double, snrDb: Double, seed: Long): ShortArray {
        val rnd = java.util.Random(seed); val n = pcm.size
        val taps = Math.min((rt60 * 16000).toInt(), 6400)
        val h = DoubleArray(taps) { if (it == 0) 1.0 else rnd.nextGaussian() * Math.exp(-6.9 * it / (rt60 * 16000)) }
        var e = 0.0; for (v in h) e += v * v; val norm = 1.0 / Math.sqrt(e); for (i in h.indices) h[i] *= norm
        val len = n + taps / 3; val y = DoubleArray(len)
        for (i in 0 until n) { val x = pcm[i] / 32768.0; if (x == 0.0) continue; val lim = Math.min(taps, len - i); for (k in 0 until lim) y[i + k] += x * h[k] }
        // 2차 저역 통과(약 3.5kHz 아래만 남김)
        val w0 = 2 * Math.PI * 3500 / 16000; val alpha = Math.sin(w0) / (2 * 0.7071); val cw = Math.cos(w0)
        val b0 = (1 - cw) / 2; val b1 = 1 - cw; val b2 = (1 - cw) / 2; val a0 = 1 + alpha; val a1 = -2 * cw; val a2 = 1 - alpha
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in 0 until len) { val x0 = y[i]; val o = (b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0; x2 = x1; x1 = x0; y2 = y1; y1 = o; y[i] = o }
        var p = 0.0; for (v in y) p += v * v; val rms = Math.sqrt(p / len); val sd = rms / Math.pow(10.0, snrDb / 20)
        var mx = 1e-9; for (i in 0 until len) { y[i] += rnd.nextGaussian() * sd; mx = Math.max(mx, Math.abs(y[i])) }
        val g = 0.5 / mx
        return ShortArray(len) { (y[it] * g * 32767).toInt().coerceIn(-32768, 32767).toShort() }
    }
}
