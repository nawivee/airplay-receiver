package com.example.aircastreceiver

class AirPlayNativeImpl(
    private val video:  VideoRenderer,
    private val audio:  AudioPlayer,
    private val mdns:   MdnsAdvertiser,
    private val name:   String
) : AirPlayNative() {

    override fun onVideoData(data: ByteArray, nalCount: Int, isH265: Boolean) {
        video.queueData(data, isH265)
    }

    override fun onAudioData(data: ByteArray, compressionType: Int) {
        audio.queueData(data, compressionType)
    }

    override fun onConnectionState(connected: Boolean) {
        onConnectionChanged?.invoke(connected)
    }

    companion object {
        var onConnectionChanged: ((Boolean) -> Unit)? = null
    }
}
