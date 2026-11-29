package com.riyaz.rssmoneymanager

import android.graphics.Color

data class CategoryBadge(
    val emoji: String,
    val accentColor: Int,
    val softBgColor: Int
)

object CategoryIconHelper {
    val CHART_COLORS = listOf(
        Color.parseColor("#5B9BF3"), // Blue
        Color.parseColor("#F2994A"), // Orange
        Color.parseColor("#EB5757"), // Coral Red
        Color.parseColor("#FFD93D"), // Yellow
        Color.parseColor("#C44FD3"), // Purple
        Color.parseColor("#7ED321"), // Lime Green
        Color.parseColor("#38D9C0"), // Aqua
        Color.parseColor("#6366F1")  // Indigo
    )

    fun badgeForCategory(category: String): CategoryBadge {
        val key = category.trim().lowercase()
        return when {
            key.contains("food") || key.contains("dining") || key.contains("meal") || key.contains("eat") ->
                CategoryBadge("🍽️", Color.parseColor("#F2994A"), Color.parseColor("#FFF4E8"))
            key.contains("drink") || key.contains("beverage") || key.contains("coffee") || key.contains("tea") ->
                CategoryBadge("🍹", Color.parseColor("#F59E0B"), Color.parseColor("#FEF3C7"))
            key.contains("house") || key.contains("home") || key.contains("rent") ->
                CategoryBadge("🏠", Color.parseColor("#5B9BF3"), Color.parseColor("#EBF4FF"))
            key.contains("transport") || key.contains("trans") || key.contains("travel") || key.contains("fuel") || key.contains("bus") ->
                CategoryBadge("🚌", Color.parseColor("#8B5CF6"), Color.parseColor("#F3EEFF"))
            key.contains("bill") || key.contains("util") || key.contains("phone") || key.contains("electric") ->
                CategoryBadge("🧾", Color.parseColor("#10B981"), Color.parseColor("#ECFDF5"))
            key.contains("shop") || key.contains("cloth") || key.contains("fashion") ->
                CategoryBadge("👕", Color.parseColor("#EC4899"), Color.parseColor("#FDF2F8"))
            key.contains("salary") || key.contains("income") || key.contains("bonus") || key.contains("wage") ->
                CategoryBadge("💰", Color.parseColor("#16A34A"), Color.parseColor("#DCFCE7"))
            key.contains("health") || key.contains("med") || key.contains("doctor") ->
                CategoryBadge("🩺", Color.parseColor("#EF4444"), Color.parseColor("#FEE2E2"))
            key.contains("fruit") || key.contains("veg") || key.contains("grocer") ->
                CategoryBadge("🥦", Color.parseColor("#22C55E"), Color.parseColor("#DCFCE7"))
            key.contains("snack") || key.contains("sweet") ->
                CategoryBadge("🍬", Color.parseColor("#F43F5E"), Color.parseColor("#FFE4E6"))
            key.contains("sport") || key.contains("gym") || key.contains("fit") ->
                CategoryBadge("🏋️", Color.parseColor("#0EA5E9"), Color.parseColor("#E0F2FE"))
            key.contains("digital") || key.contains("tech") || key.contains("game") ->
                CategoryBadge("📷", Color.parseColor("#6366F1"), Color.parseColor("#EEF2FF"))
            key.contains("transfer") ->
                CategoryBadge("⇄", Color.parseColor("#3B82F6"), Color.parseColor("#EFF6FF"))
            else ->
                CategoryBadge("📦", Color.parseColor("#64748B"), Color.parseColor("#F1F5F9"))
        }
    }

    fun badgeForWallet(type: String): CategoryBadge {
        val key = type.trim().lowercase()
        return when {
            key.contains("bank") -> CategoryBadge("🏦", Color.parseColor("#5B9BF3"), Color.parseColor("#E8EFFF"))
            key.contains("cash") -> CategoryBadge("💵", Color.parseColor("#EF767A"), Color.parseColor("#FDECEC"))
            key.contains("card") || key.contains("credit") -> CategoryBadge("💳", Color.parseColor("#6366F1"), Color.parseColor("#ECEEFF"))
            key.contains("saving") -> CategoryBadge("🐷", Color.parseColor("#F59E0B"), Color.parseColor("#FEF6DF"))
            key.contains("invest") -> CategoryBadge("📈", Color.parseColor("#10B981"), Color.parseColor("#E6F9F1"))
            else -> CategoryBadge("👛", Color.parseColor("#8B5CF6"), Color.parseColor("#F3EEFF"))
        }
    }
}
