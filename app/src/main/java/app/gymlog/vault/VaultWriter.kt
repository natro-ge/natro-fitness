package app.gymlog.vault

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.gymlog.data.AppPrefs
import app.gymlog.data.Catalog
import app.gymlog.data.Db
import app.gymlog.data.Exercise
import app.gymlog.data.ImageStore
import app.gymlog.data.Session
import java.util.concurrent.Executors

/**
 * Mirrors the database into the Obsidian vault folder the user picked (Storage Access Framework).
 * Runs on a single background thread; called after every logged set so nothing is lost on a crash.
 */
class VaultWriter(
    private val context: Context,
    private val db: Db,
    private val catalog: Catalog,
    private val prefs: AppPrefs,
    private val images: ImageStore,
) {
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile var lastError: String? = null; private set
    @Volatile var lastWriteAt: Long = 0; private set

    fun isConfigured(): Boolean = prefs.vaultUri != null

    fun folderName(): String? = root()?.name

    fun writeAsync(sessionId: Long, final: Boolean) = bg { writeSession(sessionId, final) }

    /** Regenerates the whole vault from the database (after choosing a folder). */
    fun writeAllAsync() = bg {
        val root = root() ?: return@bg
        val sessions = db.allSessions().filter { db.setsForSession(it.id).isNotEmpty() }
        sessions.forEach { writeSessionNote(root, it) }
        db.allSets().map { it.exerciseId }.distinct().forEach { id -> catalog.byId(id)?.let { writeExerciseNote(root, it) } }
        writeData(root)
        writeStatic(root, force = true)
    }

    /** Removes a deleted session's note (the CSVs are rewritten by the following writeAllAsync). */
    fun deleteSessionNoteAsync(s: Session) = bg {
        val root = root() ?: return@bg
        val name = s.vaultFile ?: return@bg
        root.findFile("Sessions")?.findFile(Markdown.year(s.startedAt))?.findFile(name)?.delete()
    }

    /** Reads a text file from the vault, e.g. "Data/sets.csv". Null if the vault or file is missing. */
    fun readText(vararg path: String): String? {
        var f: DocumentFile = rootReadable() ?: return null
        for (p in path) f = f.findFile(p) ?: return null
        return context.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun rootReadable(): DocumentFile? {
        val uri = prefs.vaultUri ?: return null
        return DocumentFile.fromTreeUri(context, Uri.parse(uri))?.takeIf { it.canRead() }
    }

    private fun bg(block: () -> Unit) {
        executor.execute {
            try {
                block()
                lastError = null
                lastWriteAt = System.currentTimeMillis()
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
    }

    private fun root(): DocumentFile? {
        val uri = prefs.vaultUri ?: return null
        return DocumentFile.fromTreeUri(context, Uri.parse(uri))?.takeIf { it.canWrite() }
    }

    private fun writeSession(sessionId: Long, final: Boolean) {
        val root = root() ?: return
        val s = db.session(sessionId) ?: return
        writeSessionNote(root, s)
        db.setsForSession(sessionId).map { it.exerciseId }.distinct().forEach { id ->
            catalog.byId(id)?.let { writeExerciseNote(root, it) }
        }
        writeData(root)
        writeStatic(root, force = final)
    }

    private fun writeSessionNote(root: DocumentFile, s0: Session) {
        var s = s0
        val yearDir = dir(dir(root, "Sessions"), Markdown.year(s.startedAt))
        if (s.vaultFile == null) {
            val base = Markdown.sessionBaseName(s)
            var name = "$base.md"
            var n = 2
            while (yearDir.findFile(name) != null) name = "$base (${n++}).md"
            db.setVaultFile(s.id, name)
            s = s.copy(vaultFile = name)
        }
        val sets = db.setsForSession(s.id)
        val history = sets.map { it.exerciseId }.distinct().associateWith { db.strengthSets(it) }
        val lastTime = sets.map { it.exerciseId }.distinct().associateWith { db.lastTimeSets(it, s.id) }
        writeText(yearDir, s.vaultFile!!, Markdown.sessionNote(s, sets, history, lastTime, catalog))
    }

    private fun writeExerciseNote(root: DocumentFile, ex: Exercise) {
        val exDir = dir(root, "Exercises")
        var imageName: String? = null
        if (images.hasFile(ex)) {
            val attDir = dir(dir(root, "_attachments"), "exercises")
            imageName = "${ex.id}.jpg"
            if (attDir.findFile(imageName) == null) {
                val f = attDir.createFile("application/octet-stream", imageName) ?: error("Cannot create $imageName")
                context.contentResolver.openOutputStream(f.uri, "wt")?.use { out ->
                    images.file(ex).inputStream().use { it.copyTo(out) }
                }
            }
        }
        val sets = db.setsForExercise(ex.id)
        val sessions = sets.map { it.sessionId }.distinct().mapNotNull { db.session(it) }
        writeText(exDir, Markdown.exerciseFileName(ex) + ".md", Markdown.exerciseNote(ex, sets, sessions, imageName, db.baselines()[ex.id]))
    }

    private fun writeData(root: DocumentFile) {
        val dataDir = dir(root, "Data")
        val sessions = db.allSessions()
        val sets = db.allSets()
        writeText(dataDir, "sets.csv", Markdown.setsCsv(sets, sessions.associateBy { it.id }, catalog, db.baselines()))
        writeText(dataDir, "sessions.csv", Markdown.sessionsCsv(sessions, sets.groupBy { it.sessionId }))
    }

    private fun writeStatic(root: DocumentFile, force: Boolean) {
        if (force || root.findFile("CLAUDE.md") == null) writeText(root, "CLAUDE.md", Markdown.claudeMd())
        if (root.findFile("Dashboard.md") == null) writeText(root, "Dashboard.md", Markdown.dashboardMd())
    }

    // ------------------------------------------------------------------ SAF helpers

    private fun dir(parent: DocumentFile, name: String): DocumentFile =
        parent.findFile(name)?.takeIf { it.isDirectory }
            ?: parent.createDirectory(name)
            ?: error("Cannot create folder $name")

    private fun writeText(parent: DocumentFile, name: String, text: String) {
        // octet-stream so the provider keeps our .md/.csv extension instead of appending .txt
        val f = parent.findFile(name) ?: parent.createFile("application/octet-stream", name) ?: error("Cannot create $name")
        val out = context.contentResolver.openOutputStream(f.uri, "wt") ?: error("Cannot open $name")
        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }
}
