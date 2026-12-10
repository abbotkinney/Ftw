package com.ftw.ring.camera

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID

@Entity(tableName = "camera_events", indices = [Index(value = ["createdAt"])])
data class CameraEvent(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis(),
    val clipPath: String,
    val thumbnailPath: String?,
    val kind: String = "motion",
    val durationMs: Long,
    val synced: Boolean = false,
    val expiresAt: Long = System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000,
    val state: String = EventState.LOCAL_PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val acknowledgedAt: Long? = null,
    val serverEventId: String? = null,
    val localMediaDeleted: Boolean = false
)

object EventState {
    const val LOCAL_PENDING = "LOCAL_PENDING"
    const val READY_TO_SYNC = "READY_TO_SYNC"
    const val SYNCING = "SYNCING"
    const val SYNCED = "SYNCED"
    const val CORRUPT = "CORRUPT"
}

@Dao
interface CameraEventDao {
    @Query("SELECT * FROM camera_events ORDER BY createdAt DESC") fun observeAll(): Flow<List<CameraEvent>>
    @Query("SELECT * FROM camera_events WHERE id = :id") suspend fun find(id: String): CameraEvent?
    @Query("SELECT * FROM camera_events ORDER BY createdAt ASC") suspend fun all(): List<CameraEvent>
    @Query("SELECT * FROM camera_events WHERE state IN ('LOCAL_PENDING', 'READY_TO_SYNC') ORDER BY createdAt ASC") suspend fun pending(): List<CameraEvent>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(event: CameraEvent)
    @Query("UPDATE camera_events SET state = :state, synced = 0, attempts = :attempts, lastError = :error, updatedAt = :updatedAt WHERE id = :id") suspend fun updateState(id: String, state: String, attempts: Int, error: String?, updatedAt: Long = System.currentTimeMillis())
    @Query("UPDATE camera_events SET state = 'SYNCED', synced = 1, attempts = :attempts, lastError = NULL, acknowledgedAt = :acknowledgedAt, serverEventId = :serverEventId, updatedAt = :updatedAt WHERE id = :id") suspend fun updateSynced(id: String, attempts: Int, acknowledgedAt: Long?, serverEventId: String?, updatedAt: Long = System.currentTimeMillis())
    @Query("UPDATE camera_events SET lastError = :error, updatedAt = :updatedAt WHERE id = :id") suspend fun updateError(id: String, error: String?, updatedAt: Long = System.currentTimeMillis())
    @Query("UPDATE camera_events SET localMediaDeleted = 1, updatedAt = :updatedAt WHERE id = :id") suspend fun markLocalMediaDeleted(id: String, updatedAt: Long = System.currentTimeMillis())
    @Query("SELECT * FROM camera_events WHERE synced = 1 AND localMediaDeleted = 0 ORDER BY createdAt ASC") suspend fun mediaPending(): List<CameraEvent>
    @Query("DELETE FROM camera_events WHERE expiresAt <= :now") suspend fun deleteExpired(now: Long): Int
    @Query("DELETE FROM camera_events WHERE id = :id") suspend fun delete(id: String)
    @Query("SELECT COALESCE(SUM(LENGTH(clipPath) + LENGTH(COALESCE(thumbnailPath, ''))), 0) FROM camera_events") suspend fun roughIndexBytes(): Long
}

@Database(entities = [CameraEvent::class], version = 4, exportSchema = false)
abstract class CameraDatabase : RoomDatabase() {
    abstract fun events(): CameraEventDao
    companion object {
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE camera_events ADD COLUMN state TEXT NOT NULL DEFAULT 'LOCAL_PENDING'")
                database.execSQL("ALTER TABLE camera_events ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE camera_events ADD COLUMN lastError TEXT")
                database.execSQL("ALTER TABLE camera_events ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE camera_events ADD COLUMN acknowledgedAt INTEGER")
                database.execSQL("ALTER TABLE camera_events ADD COLUMN serverEventId TEXT")
            }
        }
        private val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE camera_events ADD COLUMN localMediaDeleted INTEGER NOT NULL DEFAULT 0")
            }
        }
        fun open(context: Context) = Room.databaseBuilder(context, CameraDatabase::class.java, "ftw-ring-events.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).fallbackToDestructiveMigration().build()
    }
}

class LocalStorageEngine(private val context: Context, val db: CameraDatabase = CameraDatabase.open(context)) {
    val root: File = File(context.filesDir, "ftw-ring/events").also { it.mkdirs() }
    suspend fun retainWithinQuota(maxBytes: Long, retentionDays: Int = 7) {
        val now = System.currentTimeMillis()
        val retentionCutoff = now - retentionDays.coerceIn(1, 30).toLong() * 24 * 60 * 60 * 1000
        db.events().all().filter { it.state == EventState.LOCAL_PENDING && it.createdAt <= retentionCutoff }.forEach { event -> deleteEventFiles(event); db.events().delete(event.id) }
        val events = db.events().all().sortedBy { it.createdAt }
        var total = events.sumOf { eventFileSize(it) }
        for (event in events) {
            if (total <= maxBytes || event.state != EventState.LOCAL_PENDING || event.createdAt > retentionCutoff) continue
            val size = eventFileSize(event)
            deleteEventFiles(event); db.events().delete(event.id); total -= size
        }
        val referenced = db.events().all().flatMap { listOfNotNull(it.clipPath, it.thumbnailPath) }.toSet()
        root.listFiles()?.filter { it.isFile && it.absolutePath !in referenced }?.forEach { it.delete() }
    }
    private fun eventFileSize(event: CameraEvent): Long = listOfNotNull(event.clipPath, event.thumbnailPath).sumOf { File(it).length() }
    private fun deleteEventFiles(event: CameraEvent) { listOfNotNull(event.clipPath, event.thumbnailPath).forEach { File(it).delete() } }
}
