package com.example.aircastreceiver

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

/**
 * Advertises the AirPlay receiver on the local network via Android NsdManager.
 *
 * Two services are registered:
 *  - `_raop._tcp`    — audio (AirTunes) discovery
 *  - `_airplay._tcp` — screen-mirroring discovery
 *
 * Call [start] after the native RTSP server is up and ports are known.
 * Call [stop] before destroying the service.
 */
class MdnsAdvertiser(context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var raopListener:    NsdManager.RegistrationListener? = null
    private var airplayListener: NsdManager.RegistrationListener? = null

    fun start(deviceName: String, macAddr: String, raopPort: Int, airplayPort: Int) {
        raopListener    = registerService("${macAddr}@${deviceName}", "_raop._tcp",    raopPort,    raopTxtAttrs(macAddr))
        airplayListener = registerService(deviceName,                 "_airplay._tcp", airplayPort, airplayTxtAttrs(macAddr))
    }

    fun stop() {
        raopListener?.let    { safeUnregister(it) }
        airplayListener?.let { safeUnregister(it) }
        raopListener    = null
        airplayListener = null
    }

    /* ------------------------------------------------------------------
     * Private helpers
     * ---------------------------------------------------------------- */

    private fun registerService(
        name:    String,
        type:    String,
        port:    Int,
        attrs:   Map<String, String>
    ): NsdManager.RegistrationListener {
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = type
            setPort(port)
            attrs.forEach { (k, v) -> setAttribute(k, v) }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(si: NsdServiceInfo) {
                Log.i(TAG, "Registered $type as '${si.serviceName}' on port $port")
            }
            override fun onRegistrationFailed(si: NsdServiceInfo, code: Int) {
                Log.e(TAG, "Registration failed for $type: error $code")
            }
            override fun onServiceUnregistered(si: NsdServiceInfo) {
                Log.i(TAG, "Unregistered $type '${si.serviceName}'")
            }
            override fun onUnregistrationFailed(si: NsdServiceInfo, code: Int) {
                Log.e(TAG, "Unregistration failed for $type: error $code")
            }
        }
        nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        return listener
    }

    private fun safeUnregister(listener: NsdManager.RegistrationListener) {
        try { nsdManager.unregisterService(listener) } catch (_: Exception) {}
    }

    /* AirPlay TXT record attributes — must match android_dnssd.c */
    private fun raopTxtAttrs(macAddr: String) = mapOf(
        "txtvers" to "1",
        "ch"      to "2",
        "cn"      to "0,1,2,3",
        "et"      to "0,3,5",
        "ft"      to "0x527FFEE6,0x0",
        "am"      to "AppleTV3,2",
        "sv"      to "false",
        "da"      to "true",
        "sr"      to "44100",
        "ss"      to "16",
        "vn"      to "65537",
        "tp"      to "UDP",
        "md"      to "0,1,2",
        "sf"      to "0x0",
        "vs"      to "220.68",
        "vv"      to "2"
    )

    private fun airplayTxtAttrs(macAddr: String) = mapOf(
        "deviceid" to macAddr,
        "features" to "0x527FFEE6,0x0",
        "flags"    to "0x84",
        "model"    to "AppleTV3,2",
        "pi"       to "2e388006-13ba-4041-9a67-25dd4a43d536",
        "srcvers"  to "220.68",
        "vv"       to "2"
    )

    companion object {
        private const val TAG = "MdnsAdvertiser"
    }
}
