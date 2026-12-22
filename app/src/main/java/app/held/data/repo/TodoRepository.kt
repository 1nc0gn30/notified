package app.held.data.repo

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.held.data.db.HeldDatabase
import app.held.data.db.TodoEntity
import app.held.domain.model.TodoCandidate
import app.held.domain.model.TodoStatus
import app.held.service.SnoozeWorker
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.TimeUnit

class TodoRepository(
    private val db: HeldDatabase,
    private val context: Context,
) {
    private val dao get() = db.todos()

    fun observe(): Flow<List<TodoEntity>> = dao.observe()
    fun observeWithSource(): Flow<List<app.held.data.db.TodoWithSource>> = dao.observeWithSource()
    fun observeAttention(): Flow<List<TodoEntity>> = dao.observeAttention()
    fun observeAttentionWithSource(): Flow<List<app.held.data.db.TodoWithSource>> = dao.observeAttentionWithSource()
    fun observeAttentionCount(): Flow<Int> = dao.observeAttentionCount()

    suspend fun upsertFromDetection(notificationId: Long, candidate: TodoCandidate, postedAt: Long) {
        val existing = dao.byNotification(notificationId)
        if (existing == null) {
            dao.insert(
                TodoEntity(
                    notificationId = notificationId,
                    kind = candidate.kind.name,
                    title = candidate.title,
                    detail = candidate.detail,
                    createdAt = postedAt,
                    expiresAt = candidate.expiresAt,
                    status = TodoStatus.OPEN.name,
                    pinned = false,
                    snoozeUntil = null,
                    revivedAt = null,
                ),
            )
            return
        }
        if (existing.status == TodoStatus.OPEN.name) {
            dao.update(
                existing.copy(
                    kind = candidate.kind.name,
                    title = candidate.title,
                    detail = candidate.detail,
                    expiresAt = candidate.expiresAt,
                ),
            )
        }
    }

    suspend fun addManual(notificationId: Long?, title: String, detail: String, now: Long): Long {
        if (notificationId != null) {
            val existing = dao.byNotification(notificationId)
            if (existing != null) {
                if (existing.status != TodoStatus.OPEN.name) {
                    dao.update(existing.copy(status = TodoStatus.OPEN.name, snoozeUntil = null, title = title, detail = detail))
                }
                return existing.id
            }
        }
        return dao.insert(
            TodoEntity(
                notificationId = notificationId,
                kind = "ACTION",
                title = title,
                detail = detail,
                createdAt = now,
                expiresAt = null,
                status = TodoStatus.OPEN.name,
                pinned = false,
                snoozeUntil = null,
                revivedAt = null,
            ),
        )
    }

    suspend fun markDone(id: Long) {
        val existing = dao.get(id) ?: return
        val _cancelled = runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(id)) }
        dao.update(existing.copy(status = TodoStatus.DONE.name, pinned = false, snoozeUntil = null))
    }

    suspend fun reopen(id: Long) {
        dao.reopen(id)
    }

    suspend fun expireOldOtps(now: Long): Int = dao.expireOldOtps(now)

    suspend fun clearDone(): Int = dao.deleteDone()

    suspend fun setPinned(id: Long, pinned: Boolean) {
        val existing = dao.get(id) ?: return
        val status = if (pinned && existing.status == TodoStatus.DONE.name) TodoStatus.OPEN.name else existing.status
        dao.update(existing.copy(pinned = pinned, status = status))
    }

    suspend fun snooze(id: Long, until: Long) {
        val existing = dao.get(id) ?: return
        dao.update(existing.copy(status = TodoStatus.SNOOZED.name, snoozeUntil = until, revivedAt = null))
        val delay = (until - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<SnoozeWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(SnoozeWorker.KEY_ID to id))
            .build()
        val _queued = runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(workName(id), ExistingWorkPolicy.REPLACE, request)
        }
    }

    suspend fun reviveIfDue(id: Long, now: Long): Boolean {
        val existing = dao.get(id) ?: return false
        if (existing.status != TodoStatus.SNOOZED.name) return false
        val until = existing.snoozeUntil ?: return false
        if (until > now) return false
        dao.update(existing.copy(status = TodoStatus.OPEN.name, snoozeUntil = null, revivedAt = now))
        return true
    }

    suspend fun reviveDue(now: Long): Int {
        val due = dao.dueSnoozes(now)
        due.forEach { reviveIfDue(it.id, now) }
        return due.size
    }

    suspend fun revivedSince(since: Long): List<TodoEntity> = dao.revivedSince(since)

    suspend fun countCreatedBetween(start: Long, end: Long) = dao.countCreatedBetween(start, end)

    suspend fun totalCount(): Int = dao.totalCount()

    private fun workName(id: Long) = "held-snooze-$id"
}
