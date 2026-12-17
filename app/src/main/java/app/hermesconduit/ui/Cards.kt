package app.hermesconduit.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.hermesconduit.model.CardAction
import app.hermesconduit.model.CardPlace
import app.hermesconduit.model.CardSource
import app.hermesconduit.model.ComposedItem
import app.hermesconduit.model.ComposedSection
import app.hermesconduit.model.ReviewDecision
import app.hermesconduit.model.ReviewMarkEntry
import app.hermesconduit.model.ReviewRound
import app.hermesconduit.model.RichCard
import app.hermesconduit.model.RichBoard
import app.hermesconduit.model.RichDiff
import app.hermesconduit.model.RichReview
import app.hermesconduit.model.cardTypeAllowed
import app.hermesconduit.model.cardsAvailable
import app.hermesconduit.model.checklistKey
import java.util.Locale

/**
 * Rich-card renderer for `conduit_show` boards in the chat transcript (docs/CONTRACT_CARDS.md).
 * Cards are already normalized; everything here is defensive (unknown/absent fields just skip).
 */
@Composable
fun RichBoardView(
    board: RichBoard,
    messageKey: String,
    latestLiveRows: Map<String, String>,
    capabilities: Set<String>,
    checklistTicks: Map<String, List<String>>,
    diffCache: Map<String, RichDiff>,
    reviewRounds: Map<String, ReviewRound>,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    onOpenHtml: (String, String) -> Unit,
    onTap: (RichCard, CardAction, Map<String, String>) -> Unit,
    onSend: (String) -> Unit,
    onChecklist: (RichCard, String, String, Boolean) -> Unit,
    onReviewSubmit: (RichCard, List<ReviewMarkEntry>, String?, (String?) -> Unit) -> Unit,
    onLoadDiff: (String) -> Unit,
    onLoadReview: (String, Int?) -> Unit,
    onRefreshReview: (String, Int?) -> Unit,
) {
    if (!cardsAvailable(capabilities)) return

    // Fallback Markdown when the plugin sent a board whose cards can't all be drawn.
    if (board.cards.isEmpty()) {
        val md = board.markdown?.takeIf { it.isNotBlank() } ?: return
        val shown = renderMarkdown(
            md,
            codeBg = MaterialTheme.colorScheme.surface,
            linkColor = MaterialTheme.colorScheme.primary,
        )
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        ) {
            Text(
                shown,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        return
    }

    val shown = board.cards.filter { c ->
        cardTypeAllowed(c.type, capabilities) &&
            (c.live == null || latestLiveRows[c.live] == messageKey)
    }
    if (shown.isEmpty()) return

    Column(Modifier.fillMaxWidth()) {
        if (board.layout == "tabs" && shown.size > 1) {
            var tab by remember(messageKey, shown.size) { mutableStateOf(0) }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                shown.forEachIndexed { i, c ->
                    if (i == tab.coerceIn(0, shown.size - 1)) {
                        Button(onClick = { tab = i }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(c.title ?: c.type, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    } else {
                        TextButton(onClick = { tab = i }) {
                            Text(c.title ?: c.type, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            val idx = tab.coerceIn(0, shown.size - 1)
            RichCardView(
                card = shown[idx],
                cardKey = "$messageKey-$idx",
                capabilities = capabilities,
                checklistTicks = checklistTicks,
                diffCache = diffCache,
                reviewRounds = reviewRounds,
                imgData = imgData,
                onLoadImage = onLoadImage,
                onOpenHtml = onOpenHtml,
                onTap = onTap,
                onSend = onSend,
                onChecklist = onChecklist,
                onReviewSubmit = onReviewSubmit,
                onLoadDiff = onLoadDiff,
                onLoadReview = onLoadReview,
                onRefreshReview = onRefreshReview,
            )
        } else {
            shown.forEachIndexed { i, c ->
                RichCardView(
                    card = c,
                    cardKey = "$messageKey-$i",
                    capabilities = capabilities,
                    checklistTicks = checklistTicks,
                    diffCache = diffCache,
                    reviewRounds = reviewRounds,
                    imgData = imgData,
                    onLoadImage = onLoadImage,
                    onOpenHtml = onOpenHtml,
                    onTap = onTap,
                    onSend = onSend,
                    onChecklist = onChecklist,
                    onReviewSubmit = onReviewSubmit,
                    onLoadDiff = onLoadDiff,
                    onLoadReview = onLoadReview,
                    onRefreshReview = onRefreshReview,
                )
            }
        }

        if (board.next.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (n in board.next) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.clickable { onSend(n) },
                    ) {
                        Text(
                            n,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RichCardView(
    card: RichCard,
    cardKey: String,
    capabilities: Set<String>,
    checklistTicks: Map<String, List<String>>,
    diffCache: Map<String, RichDiff>,
    reviewRounds: Map<String, ReviewRound>,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    onOpenHtml: (String, String) -> Unit,
    onTap: (RichCard, CardAction, Map<String, String>) -> Unit,
    onSend: (String) -> Unit,
    onChecklist: (RichCard, String, String, Boolean) -> Unit,
    onReviewSubmit: (RichCard, List<ReviewMarkEntry>, String?, (String?) -> Unit) -> Unit,
    onLoadDiff: (String) -> Unit,
    onLoadReview: (String, Int?) -> Unit,
    onRefreshReview: (String, Int?) -> Unit,
) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current

    val fieldValues = remember(cardKey) {
        mutableStateMapOf<String, String>().apply {
            for (sec in card.sections) {
                for (item in sec.items) {
                    if (item.kind == "field") {
                        val id = item.id ?: continue
                        put(id, item.fieldValue ?: if (item.input == "toggle") "false" else "")
                    }
                }
            }
        }
    }
    var pendingConfirm by remember(cardKey) { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val doAction: (CardAction) -> Unit = { a ->
        val run: () -> Unit = {
            when (a.action) {
                "tap" -> onTap(card, a, fieldValues.toMap())
                "send" -> a.target?.let { t -> onSend(t) }
                "open" -> a.target?.let { t -> openExternal(ctx, t) }
                "copy" -> a.target?.let { t ->
                    clip.setText(AnnotatedString(t))
                    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val confirm = a.confirm
        if (!confirm.isNullOrBlank()) pendingConfirm = confirm to run else run()
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            card.title?.let {
                Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            if (!card.live.isNullOrBlank()) {
                Text("live · " + card.live, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            card.source?.let { src -> SourceLine(src, ctx) }
            if (card.title != null || card.source != null) Spacer(Modifier.height(4.dp))

            when (card.type) {
                "map", "place", "places" -> CardPlacesBody(card, imgData, onLoadImage, ctx)
                "stats" -> CardStatsBody(card)
                "chart" -> CardChartBody(card)
                "weather" -> CardWeatherBody(card)
                "comparison" -> CardComparisonBody(card)
                "steps" -> CardStepsBody(card, cardKey)
                "media" -> CardMediaBody(card, imgData, onLoadImage, ctx)
                "contact" -> CardContactBody(card, ctx)
                "status" -> CardStatusBody(card)
                "table" -> CardTableBody(card)
                "timeline" -> CardTimelineBody(card)
                "checklist" -> CardChecklistBody(card, checklistTicks, onChecklist)
                "list" -> CardListBody(card, imgData, onLoadImage, ctx)
                "progress" -> CardProgressBody(card)
                "callout" -> CardCalloutBody(card)
                "diff" -> CardDiffBody(card, cardKey, diffCache, onLoadDiff)
                "review" -> CardReviewBody(
                    card, capabilities, reviewRounds, imgData, onLoadImage, onLoadReview,
                    onRefreshReview, onReviewSubmit, onOpenHtml, ctx,
                )
                "composed" -> CardComposedBody(card, cardKey, fieldValues, imgData, onLoadImage, doAction)
                else -> Text("Unsupported card: ${card.type}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (card.actions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (a in card.actions) CardActionButton(a) { doAction(a) }
                }
            }
        }
    }

    pendingConfirm?.let { (msg, run) ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text("Confirm") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = {
                    pendingConfirm = null
                    run()
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pendingConfirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SourceLine(src: CardSource, ctx: Context) {
    val url = src.url
    Text(
        "via ${src.name}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = if (url != null) Modifier.clickable { openExternal(ctx, url) } else Modifier,
    )
}

@Composable
private fun CardActionButton(action: CardAction, compact: Boolean = false, onClick: () -> Unit) {
    val pad = PaddingValues(horizontal = 12.dp, vertical = if (compact) 2.dp else 6.dp)
    when (action.style) {
        "primary" -> Button(onClick = onClick, contentPadding = pad) { Text(action.label, maxLines = 1) }
        "destructive" -> Button(
            onClick = onClick,
            contentPadding = pad,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Text(action.label, maxLines = 1) }
        else -> OutlinedButton(onClick = onClick, contentPadding = pad) { Text(action.label, maxLines = 1) }
    }
}

@Composable
private fun CardImage(
    url: String,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    LaunchedEffect(url) { if (!imgData.containsKey(url)) onLoadImage(url) }
    val data = imgData[url]
    if (data != null) {
        DataUrlImage(data, modifier.heightIn(max = 220.dp))
    } else {
        val label = if (url.startsWith("http")) "🖼 Open image" else "🖼 " + url.substringAfterLast('/').ifBlank { "image" }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier.clickable { openExternal(ctx, url) },
        )
    }
}

private fun openExternal(ctx: Context, url: String) {
    if (url.isBlank()) return
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        Toast.makeText(ctx, "Can't open: $url", Toast.LENGTH_SHORT).show()
    }
}

// ------------------------------------------------------------------ map / place

@Composable
private fun CardPlacesBody(card: RichCard, imgData: Map<String, String>, onLoadImage: (String) -> Unit, ctx: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in card.places) PlaceRow(p, imgData, onLoadImage, ctx)
        card.route?.let { r ->
            val from = r.from?.let { card.places.getOrNull(it)?.name }
            val to = r.to?.let { card.places.getOrNull(it)?.name }
            val arrow = if (from != null) "$from → $to" else "to $to"
            Text("Route ($arrow, ${r.mode})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaceRow(p: CardPlace, imgData: Map<String, String>, onLoadImage: (String) -> Unit, ctx: Context) {
    Column {
        val mapUrl = if (p.lat != null && p.lon != null) "geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(${Uri.encode(p.name)})" else null
        Text(
            "📍 " + p.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (mapUrl != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = if (mapUrl != null) Modifier.clickable { openExternal(ctx, mapUrl) } else Modifier,
        )
        p.address?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        p.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        p.ratingValue?.let { v ->
            val count = p.ratingCount?.let { c -> " ($c)" } ?: ""
            val src = p.ratingSource?.let { s -> " · $s" } ?: ""
            Text("★ ${fmtNum(v)}$count$src", style = MaterialTheme.typography.labelSmall)
        }
        p.hours?.let { Text("Hours: $it" + (p.hoursSource?.let { s -> " ($s)" } ?: ""), style = MaterialTheme.typography.labelSmall) }
        p.price?.let { Text("Price: $it" + (p.priceSource?.let { s -> " ($s)" } ?: ""), style = MaterialTheme.typography.labelSmall) }
        p.photoUrl?.let { CardImage(it, imgData, onLoadImage, Modifier.fillMaxWidth()) }
    }
}

// ----------------------------------------------------------------------- stats

@Composable
private fun CardStatsBody(card: RichCard) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (s in card.stats) {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(s.value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    s.change?.let { c ->
                        val arrow = when (s.trend) { "up" -> "▲"; "down" -> "▼"; else -> "•" }
                        val tone = when (s.tone) { "good" -> MaterialTheme.colorScheme.primary; "bad" -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurfaceVariant }
                        Text("  $arrow $c", style = MaterialTheme.typography.labelSmall, color = tone)
                    }
                }
                Text(s.label, style = MaterialTheme.typography.labelMedium)
                s.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (s.spark.isNotEmpty()) {
                    Text("▁▂▃▅▆▇ " + s.spark.joinToString(" ") { fmtNum(it) }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

// ----------------------------------------------------------------------- chart

@Composable
private fun CardChartBody(card: RichCard) {
    val ch = card.chart ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${ch.kind} chart" + (ch.unit?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium)
        Text(ch.labels.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (s in ch.series) {
            Text(
                (s.name?.let { "$it: " } ?: "") + s.values.joinToString(", ") { fmtNum(it) },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// --------------------------------------------------------------------- weather

@Composable
private fun CardWeatherBody(card: RichCard) {
    val w = card.weather ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            w.now?.let { n ->
                val icon = weatherIcon(n.condition)
                Text("$icon ${n.temp?.let { fmtNum(it) } ?: "–"}°${w.unit}", style = MaterialTheme.typography.titleMedium)
                n.text?.let { Text("  $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            w.place?.let { Text("  ${it}", style = MaterialTheme.typography.labelMedium) }
        }
        if (w.hours.isNotEmpty()) {
            Text(w.hours.joinToString("  ") { h ->
                "${h.time ?: ""} ${h.temp?.let { fmtNum(it) } ?: "–"}°" + (h.precip?.let { " ${fmtNum(it)}%" } ?: "")
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (d in w.days) {
            Text(
                "${d.day ?: ""}: ${d.low?.let { fmtNum(it) } ?: "–"}°–${d.high?.let { fmtNum(it) } ?: "–"}°" +
                    (d.condition?.let { " ${weatherIcon(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun weatherIcon(condition: String?): String = when (condition) {
    "clear" -> "☀"
    "partly_cloudy" -> "⛅"
    "cloudy" -> "☁"
    "fog" -> "🌫"
    "drizzle" -> "🌦"
    "rain" -> "🌧"
    "heavy_rain" -> "⛈"
    "thunderstorm" -> "⛈"
    "snow" -> "❄"
    "sleet" -> "🌨"
    "wind" -> "💨"
    else -> "🌡"
}

// ------------------------------------------------------------------ comparison

@Composable
private fun CardComparisonBody(card: RichCard) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in card.options) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(o.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    if (o.recommended) {
                        Text("  ★ recommended", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                o.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                for ((k, v) in o.facts) {
                    Text("$k: $v", style = MaterialTheme.typography.bodySmall)
                }
                if (o.pros.isNotEmpty()) Text("Pros: " + o.pros.joinToString("; "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                if (o.cons.isNotEmpty()) Text("Cons: " + o.cons.joinToString("; "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

// ----------------------------------------------------------------------- steps

@Composable
private fun CardStepsBody(card: RichCard, cardKey: String) {
    val done = remember(cardKey) { mutableStateMapOf<Int, Boolean>() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (card.needs.isNotEmpty()) {
            Text("Needs: " + card.needs.joinToString(", "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        card.steps.forEachIndexed { i, s ->
            val checked = done[i] == true
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { done[i] = !checked },
            ) {
                Text(if (checked) "☑" else "☐", style = MaterialTheme.typography.bodyMedium)
                Text(" ${i + 1}. ${s.text}", style = MaterialTheme.typography.bodySmall, textDecoration = if (checked) TextDecoration.LineThrough else null)
                s.timer?.let { t ->
                    Text("  ⏱ ${fmtDuration(t)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ----------------------------------------------------------------------- media

@Composable
private fun CardMediaBody(card: RichCard, imgData: Map<String, String>, onLoadImage: (String) -> Unit, ctx: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in card.media) {
            Column {
                when (m.kind) {
                    "image" -> {
                        CardImage(m.url, imgData, onLoadImage, Modifier.fillMaxWidth())
                    }
                    "video" -> {
                        m.artwork?.let { CardImage(it, imgData, onLoadImage, Modifier.fillMaxWidth()) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("▶ ${m.title ?: "Video"}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { openExternal(ctx, m.page ?: m.url) })
                            m.duration?.let { Text("  ${fmtDuration(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("♪ ${m.title ?: "Audio"}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { openExternal(ctx, m.page ?: m.url) })
                            m.duration?.let { Text("  ${fmtDuration(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                m.title?.let { if (m.kind == "image") Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
                m.by?.let { Text("by $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                m.caption?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (m.kind != "image") {
                    TextButton(onClick = { openExternal(ctx, m.page ?: m.url) }) { Text("Open") }
                }
            }
        }
    }
}

// --------------------------------------------------------------------- contact

@Composable
private fun CardContactBody(card: RichCard, ctx: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in card.people) {
            Column {
                Text(p.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                p.detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                p.phone?.let { Text("📞 $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { openExternal(ctx, "tel:" + it.filter { ch -> ch.isDigit() || ch == '+' }) }) }
                p.email?.let { Text("✉ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { openExternal(ctx, "mailto:$it") }) }
                p.url?.let { Text("🔗 $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { openExternal(ctx, it) }) }
                p.address?.let { Text("📍 $it", style = MaterialTheme.typography.bodySmall) }
                p.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                p.message?.let { Text("💬 $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

// ---------------------------------------------------------------------- status

@Composable
private fun CardStatusBody(card: RichCard) {
    val s = card.status ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.state, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            s.phase?.let { Text("  · $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            s.eta?.let { Text("  ETA $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        s.progress?.let { p ->
            val v = p.coerceIn(0.0, 1.0).toFloat()
            LinearProgressIndicator(progress = { v }, modifier = Modifier.fillMaxWidth())
        }
        s.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        for (m in s.milestones) {
            Text((if (m.done) "✓ " else "○ ") + m.label, style = MaterialTheme.typography.bodySmall, color = if (m.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ----------------------------------------------------------------------- table

@Composable
private fun CardTableBody(card: RichCard) {
    val t = card.table ?: return
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Text(t.columns.joinToString("  |  "), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Divider(Modifier.padding(vertical = 2.dp))
        for (row in t.rows) {
            Text(row.joinToString("  |  "), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// -------------------------------------------------------------------- timeline

@Composable
private fun CardTimelineBody(card: RichCard) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (day in card.timeline) {
            Column {
                val head = listOfNotNull(day.label, day.title).joinToString(" — ")
                if (head.isNotBlank()) Text(head, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                for (s in day.stops) {
                    Text(
                        listOfNotNull(s.time, s.text).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    s.place?.let { Text("   $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    s.note?.let { Text("   $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------- checklist

@Composable
private fun CardChecklistBody(
    card: RichCard,
    ticks: Map<String, List<String>>,
    onChecklist: (RichCard, String, String, Boolean) -> Unit,
) {
    val key = checklistKey(card)
    val ticked = ticks[key] ?: ticks[ticks.keys.firstOrNull { it.equals(key, ignoreCase = true) } ?: ""] ?: emptyList()
    val grouped = card.checklist.groupBy { it.group ?: "" }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((group, items) in grouped) {
            if (group.isNotBlank()) {
                Text(group, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            for (item in items) {
                val checked = ticked.any { it.equals(item.text, ignoreCase = true) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onChecklist(card, key, item.text, !checked) },
                ) {
                    Text(if (checked) "☑" else "☐", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        " " + item.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        textDecoration = if (checked) TextDecoration.LineThrough else null,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------------ list

@Composable
private fun CardListBody(card: RichCard, imgData: Map<String, String>, onLoadImage: (String) -> Unit, ctx: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        card.list.forEachIndexed { i, item ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (if (card.ranked) "${i + 1}. " else "• ") + item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (item.url != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = if (item.url != null) Modifier.clickable { openExternal(ctx, item.url) } else Modifier,
                    )
                    item.value?.let { Text("  $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                item.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                item.photoUrl?.let { CardImage(it, imgData, onLoadImage, Modifier.heightIn(max = 140.dp)) }
            }
        }
    }
}

// -------------------------------------------------------------------- progress

@Composable
private fun CardProgressBody(card: RichCard) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in card.progress) {
            val frac = if (p.goal > 0) (p.value / p.goal).coerceIn(0.0, 1.0).toFloat() else 0f
            Column {
                Row {
                    Text(p.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    Text("${fmtNum(p.value)} / ${fmtNum(p.goal)}" + (p.unit?.let { " $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// --------------------------------------------------------------------- callout

@Composable
private fun CardCalloutBody(card: RichCard) {
    val c = card.callout ?: return
    val bg = when (c.tone) {
        "warning" -> MaterialTheme.colorScheme.errorContainer
        "tip" -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    Surface(color = bg, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Text(
            c.text,
            modifier = Modifier.padding(8.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

// ------------------------------------------------------------------------ diff

@Composable
private fun CardDiffBody(card: RichCard, cardKey: String, diffCache: Map<String, RichDiff>, onLoadDiff: (String) -> Unit) {
    val original = card.diff ?: return
    val full = original.id?.let { diffCache[it] } ?: original
    var expanded by remember(cardKey) { mutableStateOf(false) }
    val plusColor = Color(0xFF2E7D32)
    val minusColor = MaterialTheme.colorScheme.error
    val files = if (expanded) full.files else full.files.take(6)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("+${full.added} −${full.removed}" + (full.moreFiles?.let { " · $it more files" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (f in files) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        f.path,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f),
                    )
                    Text(" ${f.status} +${f.added} −${f.removed}" + (if (f.binary) " binary" else ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                f.oldPath?.let { Text("from $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                for (h in f.hunks) {
                    h.context?.let { Text(it, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    val lines = if (expanded) h.lines else h.lines.take(40)
                    for (line in lines) {
                        val color = when {
                            line.startsWith("+") -> plusColor
                            line.startsWith("-") -> minusColor
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = color, maxLines = 1)
                    }
                    if (!expanded && h.lines.size > 40) {
                        Text("… ${h.lines.size - 40} more lines", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!f.binary && f.hunks.isEmpty() && original.id == null) {
                    Text("(no hunks)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (full.files.size > 6) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show fewer files" else "Show all ${full.files.size} files") }
        }
        val diffId = original.id
        if (diffId != null && !diffCache.containsKey(diffId)) {
            TextButton(onClick = { onLoadDiff(diffId) }) { Text("Load full diff") }
        }
    }
}

// ---------------------------------------------------------------------- review

@Composable
private fun CardReviewBody(
    card: RichCard,
    capabilities: Set<String>,
    reviewRounds: Map<String, ReviewRound>,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    onLoadReview: (String, Int?) -> Unit,
    onRefreshReview: (String, Int?) -> Unit,
    onReviewSubmit: (RichCard, List<ReviewMarkEntry>, String?, (String?) -> Unit) -> Unit,
    onOpenHtml: (String, String) -> Unit,
    ctx: Context,
) {
    val rv = card.review ?: return
    val round = reviewRounds["${rv.id}:${rv.round}"] ?: reviewRounds["${rv.id}:0"]
    val sent = round?.wasSent == true
    var sheetOpen by remember(rv.id, rv.round) { mutableStateOf(false) }
    // One decision is a quick pick marked in the chat; several open the review sheet.
    LaunchedEffect(rv.id, rv.round) {
        if ("review-cards" in capabilities && round == null) onLoadReview(rv.id, rv.round)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Round ${rv.round}" + (rv.forRef?.let { " · for $it" } ?: "") + (round?.rounds?.let { " of $it" } ?: ""),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (s in rv.settled) {
            Text("Settled: ${s.title} — ${s.mark}" + (s.choice?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (rv.decisions.size == 1) {
            DecisionRow(rv.decisions.first(), card, rv, round, capabilities, imgData, onLoadImage, onReviewSubmit, onOpenHtml, ctx)
        } else {
            for (d in rv.decisions) ReviewDecisionSummary(d, round)
            round?.note?.takeIf { it.isNotBlank() }?.let { n ->
                Text("Round note: $n", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ("review-cards" in capabilities) {
                    Button(onClick = { sheetOpen = true }) {
                        Text(if (sent) "Review" else "Review & mark")
                    }
                }
                if (sent) {
                    Text("Sent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (round == null && "review-cards" in capabilities) {
            TextButton(onClick = { onLoadReview(rv.id, rv.round) }) { Text("Load review pages") }
        }
    }
    if (sheetOpen) {
        ReviewSheet(
            card = card,
            rv = rv,
            round = round ?: reviewRounds["${rv.id}:0"],
            capabilities = capabilities,
            imgData = imgData,
            onLoadImage = onLoadImage,
            onOpenHtml = onOpenHtml,
            onRefreshReview = onRefreshReview,
            onReviewSubmit = onReviewSubmit,
            onDismiss = { sheetOpen = false },
            ctx = ctx,
        )
    }
}

@Composable
private fun ReviewMarkBadge(m: ReviewMarkEntry, decision: ReviewDecision) {
    val word = when (m.mark) {
        "approve" -> "Approve"
        "change" -> "Change"
        else -> "Skip"
    }
    val color = when (m.mark) {
        "approve" -> Color(0xFF2E7D32)
        "change" -> Color(0xFFEF6C00)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val option = if (m.mark == "skip") null else m.option?.let { id ->
        decision.options.firstOrNull { it.id == id }?.let { "$id · ${it.label}" } ?: id
    }
    Text(
        listOfNotNull(word, option).joinToString(" "),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

/** One decision's row on a multi-decision card: title and sent mark, or its option ids. */
@Composable
private fun ReviewDecisionSummary(d: ReviewDecision, round: ReviewRound?) {
    val mark = round?.markFor(d.id)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(d.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (mark == null) {
                Text(
                    d.options.joinToString(" · ") { it.id },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (!mark.note.isNullOrBlank()) {
                Text(mark.note!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (mark != null) ReviewMarkBadge(mark, d)
    }
}

/** Single-decision quick pick: tapping an option approves it in one tap (unchanged behavior). */
@Composable
private fun DecisionRow(
    d: ReviewDecision,
    card: RichCard,
    rv: RichReview,
    round: ReviewRound?,
    capabilities: Set<String>,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    onReviewSubmit: (RichCard, List<ReviewMarkEntry>, String?, (String?) -> Unit) -> Unit,
    onOpenHtml: (String, String) -> Unit,
    ctx: Context,
) {
    val sentMark = round?.markFor(d.id)
    val sent = round?.wasSent == true
    val canPick = !sent && "card-taps" in capabilities
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(d.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        d.text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (sent && sentMark != null) {
            ReviewMarkBadge(sentMark, d)
            sentMark.note?.takeIf { it.isNotBlank() }?.let { n ->
                Text(n, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (o in d.options) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    enabled = canPick,
                    onClick = {
                        onReviewSubmit(
                            card,
                            listOf(ReviewMarkEntry(decision = d.id, mark = "approve", option = o.id)),
                            null,
                        ) { err -> if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_LONG).show() }
                    },
                ) {
                    Text(o.label + (if (o.recommended) " ★" else ""), maxLines = 2)
                }
                o.text?.let { Text("  $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (o.kind == "image" && !o.url.isNullOrBlank()) {
                    TextButton(onClick = { openExternal(ctx, o.url) }) { Text("View image") }
                }
                val html = round?.pages?.get("${d.id}/${o.id}")
                if (!html.isNullOrBlank()) {
                    TextButton(onClick = { onOpenHtml("${card.title ?: "Review"} · ${o.label}", html) }) { Text("Page") }
                }
            }
            if (o.kind == "image" && !o.url.isNullOrBlank()) {
                CardImage(o.url, imgData, onLoadImage, Modifier.heightIn(max = 160.dp))
            }
        }
        if (sentMark?.mark != "skip") {
            TextButton(
                enabled = canPick,
                onClick = {
                    onReviewSubmit(
                        card,
                        listOf(ReviewMarkEntry(decision = d.id, mark = "skip")),
                        null,
                    ) { err -> if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_LONG).show() }
                },
            ) { Text("Skip") }
        }
    }
}

@Composable
private fun ReviewSheet(
    card: RichCard,
    rv: RichReview,
    round: ReviewRound?,
    capabilities: Set<String>,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    onOpenHtml: (String, String) -> Unit,
    onRefreshReview: (String, Int?) -> Unit,
    onReviewSubmit: (RichCard, List<ReviewMarkEntry>, String?, (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    ctx: Context,
) {
    val sent = round?.wasSent == true
    val canSend = "review-cards" in capabilities && "card-taps" in capabilities
    val editable = !sent && canSend
    val kinds = remember(rv.id, rv.round) { mutableStateMapOf<String, String>() }
    val chosen = remember(rv.id, rv.round) { mutableStateMapOf<String, String>() }
    val notes = remember(rv.id, rv.round) { mutableStateMapOf<String, String>() }
    var roundNote by remember(rv.id, rv.round) { mutableStateOf("") }
    var error by remember(rv.id, rv.round) { mutableStateOf<String?>(null) }
    var submitting by remember(rv.id, rv.round) { mutableStateOf(false) }

    // The sheet always asks the host for the round afresh: another device may have sent it, or
    // the host may have moved to the next round since the card drew.
    LaunchedEffect(rv.id, rv.round) {
        if ("review-cards" in capabilities) onRefreshReview(rv.id, rv.round)
    }

    fun defaultChoice(d: ReviewDecision): String =
        d.options.firstOrNull { it.recommended }?.id ?: d.options.firstOrNull()?.id ?: ""

    fun choiceFor(d: ReviewDecision): String {
        chosen[d.id]?.let { c -> if (d.options.any { it.id == c }) return c }
        if (!editable) {
            round?.markFor(d.id)?.option?.let { m -> if (d.options.any { it.id == m }) return m }
        }
        return defaultChoice(d)
    }

    fun toggleMark(d: ReviewDecision, kind: String) {
        val prev = kinds[d.id]
        if (prev == kind && notes[d.id].isNullOrBlank()) {
            kinds.remove(d.id)
            return
        }
        kinds[d.id] = kind
        if (kind != "skip") chosen[d.id] = choiceFor(d)
    }

    fun collectMarks(): List<ReviewMarkEntry> = rv.decisions.mapNotNull { d ->
        val k = kinds[d.id] ?: return@mapNotNull null
        val opt = if (k == "skip") null else choiceFor(d).takeIf { it.isNotBlank() }
        if (k == "approve" && opt.isNullOrBlank()) return@mapNotNull null
        val n = notes[d.id]?.trim()?.takeIf { it.isNotEmpty() }?.take(2000)
        ReviewMarkEntry(decision = d.id, mark = k, option = opt, note = n)
    }

    val ready = rv.decisions.any { d ->
        val k = kinds[d.id] ?: return@any false
        k != "approve" || choiceFor(d).isNotBlank()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 680.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            card.title ?: "Review",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Review · Round ${rv.round}" +
                                (round?.rounds?.let { " of $it" } ?: "") +
                                (rv.forRef?.let { " · for $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (d in rv.decisions) {
                        val shownChoice = choiceFor(d)
                        val sentMark = round?.markFor(d.id)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(d.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            d.text?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            for (o in d.options) {
                                val selected = shownChoice == o.id
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .let { m -> if (editable) m.clickable { chosen[d.id] = o.id } else m },
                                ) {
                                    Text(
                                        (if (selected) "● " else "○ ") + o.id + " · " + o.label +
                                            (if (o.recommended) " ★" else ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f),
                                    )
                                    o.text?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (o.kind == "image" && !o.url.isNullOrBlank()) {
                                        TextButton(onClick = { openExternal(ctx, o.url) }) { Text("Image") }
                                    }
                                    val html = round?.pages?.get("${d.id}/${o.id}")
                                    if (!html.isNullOrBlank()) {
                                        TextButton(onClick = { onOpenHtml("${card.title ?: "Review"} · ${o.label}", html) }) { Text("Page") }
                                    }
                                }
                                if (o.kind == "image" && !o.url.isNullOrBlank()) {
                                    CardImage(o.url, imgData, onLoadImage, Modifier.heightIn(max = 140.dp))
                                }
                            }
                            if (editable) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (kind in listOf("approve", "change", "skip")) {
                                        val on = kinds[d.id] == kind
                                        val word = when (kind) {
                                            "approve" -> "Approve"
                                            "change" -> "Change"
                                            else -> "Skip"
                                        }
                                        if (on) {
                                            Button(onClick = { toggleMark(d, kind) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                                Text(word, style = MaterialTheme.typography.labelMedium)
                                            }
                                        } else {
                                            OutlinedButton(onClick = { toggleMark(d, kind) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                                Text(word, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                                kinds[d.id]?.takeIf { it != "skip" }?.let {
                                    Text(
                                        "Option: " + d.options.firstOrNull { o -> o.id == choiceFor(d) }?.let { o -> "${o.id} · ${o.label}" }.orEmpty(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedTextField(
                                    value = notes[d.id] ?: "",
                                    onValueChange = { v -> if (v.length <= 2000) notes[d.id] = v },
                                    label = { Text("Note on this decision (optional)") },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else if (sentMark != null) {
                                ReviewMarkBadge(sentMark, d)
                                sentMark.note?.takeIf { it.isNotBlank() }?.let { n ->
                                    Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else if (sent) {
                                Text("Not marked", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Divider()
                    }
                    if (editable) {
                        OutlinedTextField(
                            value = roundNote,
                            onValueChange = { v -> if (v.length <= 2000) roundNote = v },
                            label = { Text("Note on this round (optional)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (!round?.note.isNullOrBlank()) {
                        Text(
                            "Round note: ${round?.note}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (round == null && "review-cards" in capabilities) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("The options couldn't be loaded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { onRefreshReview(rv.id, rv.round) }) { Text("Try again") }
                        }
                    }
                    error?.let { e ->
                        Text(e, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (editable) {
                        if (!canSend) {
                            Text("Sending is unavailable on this host", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Button(
                                enabled = ready && !submitting && round != null,
                                onClick = {
                                    val entries = collectMarks()
                                    if (entries.isEmpty()) return@Button
                                    error = null
                                    submitting = true
                                    val note = roundNote.trim().takeIf { it.isNotEmpty() }?.take(2000)
                                    onReviewSubmit(card, entries, note) { err ->
                                        submitting = false
                                        if (err != null) error = err else onDismiss()
                                    }
                                },
                            ) { Text(if (submitting) "Submitting…" else "Submit") }
                        }
                    } else if (sent) {
                        Text("Sent", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if ("card-taps" !in capabilities) {
                        Text("Sending is unavailable on this host", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------- composed

@Composable
private fun CardComposedBody(
    card: RichCard,
    cardKey: String,
    fieldValues: Map<String, String>,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    doAction: (CardAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        card.sections.forEachIndexed { i, sec ->
            ComposedSectionView(
                sec = sec,
                sectionKey = "$cardKey-sec-$i",
                fieldValues = fieldValues,
                onChange = { id, v -> (fieldValues as? MutableMap<String, String>)?.set(id, v) },
                imgData = imgData,
                onLoadImage = onLoadImage,
                doAction = doAction,
            )
        }
    }
}

@Composable
private fun ComposedSectionView(
    sec: ComposedSection,
    sectionKey: String,
    fieldValues: Map<String, String>,
    onChange: (String, String) -> Unit,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    doAction: (CardAction) -> Unit,
) {
    var moreShown by remember(sectionKey) { mutableStateOf(false) }
    val hidden = sec.more && !moreShown
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (hidden) {
            TextButton(onClick = { moreShown = true }) { Text("Show more…") }
        } else {
            if (sec.layout == "row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (item in sec.items) {
                        Box(Modifier.weight(1f)) {
                            ComposedItemView(item, fieldValues, onChange, imgData, onLoadImage, doAction)
                        }
                    }
                }
            } else {
                for (item in sec.items) {
                    ComposedItemView(item, fieldValues, onChange, imgData, onLoadImage, doAction)
                }
            }
        }
    }
}

@Composable
private fun ComposedItemView(
    item: ComposedItem,
    fieldValues: Map<String, String>,
    onChange: (String, String) -> Unit,
    imgData: Map<String, String>,
    onLoadImage: (String) -> Unit,
    doAction: (CardAction) -> Unit,
) {
    when (item.kind) {
        "text" -> {
            val style = if (item.role == "caption") MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
            val color = if (item.role == "caption") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            Text(item.text ?: "", style = style, color = color)
        }
        "metric" -> {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(item.value ?: "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    item.change?.let {
                        val tone = when (item.tone) {
                            "bad" -> MaterialTheme.colorScheme.error
                            "good", "accent" -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text("  $it", style = MaterialTheme.typography.labelSmall, color = tone)
                    }
                }
                item.label?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        "badge" -> {
            val bg = when (item.tone) {
                "warning" -> MaterialTheme.colorScheme.errorContainer
                "good", "accent" -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            }
            Surface(color = bg, shape = MaterialTheme.shapes.small) {
                Text(item.text ?: item.label ?: "", modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
        "icon" -> {
            val glyph = when (item.symbol) {
                "paperclip" -> "📎"
                "paperplane.fill", "paperplane" -> "✈"
                "checkmark" -> "✓"
                "star", "star.fill" -> "★"
                "bell" -> "🔔"
                "calendar" -> "📅"
                "clock" -> "🕒"
                "trash" -> "🗑"
                "folder" -> "📁"
                "doc" -> "📄"
                else -> "•"
            }
            Text(glyph + (item.text?.let { " $it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
        }
        "image" -> {
            val url = item.url
            if (!url.isNullOrBlank()) CardImage(url, imgData, onLoadImage, Modifier.fillMaxWidth())
            item.label?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        "progress" -> {
            val p = (item.progress ?: 0.0).coerceIn(0.0, 1.0).toFloat()
            Column {
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                item.label?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        "divider" -> Divider(Modifier.padding(vertical = 2.dp))
        "field" -> {
            val id = item.id ?: ""
            val value = fieldValues[id] ?: ""
            Column {
                if (item.input == "toggle") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        item.label?.let { Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f)) }
                        Switch(checked = value.equals("true", ignoreCase = true), onCheckedChange = { if (id.isNotBlank()) onChange(id, it.toString()) })
                    }
                } else {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { if (id.isNotBlank()) onChange(id, it) },
                        label = item.label?.let { l -> { Text(l) } },
                        placeholder = item.placeholder?.let { p -> { Text(p) } },
                        singleLine = (item.lines ?: 1) <= 1,
                        maxLines = (item.lines ?: 1).coerceIn(1, 12),
                        keyboardOptions = if (item.input == "number") KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        "button" -> item.button?.let { btn ->
            CardActionButton(btn, compact = true) { doAction(btn) }
        }
    }
}

// ---------------------------------------------------------------------- format

private fun fmtNum(v: Double): String {
    return if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
}

private fun fmtDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format(Locale.US, "%d:%02d", m, s)
}
