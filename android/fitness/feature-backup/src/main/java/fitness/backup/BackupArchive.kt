package fitness.backup

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Why a picked file cannot be restored. */
enum class Rejection { NOT_A_BACKUP, NEWER, DAMAGED, TOO_LARGE, UNREADABLE }

/**
 * Writes and reads the backup ZIP (D-057). Plain java.util.zip, so the tests run on the JVM; the SQLite checks
 * on what was read are [FitnessBackup]'s.
 */
internal object BackupArchive {
    /** A backup read into [dir], with nothing outside it touched. */
    class Staged(
        val dir: File,
        val manifest: BackupFormat.Manifest,
        val databases: Map<String, File>,
        val prefs: Map<String, Map<String, Any>>,
        val photos: List<File>,
    )

    sealed interface Read {
        class Ok(val staged: Staged) : Read
        data class Rejected(val reason: Rejection) : Read
    }

    /** The manifest and preferences first, then [files] (entry name to file), deflated. */
    fun write(out: OutputStream, manifest: String, prefs: String, files: List<Pair<String, File>>) {
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST))
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupFormat.PREFS))
            zip.write(prefs.toByteArray())
            zip.closeEntry()
            files.forEach { (name, file) ->
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Every entry name in a backup, reading each entry to its end so a torn or altered file fails its checksum
     * here. Throws [IOException] when the file does not read.
     */
    fun names(input: InputStream): List<String> {
        val names = mutableListOf<String>()
        ZipInputStream(input.buffered()).use { zip ->
            val sink = ByteArray(64 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                while (zip.read(sink) >= 0) Unit
                names += entry.name
            }
        }
        return names
    }

    /**
     * Reads a backup into [dir], emptied first. [databases] maps each database file name this app keeps to its
     * current schema version; a backup must hold every one of them, at that version or older. Only names the
     * format writes are kept, each under its cap. Throws [IOException] when the file itself cannot be read.
     */
    fun read(input: InputStream, dir: File, databases: Map<String, Int>, prefFiles: Set<String>): Read {
        dir.deleteRecursively()
        val photoDir = File(dir, "photos").apply { mkdirs() }
        var manifestText: String? = null
        var prefsText: String? = null
        val dbFiles = mutableMapOf<String, File>()
        val photos = mutableListOf<File>()
        val seen = mutableSetOf<String>()
        var total = 0L
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val kind = BackupFormat.entryFor(entry.name, databases.keys) ?: continue
                    if (!seen.add(entry.name)) return Read.Rejected(Rejection.DAMAGED)
                    val (target, cap) = when (kind) {
                        BackupFormat.Entry.Manifest -> File(dir, BackupFormat.MANIFEST) to BackupFormat.MAX_SMALL_BYTES
                        BackupFormat.Entry.Prefs -> File(dir, BackupFormat.PREFS) to BackupFormat.MAX_SMALL_BYTES
                        is BackupFormat.Entry.Database -> File(dir, kind.fileName) to BackupFormat.MAX_DATABASE_BYTES
                        is BackupFormat.Entry.Photo -> {
                            if (photos.size >= BackupFormat.MAX_PHOTOS) return Read.Rejected(Rejection.TOO_LARGE)
                            File(photoDir, kind.fileName) to BackupFormat.MAX_PHOTO_BYTES
                        }
                    }
                    val written = copyCapped(zip, target, minOf(cap, BackupFormat.MAX_TOTAL_BYTES - total))
                        ?: return Read.Rejected(Rejection.TOO_LARGE)
                    total += written
                    when (kind) {
                        BackupFormat.Entry.Manifest -> manifestText = target.readText()
                        BackupFormat.Entry.Prefs -> prefsText = target.readText()
                        is BackupFormat.Entry.Database -> dbFiles[kind.fileName] = target
                        is BackupFormat.Entry.Photo -> photos += target
                    }
                }
            }
        } catch (e: ZipException) {
            return Read.Rejected(Rejection.DAMAGED)
        } catch (e: EOFException) {
            // Cut short: a deflated entry that ends early.
            return Read.Rejected(Rejection.DAMAGED)
        } catch (e: IllegalArgumentException) {
            // An entry name that is not valid UTF-8.
            return Read.Rejected(Rejection.DAMAGED)
        }
        val manifest = manifestText?.let(BackupFormat::decodeManifest) ?: return Read.Rejected(Rejection.NOT_A_BACKUP)
        if (manifest.format > BackupFormat.FORMAT) return Read.Rejected(Rejection.NEWER)
        for ((name, current) in databases) {
            val saved = manifest.databases[name] ?: return Read.Rejected(Rejection.DAMAGED)
            if (saved > current) return Read.Rejected(Rejection.NEWER)
            if (name !in dbFiles) return Read.Rejected(Rejection.DAMAGED)
        }
        val prefs = prefsText?.let { BackupFormat.decodePrefs(it, prefFiles) ?: return Read.Rejected(Rejection.DAMAGED) }.orEmpty()
        return Read.Ok(Staged(dir, manifest, dbFiles, prefs, photos))
    }

    /** Copies the current entry to [target]; null, with [target] deleted, once it passes [cap] bytes. */
    private fun copyCapped(input: InputStream, target: File, cap: Long): Long? {
        var count = 0L
        val buffer = ByteArray(64 * 1024)
        target.outputStream().use { out ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                if (count > cap) {
                    out.close()
                    target.delete()
                    return null
                }
                out.write(buffer, 0, n)
            }
        }
        return count
    }
}
