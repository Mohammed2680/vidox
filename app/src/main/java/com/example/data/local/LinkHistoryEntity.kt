package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.SocialPlatform

@Entity(tableName = "link_history")
data class LinkHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val platformName: String,
    val title: String? = null,
    val thumbnailUrl: String? = null,
    val succeeded: Boolean = true,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val platform: SocialPlatform
        get() = SocialPlatform.entries.firstOrNull { it.name == platformName } ?: SocialPlatform.DIRECT
}
