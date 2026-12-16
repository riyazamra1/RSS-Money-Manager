package com.riyaz.rssmoneymanager

/** Small deterministic ordering primitive used by the optional transaction line-item editor. */
internal object LineItemOrder {
    fun totalMinor(items: List<LineItemDraft>): Long? = try {
        items.fold(0L) { total, item ->
            Math.addExact(total, Math.multiplyExact(item.quantity, item.unitMinor))
        }
    } catch (_: ArithmeticException) {
        null
    }

    fun <T> move(items: MutableList<T>, fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return false
        val item = items.removeAt(fromIndex)
        items.add(toIndex, item)
        return true
    }
}
