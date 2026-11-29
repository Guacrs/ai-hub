package com.guacrs.aihub.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.guacrs.aihub.provider.AnswerPath
import com.guacrs.aihub.provider.ProviderId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "turns")
data class TurnEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val question: String,
    val answer: String,
    val provider: String,
    val path: String,
    val autoPicked: Boolean,
    val reason: String,
    val createdAt: Long,
)

data class Turn(
    val id: Long,
    val question: String,
    val answer: String,
    val provider: ProviderId,
    val path: AnswerPath,
    val autoPicked: Boolean,
    val reason: String,
    val createdAt: Long,
)

@Dao
interface TurnDao {
    @Query("SELECT * FROM turns ORDER BY createdAt DESC")
    fun observe(): Flow<List<TurnEntity>>

    @Insert
    suspend fun insert(turn: TurnEntity): Long

    @Query("DELETE FROM turns WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM turns")
    suspend fun clear()
}

@Database(entities = [TurnEntity::class], version = 1, exportSchema = false)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun turns(): TurnDao

    companion object {
        fun create(context: Context): HistoryDatabase =
            Room.databaseBuilder(context.applicationContext, HistoryDatabase::class.java, "aihub.db").build()
    }
}

class HistoryRepository(private val dao: TurnDao) {
    fun observe(): Flow<List<Turn>> = dao.observe().map { rows -> rows.map { it.toTurn() } }

    suspend fun add(
        question: String,
        answer: String,
        provider: ProviderId,
        path: AnswerPath,
        auto: Boolean,
        reason: String,
    ) {
        dao.insert(
            TurnEntity(
                question = question,
                answer = answer,
                provider = provider.wire,
                path = path.wire,
                autoPicked = auto,
                reason = reason,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clear()
}

private fun TurnEntity.toTurn(): Turn = Turn(
    id = id,
    question = question,
    answer = answer,
    provider = ProviderId.fromWire(provider) ?: ProviderId.CLAUDE,
    path = if (path == AnswerPath.CLI_RELAY.wire) AnswerPath.CLI_RELAY else AnswerPath.WEBSITE,
    autoPicked = autoPicked,
    reason = reason,
    createdAt = createdAt,
)
