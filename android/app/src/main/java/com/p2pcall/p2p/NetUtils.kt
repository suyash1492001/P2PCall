package com.p2pcall.p2p

import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Collections

object NetUtils {
    data class Addr(val iface: String, val ip: String)

    // Cellular / virtual interfaces that never carry the local-network traffic we care about.
    private val SKIP_PREFIXES = listOf("rmnet", "ccmni", "pdp", "dummy", "tun", "v4-", "lo")
    private val PREFERRED_PREFIXES = listOf("wlan", "ap", "swlan", "softap", "eth")

    /** Site-local IPv4 addresses (Wi-Fi client, Wi-Fi hotspot/AP, Ethernet), best candidates first. */
    fun localIpv4(): List<Addr> {
        val out = ArrayList<Addr>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in Collections.list(interfaces)) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name ?: continue
                if (SKIP_PREFIXES.any { name.startsWith(it) }) continue
                for (a in Collections.list(ni.inetAddresses)) {
                    if (a is Inet4Address && !a.isLoopbackAddress && a.isSiteLocalAddress) {
                        out.add(Addr(name, a.hostAddress ?: continue))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return out.sortedBy { a -> if (PREFERRED_PREFIXES.any { a.iface.startsWith(it) }) 0 else 1 }
    }

    // No 0/O/1/I to keep the room id easy to read aloud and type.
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun generateRoomId(length: Int = 6): String {
        val r = SecureRandom()
        return buildString { repeat(length) { append(ALPHABET[r.nextInt(ALPHABET.length)]) } }
    }
}
