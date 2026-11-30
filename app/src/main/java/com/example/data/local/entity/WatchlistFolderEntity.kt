package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.WatchlistGroup

@Entity(tableName = "watchlist_folders")
data class WatchlistFolderEntity(
  @PrimaryKey val id: String,
  val name: String,
  val symbolsCsv: String = "",
  val createdAtMillis: Long = System.currentTimeMillis()
) {
  fun toDomain(): WatchlistGroup {
    val list = if (symbolsCsv.isBlank()) {
      emptyList()
    } else {
      symbolsCsv.split(",").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
    }
    return WatchlistGroup(
      id = id,
      name = name,
      symbols = list
    )
  }

  companion object {
    fun fromDomain(group: WatchlistGroup): WatchlistFolderEntity {
      return WatchlistFolderEntity(
        id = group.id,
        name = group.name,
        symbolsCsv = group.symbols.joinToString(",") { it.uppercase().trim() }
      )
    }
  }
}
