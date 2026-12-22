package fitness.backup

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The backup file's format and its reader, on the plain JVM: what a file from anywhere can and cannot do. */
class BackupArchiveTest {
    private val root: File = Files.createTempDirectory("backup-test").toFile()
    private val stage = File(root, "stage")
    private val dbs = mapOf("fitness_food.db" to 2, "fitness_gym.db" to 4)
    private val prefFiles = setOf("fitness_insights", "fitness_ai")

    @After
    fun clean() {
        root.deleteRecursively()
    }

    private fun manifest(format: Int = 1, food: Int = 2, gym: Int = 4) = BackupFormat.encodeManifest(
        BackupFormat.Manifest(format, 1_765_000_000_000, "test", mapOf("fitness_food.db" to food, "fitness_gym.db" to gym), 1),
    )

    private fun file(name: String, bytes: ByteArray) = File(root, name).apply { writeBytes(bytes) }

    private fun backup(manifest: String = manifest(), prefs: String = "{}", files: List<Pair<String, File>> = standardFiles()): ByteArray =
        ByteArrayOutputStream().also { BackupArchive.write(it, manifest, prefs, files) }.toByteArray()

    private fun standardFiles() = listOf(
        "fitness_food.db" to file("food", byteArrayOf(1, 2, 3)),
        "fitness_gym.db" to file("gym", byteArrayOf(4, 5)),
        "photos/photo-1.jpg" to file("p1", byteArrayOf(9)),
    )

    private fun read(bytes: ByteArray) = BackupArchive.read(ByteArrayInputStream(bytes), stage, dbs, prefFiles)

    private fun rejected(bytes: ByteArray): Rejection? = (read(bytes) as? BackupArchive.Read.Rejected)?.reason

    /** A ZIP written entry by entry, for files this app would never write. */
    private fun rawZip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    @Test
    fun `a written backup reads back whole`() {
        val prefs = BackupFormat.encodePrefs(mapOf("fitness_insights" to mapOf("experiment" to "x|y")))
        val ok = read(backup(prefs = prefs)) as BackupArchive.Read.Ok
        val staged = ok.staged
        assertEquals(mapOf("fitness_food.db" to 2, "fitness_gym.db" to 4), staged.manifest.databases)
        assertEquals(listOf<Byte>(1, 2, 3), staged.databases.getValue("fitness_food.db").readBytes().toList())
        assertEquals(listOf<Byte>(4, 5), staged.databases.getValue("fitness_gym.db").readBytes().toList())
        assertEquals(listOf("photo-1.jpg"), staged.photos.map { it.name })
        assertEquals(mapOf("fitness_insights" to mapOf("experiment" to "x|y")), staged.prefs)
        assertTrue(staged.photos.single().canonicalPath.startsWith(stage.canonicalPath))
    }

    @Test
    fun `names reads every entry in order`() {
        val names = BackupArchive.names(ByteArrayInputStream(backup()))
        assertEquals(listOf("manifest.json", "prefs.json", "fitness_food.db", "fitness_gym.db", "photos/photo-1.jpg"), names)
    }

    @Test
    fun `names outside the format are never written, wherever they point`() {
        val bytes = rawZip(
            "manifest.json" to manifest().toByteArray(),
            "fitness_food.db" to byteArrayOf(1),
            "fitness_gym.db" to byteArrayOf(2),
            "../escape.txt" to byteArrayOf(7),
            "photos/../../escape.jpg" to byteArrayOf(7),
            "photos/.hidden.jpg" to byteArrayOf(7),
            "photos/sub/deeper.jpg" to byteArrayOf(7),
            "photos/notes.txt" to byteArrayOf(7),
            "/abs.db" to byteArrayOf(7),
        )
        val staged = (read(bytes) as BackupArchive.Read.Ok).staged
        assertTrue(staged.photos.isEmpty())
        assertFalse(File(root, "escape.txt").exists())
        assertFalse(File(root, "escape.jpg").exists())
        assertFalse(File(stage.parentFile, "escape.txt").exists())
        val everything = root.walkTopDown().filter { it.isFile }.map { it.name }.toSet()
        assertFalse(everything.any { "escape" in it || "hidden" in it || "deeper" in it || "notes" in it || "abs" in it })
    }

    @Test
    fun `a file that is not a backup is refused`() {
        assertEquals(Rejection.NOT_A_BACKUP, rejected("just some text".toByteArray()))
        assertEquals(Rejection.NOT_A_BACKUP, rejected(rawZip("readme.txt" to byteArrayOf(1))))
        assertEquals(Rejection.NOT_A_BACKUP, rejected(backup(manifest = """{"kind":"something-else","format":1}""")))
        assertEquals(Rejection.NOT_A_BACKUP, rejected(backup(manifest = "not json")))
    }

    @Test
    fun `a backup from a newer app is refused`() {
        assertEquals(Rejection.NEWER, rejected(backup(manifest = manifest(format = 2))))
        assertEquals(Rejection.NEWER, rejected(backup(manifest = manifest(gym = 5))))
    }

    @Test
    fun `an older database version is accepted for Room to migrate`() {
        assertTrue(read(backup(manifest = manifest(food = 1, gym = 1))) is BackupArchive.Read.Ok)
    }

    @Test
    fun `a backup missing a database, or cut short, is damaged`() {
        assertEquals(Rejection.DAMAGED, rejected(backup(files = standardFiles().take(1))))
        val whole = backup(files = standardFiles() + ("photos/big.jpg" to file("big", ByteArray(200_000).also { java.util.Random(1).nextBytes(it) })))
        assertEquals(Rejection.DAMAGED, rejected(whole.copyOf(whole.size / 2)))
    }

    @Test
    fun `malformed preferences make the backup damaged`() {
        assertEquals(Rejection.DAMAGED, rejected(backup(prefs = "{ not json")))
    }

    @Test
    fun `an entry over its cap is refused and not kept`() {
        val huge = "x".repeat((BackupFormat.MAX_SMALL_BYTES + 10).toInt())
        assertEquals(Rejection.TOO_LARGE, rejected(backup(prefs = huge)))
        assertFalse(File(stage, "prefs.json").exists())
    }

    @Test
    fun `manifests round trip and a foreign one decodes to null`() {
        val m = BackupFormat.Manifest(1, 42L, "1.2.3", mapOf("a.db" to 3), 7)
        assertEquals(m, BackupFormat.decodeManifest(BackupFormat.encodeManifest(m)))
        assertNull(BackupFormat.decodeManifest("""{"kind":"noop-backup","format":1}"""))
        assertNull(BackupFormat.decodeManifest("[]"))
    }

    @Test
    fun `preferences keep their types and drop files not asked for`() {
        val values = mapOf<String, Any>(
            "s" to "text", "i" to 3, "l" to 1_765_000_000_000L, "f" to 1.5f, "b" to true, "set" to setOf("a", "b"),
        )
        val text = BackupFormat.encodePrefs(mapOf("fitness_ai" to values, "fitness_ai_secrets" to mapOf("claude.key" to "sk")))
        val back = BackupFormat.decodePrefs(text, setOf("fitness_ai"))
        assertEquals(mapOf("fitness_ai" to values), back)
        assertNull(BackupFormat.decodePrefs("""{"fitness_ai":{"k":["zz",1]}}""", setOf("fitness_ai")))
    }

    @Test
    fun `photo names are plain file names with a picture extension`() {
        listOf("photo-1765000000000.jpg", "IMG_1.JPEG", "a.png", "b.webp").forEach { assertTrue(it, BackupFormat.isPhotoName(it)) }
        listOf("", ".jpg", "../a.jpg", "a/b.jpg", "a..jpg", "a.txt", "a", "a\\b.jpg", "a b.jpg").forEach {
            assertFalse(it, BackupFormat.isPhotoName(it))
        }
    }
}
