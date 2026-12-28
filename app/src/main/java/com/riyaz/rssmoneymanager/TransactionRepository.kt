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

    suspend fun deleteById(id: Long) {
        val transaction = transactionDao.getTransactionById(id)
        transactionDao.deleteTransactionById(id)
        if (transaction?.type == "Transfer") deleteLinkedTransferFee(id)
    }

    suspend fun replaceAll(transactions: List<Transaction>) {
        transactionDao.deleteAllTransactions()
        if (transactions.isNotEmpty()) {
            transactionDao.insertTransactions(transactions)
        }
    }

    suspend fun getById(id: Long): Transaction? =
        transactionDao.getTransactionById(id)

    /**
     * Keep the bank-transfer commission as one real Expense linked to its parent transfer.
     * The marker lives in the fee memo so this remains compatible with existing Room rows.
     */
    suspend fun syncLinkedTransferFee(
        transferId: Long,
        amountMinor: Long,
        date: Long,
        sourceWallet: String,
        targetWallet: String,
        description: String,
        feeCategory: String = "Bank Commission",
        currencyCode: String = "LKR",
        exchangeRateToLkrScaled: Long = HistoricalCurrencyConversion.RATE_SCALE
    ): Transaction? {
        if (transferId <= 0L) return null
        val marker = transferFeeMarker(transferId)
        val existing = transactionDao.getTransactionWithMemoMarker(marker)
        if (amountMinor <= 0L) {
            if (existing != null) transactionDao.deleteTransactionById(existing.id)
            return null
        }
        val fee = Transaction(
            id = existing?.id ?: 0L,
            amount = amountMinor,
            description = description.ifBlank { "Bank transfer commission" },
            category = feeCategory.ifBlank { "Bank Commission" },
            date = date,
            type = "Expense",
            count = 1L,
            unitMinor = amountMinor,
            wallet = sourceWallet,
            walletSplitsJson = "",
            // Keep the link token private in the stored memo; history/detail UI filters it.
            memo = marker,
            recurring = false,
            itemsJson = "[]",
            currencyCode = currencyCode,
            lkrAmountMinor = HistoricalCurrencyConversion.convertMinorToLkr(
                amountMinor, currencyCode, exchangeRateToLkrScaled
            ),
            exchangeRateToLkrScaled = if (currencyCode.equals("LKR", true))
                HistoricalCurrencyConversion.RATE_SCALE else exchangeRateToLkrScaled
        )
        return if (existing == null) {
            val insertedId = transactionDao.insertTransaction(fee)
            fee.copy(id = insertedId)
        } else {
            transactionDao.updateTransaction(fee)
            fee
        }
    }

    suspend fun getLinkedTransferFee(transferId: Long): Transaction? {
        if (transferId <= 0L) return null
        return transactionDao.getTransactionWithMemoMarker(transferFeeMarker(transferId))
    }

    suspend fun deleteLinkedTransferFee(transferId: Long) {
        if (transferId <= 0L) return
        transactionDao.getTransactionWithMemoMarker(transferFeeMarker(transferId))?.let {
            transactionDao.deleteTransactionById(it.id)
        }
    }

    private fun transferFeeMarker(transferId: Long) = "[[RSS_TRANSFER_FEE_FOR:$transferId]]"

    suspend fun getCount(): Int =
        transactionDao.getTransactionCount()

    suspend fun getAllSnapshot(): List<Transaction> =
        transactionDao.getAllTransactionsSnapshot()
}
