package com.example.aircastreceiver

/**
 * JNI declarations for the native AirPlay receiver (libaircast.so).
 *
 * Call [startReceiver] once the Surface is ready. After it returns true,
 * read [getRaopPort] and [getAirPlayPort] and hand them to [MdnsAdvertiser].
 *
 * [onVideoData] and [onAudioData] are called from native threads —
 * implementations must be thread-safe.
 */
abstract class AirPlayNative {

    /* ------------------------------------------------------------------
     * Control
     * ---------------------------------------------------------------- */

    /** Start the RTSP server. Returns true on success. */
    external fun startReceiver(name: String, macAddr: String, port: Int, filesDir: String): Boolean

    /** Tear down the RTSP server. */
    external fun stopReceiver()

    /** RAOP port actually bound (may differ from [port] if 0 was passed). */
    external fun getRaopPort(): Int

    /** AirPlay port (fixed at 7100 by default). */
    external fun getAirPlayPort(): Int

    /** Device name as registered with the AirPlay service. */
    external fun getDeviceName(): String

    /* ------------------------------------------------------------------
     * Callbacks — override in subclass (called from native threads)
     * ---------------------------------------------------------------- */

    /**
     * Called for each H.264 / H.265 access unit from the sender.
     * @param data      raw NAL data in Annex-B format
     * @param nalCount  number of NAL units in [data]
     * @param isH265    true if H.265, false if H.264
     */
    abstract fun onVideoData(data: ByteArray, nalCount: Int, isH265: Boolean)

    /**
     * Called for each compressed audio frame.
     * @param data            encoded audio bytes
     * @param compressionType 1=PCM, 2=ALAC, 4=AAC-LC, 8=AAC-ELD
     */
    abstract fun onAudioData(data: ByteArray, compressionType: Int)

    /**
     * Called when an AirPlay client connects (true) or disconnects (false).
     */
    abstract fun onConnectionState(connected: Boolean)

    companion object {
        init {
            System.loadLibrary("aircast")
        }
    }
}
