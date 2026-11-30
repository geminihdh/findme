package com.family.findme

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var pill: TextView; private lateinit var msg: TextView; private lateinit var mainBtn: TextView; private lateinit var ringBtn: TextView
    private lateinit var prog: ProgressBar; private lateinit var preview: TextView; private lateinit var soundBtn: TextView
    private lateinit var extrasBox: LinearLayout
    private lateinit var pvStatus: TextView
    private var enrolling = false
    @Volatile private var prep = -1
    private val tick = object : Runnable { override fun run() { refreshStatus(); handler.postDelayed(this, 600) } }

    companion object { const val REQ_PERM = 21; const val REQ_RING = 22; const val REQ_FILE = 23 }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        cfg = Config(this)
        window.statusBarColor = C.BG; window.navigationBarColor = C.BG
        @Suppress("DEPRECATION") window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(build())
        refreshStatus()
    }
    override fun onResume() { super.onResume(); handler.removeCallbacks(tick); handler.post(tick) }
    override fun onPause() { handler.removeCallbacks(tick); super.onPause() }

    // ---------- 화면 ----------
    private fun card(title: String, sub: String? = null): LinearLayout {
        val c = card(16)
        c.addView(tv(title, 18f, C.INK, 2))
        if (sub != null) c.addView(tv(sub, 13.5f, C.MUTED).apply { setLineSpacing(0f, 1.25f) }, lp(MATCH, WRAP, 0f, 0, 4, 0, 10)) else c.addView(View(this), lp(MATCH, 10))
        return c
    }
    private fun seek(max: Int, value: Int, onChange: (Int) -> Unit): SeekBar = SeekBar(this).apply {
        this.max = max; progress = value
        progressTintList = ColorStateList.valueOf(C.PRIMARY); thumbTintList = ColorStateList.valueOf(C.PRIMARY_DARK)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }
    private fun watch(et: EditText, f: (String) -> Unit) { et.addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { f(s?.toString() ?: ""); ListenService.reload(); updatePreview() }; override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} }) }
    private fun row(title: String, sub: String, right: View): LinearLayout = hbox().apply {
        addView(vbox().apply { addView(tv(title, 16f, C.INK, 1)); if (sub.isNotEmpty()) addView(tv(sub, 12.5f, C.MUTED), lp(WRAP, WRAP, 0f, 0, 2, 0, 0)) }, LinearLayout.LayoutParams(0, WRAP, 1f)); addView(right)
    }

    private fun build(): View {
        val sv = ScrollView(this).apply { setBackgroundColor(C.BG); isVerticalScrollBarEnabled = false }
        val col = vbox(16).apply { setPadding(dp(16), dp(20), dp(16), dp(32)) }
        sv.addView(col, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(tv("어디 있니?", 28f, C.INK, 2), lp(MATCH, WRAP, 0f, 2, 0, 2, 4))
        col.addView(tv("폰 이름을 부르면 진동과 소리로 \"여기 있어요!\" 하고 알려 줘요.", 14f, C.MUTED), lp(MATCH, WRAP, 0f, 2, 0, 2, 16))

        // ----- 상태 -----
        val st = card(18)
        pill = pill("꺼져 있어요", C.MUTED, C.FIELD, 13f)
        st.addView(hbox().apply { addView(pill) })
        msg = tv("", 14.5f, C.MUTED).apply { setLineSpacing(0f, 1.25f) }; st.addView(msg, lp(MATCH, WRAP, 0f, 0, 10, 0, 10))
        prog = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = ColorStateList.valueOf(C.PRIMARY); visibility = View.GONE }; st.addView(prog, lp(MATCH, 8, 0f, 0, 0, 0, 10))
        mainBtn = button("듣기 시작") { toggleListen() }; st.addView(mainBtn, lp(MATCH, WRAP))
        ringBtn = button("🔔 지금 울려 보기", false) { toggleRing() }; st.addView(ringBtn, lp(MATCH, WRAP, 0f, 0, 10, 0, 0))
        col.addView(st, lp(MATCH, WRAP, 0f, 0, 0, 0, 14))

        // ----- 부르는 말 -----
        val ph = card("부르는 말", "이름과 문장을 마음대로 바꿀 수 있어요. 소리 나는 대로 적어 주세요.")
        val etName = input("이름 (예: 폰아, 민수야)", cfg.name, max = 12); watch(etName) { cfg.name = it }
        val etPhrase = input("문장 (예: 어디에 있니)", cfg.phrase, max = 20); watch(etPhrase) { cfg.phrase = it }
        ph.addView(label("이름")); ph.addView(etName, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        ph.addView(label("문장")); ph.addView(etPhrase, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        preview = tv("", 15f, C.PRIMARY_DARK, 2).apply { setPadding(dp(14), dp(12), dp(14), dp(12)); fill(C.PRIMARY_SOFT, 14) }; ph.addView(preview, lp(MATCH, WRAP, 0f, 0, 0, 0, 12))
        extrasBox = vbox(); ph.addView(extrasBox)
        ph.addView(textButton("+ 다른 부르는 말 추가") { addExtra() })
        col.addView(ph, lp(MATCH, WRAP, 0f, 0, 0, 0, 14)); drawExtras(); updatePreview()

        // ----- 내 목소리 등록 -----
        val pv = card("내 목소리 등록 (추천)", "부르는 말을 내 목소리로 5번 녹음해 두면, 글자 인식이 잘 못 알아듣는 이름도 알아봐요. 멀리서 부르는 소리도 자동으로 같이 만들어 저장해요.")
        pvStatus = tv("", 14.5f, C.INK, 1); pv.addView(pvStatus, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        pv.addView(hbox().apply {
            addView(button("🎙️ 등록하기") { openEnroll() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(button("삭제", false, true) { if (PersonalStore.exists(filesDir)) { PersonalStore.delete(filesDir); ListenService.restartIfOn(this@MainActivity); toast(this@MainActivity, "등록한 목소리를 지웠어요."); updatePersonal() } }, LinearLayout.LayoutParams(WRAP, WRAP).also { it.leftMargin = dp(8) })
        })
        pv.addView(row("내 목소리 등록 사용", "들리는 말을 등록한 내 목소리와 비교해요", switchView(cfg.usePersonal) { cfg.usePersonal = it; ListenService.restartIfOn(this) }), lp(MATCH, WRAP, 0f, 0, 12, 0, 8))
        pv.addView(row("글자 인식도 같이 쓰기", "끄면 배터리를 덜 쓰고 빨리 시작해요. 대신 \"그만\" 같은 멈춤 말은 못 알아들어서 흔들기·버튼으로 멈춰요", switchView(cfg.useAsr) { cfg.useAsr = it; ListenService.restartIfOn(this) }), lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val psTxt = tv("", 14f, C.MUTED, 1); fun psLabel() { psTxt.text = "내 목소리 민감도 ${cfg.pSens} / 5  (" + listOf("아주 엄격", "엄격 · 추천", "보통", "민감", "아주 민감")[cfg.pSens - 1] + ")" }; psLabel()
        pv.addView(psTxt); pv.addView(seek(4, cfg.pSens - 1) { p -> cfg.pSens = p + 1; psLabel(); ListenService.reload() }, lp(MATCH, WRAP, 0f, 0, 2, 0, 6))
        pv.addView(tv("민감하게 하면 멀리서도 잘 알아듣지만, 다른 사람 이름을 부르는 비슷한 말에도 울릴 수 있어요.", 12.5f, C.MUTED).apply { setLineSpacing(0f, 1.2f) })
        col.addView(pv, lp(MATCH, WRAP, 0f, 0, 0, 0, 14)); updatePersonal()

        // ----- 반응 -----
        val re = card("반응", "불렀을 때 폰이 어떻게 알려 줄지 정해요.")
        re.addView(row("진동", "진동으로 알려요", switchView(cfg.vibrate) { cfg.vibrate = it; ListenService.reload(); toast(this, if (!it && !cfg.sound) "진동과 소리가 모두 꺼지면 진동으로 울려요." else "저장했어요.") }), lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        val chips = FlowLayout(this, 8, 8); fun drawPat() { chips.removeAllViews(); VIB_PATTERNS.forEachIndexed { i, p -> chips.addView(chip(p.first, cfg.vibPattern == i) { cfg.vibPattern = i; drawPat() }) } }; drawPat()
        re.addView(chips, lp(MATCH, WRAP, 0f, 0, 0, 0, 14))
        re.addView(row("소리", "알람 소리 채널이라 무음 모드에서도 나요", switchView(cfg.sound) { cfg.sound = it; ListenService.reload() }), lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        soundBtn = tv("🎵 ${cfg.soundLabel}", 15f, C.PRIMARY_DARK, 1).apply { setPadding(dp(14), dp(12), dp(14), dp(12)); tappable(C.PRIMARY_SOFT, 14); setOnClickListener { chooseSound() } }
        re.addView(soundBtn, lp(MATCH, WRAP, 0f, 0, 0, 0, 14))
        val volTxt = tv("볼륨 ${cfg.volumePct}%", 14f, C.MUTED, 1)
        re.addView(volTxt); re.addView(seek(9, cfg.volumePct / 10 - 1) { p -> cfg.volumePct = (p + 1) * 10; volTxt.text = "볼륨 ${cfg.volumePct}%"; ListenService.reload() }, lp(MATCH, WRAP, 0f, 0, 2, 0, 12))
        re.addView(tv("울리는 시간", 14f, C.MUTED, 1), lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        val dur = FlowLayout(this, 8, 8); fun drawDur() { dur.removeAllViews(); DURATIONS.forEach { d -> dur.addView(chip(d.second, cfg.durationSec == d.first) { cfg.durationSec = d.first; drawDur() }) } }; drawDur()
        re.addView(dur, lp(MATCH, WRAP, 0f, 0, 0, 0, 14))
        re.addView(tv("멈추는 방법", 16f, C.INK, 1), lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        re.addView(row("소리 사이에 쉬면서 듣기", "4초 울리고 2.5초 쉬어요. 쉬는 틈에 멈춤 말을 들어요 (노래가 크게 울리면 말을 못 알아들어서요)", switchView(cfg.gapListen) { cfg.gapListen = it }), lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        re.addView(row("흔들면 멈추기", "폰을 집어서 세게 흔들면 멈춰요", switchView(cfg.shakeStop) { cfg.shakeStop = it }), lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val etStop = input("멈춤 말 (예: 그만, 멈춰)", cfg.stopWord, max = 30); watch(etStop) { cfg.stopWord = it }
        re.addView(label("멈춤 말 (쉼표로 여러 개, 쉬는 틈에 말하면 멈춰요)")); re.addView(etStop, lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        re.addView(tv("알림의 \"멈추기\" 버튼을 눌러도 멈춰요.", 12.5f, C.MUTED).apply { setLineSpacing(0f, 1.2f) })
        col.addView(re, lp(MATCH, WRAP, 0f, 0, 0, 0, 14))

        // ----- 인식 조절 -----
        val tu = card("인식 조절", "잘 안 알아들으면 민감도를 올리고, 엉뚱하게 울리면 내려요.")
        val sensTxt = tv("", 14f, C.MUTED, 1); fun sensLabel() { sensTxt.text = "민감도 ${cfg.sensitivity} / 5  (" + listOf("아주 엄격", "엄격", "보통", "민감", "아주 민감")[cfg.sensitivity - 1] + ")" }; sensLabel()
        tu.addView(sensTxt); tu.addView(seek(4, cfg.sensitivity - 1) { p -> cfg.sensitivity = p + 1; sensLabel(); ListenService.reload() }, lp(MATCH, WRAP, 0f, 0, 2, 0, 12))
        tu.addView(label("인식 방식"))
        val rc = FlowLayout(this, 8, 8); fun drawRc() { rc.removeAllViews(); listOf(0 to "자동 (추천)", 1 to "문장 맞춤", 2 to "자유").forEach { r -> rc.addView(chip(r.second, cfg.recog == r.first) { cfg.recog = r.first; ListenService.reload(); drawRc() }) } }; drawRc()
        tu.addView(rc, lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        tu.addView(tv("자동: 사전에 있는 말이면 \"문장 맞춤\"(내가 정한 말만 알아들어서 정확해요), 사전에 없는 이름이면 \"자유\"로 들어요. 안 되면 방식을 바꿔 비교해 보세요.", 12.5f, C.MUTED).apply { setLineSpacing(0f, 1.2f) }, lp(MATCH, WRAP, 0f, 0, 0, 0, 12))
        tu.addView(button("👂 들은 말 보기", false) { showHeard() })
        tu.addView(tv("폰이 실제로 어떻게 알아듣는지 보면서 이름을 맞춰 갈 수 있어요. 이름을 다르게 적어 보거나 \"다른 부르는 말\"에 비슷한 말을 넣어 보세요.", 12.5f, C.MUTED).apply { setLineSpacing(0f, 1.2f) }, lp(MATCH, WRAP, 0f, 0, 8, 0, 0))
        col.addView(tu, lp(MATCH, WRAP, 0f, 0, 0, 0, 14))

        // ----- 꼭 알아두기 -----
        val he = card("꼭 알아두기")
        fun note(t: String) = he.addView(tv("• $t", 13.5f, C.MUTED).apply { setLineSpacing(0f, 1.3f) }, lp(MATCH, WRAP, 0f, 0, 0, 0, 6))
        note("듣는 동안 알림 표시줄에 \"듣는 중\" 알림이 계속 떠 있어요. 지우면 안 돼요.")
        note("폰을 껐다 켜면 자동으로 듣지 않아요. 안드로이드 규칙이라 앱을 한 번 열고 \"듣기 시작\"을 눌러야 해요.")
        note("삼성 폰은 절전 때문에 앱이 꺼질 수 있어요. 아래 버튼에서 이 앱을 \"제한 없음\"으로 바꿔 주세요.")
        note("계속 듣기 때문에 배터리를 더 써요. 마이크를 쓰는 동안 화면 위에 초록 점이 보여요.")
        note("말소리는 폰 안에서만 처리하고 어디에도 보내거나 저장하지 않아요.")
        note("통화 중이거나 다른 앱이 마이크를 쓰면 그동안은 못 들어요.")
        he.addView(button("🔋 절전 설정 열기", false) { openBattery() }, lp(MATCH, WRAP, 0f, 8, 0, 0, 0))
        col.addView(he)
        return sv
    }

    private fun updatePersonal() {
        val m = PersonalStore.load(filesDir)
        pvStatus.text = if (m == null) "아직 등록하지 않았어요." else "✅ 등록됨: \"${m.phrase}\" (내 목소리 ${m.near.size}개 + 멀리서 들리는 소리 ${m.far.size}개)"
        pvStatus.setTextColor(if (m == null) C.MUTED else C.OK)
    }

    // ---------- 내 목소리 등록 화면 ----------
    private fun openEnroll() {
        if (enrolling) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERM + 100); return }
        if (cfg.summary().isBlank()) { toast(this, "먼저 부르는 말을 입력해 주세요."); return }
        enrolling = true; val wasOn = Bus.state != State.OFF
        if (wasOn) { ListenService.stop(this); Bus.set(State.OFF) }   // 마이크를 같이 쓸 수 없어서 잠깐 꺼요
        val phrase = cfg.summary(); val nm = cfg.name.ifBlank { "폰아" }
        val prompts = ArrayList<Pair<String, Boolean>>()   // (말, 부르는 말인지)
        repeat(5) { prompts.add(phrase to true) }
        prompts.add((if (nm.startsWith("엄마")) "아빠 " else "엄마 ") + cfg.phrase to false); prompts.add("$nm 어디 갔니" to false); prompts.add(cfg.phrase to false)
        val pos = ArrayList<ShortArray>(); val neg = ArrayList<ShortArray>(); var step = 0; var busy = false
        val sh = Sheet(this, "내 목소리 등록", tall = true)
        val head = tv("", 13.5f, C.MUTED).apply { setLineSpacing(0f, 1.25f) }; sh.body.addView(head, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val say = tv("", 24f, C.PRIMARY_DARK, 2).apply { gravity = Gravity.CENTER; setPadding(dp(12), dp(18), dp(12), dp(18)); fill(C.PRIMARY_SOFT, 18) }; sh.body.addView(say, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 60; progressTintList = ColorStateList.valueOf(C.PRIMARY) }; sh.body.addView(bar, lp(MATCH, 8, 0f, 0, 0, 0, 10))
        val info = tv("", 14.5f, C.INK, 1).apply { setLineSpacing(0f, 1.25f) }; sh.body.addView(info, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val rec = Recorder()
        lateinit var recBtn: TextView
        fun finish() {
            say.text = "저장하는 중…"; info.text = "멀리서 들리는 소리를 만들고 있어요. 몇 초 걸려요."; recBtn.visibility = View.GONE
            Thread {
                val rep = Personal.build(phrase, pos, neg) { m -> runOnUiThread { info.text = m } }
                runOnUiThread {
                    if (rep.model != null) { PersonalStore.save(filesDir, rep.model); cfg.usePersonal = true }
                    say.text = if (rep.model != null) (if (rep.ok) "등록 완료!" else "등록했어요 (주의)") else "등록하지 못했어요"; info.text = rep.message + (if (rep.model != null) "\n이제 \"듣기 시작\"을 누르고 불러 보세요. 잘 안 되면 민감도를 올리거나 다시 등록해 보세요." else "")
                    updatePersonal(); enrolling = false
                    sh.footer.removeAllViews(); sh.footer.addView(button("닫기") { sh.dismiss() }, LinearLayout.LayoutParams(MATCH, WRAP))
                }
            }.start()
        }
        fun show() {
            val (text, isPos) = prompts[step]
            head.text = if (isPos) "① 조용한 곳에서 평소 부르듯이 아래 말을 또박또박 말해 주세요. (${step + 1} / 5)\n폰은 평소 놓아 둘 거리(팔 길이쯤)에 두고 하세요." else "② 이번에는 일부러 비슷하지만 다른 말이에요. 잘못 울리는 걸 막는 데 써요. (${step - 4} / 3)"
            say.text = "\"$text\""; info.text = "버튼을 누르고 말해 주세요."
        }
        recBtn = button("🎙️ 녹음하기") {
            if (busy) return@button; busy = true; recBtn.text = "듣는 중… 말해 주세요"; info.text = ""
            rec.record({ db, sp -> bar.progress = (db + 60).toInt().coerceIn(0, 60) }) { pcm, msg ->
                busy = false; recBtn.text = "🎙️ 녹음하기"; bar.progress = 0
                if (pcm == null) info.text = "⚠️ $msg" else {
                    if (prompts[step].second) pos.add(pcm) else neg.add(pcm)
                    info.text = "✅ $msg"; step++
                    if (step >= prompts.size) finish() else show()
                }
            }
        }
        sh.footer.addView(recBtn, LinearLayout.LayoutParams(MATCH, WRAP))
        sh.onClose = { rec.cancel(); enrolling = false; if (wasOn) ListenService.start(this) }
        show(); sh.show()
    }

    private fun updatePreview() { val s = cfg.summary(); preview.text = if (s.isBlank()) "이름이나 문장을 입력해 주세요." else "\"$s?\" 라고 불러 보세요" }

    private fun drawExtras() {
        extrasBox.removeAllViews()
        val list = cfg.extras
        list.forEachIndexed { i, t ->
            extrasBox.addView(hbox().apply {
                setPadding(dp(12), dp(8), dp(4), dp(8)); fill(C.FIELD, 12)
                addView(tv(t.display, 15f, C.INK, 1), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(iconButton(Ic.TRASH, C.DANGER, Color.TRANSPARENT, 38, 18) { cfg.extras = cfg.extras.toMutableList().also { it.removeAt(i) }; ListenService.reload(); drawExtras() })
            }, lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
        }
    }
    private fun addExtra() {
        val s = Sheet(this, "다른 부르는 말")
        val n = input("이름", "", max = 12); val p = input("문장", cfg.phrase, max = 20)
        s.body.addView(tv("예) 이름이 잘 안 알아들어질 때 비슷한 소리의 이름을 넣어 두면 좋아요.", 13.5f, C.MUTED), lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        s.body.addView(label("이름")); s.body.addView(n, lp(MATCH, WRAP, 0f, 0, 0, 0, 10)); s.body.addView(label("문장")); s.body.addView(p, lp(MATCH, WRAP))
        s.footer.addView(button("취소", false) { s.dismiss() }, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.rightMargin = dp(10) })
        s.footer.addView(button("추가") { val t = Target(n.text.toString().trim(), p.text.toString().trim()); if (t.display.isBlank()) toast(this, "내용을 입력해 주세요.") else { cfg.extras = cfg.extras + t; ListenService.reload(); drawExtras(); s.dismiss() } }, LinearLayout.LayoutParams(0, WRAP, 1f))
        s.show()
    }

    // ---------- 켜고 끄기 ----------
    private fun toggleListen() {
        if (Bus.state != State.OFF && ListenService.instance != null) { ListenService.stop(this); Bus.set(State.OFF); refreshStatus(); return }
        if (cfg.summary().isBlank()) { toast(this, "먼저 부르는 말을 입력해 주세요."); return }
        val need = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (need.isNotEmpty()) { requestPermissions(need.toTypedArray(), REQ_PERM); return }
        if (!ModelStore.bundled(this)) { toast(this, "이 설치 파일에는 음성 인식 모델이 들어 있지 않아요. 안내서대로 다시 만든 APK를 설치해 주세요."); return }
        if (!ModelStore.ready(this)) {
            Bus.set(State.PREPARING, "음성 인식 모델을 처음 한 번 준비하는 중이에요. 1분쯤 걸려요…"); prep = 0; refreshStatus()
            Thread { try { ModelStore.unpack(this) { prep = it } } catch (e: Exception) { Bus.set(State.ERROR, "모델 준비에 실패했어요: " + (e.message ?: "")); prep = -1; return@Thread }
                prep = -1; runOnUiThread { ListenService.start(this) } }.start()
        } else ListenService.start(this)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM + 100) { if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) openEnroll() else toast(this, "마이크 권한이 있어야 등록할 수 있어요."); return }
        if (requestCode != REQ_PERM) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) toggleListen()
        else toast(this, "마이크 권한이 있어야 들을 수 있어요. 폰 설정 → 앱 → 어디 있니 → 권한에서 마이크를 허용해 주세요.")
    }
    private fun toggleRing() { if (Ringer.active) Ringer.stop(this) else Ringer.start(this, cfg) { Ringer.restoreVolume(this) }; handler.postDelayed({ refreshStatus() }, 300) }

    private fun openBattery() {
        try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (e2: Exception) { toast(this, "설정을 열 수 없어요. 설정 → 앱 → 어디 있니 → 배터리에서 \"제한 없음\"을 골라 주세요.") } }
    }

    private fun refreshStatus() {
        val s = Bus.state; val on = s != State.OFF
        val (fg, bg, label) = when (s) { State.OFF -> Triple(C.MUTED, C.FIELD, "꺼져 있어요"); State.PREPARING -> Triple(C.WARN, C.WARN_SOFT, "준비 중"); State.LISTENING -> Triple(C.OK, C.OK_SOFT, "듣는 중"); State.RINGING -> Triple(C.DANGER, C.DANGER_SOFT, "울리는 중"); State.ERROR -> Triple(C.DANGER, C.DANGER_SOFT, "문제가 있어요") }
        pill.text = label; pill.setTextColor(fg); pill.fill(bg, 99)
        msg.text = if (s == State.OFF) "\"듣기 시작\"을 누르면 화면이 꺼져 있어도 계속 들어요." else Bus.message
        if (s == State.LISTENING) msg.text = "${Bus.message}" + (if (Bus.speaking) "  🗣️ 말소리 감지" else "")
        prog.visibility = if (prep in 0..99) View.VISIBLE else View.GONE; if (prep >= 0) prog.progress = prep
        mainBtn.text = if (on) "듣기 끄기" else "듣기 시작"
        ringBtn.text = if (Ringer.active) "⏹ 멈추기" else "🔔 지금 울려 보기"
    }

    // ---------- 소리 고르기 ----------
    private fun chooseSound() {
        chooseSheet(this, "울릴 소리", listOf("default" to "기본 알람 소리", "ring" to "폰의 벨소리·알람음 고르기", "file" to "내 음악 파일 고르기"), null) { id ->
            when (id) {
                "default" -> { cfg.soundUri = ""; cfg.soundLabel = "기본 알람 소리"; soundBtn.text = "🎵 ${cfg.soundLabel}"; ListenService.reload() }
                "ring" -> try {
                    val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "울릴 소리")
                    if (cfg.soundUri.isNotEmpty()) i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(cfg.soundUri))
                    startActivityForResult(i, REQ_RING)
                } catch (e: Exception) { toast(this, "소리 고르기 화면을 열 수 없어요.") }
                "file" -> try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), REQ_FILE) } catch (e: Exception) { toast(this, "파일 고르기 화면을 열 수 없어요.") }
            }
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null) return
        if (req == REQ_RING) {
            @Suppress("DEPRECATION") val u: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (u != null) { cfg.soundUri = u.toString(); cfg.soundLabel = try { RingtoneManager.getRingtone(this, u).getTitle(this) } catch (e: Exception) { "선택한 소리" }; soundBtn.text = "🎵 ${cfg.soundLabel}"; ListenService.reload() }
        } else if (req == REQ_FILE) {
            val u = data.data ?: return
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
            var name = "선택한 음악"; try { contentResolver.query(u, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) } } } catch (e: Exception) { }
            cfg.soundUri = u.toString(); cfg.soundLabel = name; soundBtn.text = "🎵 $name"; ListenService.reload()
        }
    }

    // ---------- 들은 말 보기 ----------
    private fun showHeard() {
        val s = Sheet(this, "들은 말 보기", tall = true)
        s.body.addView(tv("듣기가 켜져 있을 때, 폰이 알아들은 말이 여기 나와요. 막대는 지금 마이크로 들어오는 소리 크기예요.", 13.5f, C.MUTED).apply { setLineSpacing(0f, 1.25f) }, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 60; progressTintList = ColorStateList.valueOf(C.PRIMARY) }
        s.body.addView(bar, lp(MATCH, 8, 0f, 0, 0, 0, 8))
        val modeTv = tv("", 12.5f, C.PRIMARY_DARK, 1); s.body.addView(modeTv, lp(MATCH, WRAP, 0f, 0, 0, 0, 10))
        val list = vbox(); s.body.addView(list)
        val t = object : Runnable { override fun run() {
            bar.progress = (Bus.db + 60).toInt().coerceIn(0, 60); modeTv.text = (if (Bus.mode.isEmpty()) "" else "지금 방식: " + Bus.mode + "\n") + (if (Bus.state == State.OFF) "" else "소리 크기 %.0fdB · 말소리로 인정하는 기준 %.0fdB".format(Bus.db, Bus.thr))
            list.removeAllViews()
            val items = Bus.recent().filter { it.final || it.called }.reversed()
            if (Bus.state == State.OFF) list.addView(tv("듣기가 꺼져 있어요. 먼저 \"듣기 시작\"을 눌러 주세요.", 14f, C.MUTED))
            else if (items.isEmpty()) list.addView(tv("아직 알아들은 말이 없어요. 말을 해 보세요.", 14f, C.MUTED))
            for (h in items.take(15)) {
                val pct = h.best?.let { Math.round(it.similarity * 100).toInt() }
                val ok = h.called
                list.addView(vbox(12).apply {
                    fill(if (ok) C.OK_SOFT else C.FIELD, 14)
                    addView(tv(h.text.ifBlank { "(빈 말)" }, 15.5f, C.INK, 2))
                    addView(tv(if (ok) "✅ 불렀다고 알아들었어요" else if (pct != null) "가장 비슷한 문구와 ${pct}% 닮았어요 (기준 ${Math.round(cfg.matcher().threshold() * 100)}%)" else "", 12.5f, if (ok) C.OK else C.MUTED), lp(WRAP, WRAP, 0f, 0, 4, 0, 0))
                }, lp(MATCH, WRAP, 0f, 0, 0, 0, 8))
            }
            handler.postDelayed(this, 700)
        } }
        s.onClose = { handler.removeCallbacks(t) }
        s.show(); handler.post(t)
    }
}
