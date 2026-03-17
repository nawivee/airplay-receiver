package com.example.aircastreceiver

import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer

/**
 * Decodes H.264 / H.265 NAL data using Android MediaCodec and renders
 * directly to a [Surface] (e.g. from a SurfaceView or SurfaceHolder).
 *
 * Thread-safety: [queueData] is called from the native receive thread;
 * [start] / [stop] are called from the main thread.
 */
class VideoRenderer(private val surface: Surface) {

    private var codec: MediaCodec? = null
    private var started = false
    private var isH265  = false

    fun start(width: Int = 1920, height: Int = 1080) {
        if (started) return
        try {
            val mime = MediaFormat.MIMETYPE_VIDEO_AVC   // H.264; updated when first frame arrives
            codec = MediaCodec.createDecoderByType(mime).also { c ->
                val fmt = MediaFormat.createVideoFormat(mime, width, height)
                c.configure(fmt, surface, null, 0)
                c.start()
            }
            started = true
            Log.i(TAG, "VideoRenderer started ($width×$height)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start VideoRenderer", e)
        }
    }

    /**
     * Queue a raw Annex-B H.264 or H.265 access unit for decoding.
     * Called from the JNI receive thread.
     */
    fun queueData(data: ByteArray, isH265: Boolean) {
        val c = codec ?: return
        if (!started) return

        /* If codec type changed, restart with the correct MIME */
        if (this.isH265 != isH265 && data.isNotEmpty()) {
            restartWithMime(if (isH265) MediaFormat.MIMETYPE_VIDEO_HEVC
                            else        MediaFormat.MIMETYPE_VIDEO_AVC)
        }

        try {
            val idx = c.dequeueInputBuffer(10_000L)
            if (idx >= 0) {
                val buf: ByteBuffer = c.getInputBuffer(idx) ?: return
                buf.clear()
                buf.put(data)
                c.queueInputBuffer(idx, 0, data.size, System.nanoTime() / 1000, 0)
            }

            val info = MediaCodec.BufferInfo()
            var outIdx = c.dequeueOutputBuffer(info, 0)
            while (outIdx != MediaCodec.INFO_TRY_AGAIN_LATER) {
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = c.outputFormat
                        val w = if (fmt.containsKey(MediaFormat.KEY_WIDTH))  fmt.getInteger(MediaFormat.KEY_WIDTH)  else 0
                        val h = if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) fmt.getInteger(MediaFormat.KEY_HEIGHT) else 0
                        if (w > 0 && h > 0) onVideoSizeChanged?.invoke(w, h)
                    }
                    outIdx >= 0 -> c.releaseOutputBuffer(outIdx, true)
                }
                outIdx = c.dequeueOutputBuffer(info, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "queueData error", e)
        }
    }

    fun stop() {
        if (!started) return
        try {
            codec?.stop()
            codec?.release()
        } catch (_: Exception) {}
        codec   = null
        started = false
    }

    private fun restartWithMime(mime: String) {
        stop()
        isH265 = (mime == MediaFormat.MIMETYPE_VIDEO_HEVC)
        try {
            codec = MediaCodec.createDecoderByType(mime).also { c ->
                val fmt = MediaFormat.createVideoFormat(mime, 1920, 1080)
                c.configure(fmt, surface, null, 0)
                c.start()
            }
            started = true
        } catch (e: Exception) {
            Log.e(TAG, "restartWithMime($mime) failed", e)
        }
    }

    companion object {
        private const val TAG = "VideoRenderer"
        var onVideoSizeChanged: ((width: Int, height: Int) -> Unit)? = null
    }
}
