package app.held.ui.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.held.data.capture.ActiveIntentCache
import app.held.data.db.NotificationEntity
import app.held.data.db.SmartRuleEntity
import app.held.domain.extract.ContentExtract
import app.held.domain.search.FtsQuery
import app.held.domain.search.ParsedVaultQuery
import app.held.domain.search.VaultQueryEngine
import app.held.graph.AppGraph
import app.held.ui.components.ActionPill
import app.held.ui.components.AppAvatar
import app.held.ui.components.EmptyNote
import app.held.ui.components.HeldCard
import app.held.ui.components.HeldIcons
import app.held.ui.components.SectionLabel
import app.held.ui.format.formatStamp
import app.held.ui.theme.HeldPalette
import app.held.ui.theme.readableTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val graph: AppGraph) : ViewModel() {
    private val raw = MutableStateFlow("")
    val query = raw.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val parsedQuery = raw
        .map { VaultQueryEngine.parse(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ParsedVaultQuery(""))

    val results = raw.debounce(140).flatMapLatest { text ->
        if (text.isBlank()) {
            flowOf(emptyList())
        } else {
            val parsed = VaultQueryEngine.parse(text)
            if (!parsed.hasStructuredFilters()) {
                val match = FtsQuery.toMatch(text)
                if (match != null) {
                    graph.notifications.search(match).map { ftsRows ->
                        if (ftsRows.isNotEmpty()) {
                            ftsRows
                        } else {
                            val pool = withContext(Dispatchers.IO) { graph.db.notifications().recentForPreview(500) }
                            VaultQueryEngine.filter(parsed, pool, emptyMap(), emptySet())
                        }
                    }
                } else {
                    flow {
                        val pool = graph.db.notifications().recentForPreview(500)
                        emit(VaultQueryEngine.filter(parsed, pool, emptyMap(), emptySet()))
                    }.flowOn(Dispatchers.IO)
                }
            } else {
                flow {
                    val recent = graph.db.notifications().recentForPreview(600)
                    val ftsPool = parsed.freeTerms
                        .takeIf { it.isNotEmpty() }
                        ?.joinToString(" ")
                        ?.let { FtsQuery.toMatch(it) }
                        ?.let { runCatching { graph.notifications.search(it).first() }.getOrDefault(emptyList()) }
                        .orEmpty()
                    val combined = (ftsPool + recent)
                        .distinctBy { it.id }
                        .sortedByDescending { it.postedAt }
                    val tagsMap = mutableMapOf<Long, MutableSet<String>>()
                    combined.map { it.id }.chunked(400).forEach { chunk ->
                        graph.db.notificationTags().forNotifications(chunk)
                            .filter { it.source != "BLOCK" }
                            .forEach { row ->
                                tagsMap.getOrPut(row.notificationId) { mutableSetOf() }.add(row.tagId)
                            }
                    }
                    val vips = graph.db.vips().all().map { it.id.lowercase() }.toSet()
                    emit(VaultQueryEngine.filter(parsed, combined, tagsMap, vips))
                }.flowOn(Dispatchers.IO)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setQuery(value: String) {
        raw.value = value
    }

    fun open(context: Context, row: NotificationEntity) {
        viewModelScope.launch {
            ActiveIntentCache.open(context, row.sbnKey, row.packageName)
            graph.notifications.markOpened(row.id, System.currentTimeMillis())
        }
    }

    fun saveQueryAsRule(action: String, onSaved: (String) -> Unit) {
        val parsed = VaultQueryEngine.parse(raw.value)
        if (parsed.raw.isBlank()) return
        val normalizedAction = when (action) {
            "PROMOTE_TODO", "AUTO_TODO" -> "AUTO_TODO"
            "PIN_VIP", "PIN_TODO" -> "PIN_TODO"
            else -> "AUTO_DISMISS_SHADE"
        }
        val labelPrefix = when (normalizedAction) {
            "AUTO_TODO" -> "To-do"
            "PIN_TODO" -> "Pin"
            else -> "Sweep"
        }
        val keyword = (listOfNotNull(parsed.fromFilter) + parsed.freeTerms)
            .joinToString(" ")
            .ifBlank { null }
        val ruleName = "$labelPrefix: ${parsed.raw.trim().take(34)}"
        viewModelScope.launch(Dispatchers.IO) {
            graph.db.smartRules().upsert(
                SmartRuleEntity(
                    id = "rule_${UUID.randomUUID().toString().take(8)}",
                    name = ruleName,
                    enabled = true,
                    packagePattern = parsed.appFilter,
                    channelPattern = null,
                    keywordPattern = keyword,
                    regexMode = false,
                    tagId = parsed.tagFilter,
                    action = normalizedAction,
                    quietHoursOnly = false,
                    drivingOnly = false,
                    cooldownMinutes = 0,
                    hitCount = 0,
                    lastHitAt = null,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            withContext(Dispatchers.Main) { onSaved(ruleName) }
        }
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { SearchViewModel(graph) }
        }
    }
}

private enum class SearchFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    CODES("Codes"),
    OFFERS("\$ Offers"),
    LINKS("Links"),
}

@Composable
fun SearchScreen(
    query: String,
    parsed: ParsedVaultQuery,
    rows: List<NotificationEntity>,
    onQuery: (String) -> Unit,
    onOpen: (Context, NotificationEntity) -> Unit,
    onSaveAsRule: (String, (String) -> Unit) -> Unit,
    onOpenAi: () -> Unit = {},
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf(SearchFilter.ALL) }

    val filtered = remember(rows, filter) {
        when (filter) {
            SearchFilter.ALL -> rows
            SearchFilter.UNREAD -> rows.filter { it.openedAt == null }
            SearchFilter.CODES -> rows.filter { ContentExtract.extract("${it.title.orEmpty()}\n${it.bigText ?: it.text.orEmpty()}").codes.isNotEmpty() }
            SearchFilter.OFFERS -> rows.filter { ContentExtract.extract("${it.title.orEmpty()}\n${it.bigText ?: it.text.orEmpty()}").amounts.isNotEmpty() }
            SearchFilter.LINKS -> rows.filter { ContentExtract.extract("${it.title.orEmpty()}\n${it.bigText ?: it.text.orEmpty()}").links.isNotEmpty() }
        }
    }
    val highlightTerms = remember(parsed) {
        (parsed.freeTerms + listOfNotNull(parsed.fromFilter, parsed.appFilter))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
    }
    val parsedChips = remember(parsed) { parsed.chips() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    "Search alerts, codes, people, or filters…",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
        )

        if (parsedChips.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Parsed:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                parsedChips.forEach { chip ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = HeldPalette.Amber.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, HeldPalette.Amber.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            chip,
                            style = MaterialTheme.typography.labelSmall,
                            color = readableTone(HeldPalette.Amber),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        if (query.isNotBlank()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActionPill(
                    label = "Save as auto-sweep rule",
                    icon = HeldIcons.BoltRules,
                    emphasized = true,
                    tone = HeldPalette.Coral,
                ) {
                    onSaveAsRule("AUTO_DISMISS_SHADE") { name ->
                        Toast.makeText(context, "Saved rule \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                ActionPill(
                    label = "Save as to-do rule",
                    icon = HeldIcons.BoltRules,
                    tone = HeldPalette.Sage,
                ) {
                    onSaveAsRule("AUTO_TODO") { name ->
                        Toast.makeText(context, "Saved rule \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                if (rows.isNotEmpty()) {
                    SearchFilter.entries.forEach { f ->
                        ActionPill(
                            label = f.label,
                            emphasized = filter == f,
                            tone = if (f == SearchFilter.CODES) HeldPalette.Coral else HeldPalette.Sage,
                            onClick = { filter = f },
                        )
                    }
                }
            }
        }

        if (query.isBlank()) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { SectionLabel("Quick Lenses", "1-tap filter") }
                item {
                    val quickLenses = listOf(
                        Triple("Security Codes", "has:code", HeldPalette.Coral),
                        Triple("Unread Alerts", "is:unread", HeldPalette.Amber),
                        Triple("Delivery Offers", "has:offer", HeldPalette.Sage),
                        Triple("VIP People", "is:vip", HeldPalette.GoldVip),
                        Triple("Promo Noise", "tag:promos", HeldPalette.Lavender),
                        Triple("Live in Shade", "is:live", HeldPalette.Sky),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        quickLenses.chunked(2).forEach { pair ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { (title, expr, tone) ->
                                    HeldCard(
                                        onClick = { onQuery(expr) },
                                        borderColor = tone.copy(alpha = 0.4f),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(expr, style = MaterialTheme.typography.labelSmall, color = readableTone(tone))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { SectionLabel("Smart Queries", "Save any query as a Rule") }
                item {
                    HeldCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Combine plain English with operators locally — zero cloud search.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val examples = listOf(
                                "app:doordash min:\$8" to "DoorDash offers $8 or more",
                                "min:\$2/mi" to "High-efficiency delivery offers",
                                "from:sam is:unread" to "Unread messages from Sam",
                                "is:unread promos" to "Unopened promotional alerts",
                            )
                            examples.forEach { (expr, desc) ->
                                Surface(
                                    onClick = { onQuery(expr) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            expr,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = readableTone(HeldPalette.Amber),
                                            modifier = Modifier.weight(0.48f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(0.52f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                ActionPill(
                                    label = "Ask Notified AI instead",
                                    icon = HeldIcons.AiSpark,
                                    emphasized = true,
                                    tone = HeldPalette.Amber,
                                    onClick = onOpenAi,
                                )
                            }
                        }
                    }
                }
            }
        } else if (filtered.isEmpty()) {
            EmptyNote("No matches for \"$query\"", "Try widening the filter pill or removing an operator.")
        } else {
            Text(
                "${filtered.size} ${if (filtered.size == 1) "match" else "matches"}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { row ->
                    val body = row.bigText ?: row.text ?: "Android hid this content"
                    val bits = ContentExtract.extract("${row.title.orEmpty()}\n$body")
                    HeldCard(onClick = { onOpen(context, row) }) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppAvatar(row.packageName, row.appName, size = 28.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(row.appName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text(formatStamp(row.postedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                }
                                bits.codes.firstOrNull()?.let { code ->
                                    ActionPill(label = "Copy $code", icon = HeldIcons.CopyDoc, emphasized = true, tone = HeldPalette.Coral) {
                                        val cb = context.getSystemService(ClipboardManager::class.java)
                                        cb?.setPrimaryClip(ClipData.newPlainText("code", code))
                                        Toast.makeText(context, "Copied $code", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                bits.formattedOfferSummary()?.let { offer ->
                                    if (bits.codes.isEmpty()) {
                                        Text(offer, style = MaterialTheme.typography.labelSmall, color = readableTone(HeldPalette.Sage))
                                    }
                                }
                            }
                            val highlightColor = readableTone(HeldPalette.Amber)
                            Text(
                                highlightMatches(row.title ?: row.personName ?: "Notification", highlightTerms, highlightColor),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                highlightMatches(body, highlightTerms, highlightColor),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun highlightMatches(source: String, terms: List<String>, highlightColor: androidx.compose.ui.graphics.Color): AnnotatedString {
    if (terms.isEmpty()) return AnnotatedString(source)
    val lower = source.lowercase()
    return buildAnnotatedString {
        append(source)
        terms.forEach { term ->
            val needle = term.lowercase()
            var start = lower.indexOf(needle, 0)
            while (start >= 0) {
                addStyle(
                    SpanStyle(
                        color = highlightColor,
                        fontWeight = FontWeight.Bold,
                    ),
                    start = start,
                    end = (start + needle.length).coerceAtMost(source.length),
                )
                start = lower.indexOf(needle, start + needle.length)
            }
        }
    }
}
