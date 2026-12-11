package app.vpnhybrid

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

object SubscriptionClient {
    private val http = OkHttpClient.Builder()
        .followRedirects(true)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    fun load(source: String): SubFetch {
        val text = unwrapFetch(source.trim())
        if (text.startsWith("http://") || text.startsWith("https://")) {
            return fetch(text)
        }
        return SubFetch(body = text)
    }

    private fun fetch(url: String): SubFetch {
        val agents = listOf("clash.meta", "sing-box/1.14.7", "v2rayNG/1.9.30")
        var lastError: Exception? = null
        var last = SubFetch("")
        for (agent in agents) {
            try {
                last = get(url, agent)
                if (Importer.parse(last.body).isNotEmpty()) return last
            } catch (error: Exception) {
                lastError = error
            }
        }
        if (last.body.isNotBlank()) return last
        throw lastError ?: IllegalStateException("Не удалось скачать подписку")
    }

    private fun get(url: String, agent: String): SubFetch {
        val request = Request.Builder().url(url).header("User-Agent", agent).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Сервер подписки ответил ${response.code}")
            val body = response.body?.string().orEmpty()
            return SubFetch(body = body, meta = metaFrom(response))
        }
    }

    private fun metaFrom(response: Response): SubMeta {
        val headers = response.headers
        fun first(vararg names: String): String? {
            for (name in names) {
                val value = headers[name]
                if (!value.isNullOrBlank()) return value
            }
            return null
        }
        val userinfo = SubFace.parseUserinfo(first("subscription-userinfo", "Subscription-Userinfo"))
        val title = SubFace.decodeTitle(first("profile-title", "Profile-Title"))
            .ifBlank { SubFace.filenameTitle(first("content-disposition", "Content-Disposition")) }
        return userinfo.copy(
            title = title,
            supportUrl = first("support-url", "Support-Url").orEmpty().trim(),
            webUrl = first("profile-web-page-url", "Profile-Web-Page-Url", "web-page-url").orEmpty().trim(),
        )
    }

    private fun unwrapFetch(text: String): String {
        val markers = listOf("happ://add/", "hiddify://import/", "v2rayng://install-sub?url=")
        for (marker in markers) {
            if (text.startsWith(marker, ignoreCase = true)) {
                return java.net.URLDecoder.decode(text.substring(marker.length), "UTF-8")
            }
        }
        return text
    }
}
