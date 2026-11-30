package com.family.findme

// 한글을 발음에 가까운 자모 열로 바꾸고, 비슷한 정도(0~1)를 재요.
// 음성 인식이 이름을 조금 다르게 적어도(미수야/민수야, 어디 있니/어디에 있니) 같은 말로 알아보기 위한 거예요.
object Jamo {
    private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private val JONG = listOf("", "ㄱ", "ㄲ", "ㄳ", "ㄴ", "ㄵ", "ㄶ", "ㄷ", "ㄹ", "ㄺ", "ㄻ", "ㄼ", "ㄽ", "ㄾ", "ㄿ", "ㅀ", "ㅁ", "ㅂ", "ㅄ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ")
    private val CHO_MAP = mapOf('ㄲ' to 'ㄱ', 'ㄸ' to 'ㄷ', 'ㅃ' to 'ㅂ', 'ㅆ' to 'ㅅ', 'ㅉ' to 'ㅈ')
    private val JUNG_MAP = mapOf('ㅐ' to 'ㅔ', 'ㅒ' to 'ㅔ', 'ㅖ' to 'ㅔ', 'ㅙ' to 'ㅞ', 'ㅚ' to 'ㅞ', 'ㅢ' to 'ㅣ')

    // 받침은 실제 소리 나는 7가지(ㄱ ㄴ ㄷ ㄹ ㅁ ㅂ ㅇ)로 모아요
    private fun finalSound(j: String): Char? = when (j) {
        "" -> null
        "ㄱ", "ㄲ", "ㅋ", "ㄳ", "ㄺ" -> 'ㄱ'
        "ㄴ", "ㄵ", "ㄶ" -> 'ㄴ'
        "ㄷ", "ㅅ", "ㅆ", "ㅈ", "ㅊ", "ㅌ", "ㅎ" -> 'ㄷ'
        "ㄹ", "ㄼ", "ㄽ", "ㄾ", "ㅀ" -> 'ㄹ'
        "ㅁ", "ㄻ" -> 'ㅁ'
        "ㅂ", "ㅍ", "ㅄ", "ㄿ" -> 'ㅂ'
        "ㅇ" -> 'ㅇ'
        else -> null
    }

    fun normalize(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            if (ch in '가'..'힣') {
                val n = ch - '가'; val c = n / 588; val v = (n % 588) / 28; val j = n % 28
                if (c != 11) { val cc = CHO[c]; sb.append(CHO_MAP[cc] ?: cc) }   // 첫소리 ㅇ 은 소리가 없어요
                val vv = JUNG[v]; sb.append(JUNG_MAP[vv] ?: vv)
                finalSound(JONG[j])?.let { sb.append(it) }
            } else if (ch in 'a'..'z' || ch in '0'..'9') sb.append(ch)
        }
        return sb.toString()
    }

    // pattern 이 text 의 어느 부분과 가장 비슷한지 찾아서 비슷한 정도(0~1)를 돌려줘요. (text 앞뒤에 다른 말이 있어도 돼요)
    fun similarity(pattern: String, text: String): Double {
        val p = normalize(pattern); val t = normalize(text)
        if (p.isEmpty() || t.isEmpty()) return 0.0
        var prev = IntArray(t.length + 1)            // 첫 줄은 0: 어디서 시작해도 괜찮아요
        for (i in 1..p.length) {
            val cur = IntArray(t.length + 1); cur[0] = i
            for (j in 1..t.length) {
                val cost = if (p[i - 1] == t[j - 1]) 0 else 1
                cur[j] = minOf(prev[j - 1] + cost, prev[j] + 1, cur[j - 1] + 1)
            }
            prev = cur
        }
        val best = prev.min()
        return Math.max(0.0, 1.0 - best.toDouble() / p.length)
    }
}
