package com.vibepad.controller.network

import com.vibepad.controller.model.DiscoveredHost
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

object LanDiscoveryScanner {
    const val DISCOVERY_PORT = 8767
    private const val PROBE_PAYLOAD = "{\"type\":\"vibepad_discover\"}"

    fun scan(timeoutMs: Int = 1200): List<DiscoveredHost> {
        val found = LinkedHashMap<String, DiscoveredHost>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 280
            }
            val probeBytes = PROBE_PAYLOAD.toByteArray(Charsets.UTF_8)
            val targets = collectBroadcastAddresses()
            for (addr in targets) {
                runCatching {
                    val pkt = DatagramPacket(probeBytes, probeBytes.size, addr, DISCOVERY_PORT)
                    socket.send(pkt)
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val recvBuf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val recvPkt = DatagramPacket(recvBuf, recvBuf.size)
                try {
                    socket.receive(recvPkt)
                    val msg = String(recvPkt.data, 0, recvPkt.length, Charsets.UTF_8)
                    val obj = JSONObject(msg)
                    if (obj.optString("type") == "vibepad_host") {
                        val ip = obj.optString("ip", recvPkt.address.hostAddress ?: "").trim()
                        val port = obj.optInt("port", 8765)
                        if (ip.isNotEmpty()) {
                            val key = "$ip:$port"
                            found[key] = DiscoveredHost(
                                name = obj.optString("name", ip).ifBlank { ip },
                                ip = ip,
                                port = port,
                                version = obj.optString("version", ""),
                                authRequired = obj.optBoolean("auth_required", false),
                                asrEngine = obj.optString("asr_engine", "sensevoice")
                            )
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    // continue until deadline
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { socket?.close() }
        }
        return found.values.toList()
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val set = LinkedHashSet<InetAddress>()
        runCatching { set.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val addr = ia.address
                    val bcast = ia.broadcast
                    if (addr is Inet4Address && bcast != null) {
                        set.add(bcast)
                    }
                }
            }
        }
        return set.toList()
    }
}
