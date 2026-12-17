package app.hermesconduit.model

import kotlinx.serialization.json.JsonObject

/**
 * Models for the conduit_push Inbox feeds routes (`/api/plugins/conduit_push/feeds*`,
 * docs/CONTRACT_TASKS_FEEDS.md §7). Feed ids are server-generated (`f_` + 12 hex) and report
 * ids `r_` + 16 hex; rows with malformed ids are dropped like iOS. `token` is sensitive — keep
 * it out of logs and only show it masked. `old_token_until`, `latest`, `next`, `path` stay
 * nullable (null is meaningful: report from a deleted feed, no more pages, listener can't reach
 * the profile).
 */

private val FEED_ID_RE = Regex("^f_[0-9a-f]{12}$")
private val REPORT_ID_RE = Regex("^r_[0-9a-f]{16}$")

fun isValidFeedId(id: String): Boolean = FEED_ID_RE.matches(id)
fun isValidReportId(id: String): Boolean = REPORT_ID_RE.matches(id)

/** `latest` summary on a feed row: `{id, at, title, severity}`. */
data class FeedLatest(
    val id: String,
    val at: Double?,
    val title: String,
    val severity: String,
)

data class Feed(
    val id: String,
    val name: String,
    val group: String,
    val token: String,
    val oldTokenUntil: Double?,
    val pinned: Boolean,
    val muted: Boolean,
    val push: String,
    val keepDays: Int,
    val keepReports: Int,
    val created: Double?,
    val updated: Double?,
    val reports: Int,
    val unread: Int,
    val criticalUnread: Int,
    val latest: FeedLatest?,
    val path: String?,
)

fun parseFeedLatest(o: JsonObject?): FeedLatest? {
    o ?: return null
    val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return null
    return FeedLatest(
        id = id,
        at = o.num("at"),
        title = o.str("title") ?: "",
        severity = o.str("severity")?.takeIf { it.isNotBlank() } ?: "info",
    )
}

fun parseFeed(o: JsonObject): Feed? {
    val id = o.str("id")?.trim() ?: return null
    if (!isValidFeedId(id)) return null
    val name = o.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return Feed(
        id = id,
        name = name,
        group = o.str("group") ?: "",
        token = o.str("token") ?: "",
        oldTokenUntil = o.num("old_token_until"),
        pinned = o.bool("pinned") ?: false,
        muted = o.bool("muted") ?: false,
        push = o.str("push")?.takeIf { it.isNotBlank() } ?: "badge",
        keepDays = o.int("keep_days") ?: 30,
        keepReports = o.int("keep_reports") ?: 5000,
        created = o.num("created"),
        updated = o.num("updated"),
        reports = o.int("reports") ?: 0,
        unread = o.int("unread") ?: 0,
        criticalUnread = o.int("critical_unread") ?: 0,
        latest = parseFeedLatest(o.obj("latest")),
        path = o.str("path")?.takeIf { it.isNotBlank() },
    )
}

/** Listener status: `enabled`, `port`, `bind` ("auto"|"local"|"network"), `host`, `state` ("listening"|"taken"|"off"). */
data class FeedListener(
    val enabled: Boolean,
    val port: Int,
    val bind: String,
    val host: String,
    val state: String,
)

fun parseFeedListener(o: JsonObject?): FeedListener? {
    o ?: return null
    return FeedListener(
        enabled = o.bool("enabled") ?: false,
        port = o.int("port") ?: 8650,
        bind = o.str("bind") ?: "auto",
        host = o.str("host") ?: "0.0.0.0",
        state = o.str("state") ?: "off",
    )
}

/** `GET /feeds` response. */
data class FeedListing(
    val feeds: List<Feed>,
    val profile: String?,
    val listener: FeedListener?,
)

fun parseFeedListing(o: JsonObject?): FeedListing? {
    o ?: return null
    val feeds = o.arr("feeds")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseFeed) } ?: return null
    return FeedListing(
        feeds = feeds,
        profile = o.str("profile"),
        listener = parseFeedListener(o.obj("listener")),
    )
}

data class FeedLink(val title: String, val url: String)

data class FeedReport(
    val id: String,
    val feed: String,
    val feedName: String?,
    val at: Double?,
    val title: String,
    val body: String,
    val severity: String,
    val links: List<FeedLink>,
    val read: Boolean,
)

fun parseFeedReport(o: JsonObject): FeedReport? {
    val id = o.str("id")?.trim() ?: return null
    if (!isValidReportId(id)) return null
    val links = o.arr("links")?.mapNotNull { el ->
        val l = el as? JsonObject ?: return@mapNotNull null
        val url = l.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        FeedLink(title = l.str("title")?.takeIf { it.isNotBlank() } ?: url, url = url)
    } ?: emptyList()
    return FeedReport(
        id = id,
        feed = o.str("feed") ?: "",
        feedName = o.str("feed_name")?.takeIf { it.isNotBlank() },
        at = o.num("at"),
        title = o.str("title")?.takeIf { it.isNotBlank() } ?: "(no title)",
        body = o.str("body") ?: "",
        severity = o.str("severity")?.takeIf { it.isNotBlank() } ?: "info",
        links = links,
        read = o.bool("read") ?: false,
    )
}

/** `GET /feeds/reports` page: newest first + `next` cursor (`<at with 6 decimals>:<r_id>`) or null. */
data class FeedReportsPage(
    val reports: List<FeedReport>,
    val next: String?,
)

fun parseFeedReportsPage(o: JsonObject?): FeedReportsPage? {
    o ?: return null
    val reports = o.arr("reports")?.mapNotNull { el -> (el as? JsonObject)?.let(::parseFeedReport) } ?: return null
    return FeedReportsPage(
        reports = reports,
        next = o.str("next")?.takeIf { it.isNotBlank() },
    )
}

fun parseFeedReportOne(o: JsonObject?): FeedReport? = o?.obj("report")?.let(::parseFeedReport)

/** Push levels accepted by `POST/PATCH /feeds`. */
val FEED_PUSH_SETTINGS = listOf("badge", "notify", "time-sensitive", "off")

fun feedSeverityRank(severity: String): Int = when (severity) {
    "critical" -> 3
    "warning" -> 2
    else -> 1
}
