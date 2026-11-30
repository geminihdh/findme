package com.family.findme

import android.content.Context

// 사용자가 정한 설정을 폰 안에 저장해요.
class Config(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("config", Context.MODE_PRIVATE)
    var name: String get() = p.getString("name", "폰아") ?: ""; set(v) { p.edit().putString("name", v.trim().take(12)).apply() }
    var phrase: String get() = p.getString("phrase", "어디에 있니") ?: ""; set(v) { p.edit().putString("phrase", v.trim().take(20)).apply() }
    var stopWord: String get() = p.getString("stop", "그만, 멈춰") ?: ""; set(v) { p.edit().putString("stop", v.trim().take(30)).apply() }
    var recog: Int get() = p.getInt("recog", 0); set(v) { p.edit().putInt("recog", v.coerceIn(0, 2)).apply() }   // 0 자동, 1 문장 맞춤, 2 자유
    var sensitivity: Int get() = p.getInt("sens", 4); set(v) { p.edit().putInt("sens", v.coerceIn(1, 5)).apply() }
    var gapListen: Boolean get() = p.getBoolean("gap", true); set(v) { p.edit().putBoolean("gap", v).apply() }     // 소리 사이에 쉬면서 멈춤 말 듣기
    var shakeStop: Boolean get() = p.getBoolean("shake", true); set(v) { p.edit().putBoolean("shake", v).apply() }   // 흔들면 멈추기
    var useAsr: Boolean get() = p.getBoolean("useasr", true); set(v) { p.edit().putBoolean("useasr", v).apply() }     // 글자 인식도 같이 쓰기
    var usePersonal: Boolean get() = p.getBoolean("usepers", true); set(v) { p.edit().putBoolean("usepers", v).apply() }  // 내 목소리 등록 쓰기
    var pSens: Int get() = p.getInt("psens", 2); set(v) { p.edit().putInt("psens", v.coerceIn(1, 5)).apply() }          // 내 목소리 민감도
    var vibrate: Boolean get() = p.getBoolean("vib", true); set(v) { p.edit().putBoolean("vib", v).apply() }
    var vibPattern: Int get() = p.getInt("vibp", 0); set(v) { p.edit().putInt("vibp", v.coerceIn(0, 2)).apply() }
    var sound: Boolean get() = p.getBoolean("snd", true); set(v) { p.edit().putBoolean("snd", v).apply() }
    var soundUri: String get() = p.getString("sndu", "") ?: ""; set(v) { p.edit().putString("sndu", v).apply() }   // 빈 값 = 기본 알람 소리
    var soundLabel: String get() = p.getString("sndl", "기본 알람 소리") ?: ""; set(v) { p.edit().putString("sndl", v).apply() }
    var volumePct: Int get() = p.getInt("vol", 100); set(v) { p.edit().putInt("vol", v.coerceIn(10, 100)).apply() }
    var durationSec: Int get() = p.getInt("dur", 30); set(v) { p.edit().putInt("dur", v).apply() }   // 0 = 멈출 때까지
    // 추가 문구: 한 줄에 "이름|문장"
    var extras: List<Target>
        get() = (p.getString("extras", "") ?: "").split("\n").mapNotNull { l -> val i = l.indexOf('|'); if (i < 0) null else Target(l.substring(0, i), l.substring(i + 1)) }.filter { it.display.isNotBlank() }
        set(v) { p.edit().putString("extras", v.joinToString("\n") { it.name.replace("|", " ").replace("\n", " ") + "|" + it.phrase.replace("|", " ").replace("\n", " ") }).apply() }

    fun targets(): List<Target> = listOf(Target(name, phrase)).filter { it.display.isNotBlank() } + extras
    fun matcher(): Matcher = Matcher(targets(), stopWord, sensitivity)
    fun summary(): String = targets().firstOrNull()?.display ?: ""
}

val VIB_PATTERNS = listOf(
    "짧게 반복" to longArrayOf(0, 500, 400),
    "길게 반복" to longArrayOf(0, 1500, 500),
    "SOS" to longArrayOf(0, 200, 200, 200, 200, 200, 600, 600, 200, 600, 200, 600, 600, 200, 200, 200, 200, 200, 1400),
)
val DURATIONS = listOf(15 to "15초", 30 to "30초", 60 to "1분", 120 to "2분", 0 to "멈출 때까지")
