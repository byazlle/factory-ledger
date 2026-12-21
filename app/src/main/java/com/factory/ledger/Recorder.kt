package com.factory.ledger

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.concurrent.thread

/** 16kHz 单声道录音器 */
class Recorder {
    private var audioRecord: AudioRecord? = null
    private var reading = false
    private val buffer = mutableListOf<Short>()
    @Volatile var isRecording = false
        private set

    fun start() {
        if (isRecording) return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        audioRecord = rec
        buffer.clear()
        rec.startRecording()
        isRecording = true
        reading = true
        thread {
            val chunk = ShortArray(1024)
            while (reading) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n > 0) synchronized(buffer) { for (i in 0 until n) buffer.add(chunk[i]) }
            }
        }
    }

    fun stop(): FloatArray {
        reading = false
        isRecording = false
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null
        val floats = synchronized(buffer) {
            FloatArray(buffer.size) { buffer[it] / 32768.0f }
        }
        buffer.clear()
        return floats
    }

    companion object {
        private const val SAMPLE_RATE = 16000
    }
}
