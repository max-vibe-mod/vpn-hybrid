package app.vpnhybrid

import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

data class SubMeta(
    val title: String = "",
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L,
    val expire: Long = 0L,
    val supportUrl: String = "",
    val webUrl: String = "",
) {
    val used: Long get() = (upload + download).coerceAtLeast(0L)
    val hasQuota: Boolean get() = upload > 0L || download > 0L || total > 0L || expire > 0L
    val hasTitle: Boolean get() = title.isNotBlank()
}

data class SubFetch(
    val body: String,
    val meta: SubMeta = SubMeta(),
)

object SubFace {
    fun parseUserinfo(raw: String?): SubMeta {
        if (raw.isNullOrBlank()) return SubMeta()
        val parts = raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        var upload = 0L
        var download = 0L
        var total = 0L
        var expire = 0L
        for (part in parts) {
            val key = part.substringBefore('=', missingDelimiterValue = "").trim().lowercase(Locale.US)
            val value = part.substringAfter('=', missingDelimiterValue = "").trim()
            val number = value.toLongOrNull() ?: continue
            when (key) {
                "upload" -> upload = number.coerceAtLeast(0L)
                "download" -> download = number.coerceAtLeast(0L)
                "total" -> total = number.coerceAtLeast(0L)
                "expire" -> expire = number.coerceAtLeast(0L)
            }
        }
        return SubMeta(upload = upload, download = download, total = total, expire = expire)
    }

    fun decodeTitle(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val text = raw.trim()
        val encoded = when {
            text.startsWith("base64:", ignoreCase = true) -> text.substring(7)
            text.startsWith("base64,", ignoreCase = true) -> text.substring(7)
            else -> return text
        }
        return runCatching {
            String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8).trim()
        }.getOrDefault(text)
    }

    fun filenameTitle(disposition: String?): String {
        if (disposition.isNullOrBlank()) return ""
        val utf = Regex("""filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1)
        if (!utf.isNullOrBlank()) {
            return runCatching { java.net.URLDecoder.decode(utf.trim().trim('"'), "UTF-8") }.getOrDefault("").trim()
        }
        val plain = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.get(1)
        return plain?.trim().orEmpty()
    }

    fun daysLeft(expire: Long, now: Long = System.currentTimeMillis()): String {
        if (expire <= 0L) return ""
        val endMs = if (expire < 1_000_000_000_000L) expire * 1000L else expire
        val left = endMs - now
        if (left <= 0L) return "Истекла"
        val days = TimeUnit.MILLISECONDS.toDays(left)
        if (days >= 1L) return "Осталось $days дн."
        val hours = TimeUnit.MILLISECONDS.toHours(left).coerceAtLeast(1L)
        return "Осталось $hours ч."
    }

    fun traffic(upload: Long, download: Long, total: Long): String {
        if (upload <= 0L && download <= 0L && total <= 0L) return ""
        val used = formatBytes(upload + download)
        val cap = if (total <= 0L) "∞" else formatBytes(total)
        return "$used / $cap"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        if (gb >= 1.0) {
            val whole = gb.toInt()
            val frac = ((gb - whole) * 100).toInt().coerceIn(0, 99)
            return "%d,%02d GB".format(Locale.US, whole, frac)
        }
        val mb = bytes / (1024.0 * 1024.0)
        if (mb >= 1.0) {
            val whole = mb.toInt()
            val frac = ((mb - whole) * 10).toInt().coerceIn(0, 9)
            return "%d,%d MB".format(Locale.US, whole, frac)
        }
        val kb = (bytes / 1024L).coerceAtLeast(1L)
        return "$kb KB"
    }

    fun merge(base: SubMeta, patch: SubMeta): SubMeta {
        if (!patch.hasQuota && !patch.hasTitle && patch.supportUrl.isBlank() && patch.webUrl.isBlank()) return base
        return SubMeta(
            title = patch.title.ifBlank { base.title },
            upload = if (patch.hasQuota) patch.upload else base.upload,
            download = if (patch.hasQuota) patch.download else base.download,
            total = if (patch.hasQuota) patch.total else base.total,
            expire = if (patch.expire > 0L) patch.expire else base.expire,
            supportUrl = patch.supportUrl.ifBlank { base.supportUrl },
            webUrl = patch.webUrl.ifBlank { base.webUrl },
        )
    }
}
