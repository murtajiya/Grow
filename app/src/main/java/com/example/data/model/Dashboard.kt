package com.example.data.model

data class Dashboard(
  val id: String, // e.g. "497169"
  val title: String,
  val creator: String,
  val description: String,
  val scanners: List<Scanner>,
  val tags: List<String>,
  val isDefault: Boolean = false
)
