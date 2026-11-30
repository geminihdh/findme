package com.family.findme

import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

// Vosk(오프라인 음성 인식)를 Asr 규격에 맞춰 감싸요.
class VoskAsr(modelDir: File) : Asr {
    private val model: Model
    private var rec: Recognizer
    init {
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        model = Model(modelDir.absolutePath)
        rec = Recognizer(model, 16000.0f)
    }
    // 알아들을 말을 정한 문장으로 좁혀요(문법 JSON). null 이면 아무 말이나 알아들어요.
    fun setGrammar(json: String?) {
        val old = rec
        rec = if (json == null) Recognizer(model, 16000.0f) else Recognizer(model, 16000.0f, json)
        try { old.close() } catch (e: Exception) { }
    }
    override fun accept(pcm: ByteArray): Boolean = rec.acceptWaveForm(pcm, pcm.size)
    override fun partial(): String = rec.partialResult
    override fun result(): String = rec.result
    override fun finalResult(): String = rec.finalResult
    override fun reset() { rec.reset() }
    fun close() { try { rec.close() } catch (e: Exception) { }; try { model.close() } catch (e: Exception) { } }
}
