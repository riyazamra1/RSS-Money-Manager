package com.riyaz.rssmoneymanager

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "transactions")
data class Transaction(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val amount: Long,
    val description: String,
    val category: String,
    val date: Long = System.currentTimeMillis(),
    val type: String = "Expense",
    val count: Long = 1L,
    val unitMinor: Long = amount,
    val wallet: String = "Cash",
    val memo: String = "",
    val recurring: Boolean = false,
    val itemsJson: String = "[]",
    val walletSplitsJson: String = "",
    val photoPath: String = ""
)
