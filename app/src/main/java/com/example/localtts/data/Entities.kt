package com.example.localtts.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "model_profiles")
data class ModelProfile(
    @PrimaryKey val id: String,
    val displayName: String,
    val sourceUrl: String,
    val directoryPath: String,
    val onnxFileName: String,
    val hasEspeakData: Boolean,
    val lexiconFileName: String? = null,
    val ruleFstNames: String = "",
    val sampleRate: Int = 22050,
    val speakerCount: Int = 1,
    val speakerLabelsJson: String = "{}",
    val sizeBytes: Long = 0L,
    val installedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reading_history")
data class ReadingHistoryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val text: String,
    val previewTitle: String,
    val charCount: Int,
    val modelName: String,
    val speakerId: Int,
    val speed: Float,
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = System.currentTimeMillis()
)

data class QuickPhrase(
    val id: String,
    val category: String,
    val title: String,
    val text: String
)
