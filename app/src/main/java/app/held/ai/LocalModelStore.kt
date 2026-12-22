package app.held.ai

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

data class LocalAiModel(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val family: String,
    val prefersTensorNpu: Boolean,
) {
    val sizeLabel: String
        get() {
            val mb = sizeBytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                "${"%.2f".format(mb / 1024.0)} GB"
            } else {
                "${"%.0f".format(mb)} MB"
            }
        }
}

object LocalModelStore {
    private val supportedExtensions = setOf("litertlm", "task")

    fun modelsDir(context: Context): File {
        val base = context.getExternalFilesDir("models") ?: File(context.filesDir, "models")
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun scan(context: Context): List<LocalAiModel> {
        val dirs = listOfNotNull(
            context.getExternalFilesDir("models"),
            File(context.filesDir, "models"),
        ).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

        val found = linkedMapOf<String, LocalAiModel>()
        dirs.forEach { dir ->
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.listFiles().orEmpty()
                .filter { it.isFile && it.length() > 0L && isSupportedModelFile(it.name) }
                .forEach { file ->
                    val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                    found.putIfAbsent(canonical, describeFile(file))
                }
        }
        return found.values.sortedWith(
            compareByDescending<LocalAiModel> { it.family.startsWith("Gemma 4") }
                .thenByDescending { it.sizeBytes },
        )
    }

    fun describeFile(file: File): LocalAiModel = LocalAiModel(
        name = file.name,
        path = file.absolutePath,
        sizeBytes = file.length(),
        family = detectFamily(file.name),
        prefersTensorNpu = prefersTensorNpu(file.name),
    )

    fun isSupportedModelFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in supportedExtensions
    }

    fun detectFamily(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.contains("gemma-4") || lower.contains("gemma_4") || lower.contains("gemma4") -> {
                if (lower.contains("tensor") || lower.contains("tpu") || lower.contains("npu")) "Gemma 4 · Tensor NPU"
                else "Gemma 4"
            }
            lower.contains("functiongemma") || lower.contains("tiny_garden") -> "FunctionGemma 270M"
            lower.contains("gemma-3n") || lower.contains("gemma3n") -> "Gemma 3n"
            lower.contains("gemma-3") || lower.contains("gemma3") -> "Gemma 3"
            lower.contains("gemma") -> "Gemma"
            lower.contains("qwen") -> "Qwen Local"
            else -> "LiteRT-LM"
        }
    }

    fun prefersTensorNpu(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.contains("tensor") || lower.contains("tpu") || lower.contains("npu")
    }

    fun importFromUri(
        context: Context,
        uri: Uri,
        onProgress: (Float) -> Unit = {},
    ): LocalAiModel {
        val rawName = resolveDisplayName(context, uri) ?: "gemma-local.litertlm"
        val cleanName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        require(isSupportedModelFile(cleanName)) {
            "Select a .litertlm or .task Gemma model file (got $cleanName)."
        }
        val expectedSize = resolveSizeBytes(context, uri)
        val dir = modelsDir(context)
        val availBytes = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (expectedSize > 0L && expectedSize + 64L * 1024L * 1024L > availBytes) {
            val needMb = (expectedSize / (1024L * 1024L))
            val freeMb = (availBytes / (1024L * 1024L))
            throw IllegalStateException("Not enough free storage (${freeMb} MB free, need ~${needMb + 64} MB).")
        }

        val target = File(dir, cleanName)
        val temp = File(dir, "$cleanName.importing")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var copied = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        output.write(buffer, 0, n)
                        copied += n
                        if (expectedSize > 0L) {
                            onProgress((copied.toFloat() / expectedSize.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            } ?: error("Could not read selected model file.")
            if (target.exists()) target.delete()
            check(temp.renameTo(target)) { "Failed to finalize imported model file." }
            onProgress(1f)
            return describeFile(target)
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun deleteModel(context: Context, path: String): Boolean {
        val allowedRoots = listOfNotNull(
            context.getExternalFilesDir("models"),
            File(context.filesDir, "models"),
        ).mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
        val confined = allowedRoots.any { root -> target.path.startsWith(root.path + File.separator) }
        if (!confined || !target.isFile) return false
        return target.delete()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun resolveSizeBytes(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        }
    }.getOrNull() ?: -1L
}
