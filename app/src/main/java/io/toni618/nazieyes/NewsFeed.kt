package io.toni618.nazieyes

import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL

internal object NewsFeed {
    private const val FEED_URL = "https://www.iranintl.com/feed"

    fun fetch(): List<NewsItem> {
        val connection = (URL(FEED_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "EYE-MESH/1.0 (Android RSS reader)")
            setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.5")
        }
        try {
            if (connection.responseCode !in 200..299) throw IllegalStateException("RSS HTTP ${connection.responseCode}")
            val parser = Xml.newPullParser()
            val items = mutableListOf<NewsItem>()
            connection.inputStream.use { input ->
                parser.setInput(input, "UTF-8")
                var event = parser.eventType
                var insideItem = false
                var field: String? = null
                var title = ""
                var description = ""
                var link = ""
                var published = ""
                while (event != XmlPullParser.END_DOCUMENT && items.size < 50) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (parser.name.lowercase()) {
                                "item" -> { insideItem = true; title = ""; description = ""; link = ""; published = "" }
                                "title", "description", "link", "pubdate" -> if (insideItem) field = parser.name.lowercase()
                            }
                        }
                        XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (insideItem) {
                            val text = parser.text?.trim().orEmpty()
                            when (field) {
                                "title" -> title += text
                                "description" -> description += text
                                "link" -> link += text
                                "pubdate" -> published += text
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (parser.name.equals("item", true)) {
                                insideItem = false
                                val cleanTitle = clean(title)
                                val cleanLink = link.trim()
                                if (cleanTitle.isNotBlank() && cleanLink.startsWith("https://")) {
                                    items.add(NewsItem(cleanTitle, clean(description).take(450), cleanLink, published.trim()))
                                }
                            }
                            if (parser.name.equals("title", true) || parser.name.equals("description", true) || parser.name.equals("link", true) || parser.name.equals("pubDate", true)) field = null
                        }
                    }
                    event = parser.next()
                }
            }
            return items
        } finally { connection.disconnect() }
    }

    @Suppress("DEPRECATION")
    private fun clean(raw: String): String = Html.fromHtml(raw.replace(Regex("<script.*?</script>", RegexOption.IGNORE_CASE), ""), Html.FROM_HTML_MODE_COMPACT)
        .toString().replace(Regex("\\s+"), " ").trim()
}
