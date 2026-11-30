package com.example.data.model

data class AlertItem(
  val id: String,
  val symbol: String,
  val targetPrice: Double,
  val isAbove: Boolean,
  val note: String,
  val triggerStatus: String = "ACTIVE", // "ACTIVE", "TRIGGERED"
  val isEnabled: Boolean = true,
  val createdAt: String,
  val triggeredAt: String? = null,
  val initialPrice: Double = 0.0
)
