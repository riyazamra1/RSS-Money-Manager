package com.riyaz.rssmoneymanager

import kotlinx.coroutines.flow.Flow

class TransactionRepository(private val transactionDao: TransactionDao) {
    val allExpenses: Flow<List<Transaction>> = transactionDao.getAllExpenses()
    val allTransactions: Flow<List<Transaction>> = transactionDao.getAllTransactions()

    suspend fun insert(transaction: Transaction): Long =
        transactionDao.insertTransaction(transaction)

    suspend fun insertAll(transactions: List<Transaction>) =
        transactionDao.insertTransactions(transactions)

    suspend fun update(transaction: Transaction) =
        transactionDao.updateTransaction(transaction)

    suspend fun delete(transaction: Transaction) =
        transactionDao.deleteTransaction(transaction)

    suspend fun deleteById(id: Long) =
        transactionDao.deleteTransactionById(id)

    suspend fun replaceAll(transactions: List<Transaction>) {
        transactionDao.deleteAllTransactions()
        if (transactions.isNotEmpty()) {
            transactionDao.insertTransactions(transactions)
        }
    }

    suspend fun getById(id: Long): Transaction? =
        transactionDao.getTransactionById(id)

    suspend fun getCount(): Int =
        transactionDao.getTransactionCount()

    suspend fun getAllSnapshot(): List<Transaction> =
        transactionDao.getAllTransactionsSnapshot()
}
