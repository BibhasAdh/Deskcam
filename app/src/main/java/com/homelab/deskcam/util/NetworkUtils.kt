package com.homelab.deskcam.util

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    /**
     * The phone's LAN IPv4 address. Wi-Fi comes first, then hotspot or tethering, then any other
     * private address. Mobile data addresses are skipped because a PC on the LAN cannot reach them.
     */
    fun localIpv4(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy {
                when {
                    it.name.startsWith("wlan") -> 0
                    it.name.startsWith("ap") || it.name.startsWith("swlan") -> 1
                    it.name.startsWith("eth") || it.name.startsWith("rndis") -> 2
                    else -> 3
                }
            }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (e: Exception) {
        null
    }
}
