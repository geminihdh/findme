package com.family.findme

// 소리를 "말의 모양"을 나타내는 숫자(MFCC)로 바꿔요. 소리 크기·마이크 차이는 평균을 빼서 줄여요.
object Mfcc {
    private const val FRAME = 400; private const val HOP = 160; private const val NFFT = 512; private const val NMEL = 26; private const val NC = 13
    private val window = DoubleArray(FRAME) { 0.54 - 0.46 * Math.cos(2 * Math.PI * it / (FRAME - 1)) }
    private fun hz2mel(f: Double) = 2595.0 * Math.log10(1 + f / 700.0)
    private fun mel2hz(m: Double) = 700.0 * (Math.pow(10.0, m / 2595.0) - 1)
    private val fb: Array<DoubleArray> by lazy {
        val lo = hz2mel(80.0); val hi = hz2mel(7600.0)
        val pts = DoubleArray(NMEL + 2) { mel2hz(lo + (hi - lo) * it / (NMEL + 1)) }
        val bin = IntArray(NMEL + 2) { Math.floor((NFFT + 1) * pts[it] / 16000.0).toInt() }
        Array(NMEL) { m -> DoubleArray(NFFT / 2 + 1).also { w ->
            for (k in bin[m]..bin[m + 1]) if (bin[m + 1] > bin[m]) w[k] = (k - bin[m]).toDouble() / (bin[m + 1] - bin[m])
            for (k in bin[m + 1]..bin[m + 2]) if (bin[m + 2] > bin[m + 1]) w[k] = (bin[m + 2] - k).toDouble() / (bin[m + 2] - bin[m + 1])
        } }
    }
    private val dct: Array<DoubleArray> by lazy { Array(NC) { c -> DoubleArray(NMEL) { m -> Math.cos(Math.PI * c * (m + 0.5) / NMEL) } } }
    private val cosT = DoubleArray(NFFT / 2) { Math.cos(-2 * Math.PI * it / NFFT) }
    private val sinT = DoubleArray(NFFT / 2) { Math.sin(-2 * Math.PI * it / NFFT) }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size; var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2
        while (len <= n) {
            val half = len / 2; val step = n / len
            for (i in 0 until n step len) for (k in 0 until half) {
                val wr = cosT[k * step]; val wi = sinT[k * step]
                val a = i + k; val b = a + half
                val tr = re[b] * wr - im[b] * wi; val ti = re[b] * wi + im[b] * wr
                re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
            }
            len = len shl 1
        }
    }

    // 말 한 구간의 소리 → 프레임별 특징(12개 MFCC + 12개 변화량). 말이 너무 짧거나 없으면 null.
    fun features(pcm: ShortArray): Array<FloatArray>? {
        if (pcm.size < FRAME * 6) return null
        val nF = 1 + (pcm.size - FRAME) / HOP
        val ceps = Array(nF) { DoubleArray(NC - 1) }; val energy = DoubleArray(nF)
        val re = DoubleArray(NFFT); val im = DoubleArray(NFFT)
        for (f in 0 until nF) {
            val o = f * HOP; java.util.Arrays.fill(re, 0.0); java.util.Arrays.fill(im, 0.0)
            var e = 0.0
            for (i in 0 until FRAME) { val cur = pcm[o + i] / 32768.0; val prev = if (i > 0) pcm[o + i - 1] / 32768.0 else cur; val x = cur - 0.97 * prev; re[i] = x * window[i]; e += cur * cur }
            energy[f] = 10 * Math.log10(e / FRAME + 1e-12)
            fft(re, im)
            val mel = DoubleArray(NMEL)
            for (m in 0 until NMEL) { var s = 0.0; val w = fb[m]; for (k in 0..NFFT / 2) if (w[k] != 0.0) s += w[k] * (re[k] * re[k] + im[k] * im[k]); mel[m] = Math.log(s + 1e-10) }
            for (c in 1 until NC) { var s = 0.0; for (m in 0 until NMEL) s += dct[c][m] * mel[m]; ceps[f][c - 1] = s }
        }
        // 앞뒤의 조용한 부분은 잘라 내요 (가장 큰 소리보다 30dB 넘게 작은 부분)
        val mx = energy.max(); var a = 0; var b = nF - 1
        while (a < nF && energy[a] < mx - 30) a++; while (b > a && energy[b] < mx - 30) b--
        a = Math.max(0, a - 3); b = Math.min(nF - 1, b + 3)
        val n = b - a + 1; if (n < 30) return null
        val d = NC - 1; val mean = DoubleArray(d); val sd = DoubleArray(d)
        for (f in a..b) for (c in 0 until d) mean[c] += ceps[f][c]
        for (c in 0 until d) mean[c] /= n
        for (f in a..b) for (c in 0 until d) { val v = ceps[f][c] - mean[c]; sd[c] += v * v }
        for (c in 0 until d) sd[c] = Math.sqrt(sd[c] / n) + 1e-6
        val base = Array(n) { i -> DoubleArray(d) { c -> (ceps[a + i][c] - mean[c]) / sd[c] } }
        return Array(n) { i -> FloatArray(2 * d).also { out ->
            for (c in 0 until d) { out[c] = base[i][c].toFloat()
                var num = 0.0; for (k in 1..2) { val p = base[Math.min(n - 1, i + k)][c]; val q = base[Math.max(0, i - k)][c]; num += k * (p - q) }
                out[d + c] = (num / 10.0 * 2.0).toFloat() }
        } }
    }
}

// 두 말의 모양이 얼마나 다른지 재요. 말 속도가 달라도 맞춰서 비교해요(DTW). 값이 작을수록 비슷해요.
object Dtw {
    // template 전체가 candidate 의 어느 부분과 가장 비슷한지 (candidate 앞뒤에 다른 소리가 있어도 돼요)
    fun distance(template: Array<FloatArray>, cand: Array<FloatArray>, penalty: Double = 0.30): Double {
        val m = template.size; val n = cand.size
        if (m == 0 || n < m / 2) return 99.0
        val dims = template[0].size; val inv = 1.0 / Math.sqrt(dims.toDouble())
        var prevD = DoubleArray(n); var prevL = IntArray(n); var curD = DoubleArray(n); var curL = IntArray(n)
        fun cost(i: Int, j: Int): Double { var s = 0.0; val a = template[i]; val b = cand[j]; for (k in 0 until dims) { val d = (a[k] - b[k]).toDouble(); s += d * d }; return Math.sqrt(s) * inv }
        for (j in 0 until n) { val c = cost(0, j); if (j > 0 && curD[j - 1] + c + penalty < c) { curD[j] = curD[j - 1] + c + penalty; curL[j] = curL[j - 1] + 1 } else { curD[j] = c; curL[j] = 1 } }
        for (i in 1 until m) {
            val t = prevD; prevD = curD; curD = t; val tl = prevL; prevL = curL; curL = tl
            for (j in 0 until n) {
                val c = cost(i, j)
                var best = prevD[j] + c + penalty; var bl = prevL[j] + 1                       // 템플릿만 한 칸 (소리가 더 길게 이어짐)
                if (j > 0) {
                    val d1 = prevD[j - 1] + c; if (d1 < best) { best = d1; bl = prevL[j - 1] + 1 }  // 나란히 한 칸씩
                    val d2 = curD[j - 1] + c + penalty; if (d2 < best) { best = d2; bl = curL[j - 1] + 1 }   // 비교 소리만 한 칸 (소리가 더 짧음)
                }
                curD[j] = best; curL[j] = bl
            }
        }
        var res = 99.0
        for (j in 0 until n) { val v = curD[j] / curL[j]; if (v < res) res = v }
        return res
    }
}
