package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryHierarchyPolicyTest {
    @Test fun deletingParentPromotesItsDirectChildren() {
        val names = listOf("Food", "Breakfast", "Lunch", "Transport", "Bus")
        val parents = mapOf("Breakfast" to "Food", "Lunch" to "Food", "Bus" to "Transport")
        assertEquals(listOf("Breakfast", "Lunch"), names.filter { parents[it].equals("Food", true) })
    }

    @Test fun childOrderCanBeReappliedToExistingChildSlots() {
        val all = mutableListOf("Food", "Breakfast", "Other", "Lunch", "Dinner")
        val reordered = listOf("Dinner", "Breakfast", "Lunch")
        val slots = all.indices.filter { all[it] in listOf("Breakfast", "Lunch", "Dinner") }
        slots.forEachIndexed { index, slot -> all[slot] = reordered[index] }
        assertEquals(listOf("Food", "Dinner", "Other", "Breakfast", "Lunch"), all)
    }
}
