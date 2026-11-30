package com.family.findme

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper

// "내 목소리 등록"에서 한 번 녹음해요. 말이 시작될 때까지 기다리다가, 말이 끝나면 저절로 멈춰요.
class Recorder {
    @Volatile private var cancelled = false
    private val main = Handler(Looper.getMainLooper())
    fun cancel() { cancelled = true }

    // onLevel: 지금 소리 크기(dB), onDone: 녹음한 소리(문제가 있으면 null)와 안내 글
    fun record(onLevel: (Double, Boolean) -> Unit, onDone: (ShortArray?, String) -> Unit) {
        cancelled = false
        Thread {
            var rec: AudioRecord? = null
            var result: ShortArray? = null; var msg = ""
            try {
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 16000 * 2))
                if (rec.state != AudioRecord.STATE_INITIALIZED) { msg = "마이크를 열지 못했어요. 다른 앱이 마이크를 쓰고 있지 않은지 확인해 주세요." }
                else {
                    rec.startRecording()
                    val gate = Gate(hangoverFrames = 22); val out = java.io.ByteArrayOutputStream(); val buf = ShortArray(1600)
                    val start = System.currentTimeMillis(); var speechStart = 0L; var ended = false; var peak = 0
                    while (!cancelled && !ended) {
                        val n = rec.read(buf, 0, buf.size); if (n <= 0) { Thread.sleep(20); continue }
                        for (i in 0 until n) peak = Math.max(peak, Math.abs(buf[i].toInt()))
                        gate.push(buf, n) { c -> if (c is Cmd.Feed) { if (speechStart == 0L) speechStart = System.currentTimeMillis(); out.write(c.pcm) } else ended = true }
                        val db = gate.lastDb; val sp = gate.inSpeech; main.post { onLevel(db, sp) }
                        val now = System.currentTimeMillis()
                        if (speechStart == 0L && now - start > 7000) { msg = "말소리가 들리지 않았어요. 폰에 가까이서 다시 해 주세요."; break }
                        if (speechStart != 0L && now - speechStart > 5500) ended = true
                    }
                    if (cancelled) msg = "취소했어요."
                    else if (msg.isEmpty()) {
                        val b = out.toByteArray(); val pcm = ShortArray(b.size / 2) { ((b[2 * it].toInt() and 0xFF) or (b[2 * it + 1].toInt() shl 8)).toShort() }
                        val sec = pcm.size / 16000.0; val peakDb = 20 * Math.log10(peak / 32768.0 + 1e-9)
                        when {
                            sec < 0.7 -> msg = "너무 짧게 녹음됐어요. 문장을 끝까지 말해 주세요."
                            peakDb < -38 -> msg = "소리가 너무 작아요. 폰에 조금 더 가까이서 또박또박 말해 주세요."
                            peak >= 32000 -> msg = "소리가 너무 커서 깨졌어요. 조금 떨어져서 말해 주세요."
                            else -> { result = pcm; msg = "잘 녹음됐어요. (%.1f초)".format(sec) }
                        }
                    }
                }
            } catch (e: Throwable) { msg = "녹음 중 문제가 생겼어요: " + (e.message ?: "") }
            finally { try { rec?.stop() } catch (e: Exception) { }; try { rec?.release() } catch (e: Exception) { } }
            main.post { onDone(result, msg) }
        }.start()
    }
}
