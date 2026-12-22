package app.held.domain.smart

import app.held.data.db.NotificationEntity

data class AppBurstAlert(
    val packageName: String,
    val appName: String,
    val countInWindow: Int,
    val windowMinutes: Int,
    val unopenedCount: Int,
    val latestAt: Long,
)

/**
 * Detects sudden notification spam spikes (>= 5 alerts from one app inside 15 minutes
 * with mostly unopened notifications) so the user can apply a 1-tap cooldown or sweep.
 */
object BurstDetector {
    fun detect(
        recentNotifications: List<NotificationEntity>,
        now: Long,
        windowMinutes: Int = 15,
        minCount: Int = 5,
    ): List<AppBurstAlert> {
        val cutoff = now - windowMinutes * 60_000L
        return recentNotifications
            .asSequence()
            .filter { it.postedAt >= cutoff && !it.ongoing }
            .groupBy { it.packageName }
            .mapNotNull { (pkg, list) ->
                if (list.size < minCount) return@mapNotNull null
                val unopened = list.count { it.openedAt == null }
                if (unopened < minCount - 1) return@mapNotNull null
                AppBurstAlert(
                    packageName = pkg,
                    appName = list.first().appName,
                    countInWindow = list.size,
                    windowMinutes = windowMinutes,
                    unopenedCount = unopened,
                    latestAt = list.maxOf { it.postedAt },
                )
            }
            .sortedByDescending { it.countInWindow }
            .toList()
    }
}
