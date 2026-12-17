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
    val photoPath: String = "",
    /** ISO currency code used by the wallet when this transaction was recorded. */
    val currencyCode: String = "LKR",
    /** LKR minor units captured at save time; never recomputed for historical rows. */
    val lkrAmountMinor: Long = amount,
    /** LKR major units per one source-currency major unit, scaled by 1e8. */
    val exchangeRateToLkrScaled: Long = 100_000_000L
)
