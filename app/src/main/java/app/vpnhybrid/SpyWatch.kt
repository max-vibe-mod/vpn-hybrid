package app.vpnhybrid

data class SpyHit(
    val packageName: String,
    val host: String,
    val at: Long,
)

object SpyWatch {
    const val COOLDOWN_MS = 60_000L

    /** Hosts used by apps to learn real/VPN IP or phone home VPN status. */
    private val probeHosts = listOf(
        "ifconfig.me",
        "api.ipify.org",
        "checkip.amazonaws.com",
        "ip.mail.ru",
        "ipv4-internet.yandex.net",
        "ipv6-internet.yandex.net",
        "mobileproxy.passport.yandex.net",
        "ipinfo.io",
        "ip-api.com",
        "ifconfig.co",
        "api.myip.com",
        "icanhazip.com",
        "ip.sb",
        "wtfismyip.com",
        "api.ip.sb",
        "ipwho.is",
        "trace-flow.ru",
    )

    fun probeHost(domain: String?, destination: String?): String? {
        val raw = listOfNotNull(domain, destination)
            .flatMap { value ->
                value.lowercase()
                    .substringBefore('/')
                    .substringBefore(']')
                    .removePrefix("[")
                    .substringBefore(':')
                    .let { listOf(it, value.lowercase()) }
            }
        for (candidate in raw) {
            val host = candidate.trim().trimEnd('.')
            if (host.isBlank()) continue
            for (probe in probeHosts) {
                if (host == probe || host.endsWith(".$probe") || host.contains(probe)) return probe
            }
        }
        return null
    }

    fun shouldAlert(
        enabled: Boolean,
        packageName: String,
        ownPackage: String,
        lastAt: Long,
        now: Long,
    ): Boolean {
        if (!enabled) return false
        if (packageName.isBlank() || packageName == ownPackage) return false
        if (lastAt > 0L && now - lastAt < COOLDOWN_MS) return false
        return true
    }

    fun friendlyApp(packageName: String): String = when {
        packageName.startsWith("com.vk.") || packageName == "com.vkontakte.android" -> "VK"
        packageName.startsWith("ru.vk.") -> "VK"
        packageName.startsWith("com.yandex.") || packageName.startsWith("ru.yandex.") -> "Яндекс"
        packageName.contains("max", ignoreCase = true) && packageName.contains("oneme", ignoreCase = true) -> "MAX"
        packageName.startsWith("ru.mail.") || packageName.startsWith("com.mail.") -> "Mail.ru"
        packageName.contains("ok.android", ignoreCase = true) -> "OK"
        else -> packageName.substringAfterLast('.').ifBlank { packageName }
    }

    fun alertText(packageName: String, host: String): String {
        val app = friendlyApp(packageName)
        return "$app проверяет VPN · $host"
    }
}
