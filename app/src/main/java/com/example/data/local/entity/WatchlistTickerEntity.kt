package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "watchlist_tickers")
data class WatchlistTickerEntity(
  @PrimaryKey val symbol: String,
  val name: String = "",
  val exchange: String = "NSE",
  val groupId: String = "ALL",
  val addedAtMillis: Long = System.currentTimeMillis()
)
