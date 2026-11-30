package com.example.data.firebase

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp

@IgnoreExtraProperties
data class UserProfile(
  @DocumentId val id: String = "",
  val userId: String = "",
  val email: String = "",
  val displayName: String = "",
  val photoUrl: String = "",
  val selectedDashboardId: String = "488230",
  val refreshIntervalSec: Int = 30,
  val defaultScreenerId: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class UserWatchlistItem(
  @DocumentId val id: String = "",
  val userId: String = "",
  val symbol: String = "",
  val companyName: String = "",
  val exchange: String = "NSE",
  val notes: String = "",
  val alertTargetPrice: Double? = null,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class UserCustomScanner(
  @DocumentId val id: String = "",
  val userId: String = "",
  val scannerId: String = "",
  val title: String = "",
  val description: String = "",
  val chartinkQuery: String = "",
  val timeframe: String = "5 min",
  val category: String = "Custom Pro",
  @get:PropertyName("isPinned") @set:PropertyName("isPinned")
  var isPinned: Boolean = false,
  @get:PropertyName("isCustomized") @set:PropertyName("isCustomized")
  var isCustomized: Boolean = false,
  @get:PropertyName("isDefault") @set:PropertyName("isDefault")
  var isDefault: Boolean = false,
  val matchAll: Boolean = true,
  val optionalColumns: List<String> = emptyList(),
  val versionHistoryJson: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)
