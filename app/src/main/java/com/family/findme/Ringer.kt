package com.family.findme

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

// 폰을 울려요: 진동 + 소리(알람 소리 채널이라 무음 모드에서도 울려요). 서비스와 "울려 보기" 버튼이 같이 써요.
object Ringer {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vib: Vibrator? = null
    private var savedVol = -1
    private var stopper: Runnable? = null
    @Volatile var active = false; private set
    var onFinished: (() -> Unit)? = null
    private var onWindow: ((Boolean) -> Unit)? = null
    private var cycle: Runnable? = null
    private var curCtx: Context? = null
    private var curCfg: Config? = null

    private val alarmAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    fun start(ctx0: Context, cfg: Config, finished: (() -> Unit)? = null, window: ((Boolean) -> Unit)? = null) {
        val ctx = ctx0.applicationContext
        main.post {
            if (active) stopNow(false)
            active = true; onFinished = finished; onWindow = window; curCtx = ctx; curCfg = cfg
            val useVib = cfg.vibrate || !cfg.sound          // 둘 다 꺼져 있으면 진동은 켜 줘요
            val useSound = cfg.sound
            if (useSound) startSound(ctx, cfg)
            if (useVib) startVibration(ctx, cfg)
            stopper = Runnable { stopNow(true) }.also { if (cfg.durationSec > 0) main.postDelayed(it, cfg.durationSec * 1000L) }
            // 소리 사이에 쉬기: 4초 울리고 2.5초 쉬어요. 쉬는 틈에 "그만"을 들어요.
            if (cfg.gapListen && window != null) {
                lateinit var r: Runnable; var on = true
                r = Runnable {
                    if (!active) return@Runnable
                    if (on) { on = false; try { player?.pause() } catch (e: Exception) { }; try { vib?.cancel() } catch (e: Exception) { }; window(true); main.postDelayed(r, 2500) }
                    else { on = true; window(false); try { player?.start() } catch (e: Exception) { }; if (useVib) startVibration(ctx, cfg); main.postDelayed(r, 4000) }
                }
                cycle = r; main.postDelayed(r, 4000)
            }
        }
    }

    private fun startSound(ctx: Context, cfg: Config) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            savedVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, Math.max(1, Math.round(max * cfg.volumePct / 100f)), 0)
        } catch (e: Exception) { }
        fun make(uri: Uri?): MediaPlayer? = try {
            MediaPlayer().apply {
                setAudioAttributes(alarmAttrs)
                if (uri != null) setDataSource(ctx, uri) else setDataSource(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                isLooping = true; prepare(); start()
            }
        } catch (e: Exception) { null }
        val chosen = cfg.soundUri.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        player = make(chosen) ?: make(null)   // 고른 소리를 못 열면 기본 알람 소리로 대신 울려요
    }

    private fun startVibration(ctx: Context, cfg: Config) {
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            vib = v
            val pattern = VIB_PATTERNS[cfg.vibPattern.coerceIn(0, VIB_PATTERNS.size - 1)].second
            @Suppress("DEPRECATION") v.vibrate(VibrationEffect.createWaveform(pattern, 0), alarmAttrs)
        } catch (e: Exception) { }
    }

    fun stop(ctx: Context? = null) { main.post { stopNow(true) } }

    private fun stopNow(notify: Boolean) {
        stopper?.let { main.removeCallbacks(it) }; stopper = null
        cycle?.let { main.removeCallbacks(it) }; cycle = null; onWindow = null
        try { player?.stop() } catch (e: Exception) { }
        try { player?.release() } catch (e: Exception) { }
        player = null
        try { vib?.cancel() } catch (e: Exception) { }
        vib = null
        if (active) { active = false; val cb = onFinished; onFinished = null; if (notify) cb?.invoke() }
    }

    // 볼륨을 원래대로 돌려 놔요 (서비스가 앱 컨텍스트로 부를 수 있게 따로 둬요)
    fun restoreVolume(ctx: Context) {
        if (savedVol >= 0) { try { (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, savedVol, 0) } catch (e: Exception) { }; savedVol = -1 }
    }
}
