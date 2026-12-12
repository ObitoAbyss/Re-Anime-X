package eu.kanade.tachiyomi.util

import okhttp3.Response
import uy.kohesive.injekt.api.get
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

fun Response.asJsoup(html: String? = null): Document {
    val content = html ?: body?.string().orEmpty()
    return Jsoup.parse(content, request.url.toString())
}

inline fun <reified T> Response.parseAs(transform: (String) -> String = { it }): T {
    val json = uy.kohesive.injekt.Injekt.get<kotlinx.serialization.json.Json>()
    val raw = use { it.body?.string().orEmpty() }
    return json.decodeFromString(kotlinx.serialization.serializer(), transform(raw))
}

inline fun <reified T> String.parseAs(): T {
    val json = uy.kohesive.injekt.Injekt.get<kotlinx.serialization.json.Json>()
    return json.decodeFromString(kotlinx.serialization.serializer(), this)
}
