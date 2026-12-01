package com.smarttranslator.pro.data.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** Μία μετάφραση του ιστορικού (αποθηκεύεται μόνο στη συσκευή). */
@Entity(tableName = "translations", indices = [Index("createdAt"), Index("favorite")])
data class TranslationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceText: String,
    val translatedText: String,
    val sourceLang: String,
    val targetLang: String,
    @ColumnInfo(defaultValue = "0") val detected: Boolean = false,
    /** «online» ή «offline» */
    val mode: String,
    val provider: String? = null,
    /** «text», «voice», «camera», «conversation» */
    @ColumnInfo(defaultValue = "text") val origin: String = "text",
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface TranslationDao {
    @Insert
    suspend fun insert(item: TranslationEntity): Long

    @Query("SELECT * FROM translations ORDER BY createdAt DESC LIMIT 1000")
    fun observeAll(): Flow<List<TranslationEntity>>

    @Query("SELECT * FROM translations WHERE favorite = 1 ORDER BY createdAt DESC")
    fun observeFavorites(): Flow<List<TranslationEntity>>

    @Query(
        "SELECT * FROM translations WHERE sourceText LIKE '%' || :q || '%' OR translatedText LIKE '%' || :q || '%' " +
            "ORDER BY createdAt DESC LIMIT 500"
    )
    fun search(q: String): Flow<List<TranslationEntity>>

    @Query("SELECT * FROM translations WHERE id = :id")
    suspend fun get(id: Long): TranslationEntity?

    @Query("UPDATE translations SET favorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: Long, fav: Boolean)

    @Query("DELETE FROM translations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM translations WHERE favorite = 0")
    suspend fun clearNonFavorites()

    @Query("DELETE FROM translations")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM translations")
    suspend fun count(): Int
}

@Database(entities = [TranslationEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun translations(): TranslationDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "smart_translator.db").build()
    }
}
