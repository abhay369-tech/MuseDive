package com.abhay.musedive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * V15 ASLI continuous mic — V12 ki beep-beep restart loop ka ilaaj.
 *
 * SpeechRecognizer baar-baar start/stop hota tha: har start par beep,
 * beep ke beech awaaz gayab, isliye command sunai hi nahi deta tha.
 *
 * Yahan AudioRecord EK baar khulta hai aur lagatar chalta rehta hai.
 * Koi beep nahi. VAD (awaaz pehchanna) khud karta hai:
 *  - chup chaap sunta rehta hai, mic level meter live jata hai
 *  - awaaz aate hi recording shuru (0.5s pehle ki awaaz bhi saath)
 *  - ~0.9s chup hote hi utterance khatm, WAV bana kar bhej deta hai
 *  - jawab/TTS ke time pause() — apni awaaz nahi sunta, mic band nahi hota
 */
class ContinuousMic(
    private val context: Context,
    private val onLevel: (level: Float, speaking: Boolean) -> Unit,
    private val onUtterance: (wav: ByteArray) -> Unit,
    private val onError: (msg: String) -> Unit
) {
    companion object { const val SAMPLE_RATE = 16000 }

    @Volatile private var running = false
    @Volatile var paused = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null

    val isRunning get() = running

    fun start(): Boolean {
        if (running) return true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) {
            onError("🎤 Mic permission nahi hai — MuseDive app kholte hi Allow karo.")
            return false
        }
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) { onError("🎤 Is phone par mic recording nahi khuli."); return false }
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, SAMPLE_RATE) // ~1s buffer
            )
        } catch (e: Exception) {
            onError("🎤 Mic nahi khula: ${e.message}"); return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            onError("🎤 Mic busy hai — koi aur app mic use kar raha hoga, use band karke phir try karo.")
            return false
        }
        record = rec
        running = true; paused = false
        thread = Thread({ loop(rec) }, "musedive-mic").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        running = false; paused = false
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null; thread = null
    }

    /** TTS / processing ke time: mic khula rehta hai, awaaz phenk di jati hai. */
    fun pause() { paused = true }
    fun resume() { paused = false }

    private fun loop(rec: AudioRecord) {
        try { rec.startRecording() } catch (e: Exception) {
            running = false; onError("🎤 Mic shuru nahi hua: ${e.message}"); return
        }
        val frame = ShortArray(320) // 20ms @16kHz
        val preRoll = ArrayDeque<ShortArray>() // bolna shuru hone se pehle ki awaaz
        var preRollSamples = 0
        var utterance: ByteArrayOutputStream? = null
        var speechFrames = 0
        var silenceFrames = 0
        var loudFrames = 0
        var noiseFloor = 300.0
        var lastLevelAt = 0L

        while (running) {
            val n = try { rec.read(frame, 0, frame.size) } catch (_: Exception) { -1 }
            if (n <= 0) { if (!running) break; Thread.sleep(20); continue }
            if (paused) { // apni TTS awaaz mat suno; sab saaf rakho
                utterance = null; speechFrames = 0; silenceFrames = 0; loudFrames = 0
                preRoll.clear(); preRollSamples = 0
                continue
            }
            var sum = 0.0
            for (i in 0 until n) { val v = frame[i].toDouble(); sum += v * v }
            val rms = sqrt(sum / n)
            val threshold = maxOf(850.0, noiseFloor * 3.2)
            val loud = rms > threshold
            if (!loud && utterance == null) noiseFloor = noiseFloor * 0.97 + rms * 0.03

            val now = System.currentTimeMillis()
            if (now - lastLevelAt > 100) {
                lastLevelAt = now
                onLevel((rms / 6000.0).toFloat().coerceIn(0f, 1f), utterance != null || loud)
            }

            if (utterance == null) {
                // Pre-roll: aakhri 0.5s rakho taaki pehla shabd na kate.
                preRoll.addLast(frame.copyOf(n)); preRollSamples += n
                while (preRollSamples > SAMPLE_RATE / 2 && preRoll.isNotEmpty())
                    preRollSamples -= preRoll.removeFirst().size
                loudFrames = if (loud) loudFrames + 1 else 0
                if (loudFrames >= 3) { // 60ms lagatar awaaz = bolna shuru
                    utterance = ByteArrayOutputStream()
                    for (chunk in preRoll) writePcm(utterance, chunk, chunk.size)
                    preRoll.clear(); preRollSamples = 0
                    speechFrames = loudFrames; silenceFrames = 0
                }
            } else {
                writePcm(utterance, frame, n)
                if (loud) { speechFrames++; silenceFrames = 0 } else silenceFrames++
                val totalSamples = utterance.size() / 2
                val done = silenceFrames >= 45 ||              // 0.9s chup = baat khatm
                    totalSamples > SAMPLE_RATE * 15            // 15s se lamba nahi
                if (done) {
                    val pcm = utterance.toByteArray(); utterance = null
                    loudFrames = 0; silenceFrames = 0
                    if (speechFrames >= 12) { // kam se kam ~0.25s asli awaaz
                        paused = true // jawab tak sunna ruka, mic khula hai
                        onUtterance(wavWrap(pcm))
                    }
                    speechFrames = 0
                }
            }
        }
        runCatching { rec.stop() }
    }

    private fun writePcm(out: ByteArrayOutputStream, data: ShortArray, n: Int) {
        for (i in 0 until n) {
            val v = data[i].toInt()
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        }
    }

    private fun wavWrap(pcm: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun str(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun u32(v: Int) { for (i in 0..3) out.write((v shr (8 * i)) and 0xFF) }
        fun u16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        str("RIFF"); u32(36 + pcm.size); str("WAVE")
        str("fmt "); u32(16); u16(1); u16(1)                 // PCM, mono
        u32(SAMPLE_RATE); u32(SAMPLE_RATE * 2); u16(2); u16(16)
        str("data"); u32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}
