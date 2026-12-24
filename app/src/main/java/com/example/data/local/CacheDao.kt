package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_json WHERE cacheKey = :key LIMIT 1")
    suspend fun getCached(key: String): CachedJsonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCached(entity: CachedJsonEntity)

    @Query("DELETE FROM cached_json")
    suspend fun clearAllCache()

    @Query("SELECT * FROM recent_repos ORDER BY lastOpenedMillis DESC LIMIT 12")
    fun observeRecentRepos(): Flow<List<RecentRepoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentRepo(entity: RecentRepoEntity)

    @Query("DELETE FROM recent_repos WHERE fullName = :fullName")
    suspend fun deleteRecentRepo(fullName: String)

    @Query("DELETE FROM recent_repos")
    suspend fun clearRecentRepos()
}
