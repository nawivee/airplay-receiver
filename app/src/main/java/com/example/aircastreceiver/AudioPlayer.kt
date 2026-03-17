package com.example.aircastreceiver

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import java.nio.ByteBuffer

/**
 * Decodes AAC-ELD (ct=8) or AAC-LC (ct=4) audio via MediaCodec and plays
 * it through an AudioTrack.  PCM (ct=1) is written directly.
 *
 * Call [start] once, then feed frames via [queueData], call [stop] to release.
 */
class AudioPlayer {

    private var codec:      MediaCodec? = null
    private var track:      AudioTrack? = null
    private var currentCt:  Int = -1
    private var started:    Boolean = false

    fun start() {
        if (started) return
        track = AudioTrack(
            AudioManager.STREAM_MUSIC,
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
            AudioTrack.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT) * 2,
            AudioTrack.MODE_STREAM
        ).also { it.play() }
        started = true
        Log.i(TAG, "AudioPlayer started")
    }

    /**
     * Feed one compressed audio frame.
     * @param compressionType  1=PCM, 2=ALAC, 4=AAC-LC, 8=AAC-ELD
     */
    fun queueData(data: ByteArray, compressionType: Int) {
        if (!started) return

        when (compressionType) {
            CT_PCM -> {
                /* Raw PCM — write directly */
                stopCodec()
                track?.write(data, 0, data.size)
            }
            CT_AAC_ELD, CT_AAC_LC -> {
                if (currentCt != compressionType) initCodec(compressionType)
                feedCodec(data)
            }
            CT_ALAC -> {
                /* ALAC: MediaCodec support is device-dependent — write silence for now */
                stopCodec()
            }
            else -> Log.w(TAG, "Unknown compression type $compressionType")
        }
    }

    fun stop() {
        stopCodec()
        track?.stop()
        track?.release()
        track   = null
        started = false
    }

    /* ------------------------------------------------------------------
     * Private helpers
     * ---------------------------------------------------------------- */

    private fun initCodec(ct: Int) {
        stopCodec()
        currentCt = ct
        val mime = MediaFormat.MIMETYPE_AUDIO_AAC
        val csd0 = when (ct) {
            CT_AAC_ELD -> byteArrayOf(0xf8.toByte(), 0xe8.toByte(), 0x50.toByte(), 0x00.toByte())  // AAC-ELD 44100/2
            else       -> byteArrayOf(0x12, 0x10)  // AAC-LC  44100/2
        }
        try {
            codec = MediaCodec.createDecoderByType(mime).also { c ->
                val fmt = MediaFormat.createAudioFormat(mime, SAMPLE_RATE, CHANNELS).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
                    setInteger(MediaFormat.KEY_AAC_PROFILE,
                        if (ct == CT_AAC_ELD) 39 /* AAC-ELD */ else 2 /* AAC-LC */)
                }
                c.configure(fmt, null, null, 0)
                c.start()
            }
            Log.i(TAG, "AAC codec started (ct=$ct)")
        } catch (e: Exception) {
            Log.e(TAG, "initCodec(ct=$ct) failed", e)
            codec = null
        }
    }

    private fun feedCodec(data: ByteArray) {
        val c = codec ?: return
        try {
            val idx = c.dequeueInputBuffer(10_000L)
            if (idx >= 0) {
                val buf = c.getInputBuffer(idx) ?: return
                buf.clear(); buf.put(data)
                c.queueInputBuffer(idx, 0, data.size, 0, 0)
            }
            val info = MediaCodec.BufferInfo()
            var outIdx = c.dequeueOutputBuffer(info, 0)
            while (outIdx >= 0) {
                val out = c.getOutputBuffer(outIdx)
                if (out != null && info.size > 0) {
                    val pcm = ByteArray(info.size)
                    out.get(pcm)
                    track?.write(pcm, 0, pcm.size)
                }
                c.releaseOutputBuffer(outIdx, false)
                outIdx = c.dequeueOutputBuffer(info, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "feedCodec error", e)
        }
    }

    private fun stopCodec() {
        try { codec?.stop(); codec?.release() } catch (_: Exception) {}
        codec     = null
        currentCt = -1
    }

    companion object {
        private const val TAG         = "AudioPlayer"
        private const val SAMPLE_RATE = 44100
        private const val CHANNELS    = 2
        private const val CT_PCM      = 1
        private const val CT_ALAC     = 2
        private const val CT_AAC_LC   = 4
        private const val CT_AAC_ELD  = 8
    }
}
