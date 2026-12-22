package app.held.data.repo

import app.held.data.db.AppDefaultTagEntity
import app.held.data.db.HeldDatabase
import app.held.data.db.NotificationTagEntity
import app.held.data.db.TagEntity
import app.held.data.db.TagRuleEntity
import app.held.domain.model.AppliedTag
import app.held.domain.model.RuleField
import app.held.domain.model.TagIds
import app.held.domain.model.TagRule
import app.held.domain.tagging.BuiltinCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.abs

class TagRepository(private val db: HeldDatabase) {
    private val gate = Mutex()

    fun observeTags(): Flow<List<TagEntity>> = db.tags().observe()
    fun observeRules(): Flow<List<TagRuleEntity>> = db.rules().observe()
    fun observeDefaults(): Flow<List<AppDefaultTagEntity>> = db.appDefaults().observe()

    suspend fun ensureSeeded() = gate.withLock {
        if (db.tags().count() == 0) {
            db.tags().insertTags(
                TagIds.builtin.map { TagEntity(it.id, it.label, it.color, builtin = true) },
            )
        }
        val have = db.rules().builtinIds().toSet()
        val missing = BuiltinCatalog.rules()
            .filter { it.id !in have }
            .map { it.toEntity() }
        if (missing.isNotEmpty()) db.rules().insertAll(missing)
    }

    suspend fun rules(): List<TagRule> {
        ensureSeeded()
        return db.rules().all().map { it.toDomain() }
    }

    suspend fun defaultsFor(packageName: String): List<String> = db.appDefaults().forPackage(packageName)

    suspend fun tagsFor(ids: List<Long>): Map<Long, List<NotificationTagEntity>> {
        if (ids.isEmpty()) return emptyMap()
        return db.notificationTags().forNotifications(ids).groupBy { it.notificationId }
    }

    suspend fun replaceAutoTags(notificationId: Long, applied: List<AppliedTag>) {
        db.notificationTags().deleteAuto(notificationId)
        val rows = applied.map {
            NotificationTagEntity(
                notificationId = notificationId,
                tagId = it.tagId,
                source = if (it.source.name == "USER_RULE") "USER" else "AUTO",
            )
        }
        if (rows.isNotEmpty()) db.notificationTags().insertAll(rows)
    }

    suspend fun setUserTag(notificationId: Long, tagId: String, enabled: Boolean) {
        db.notificationTags().deleteOne(notificationId, tagId)
        db.notificationTags().insert(
            NotificationTagEntity(
                notificationId = notificationId,
                tagId = tagId,
                source = if (enabled) "USER" else "BLOCK",
            ),
        )
    }

    suspend fun setAppDefaults(packageName: String, tagIds: List<String>) {
        db.appDefaults().clear(packageName)
        if (tagIds.isNotEmpty()) {
            db.appDefaults().insertAll(tagIds.map { AppDefaultTagEntity(packageName, it) })
        }
    }

    suspend fun addTag(label: String): String = gate.withLock {
        val clean = label.trim()
        require(clean.isNotEmpty())
        val base = slug(clean)
        var id = base
        var n = 2
        while (db.tags().get(id) != null) {
            id = "$base-$n"
            n += 1
        }
        val color = PALETTE[abs(id.hashCode()) % PALETTE.size]
        db.tags().insertTag(TagEntity(id, clean, color, builtin = false))
        id
    }

    suspend fun rename(id: String, label: String) {
        val clean = label.trim()
        if (clean.isNotEmpty()) db.tags().rename(id, clean)
    }

    suspend fun deleteCustomTag(id: String) {
        db.rules().deleteForTag(id)
        db.appDefaults().deleteTag(id)
        db.tags().deleteCustom(id)
    }

    suspend fun addKeywordRule(tagId: String, pattern: String) = addRule(tagId, RuleField.KEYWORD.name, pattern)

    suspend fun addRule(tagId: String, fieldName: String, pattern: String) {
        val clean = pattern.trim()
        if (clean.isEmpty()) return
        val field = runCatching { RuleField.valueOf(fieldName) }.getOrDefault(RuleField.KEYWORD)
        db.rules().insert(
            TagRuleEntity(
                id = "user:${UUID.randomUUID()}",
                tagId = tagId,
                field = field.name,
                pattern = clean,
                priority = if (field == RuleField.KEYWORD) 100 else 70,
                builtin = false,
                enabled = true,
            ),
        )
    }

    suspend fun setRuleEnabled(id: String, enabled: Boolean) = db.rules().setEnabled(id, enabled)

    suspend fun deleteCustomRule(id: String) = db.rules().deleteCustom(id)

    private fun slug(label: String): String {
        val base = label.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return base.ifBlank { "tag" }
    }

    private fun TagRule.toEntity() = TagRuleEntity(
        id = id,
        tagId = tagId,
        field = field.name,
        pattern = pattern,
        priority = priority,
        builtin = builtin,
        enabled = enabled,
    )

    private fun TagRuleEntity.toDomain() = TagRule(
        id = id,
        tagId = tagId,
        field = RuleField.valueOf(field),
        pattern = pattern,
        priority = priority,
        builtin = builtin,
        enabled = enabled,
    )

    private companion object {
        val PALETTE = longArrayOf(
            0xFFE7A0BF,
            0xFF9BB7E0,
            0xFFD4A574,
            0xFF8FBFB2,
            0xFFC7B4E2,
            0xFFE0C36A,
        )
    }
}
