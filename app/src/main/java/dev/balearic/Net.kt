package dev.balearic

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

object Net {
    fun isTailscale(a: InetAddress): Boolean {
        val b = a.address
        return when (a) {
            is Inet4Address -> (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64 // 100.64.0.0/10
            is Inet6Address -> b[0] == 0xfd.toByte() && b[1] == 0x7a.toByte() && b[2] == 0x11.toByte() &&
                b[3] == 0x5c.toByte() && b[4] == 0xa1.toByte() && b[5] == 0xe0.toByte()
            else -> false
        }
    }

    fun isAllowedPeer(host: String): Boolean {
        val a = runCatching { InetAddress.getByName(host.removePrefix("[").removeSuffix("]").substringBefore('%')) }.getOrNull() ?: return false
        if (a.isLoopbackAddress) return true
        val mapped = if (a is Inet6Address && a.address.let { b -> (0..9).all { b[it] == 0.toByte() } && b[10] == 0xff.toByte() && b[11] == 0xff.toByte() })
            InetAddress.getByAddress(a.address.copyOfRange(12, 16)) else a
        return !Settings.tailscaleOnly || isTailscale(mapped)
    }

    /** IPv4 addresses, Tailscale first. */
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .sortedByDescending { isTailscale(it) }
            .map { (it.hostAddress ?: "") + if (isTailscale(it)) " (tailscale)" else "" }
    }.getOrDefault(emptyList())

    fun tailscaleIp(): String? = addresses().firstOrNull { it.endsWith("(tailscale)") }?.substringBefore(' ')
}
