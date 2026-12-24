package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_json")
data class CachedJsonEntity(
    @PrimaryKey val cacheKey: String,
    val json: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "recent_repos")
data class RecentRepoEntity(
    @PrimaryKey val fullName: String,
    val owner: String,
    val name: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val lastOpenedMillis: Long
)
