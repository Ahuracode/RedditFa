package com.redditfa.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "translations",
    indices = [Index(value = ["sourceTextHash"], unique = true)]
)
data class TranslationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val sourceTextHash: String,
    val sourceText: String,
    val translatedText: String,
    val modelVersion: String,
    val timestamp: Long = System.currentTimeMillis()
)
