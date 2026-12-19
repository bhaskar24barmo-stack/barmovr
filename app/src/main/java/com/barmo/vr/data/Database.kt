package com.barmo.vr.data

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

@Entity(tableName = "favorites")
data class FavoriteApp(@PrimaryKey val packageName: String)

@Entity(tableName = "recents")
data class RecentApp(@PrimaryKey val packageName: String, val lastLaunched: Long)

@Entity(tableName = "workspaces")
data class WorkspaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val json: String,
    val savedAt: Long,
)

@Dao
interface BarmoDao {
    @Query("SELECT packageName FROM favorites")
    fun favorites(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun addFavorite(f: FavoriteApp)

    @Query("DELETE FROM favorites WHERE packageName = :pkg")
    fun removeFavorite(pkg: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertRecent(r: RecentApp)

    @Query("SELECT packageName FROM recents ORDER BY lastLaunched DESC LIMIT 20")
    fun recents(): List<String>

    @Query("SELECT * FROM workspaces ORDER BY savedAt DESC")
    fun workspaces(): List<WorkspaceEntity>

    @Insert
    fun saveWorkspace(w: WorkspaceEntity): Long

    @Query("DELETE FROM workspaces WHERE id = :id")
    fun deleteWorkspace(id: Long)
}

@Database(entities = [FavoriteApp::class, RecentApp::class, WorkspaceEntity::class], version = 1, exportSchema = false)
abstract class BarmoDb : RoomDatabase() {
    abstract fun dao(): BarmoDao

    companion object {
        fun create(ctx: Context): BarmoDb =
            Room.databaseBuilder(ctx.applicationContext, BarmoDb::class.java, "barmo.db").build()
    }
}
