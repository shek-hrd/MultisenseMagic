package com.multisensemagic.app.sensors

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams mono 16-bit PCM frames normalized to [-1.0, 1.0].
 * Tries 48 kHz -> 44.1 kHz -> 16 kHz for maximum device compatibility.
 */
class AudioSampleSource {
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null

    var activeSampleRateHz: Int = 44100
        private set

    @SuppressLint("MissingPermission")
    fun start(
        frameSize: Int = 4096,
        onFrame: (samples: DoubleArray, sampleRateHz: Double) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (running.get()) return true

        val candidates = intArrayOf(48000, 44100, 22050, 16000)
        var chosenRate = 0
        var chosenMinBuf = 0
        for (rate in candidates) {
            val minBuf = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf > 0) {
                chosenRate = rate
                chosenMinBuf = minBuf
                break
            }
        }

        if (chosenRate == 0) {
            onError("No compatible PCM sample rate found on this device.")
            return false
        }

        activeSampleRateHz = chosenRate
        val bufBytes = maxOf(chosenMinBuf * 2, frameSize * 2)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                chosenRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes
            )
        } catch (t: Throwable) {
            onError("Unable to open microphone: ${t.message ?: "unknown error"}")
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Microphone initialization failed (permission or hardware busy).")
            return false
        }

        running.set(true)
        recorder.startRecording()

        worker = Thread {
            val shortBuf = ShortArray(frameSize)
            try {
                while (running.get()) {
                    var filled = 0
                    while (filled < frameSize && running.get()) {
                        val read = recorder.read(shortBuf, filled, frameSize - filled)
                        if (read <= 0) {
                            Thread.sleep(10)
                            continue
                        }
                        filled += read
                    }
                    if (!running.get()) break
                    val norm = DoubleArray(frameSize) { i -> shortBuf[i] / 32768.0 }
                    onFrame(norm, chosenRate.toDouble())
                }
            } catch (t: Throwable) {
                if (running.get()) onError("Audio read error: ${t.message ?: "unknown"}")
            } finally {
                try {
                    recorder.stop()
                } catch (_: Throwable) {
                }
                recorder.release()
            }
        }.apply {
            name = "MultisenseAudio"
            isDaemon = true
            start()
        }
        return true
    }

    fun stop() {
        running.set(false)
        worker?.interrupt()
        worker = null
    }
}
