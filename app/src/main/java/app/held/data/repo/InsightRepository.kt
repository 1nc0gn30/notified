package app.held.data.repo

import app.held.data.db.ChannelAggregate
import app.held.data.db.DayCountRow
import app.held.data.db.HeldDatabase
import app.held.data.db.HourAppCount
import app.held.data.db.HourSignalRow
import app.held.data.db.PersonAggregate
import app.held.domain.model.DateRange
import app.held.domain.noise.AppNoiseInput
import app.held.domain.noise.AppRuleCandidate
import app.held.domain.noise.DeliveryShiftMetrics
import app.held.domain.noise.NoiseIntelligence
import app.held.domain.noise.NoiseScore
import app.held.domain.noise.NoiseScorer
import app.held.domain.noise.QuietHourIntruder
import app.held.domain.noise.SignalToNoiseSummary
import app.held.domain.time.TimeBuckets
import java.time.ZoneId

data class InsightBundle(
    val scores: List<NoiseScore>,
    val heatmap: List<IntArray>,
    val heatmapMax: Int,
    val tagTotals: List<Pair<String, Int>>,
    val appTotals: List<Triple<String, String, Int>>,
    val edges: List<Triple<String, String, Int>>,
    val channels: List<ChannelAggregate> = emptyList(),
    val people: List<PersonAggregate> = emptyList(),
    val hourlySignal: List<HourSignalRow> = emptyList(),
    val dailyTrend: List<DayCountRow> = emptyList(),
    val snr: SignalToNoiseSummary = SignalToNoiseSummary(0, 0, 0, 100, 0, 0, 12, 0, null),
    val deliveryMetrics: DeliveryShiftMetrics = DeliveryShiftMetrics(0, 0.0, 0.0, null, null),
    val suggestedRules: List<AppRuleCandidate> = emptyList(),
    val quietIntruders: List<QuietHourIntruder> = emptyList(),
)

class InsightRepository(private val db: HeldDatabase) {
    suspend fun load(range: DateRange, now: Long, zone: ZoneId): InsightBundle {
        val (start, end) = TimeBuckets.bounds(range, now, zone)
        val dao = db.notifications()
        val aggregates = dao.aggregates(start, end)
        val quiet = dao.quietCounts(start, end).associate { it.packageName to it.total }
        val promo = dao.promoCounts(start, end).associate { it.packageName to it.total }
        val tagRows = dao.tagCounts(start, end)
        val byAppTags = tagRows.groupBy { it.packageName }
        val label = range.windowLabel()
        val scores = aggregates.map { row ->
            val counts = byAppTags[row.packageName].orEmpty().associate { it.tagId to it.total }
            NoiseScorer.score(
                AppNoiseInput(
                    packageName = row.packageName,
                    appName = row.appName,
                    windowLabel = label,
                    notificationCount = row.total,
                    openedCount = row.opened,
                    dismissedWithoutOpenCount = row.dismissed,
                    promoCount = promo[row.packageName] ?: 0,
                    quietHoursCount = quiet[row.packageName] ?: 0,
                    ongoingCount = row.ongoing,
                    dominantTag = NoiseScorer.dominant(counts),
                ),
            )
        }.sortedByDescending { NoiseIntelligence.confidenceScore(it) * 100 + it.notificationCount }

        val heat = Array(7) { IntArray(24) }
        dao.heatmap(start, end).forEach { row ->
            val monday = (row.dow + 6) % 7
            if (monday in 0..6 && row.hour in 0..23) heat[monday][row.hour] = row.total
        }
        val max = heat.maxOf { it.max() }
        val edges = tagRows
            .sortedByDescending { it.total }
            .take(64)
            .map { Triple(it.packageName, it.tagId, it.total) }

        val channels = dao.channelAggregates(start, end)
        val people = dao.personAggregates(start, end)
        val hourly = dao.hourlySignalVsNoise(start, end)
        val trendStart = now - 14L * 24 * 60 * 60 * 1000
        val daily = dao.dailyTrend(trendStart, end)

        val deliveries = dao.deliveryBetween(start, end)
        val deliveryTexts = deliveries.map { n ->
            listOfNotNull(n.title, n.text, n.bigText).joinToString(" ")
        }
        val deliveryMetrics = NoiseIntelligence.analyzeDeliveries(deliveryTexts)

        val recent = dao.recentBetween(start, end)
        val samplesByPkg = recent
            .groupBy { it.packageName }
            .mapValues { (_, list) ->
                list.take(8).joinToString(" ") { n -> listOfNotNull(n.title, n.text).joinToString(" ") }
            }
        val existingKeywords = db.rules().all().map { it.pattern.lowercase() }.toSet() +
            db.smartRules().all().mapNotNull { it.keywordPattern?.lowercase() }.toSet()
        val suggestions = NoiseIntelligence.suggestRules(scores, samplesByPkg, existingKeywords)

        val heatmapList = heat.map { it.copyOf() }
        val snr = NoiseIntelligence.summarize(scores, heatmapList)
        val quietIntruders = aggregates.mapNotNull { agg ->
            val qCount = quiet[agg.packageName] ?: 0
            if (qCount >= 2) QuietHourIntruder(agg.packageName, agg.appName, qCount, agg.total) else null
        }.sortedByDescending { it.quietCount }.take(5)

        return InsightBundle(
            scores = scores,
            heatmap = heatmapList,
            heatmapMax = max,
            tagTotals = dao.tagTotals(start, end).map { it.tagId to it.total },
            appTotals = dao.appTotals(start, end).map { Triple(it.packageName, it.appName, it.total) },
            edges = edges,
            channels = channels,
            people = people,
            hourlySignal = hourly,
            dailyTrend = daily,
            snr = snr,
            deliveryMetrics = deliveryMetrics,
            suggestedRules = suggestions,
            quietIntruders = quietIntruders,
        )
    }

    suspend fun cellTopApps(range: DateRange, mondayDayIndex: Int, hour: Int, now: Long, zone: ZoneId): List<HourAppCount> {
        val (start, end) = TimeBuckets.bounds(range, now, zone)
        // SQLite %w: Sunday=0, Monday=1..Saturday=6; mondayDayIndex: Monday=0..Sunday=6
        val sqliteDow = (mondayDayIndex + 1) % 7
        return db.notifications().topAppsForCell(start, end, sqliteDow, hour)
    }
}
