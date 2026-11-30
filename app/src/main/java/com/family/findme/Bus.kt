package com.family.findme

// 서비스가 지금 무엇을 하는지, 방금 무슨 말을 알아들었는지를 화면에 알려 주는 게시판이에요.
enum class State { OFF, PREPARING, LISTENING, RINGING, ERROR }
class Heard(val time: Long, val text: String, val final: Boolean, val best: Hit?, val called: Boolean)

object Bus {
    @Volatile var state = State.OFF
    @Volatile var message = ""
    @Volatile var mode = ""
    @Volatile var db = -90.0
    @Volatile var speaking = false
    @Volatile var thr = -54.0
    private val heard = ArrayList<Heard>()
    @Synchronized fun add(h: Heard) { heard.add(h); while (heard.size > 40) heard.removeAt(0) }
    @Synchronized fun recent(): List<Heard> = heard.toList()
    @Synchronized fun clear() { heard.clear() }
    fun set(s: State, msg: String = "") { state = s; message = msg }
}
