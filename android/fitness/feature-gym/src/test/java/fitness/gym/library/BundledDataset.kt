package fitness.gym.library

import java.io.File

/** The bundled free-exercise-db file, read straight from the module's assets (tests run in the module dir). */
internal object BundledDataset {
    val file: File = File("src/main/assets/${FreeExerciseDb.ASSET}")
    val raw: List<RawExercise> by lazy { FreeExerciseDb.parse(file.readText()) }
    fun byId(id: String): RawExercise = raw.single { it.id == id }
}
