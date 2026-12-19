package com.ffmap.app.data

import okhttp3.OkHttpClient
import okhttp3.Dns
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

object Networking {
    const val USER_AGENT = "FFmap/1.0 (Android; route comparison)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        // Some mobile networks advertise IPv6 without a working route to the
        // internet. Try IPv4 addresses first, but keep IPv6 as a fallback.
        .dns(object : Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> =
                Dns.SYSTEM.lookup(hostname)
                    .sortedBy { address -> if (address is Inet4Address) 0 else 1 }
        })
        .build()

    fun friendlyError(error: Throwable?, fallback: String): String {
        val raw = error?.message?.takeIf { it.isNotBlank() } ?: return fallback
        val lower = raw.lowercase()
        return when {
            "failed to connect" in lower || "connectexception" in lower ||
                "unreachable" in lower || "connection refused" in lower ->
                "无法连接服务器，请检查网络后重试"
            "timeout" in lower || "timed out" in lower -> "网络超时，请稍后重试"
            "unknownhost" in lower || "nodename nor servname" in lower ->
                "无法解析服务器地址，请检查网络"
            "ssl" in lower || "certificate" in lower -> "安全连接失败，请检查系统时间或网络"
            else -> raw.take(70)
        }
    }
}
