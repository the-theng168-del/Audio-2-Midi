package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.GmInstrument
import com.example.model.MidiNoteEvent
import com.example.model.MidiProjectResult
import com.example.model.ProcessingEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "midi_conversions")
data class ConversionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceLabel: String,
    val bpm: Int,
    val detectedKey: String,
    val timeSignature: String,
    val durationMs: Long,
    val engineUsed: String,
    val aiInsights: String?,
    val chordProgressionCsv: String,
    val suggestedInstrument: String,
    val processingTimeMs: Long,
    val notesJson: String,
    val waveformCsv: String,
    val createdAtMs: Long
)

@Dao
interface ConversionDao {
    @Query("SELECT * FROM midi_conversions ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<ConversionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConversionEntity)

    @Query("DELETE FROM midi_conversions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM midi_conversions")
    suspend fun clearAll()
}

@Database(entities = [ConversionEntity::class], version = 1, exportSchema = false)
abstract class MidiDatabase : RoomDatabase() {
    abstract fun conversionDao(): ConversionDao

    companion object {
        @Volatile
        private var INSTANCE: MidiDatabase? = null

        fun getInstance(context: Context): MidiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MidiDatabase::class.java,
                    "audio2midi_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class ConversionRepository(private val dao: ConversionDao) {

    val savedProjects: Flow<List<MidiProjectResult>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun saveProject(project: MidiProjectResult) {
        dao.upsert(project.toEntity())
    }

    suspend fun deleteProject(id: String) {
        dao.deleteById(id)
    }

    private fun MidiProjectResult.toEntity(): ConversionEntity {
        val arr = JSONArray()
        for (n in notes) {
            arr.put(
                JSONObject().apply {
                    put("id", n.id)
                    put("midiNote", n.midiNote)
                    put("startTimeMs", n.startTimeMs)
                    put("durationMs", n.durationMs)
                    put("velocity", n.velocity)
                    put("channel", n.channel)
                    put("pitchBendCents", n.pitchBendCents)
                    put("confidence", n.confidence.toDouble())
                    put("instrumentName", n.instrumentName)
                }
            )
        }
        return ConversionEntity(
            id = id,
            title = title,
            sourceLabel = sourceLabel,
            bpm = bpm,
            detectedKey = detectedKey,
            timeSignature = timeSignature,
            durationMs = durationMs,
            engineUsed = engineUsed.name,
            aiInsights = aiInsights,
            chordProgressionCsv = chordProgression.joinToString("|"),
            suggestedInstrument = suggestedInstrument.name,
            processingTimeMs = processingTimeMs,
            notesJson = arr.toString(),
            waveformCsv = waveformPeaks.joinToString(",") { String.format("%.3f", it) },
            createdAtMs = createdAtMs
        )
    }

    private fun ConversionEntity.toDomain(): MidiProjectResult {
        val notesList = mutableListOf<MidiNoteEvent>()
        runCatching {
            val arr = JSONArray(notesJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                notesList += MidiNoteEvent(
                    id = obj.optString("id", "$i"),
                    midiNote = obj.optInt("midiNote", 60),
                    startTimeMs = obj.optLong("startTimeMs", 0L),
                    durationMs = obj.optLong("durationMs", 150L),
                    velocity = obj.optInt("velocity", 90),
                    channel = obj.optInt("channel", 0),
                    pitchBendCents = obj.optInt("pitchBendCents", 0),
                    confidence = obj.optDouble("confidence", 0.9).toFloat(),
                    instrumentName = obj.optString("instrumentName", "Piano")
                )
            }
        }
        val peaks = waveformCsv.split(",").mapNotNull { it.toFloatOrNull() }
        val engine = ProcessingEngine.entries.find { it.name == engineUsed } ?: ProcessingEngine.OFFLINE_DSP
        val instr = GmInstrument.entries.find { it.name == suggestedInstrument } ?: GmInstrument.ACOUSTIC_GRAND_PIANO
        val chords = chordProgressionCsv.split("|").filter { it.isNotBlank() }

        return MidiProjectResult(
            id = id,
            title = title,
            sourceLabel = sourceLabel,
            bpm = bpm,
            detectedKey = detectedKey,
            timeSignature = timeSignature,
            durationMs = durationMs,
            notes = notesList,
            waveformPeaks = peaks,
            engineUsed = engine,
            aiInsights = aiInsights,
            chordProgression = chords,
            suggestedInstrument = instr,
            processingTimeMs = processingTimeMs,
            createdAtMs = createdAtMs
        )
    }
}
