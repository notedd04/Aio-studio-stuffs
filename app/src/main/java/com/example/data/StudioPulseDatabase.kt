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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "browser_tabs")
data class BrowserTabEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val lastVisitedAt: Long = System.currentTimeMillis(),
    val isActive: Boolean = false
)

@Entity(tableName = "run_alerts")
data class RunAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val promptPreview: String,
    val responseSummary: String,
    val durationMs: Long,
    val bytesUsed: Long,
    val timestampMs: Long = System.currentTimeMillis(),
    val isUnread: Boolean = true
)

@Entity(tableName = "domain_rules")
data class DomainRuleEntity(
    @PrimaryKey val hostPattern: String,
    val policy: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "downloads")
data class DownloadItemEntity(
    @PrimaryKey val id: String,
    val url: String,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val status: String, // "QUEUED" | "HELD_DATA" | "DOWNLOADING" | "PAUSED" | "COMPLETED" | "FAILED"
    val localUri: String = "",
    val errorNote: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Dao
interface BrowserTabDao {
    @Query("SELECT * FROM browser_tabs ORDER BY lastVisitedAt DESC")
    fun observeTabs(): Flow<List<BrowserTabEntity>>

    @Query("SELECT * FROM browser_tabs ORDER BY lastVisitedAt DESC")
    suspend fun getTabsOnce(): List<BrowserTabEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTab(tab: BrowserTabEntity)

    @Query("UPDATE browser_tabs SET isActive = (id = :activeId)")
    suspend fun setActiveTab(activeId: String)

    @Query("DELETE FROM browser_tabs WHERE id = :tabId")
    suspend fun deleteTab(tabId: String)
}

@Dao
interface RunAlertDao {
    @Query("SELECT * FROM run_alerts ORDER BY timestampMs DESC LIMIT 30")
    fun observeAlerts(): Flow<List<RunAlertEntity>>

    @Query("SELECT * FROM run_alerts WHERE isUnread = 1 ORDER BY timestampMs DESC LIMIT 1")
    fun observeLatestUnread(): Flow<RunAlertEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlert(alert: RunAlertEntity): Long

    @Query("UPDATE run_alerts SET isUnread = 0")
    suspend fun markAllRead()

    @Query("DELETE FROM run_alerts")
    suspend fun clearAlerts()
}

@Dao
interface DomainRuleDao {
    @Query("SELECT * FROM domain_rules ORDER BY createdAtMs DESC")
    fun observeRules(): Flow<List<DomainRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: DomainRuleEntity)

    @Query("DELETE FROM domain_rules WHERE hostPattern = :hostPattern")
    suspend fun deleteRule(hostPattern: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAtMs DESC")
    fun observeDownloads(): Flow<List<DownloadItemEntity>>

    @Query("SELECT * FROM downloads WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): DownloadItemEntity?

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): DownloadItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DownloadItemEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [
        BrowserTabEntity::class,
        RunAlertEntity::class,
        DomainRuleEntity::class,
        DownloadItemEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class StudioPulseDatabase : RoomDatabase() {
    abstract fun tabDao(): BrowserTabDao
    abstract fun alertDao(): RunAlertDao
    abstract fun ruleDao(): DomainRuleDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun build(context: Context): StudioPulseDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                StudioPulseDatabase::class.java,
                "studio_pulse.db"
            ).fallbackToDestructiveMigration(true).build()
        }
    }
}

class StudioPulseRepository(private val db: StudioPulseDatabase) {
    val tabs: Flow<List<BrowserTabEntity>> = db.tabDao().observeTabs()
    val alerts: Flow<List<RunAlertEntity>> = db.alertDao().observeAlerts()
    val latestUnreadAlert: Flow<RunAlertEntity?> = db.alertDao().observeLatestUnread()
    val domainRules: Flow<List<DomainRuleEntity>> = db.ruleDao().observeRules()
    val downloads: Flow<List<DownloadItemEntity>> = db.downloadDao().observeDownloads()

    suspend fun getTabsOnce(): List<BrowserTabEntity> = db.tabDao().getTabsOnce()

    suspend fun upsertTab(tab: BrowserTabEntity) = db.tabDao().upsertTab(tab)

    suspend fun setActiveTab(tabId: String) = db.tabDao().setActiveTab(tabId)

    suspend fun deleteTab(tabId: String) = db.tabDao().deleteTab(tabId)

    suspend fun recordCompletionAlert(
        title: String,
        promptPreview: String,
        responseSummary: String,
        durationMs: Long,
        bytesUsed: Long
    ) {
        db.alertDao().insertAlert(
            RunAlertEntity(
                title = title,
                promptPreview = promptPreview,
                responseSummary = responseSummary,
                durationMs = durationMs,
                bytesUsed = bytesUsed,
                isUnread = true
            )
        )
    }

    suspend fun markAlertsRead() = db.alertDao().markAllRead()

    suspend fun clearAlerts() = db.alertDao().clearAlerts()

    suspend fun upsertDomainRule(hostPattern: String, policy: String) {
        db.ruleDao().upsertRule(DomainRuleEntity(hostPattern.lowercase().trim(), policy))
    }

    suspend fun deleteDomainRule(hostPattern: String) {
        db.ruleDao().deleteRule(hostPattern)
    }

    suspend fun findDownloadByUrl(url: String): DownloadItemEntity? = db.downloadDao().findByUrl(url)

    suspend fun findDownloadById(id: String): DownloadItemEntity? = db.downloadDao().findById(id)

    suspend fun upsertDownload(item: DownloadItemEntity) = db.downloadDao().upsert(item)

    suspend fun deleteDownload(id: String) = db.downloadDao().deleteById(id)
}
