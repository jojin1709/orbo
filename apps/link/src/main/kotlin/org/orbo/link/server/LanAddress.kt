package org.orbo.link.server

import java.net.Inet4Address
import java.net.NetworkInterface

/** Display helpers for the LAN listener. Local interface lookup needs no permission. */
object LanAddress {
    /**
     * Best-effort local IPv4 address of this phone on the user's network, or
     * null when no usable Wi-Fi/Ethernet address exists. Purely for showing
     * "LAN: <ip>:<port>" in the UI; never leaves the device.
     */
    fun localIpv4(): String? {
        val candidates = ArrayList<Pair<Int, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isPointToPoint) continue
                val name = iface.name ?: ""
                val score = if (name.startsWith("wlan") || name.startsWith("eth")) 0 else 1
                for (addr in iface.inetAddresses) {
                    val ip = addr as? Inet4Address ?: continue
                    if (ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isAnyLocalAddress) continue
                    val text = ip.hostAddress ?: continue
                    candidates.add(score to text)
                }
            }
        } catch (_: Exception) {
            return null
        }
        return candidates.minByOrNull { it.first }?.second
    }

    /** Text shown under the PC Link status while the LAN listener is up. */
    fun statusText(port: Int, ipv4: String?): String =
        if (ipv4 != null) "LAN: $ipv4:$port" else "LAN: port $port"
}
