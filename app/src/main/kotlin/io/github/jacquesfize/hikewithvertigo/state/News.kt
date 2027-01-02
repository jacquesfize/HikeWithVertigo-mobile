package io.github.jacquesfize.hikewithvertigo.state

import androidx.annotation.StringRes
import io.github.jacquesfize.hikewithvertigo.R

/**
 * What changed for the people who use the app, newest version first. This list belongs to the Android
 * app: the one of the web app talks about its own updates. Write for hikers, not developers.
 */
class Release(
    /** Goes up by one each time. Phones remember the last one shown: never reuse or change it. */
    val id: Int,
    /** Day it came out, YYYY-MM-DD. */
    val date: String,
    val items: List<NewsItem>,
)

class NewsItem(@param:StringRes val title: Int, @param:StringRes val text: Int)

/** [updated] when it opens by itself after an update. */
class News(val releases: List<Release>, val updated: Boolean)

val RELEASES = listOf(
    Release(5, "2027-01-02", listOf(
        NewsItem(R.string.news_ground_title, R.string.news_ground_text),
        NewsItem(R.string.news_woods_title, R.string.news_woods_text),
    )),
    Release(4, "2026-12-31", listOf(
        NewsItem(R.string.news_changed_title, R.string.news_changed_text),
        NewsItem(R.string.news_back_title, R.string.news_back_text),
    )),
    Release(3, "2026-12-31", listOf(
        NewsItem(R.string.news_plants_title, R.string.news_plants_text),
    )),
    Release(2, "2026-12-31", listOf(
        NewsItem(R.string.news_guide_title, R.string.news_guide_text),
        NewsItem(R.string.news_buttons_title, R.string.news_buttons_text),
        NewsItem(R.string.news_equipment_title, R.string.news_equipment_text),
    )),
    Release(1, "2026-12-30", listOf(
        NewsItem(R.string.news_first_title, R.string.news_first_text),
        NewsItem(R.string.news_offline_title, R.string.news_offline_text),
        NewsItem(R.string.news_alerts_title, R.string.news_alerts_text),
        NewsItem(R.string.news_walk_title, R.string.news_walk_text),
        NewsItem(R.string.news_exports_title, R.string.news_exports_text),
    )),
)

const val NEWS_KEY = "news"

/** Versions to present on opening. Nothing on a first visit, where everything is new. */
fun unseenReleases(seen: String?, releases: List<Release> = RELEASES): List<Release> {
    val last = seen?.toIntOrNull() ?: return emptyList()
    return releases.filter { it.id > last }
}
