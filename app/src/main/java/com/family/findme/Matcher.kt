package com.family.findme

// 알아들은 글자가 "이름 + 문장"과 얼마나 비슷한지 판단해요.
class Target(val name: String, val phrase: String) {
    val display: String get() = (name.trim() + " " + phrase.trim()).trim()
}

class Hit(val target: Target, val similarity: Double)

class Matcher(var targets: List<Target>, var stopWord: String, var sensitivity: Int) {
    // 민감도 1(엄격)~5(민감) → 비슷해야 하는 정도
    fun threshold(): Double = doubleArrayOf(0.97, 0.90, 0.80, 0.70, 0.62)[sensitivity.coerceIn(1, 5) - 1]

    fun best(text: String): Hit? {
        var h: Hit? = null
        for (t in targets) {
            if (Jamo.normalize(t.display).length < 3) continue
            val s = Jamo.similarity(t.display, text)
            if (h == null || s > h.similarity) h = Hit(t, s)
        }
        return h
    }
    fun check(text: String): Hit? { val b = best(text) ?: return null; return if (b.similarity >= threshold()) b else null }

    // 멈춤 말(예: "그만")은 짧아서 조금 더 엄격하게 봐요
    fun stopWords(): List<String> = stopWord.split(',', '，', '、', '/', '\n').map { it.trim() }.filter { Jamo.normalize(it).length >= 2 }.take(4)
    fun isStop(text: String): Boolean = stopWords().any { w ->
        val s = Jamo.similarity(w, text)
        s >= 0.99 || (Jamo.normalize(w).length >= 4 && s >= 0.85)
    }
}
