package com.factory.ledger

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.concurrent.thread

/** 16kHz 单声道 PCM 录音器 */
class AudioRecorder {
    private var audioRecord: AudioRecord? = null
    private var readThread: Thread? = null
    @Volatile private var reading = false
    private val buffer = mutableListOf<Short>()

    @Volatile var isRecording = false
        private set

    fun start() {
        if (isRecording) return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf * 2, 8192)
        )
        audioRecord = rec
        synchronized(buffer) { buffer.clear() }
        try {
            rec.startRecording()
        } catch (e: Exception) {
            rec.release()
            audioRecord = null
            return
        }
        isRecording = true
        reading = true
        readThread = thread {
            val chunk = ShortArray(1024)
            while (reading) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n > 0) synchronized(buffer) {
                    for (i in 0 until n) buffer.add(chunk[i])
                }
            }
        }
    }

    fun stop(): FloatArray {
        reading = false
        isRecording = false
        try {
            audioRecord?.stop()
        } catch (e: Exception) {
        }
        try {
            readThread?.join(300)
        } catch (e: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (e: Exception) {
        }
        audioRecord = null
        val floats = synchronized(buffer) {
            FloatArray(buffer.size) { buffer[it] / 32768.0f }
        }
        synchronized(buffer) { buffer.clear() }
        return floats
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}
