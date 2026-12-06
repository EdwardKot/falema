package local.collage.workspace.projectdocument

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import local.collage.workspace.composition.CompositionSnapshot

@Serializable
data class ProjectDocumentFile(
    val version: Int = CURRENT_VERSION,
    val snapshot: CompositionSnapshot,
    val safRootTreeUri: String? = null,
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * Owns explicit, versioned project file reads and writes (.flmproject) on Dispatchers.IO.
 */
class ProjectDocumentStore(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun saveToUri(uri: Uri, snapshot: CompositionSnapshot, safRootTreeUri: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = json.encodeToString(
                    ProjectDocumentFile(
                        snapshot = snapshot,
                        safRootTreeUri = safRootTreeUri,
                    ),
                )
                appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: error("无法打开工程保存目标")
            }
        }

    suspend fun loadFromUri(uri: Uri): Result<ProjectDocumentFile> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = appContext.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: error("无法读取工程文件")
            val doc = json.decodeFromString<ProjectDocumentFile>(raw)
            require(doc.version <= ProjectDocumentFile.CURRENT_VERSION) {
                "工程版本过高（v${doc.version}），请升级应用后打开"
            }
            doc
        }
    }
}
