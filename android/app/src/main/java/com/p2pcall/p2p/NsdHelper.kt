package com.p2pcall.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import java.net.Inet4Address
import java.util.LinkedList

/** Android NSD (mDNS / DNS-SD) registration for the Host and discovery for the Client. */
class NsdHelper(context: Context, private val onHostsChanged: (List<HostInfo>) -> Unit) {

    data class HostInfo(val name: String, val host: String, val port: Int, val roomId: String)

    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val lock = Any()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val found = LinkedHashMap<String, HostInfo>()
    private val resolveQueue = LinkedList<NsdServiceInfo>()
    private var resolving = false

    // ---- Host side -------------------------------------------------------------------------

    fun register(roomId: String, port: Int, deviceName: String) {
        unregister()
        val info = NsdServiceInfo()
        info.serviceName = "P2PCall-$roomId"
        info.serviceType = SERVICE_TYPE
        info.setPort(port)
        info.setAttribute("room", roomId)
        info.setAttribute("name", deviceName)
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(si: NsdServiceInfo?) { Log.d(TAG, "registered ${si?.serviceName}") }
            override fun onRegistrationFailed(si: NsdServiceInfo?, errorCode: Int) { Log.w(TAG, "register failed $errorCode") }
            override fun onServiceUnregistered(si: NsdServiceInfo?) { Log.d(TAG, "unregistered") }
            override fun onUnregistrationFailed(si: NsdServiceInfo?, errorCode: Int) { Log.w(TAG, "unregister failed $errorCode") }
        }
        registrationListener = l
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) {
            Log.w(TAG, "registerService threw: ${e.message}")
            registrationListener = null
        }
    }

    fun unregister() {
        val l = registrationListener ?: return
        registrationListener = null
        try { nsd.unregisterService(l) } catch (_: Exception) {}
    }

    // ---- Client side -----------------------------------------------------------------------

    fun startDiscovery() {
        stopDiscovery()
        try {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("p2pcall-mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "multicast lock failed: ${e.message}")
        }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String?) { Log.d(TAG, "discovery started") }
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) { Log.w(TAG, "discovery start failed $errorCode") }
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
            override fun onDiscoveryStopped(serviceType: String?) {}
            override fun onServiceFound(si: NsdServiceInfo?) {
                if (si == null) return
                synchronized(lock) { resolveQueue.add(si) }
                resolveNext()
            }
            override fun onServiceLost(si: NsdServiceInfo?) {
                if (si == null) return
                val changed = synchronized(lock) { found.remove(si.serviceName) != null }
                if (changed) publish()
            }
        }
        discoveryListener = l
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) {
            Log.w(TAG, "discoverServices threw: ${e.message}")
            discoveryListener = null
        }
    }

    fun stopDiscovery() {
        val l = discoveryListener
        discoveryListener = null
        if (l != null) try { nsd.stopServiceDiscovery(l) } catch (_: Exception) {}
        try { multicastLock?.takeIf { it.isHeld }?.release() } catch (_: Exception) {}
        multicastLock = null
        synchronized(lock) { found.clear(); resolveQueue.clear(); resolving = false }
        publish()
    }

    fun release() {
        unregister()
        stopDiscovery()
    }

    // NsdManager can only resolve one service at a time, so resolutions are serialized.
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(lock) {
            if (resolving || resolveQueue.isEmpty()) null else { resolving = true; resolveQueue.removeFirst() }
        } ?: return
        try {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo?, errorCode: Int) { resolveDone() }
                override fun onServiceResolved(si: NsdServiceInfo?) {
                    handleResolved(si)
                    resolveDone()
                }
            })
        } catch (e: Exception) {
            resolveDone()
        }
    }

    private fun resolveDone() {
        synchronized(lock) { resolving = false }
        resolveNext()
    }

    @Suppress("DEPRECATION")
    private fun handleResolved(si: NsdServiceInfo?) {
        if (si == null) return
        val addr = si.host as? Inet4Address ?: return // IPv4 only; manual entry covers the rest
        val room = si.attributes?.get("room")?.let { String(it, Charsets.UTF_8) } ?: return
        val name = si.attributes?.get("name")?.let { String(it, Charsets.UTF_8) } ?: si.serviceName
        val info = HostInfo(name, addr.hostAddress ?: return, si.port, room)
        synchronized(lock) { found[si.serviceName] = info }
        publish()
    }

    private fun publish() {
        val list = synchronized(lock) { found.values.toList() }
        onHostsChanged(list)
    }

    companion object {
        private const val TAG = "P2PCall/Nsd"
        const val SERVICE_TYPE = "_p2pcall._tcp."
    }
}
