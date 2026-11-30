package com.family.findme

import java.io.File

// 음성 인식 모델의 낱말 사전을 읽어서, 내가 정한 문장이 사전에 있는 낱말로 이루어져 있는지 확인해요.
// 사전에 있으면 "이 문장만 알아들어라"고 인식기를 좁혀 줄 수 있어요(문장 맞춤 인식).
class Vocab(private val words: Set<String>) {
    val size get() = words.size
    private val maxLen = (words.maxOfOrNull { it.length } ?: 1).coerceAtMost(8)

    // 낱말 하나를 사전에 있는 조각들로 쪼개요. 그대로 있으면 그대로, 어절이 형태소로 나뉘어 있으면 나눠서(예: 어디+에). 안 되면 null.
    fun segment(word: String): List<String>? {
        if (word.isEmpty()) return emptyList()
        if (word in words) return listOf(word)
        val n = word.length
        val best = arrayOfNulls<List<String>>(n + 1); best[0] = emptyList()
        for (i in 1..n) for (l in 1..Math.min(maxLen, i)) {
            val prev = best[i - l] ?: continue
            val piece = word.substring(i - l, i)
            if (piece in words) { val cand = prev + piece; val cur = best[i]; if (cur == null || cand.size < cur.size) best[i] = cand }   // 조각 수가 가장 적은 쪼개기
        }
        return best[n]
    }

    // 문구들을 인식기에 넘길 문법(JSON 목록)으로 만들어요. 하나라도 사전에 없는 낱말이 있으면 그 문구는 빼요. 쓸 수 있는 문구가 없으면 null.
    class Result(val json: String?, val usable: List<Target>, val unknownWords: List<String>)
    fun grammarFor(targets: List<Target>): Result {
        val phrases = ArrayList<String>(); val usable = ArrayList<Target>(); val unknown = ArrayList<String>()
        for (t in targets) {
            val toks = ArrayList<String>(); var ok = true
            for (w in t.display.split(Regex("\\s+")).map { it.filter { c -> c in '가'..'힣' } }.filter { it.isNotEmpty() }) {
                val seg = segment(w); if (seg == null) { ok = false; unknown.add(w) } else toks.addAll(seg)
            }
            if (ok && toks.isNotEmpty()) { phrases.add(toks.joinToString(" ")); usable.add(t) }
        }
        if (phrases.isEmpty()) return Result(null, emptyList(), unknown.distinct())
        val json = (phrases.distinct() + "[unk]").joinToString(",", "[", "]") { "\"" + it.replace("\"", "") + "\"" }
        return Result(json, usable, unknown.distinct())
    }

    companion object {
        // 카디(Kaldi) 사전 파일(words.txt)은 한 줄에 "낱말 번호" 모양이에요
        fun load(modelDir: File): Vocab? {
            val f = listOf("graph/words.txt", "words.txt").map { File(modelDir, it) }.firstOrNull { it.exists() } ?: return null
            val set = HashSet<String>(); f.forEachLine(Charsets.UTF_8) { l -> val w = l.trim().substringBefore(' ').substringBefore('\t'); if (w.isNotEmpty() && !w.startsWith("<") && !w.startsWith("!") && !w.startsWith("#")) set.add(w) }
            return if (set.size > 100) Vocab(set) else null
        }
    }
}

// 인식기가 문법 모드에서 돌려주는 "[unk]" 표시를 지워요
fun cleanHeard(s: String): String = s.replace("[unk]", " ").replace(Regex("\\s+"), " ").trim()
