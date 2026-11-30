package com.family.findme

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

// 화면이 꺼져 있어도 마이크로 계속 듣는 서비스예요. (알림 표시줄에 "듣는 중" 알림이 떠 있어야 안드로이드가 허용해요)
class ListenService : Service() {
    companion object {
        const val ACTION_STOP = "com.family.findme.STOP"
        const val ACTION_STOP_RING = "com.family.findme.STOP_RING"
        private const val CH_LISTEN = "listen"; private const val CH_FOUND = "found"
        private const val ID_LISTEN = 11; private const val ID_FOUND = 12
        @Volatile var instance: ListenService? = null
        fun start(ctx: Context) { val i = Intent(ctx, ListenService::class.java); if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, ListenService::class.java)) }
        fun reload() { instance?.reloadConfig() }
        fun restartIfOn(ctx: Context) { if (instance != null) restart(ctx) }
        fun restart(ctx: Context) { stop(ctx); android.os.Handler(Looper.getMainLooper()).postDelayed({ start(ctx) }, 900) }
    }

    private lateinit var cfg: Config
    @Volatile private var running = false
    private var thread: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var detector: Detector? = null
    @Volatile private var rebuild = true
    private var vocab: Vocab? = null
    private var shakeListener: SensorEventListener? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); instance = this; cfg = Config(this); channels() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_STOP_RING -> { Ringer.stop(this); return START_STICKY }
        }
        try {
            val n = listenNotification("듣는 중이에요", cfg.summary())
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID_LISTEN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(ID_LISTEN, n)
        } catch (e: Exception) { Bus.set(State.ERROR, "듣기를 시작하지 못했어요: " + (e.message ?: "")); stopSelf(); return START_NOT_STICKY }
        if (!running) { running = true; Bus.clear(); Bus.set(State.PREPARING, "음성 인식을 준비하는 중이에요…"); thread = Thread { loop() }.also { it.start() } }
        return START_STICKY
    }

    fun reloadConfig() { cfg = Config(this); detector?.matcher?.let { m -> m.targets = cfg.targets(); m.stopWord = cfg.stopWord; m.sensitivity = cfg.sensitivity }; detector?.personalMult = Personal.multFor(cfg.pSens); rebuild = true }

    // 인식 방식: 사전에 있는 낱말로만 된 문구는 "그 말만 알아들어라"고 좁혀서 훨씬 잘 알아듣게 해요. 사전에 없는 이름이 있으면 자유 인식으로 들어요.
    private fun applyMode(asr: VoskAsr) {
        val v = vocab; val targets = cfg.targets(); var grammar: String? = null; var desc: String
        if (Ringer.active) {   // 울리는 동안에는 멈춤 말만 알아듣게 좁혀요 (사전에 없으면 그냥 들어요)
            val stops = cfg.matcher().stopWords().map { Target("", it) }
            val r = if (v != null && stops.isNotEmpty()) v.grammarFor(stops) else null
            if (r?.json != null && r.usable.size == stops.size) grammar = r.json
            try { asr.setGrammar(grammar) } catch (e: Throwable) { try { asr.setGrammar(null) } catch (e2: Throwable) { } }
            Bus.mode = if (grammar != null) "멈춤 말만 듣는 중" else "멈춤 말 듣는 중 (자유 인식)"; return
        }
        if (cfg.recog == 2) desc = "자유 인식"
        else if (v == null) desc = "자유 인식 (모델 사전을 읽지 못했어요)"
        else {
            val r = v.grammarFor(targets)
            if (r.json != null && (cfg.recog == 1 || r.usable.size == targets.size)) { grammar = r.json; desc = "문장 맞춤 인식" + (if (r.unknownWords.isNotEmpty()) " (사전에 없는 말 빼고: " + r.unknownWords.joinToString(", ") + ")" else "") }
            else desc = "자유 인식 (사전에 없는 말: " + r.unknownWords.joinToString(", ") + ")"
        }
        try { asr.setGrammar(grammar) } catch (e: Throwable) { try { asr.setGrammar(null) } catch (e2: Throwable) { }; desc = "자유 인식 (문장 맞춤을 쓰지 못했어요)" }
        Bus.mode = desc
    }

    private fun loop() {
        var asr: Asr? = null; var rec: AudioRecord? = null
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "findme:listen").also { it.acquire() }   // 화면이 꺼져도 계속 듣게 해요
            val model = if (cfg.usePersonal) PersonalStore.load(filesDir) else null
            val useAsr = cfg.useAsr || model == null     // 내 목소리 등록이 없으면 글자 인식을 꼭 써요
            if (useAsr) {
                if (!ModelStore.ready(this)) { if (!ModelStore.bundled(this)) { Bus.set(State.ERROR, "음성 인식 모델이 앱에 들어 있지 않아요."); return }; ModelStore.unpack(this) { }; }
                val v = VoskAsr(ModelStore.dir(this)); asr = v; vocab = try { Vocab.load(ModelStore.dir(this)) } catch (e: Throwable) { null }; applyMode(v)
            } else { asr = NullAsr; Bus.mode = "내 목소리 등록만 사용 (글자 인식 꺼짐)" }
            rebuild = false
            val det = Detector(asr!!, cfg.matcher(), object : DetectorListener {
                override fun onHeard(text: String, final: Boolean, best: Hit?) { Bus.add(Heard(System.currentTimeMillis(), text, final, best, false)) }
                override fun onPersonal(percent: Int, matched: Boolean) { Bus.add(Heard(System.currentTimeMillis(), "🎙 내 목소리와 비교: 일치도 ${percent}%", true, null, false)) }
                override fun onCalled(hit: Hit) { called(hit) }
                override fun onStopWord() { Ringer.stop(this@ListenService) }
            })
            if (model != null) det.fastEnd = true
            det.personal = model; det.personalMult = Personal.multFor(cfg.pSens)
            if (model != null && useAsr) Bus.mode = Bus.mode + " + 내 목소리 등록"
            detector = det
            val buf = ShortArray(1600)
            var zeros = 0; var failures = 0
            fun open(): AudioRecord? {
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 16000 * 2))
                return if (r.state == AudioRecord.STATE_INITIALIZED) { r.startRecording(); r } else { r.release(); null }
            }
            rec = open()
            Bus.set(if (rec != null) State.LISTENING else State.ERROR, if (rec != null) "듣는 중이에요" else "마이크를 열지 못했어요")
            while (running) {
                if (rebuild) { rebuild = false; (asr as? VoskAsr)?.let { applyMode(it) } }
                val r = rec
                if (r == null) { Thread.sleep(3000); rec = open(); if (rec != null) Bus.set(State.LISTENING, "듣는 중이에요"); continue }
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) { failures++; if (failures > 20) { try { r.release() } catch (e: Exception) { }; rec = null; Bus.set(State.ERROR, "마이크를 쓸 수 없어요. (통화 중이거나 다른 앱이 쓰는 중일 수 있어요)"); failures = 0 }; Thread.sleep(50); continue }
                failures = 0
                var mx = 0; for (i in 0 until n) { val a = Math.abs(buf[i].toInt()); if (a > mx) mx = a }
                if (mx == 0) { zeros++; if (zeros == 60 && Bus.state == State.LISTENING) Bus.set(State.ERROR, "마이크 소리가 들어오지 않아요. 마이크 차단(개인정보 보호) 설정을 확인해 주세요.") } else { zeros = 0; if (Bus.state == State.ERROR && !Ringer.active) Bus.set(State.LISTENING, "듣는 중이에요") }
                det.onAudio(buf, n)
                Bus.db = det.gate.lastDb; Bus.speaking = det.gate.inSpeech; Bus.thr = det.gate.speechThresholdDb()
            }
        } catch (e: Throwable) {
            Bus.set(State.ERROR, "오류가 났어요: " + (e.message ?: e.javaClass.simpleName))
        } finally {
            detector = null
            try { rec?.stop() } catch (e: Exception) { }; try { rec?.release() } catch (e: Exception) { }
            try { (asr as? VoskAsr)?.close() } catch (e: Exception) { }
            try { wake?.release() } catch (e: Exception) { }; wake = null
            running = false
        }
    }

    private fun called(hit: Hit) {
        Bus.add(Heard(System.currentTimeMillis(), hit.target.display, true, hit, true))
        Bus.set(State.RINGING, "불렀어요! 울리는 중")
        detector?.ringing = true
        try { val pm = getSystemService(Context.POWER_SERVICE) as PowerManager; @Suppress("DEPRECATION") pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "findme:screen").acquire(8000) } catch (e: Exception) { }
        notifyFound(hit.target.display)
        detector?.setWindow(false)
        Ringer.start(this, cfg, {
            Ringer.restoreVolume(this); detector?.ringing = false; detector?.resetAfterRing(); stopShake(); rebuild = true
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID_FOUND)
            if (running) Bus.set(State.LISTENING, "듣는 중이에요")
        }, { open -> detector?.setWindow(open) })
        rebuild = true   // 멈춤 말만 알아듣게 바꿔요
        if (cfg.shakeStop) startShake()
    }

    // 폰을 집어서 세게 흔들면 멈춰요 (소리가 커도 되는 방법)
    private fun startShake() {
        try {
            val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager; val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            val sd = ShakeDetector()
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) { if (sd.onSample(e.values[0], e.values[1], e.values[2], System.currentTimeMillis())) Ringer.stop(this@ListenService) }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            shakeListener = l; sm.registerListener(l, acc, SensorManager.SENSOR_DELAY_GAME, Handler(Looper.getMainLooper()))
        } catch (e: Exception) { }
    }
    private fun stopShake() { try { shakeListener?.let { (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(it) } } catch (e: Exception) { }; shakeListener = null }

    private fun channels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_LISTEN, "듣는 중 표시", NotificationManager.IMPORTANCE_LOW).apply { description = "마이크로 호출 말을 듣고 있는 동안 표시돼요" })
        nm.createNotificationChannel(NotificationChannel(CH_FOUND, "여기 있어요 알림", NotificationManager.IMPORTANCE_HIGH).apply { description = "불렀을 때 폰이 울리는 동안 표시돼요"; setSound(null, null); enableVibration(false) })
    }
    private fun pi(action: String, code: Int): PendingIntent = PendingIntent.getService(this, code, Intent(this, ListenService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun open(): PendingIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun listenNotification(title: String, text: String): Notification =
        Notification.Builder(this, CH_LISTEN).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText("'$text'라고 불러 보세요").setContentIntent(open()).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "듣기 끄기", pi(ACTION_STOP, 1)).build()).build()
    private fun notifyFound(text: String) {
        val n = Notification.Builder(this, CH_FOUND).setSmallIcon(R.drawable.ic_stat).setContentTitle("여기 있어요!").setContentText("'$text' 소리를 들었어요").setContentIntent(open()).setAutoCancel(false)
            .addAction(Notification.Action.Builder(null, "멈추기", pi(ACTION_STOP_RING, 2)).build()).build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID_FOUND, n)
    }

    override fun onDestroy() {
        running = false; stopShake(); Ringer.stop(this); Ringer.restoreVolume(this)
        try { thread?.join(1500) } catch (e: Exception) { }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID_FOUND)
        Bus.set(State.OFF); instance = null; super.onDestroy()
    }
}
