package com.riyaz.rssmoneymanager

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: Transaction): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(transactions: List<Transaction>)

    @Update
    suspend fun updateTransaction(transaction: Transaction)

    @Delete
    suspend fun deleteTransaction(transaction: Transaction)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteTransactionById(id: Long)

    @Query("DELETE FROM transactions")
    suspend fun deleteAllTransactions()

    @Query("SELECT * FROM transactions WHERE type = 'Expense' ORDER BY date DESC, CASE WHEN memo LIKE '%[[RSS_TRANSFER_FEE_FOR:%' THEN 1 ELSE 0 END ASC, id DESC")
    fun getAllExpenses(): Flow<List<Transaction>>

    @Query("SELECT * FROM transactions ORDER BY date DESC, CASE WHEN memo LIKE '%[[RSS_TRANSFER_FEE_FOR:%' THEN 1 ELSE 0 END ASC, id DESC")
    fun getAllTransactions(): Flow<List<Transaction>>

    @Query("SELECT * FROM transactions ORDER BY date DESC, CASE WHEN memo LIKE '%[[RSS_TRANSFER_FEE_FOR:%' THEN 1 ELSE 0 END ASC, id DESC")
    suspend fun getAllTransactionsSnapshot(): List<Transaction>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: Long): Transaction?

    @Query("SELECT * FROM transactions WHERE memo LIKE '%' || :marker || '%' LIMIT 1")
    suspend fun getTransactionWithMemoMarker(marker: String): Transaction?

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun getTransactionCount(): Int
}
