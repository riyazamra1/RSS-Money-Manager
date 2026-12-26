package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import org.json.JSONObject

data class CategoryBadge(
    val emoji: String,
    val accentColor: Int,
    val softBgColor: Int
)

data class IconSection(
    val title: String,
    val emojis: List<String>
)

object CategoryIconHelper {
    private const val PREFS_NAME = "rss_category_styles"
    private const val KEY_STYLES_JSON = "custom_styles_json"
    private const val KEY_PARENTS_JSON = "category_parents_json"
    private const val KEY_TYPES_JSON = "category_types_json"

    // In-memory cache of persisted custom category styles (key = lowercase category name)
    private val customStyles = mutableMapOf<String, Pair<String, Int>>()
    private val parentCategories = mutableMapOf<String, String>() // childLower -> parentDisplayName
    private val categoryTypes = mutableMapOf<String, String>() // catLower -> "Expense" or "Income"
    private var initialized = false

    val CHART_COLORS = listOf(
        Color.parseColor("#FF9800"), // Vivid Orange
        Color.parseColor("#8B5CF6"), // Vivid Purple
        Color.parseColor("#F59E0B"), // Golden Amber
        Color.parseColor("#0EA5E9"), // Sky Blue
        Color.parseColor("#EC4899"), // Hot Pink
        Color.parseColor("#10B981"), // Emerald Green
        Color.parseColor("#EF4444"), // Coral Red
        Color.parseColor("#6366F1"), // Indigo
        Color.parseColor("#14B8A6"), // Teal
        Color.parseColor("#84CC16")  // Lime Green
    )

    val COLOR_PALETTE = listOf(
        Color.parseColor("#FF9800"), // Orange
        Color.parseColor("#F59E0B"), // Amber Gold
        Color.parseColor("#EF4444"), // Red
        Color.parseColor("#EC4899"), // Magenta Pink
        Color.parseColor("#9C27B0"), // Purple
        Color.parseColor("#6366F1"), // Indigo
        Color.parseColor("#0EA5E9"), // Sky Blue
        Color.parseColor("#2563EB"), // Royal Blue
        Color.parseColor("#06B6D4"), // Cyan
        Color.parseColor("#14B8A6"), // Teal
        Color.parseColor("#10B981"), // Emerald
        Color.parseColor("#65A30D"), // Lime
        Color.parseColor("#F97316"), // Deep Orange
        Color.parseColor("#E11D48"), // Rose
        Color.parseColor("#7C3AED"), // Violet
        Color.parseColor("#64748B")  // Slate
    )

    val ICON_SECTIONS = listOf(
        IconSection(
            "Vegetables & Fruits",
            listOf("🥦", "🥕", "🍅", "🧅", "🧄", "🥔", "🌶️", "🥬", "🥒", "🌽", "🍆", "🍎", "🍌", "🥭", "🍇", "🥥")
        ),
        IconSection(
            "Non-Veg & Seafood",
            listOf("🍗", "🍖", "🥩", "🐟", "🦐", "🦀", "🦑", "🥚", "🥓", "🌭", "🍔", "🥘")
        ),
        IconSection(
            "Food & Drinks",
            listOf("🍽️", "🍛", "🍞", "🍕", "🍰", "🍬", "☕", "🍵", "🧃", "🥤", "🧋", "🥛", "🍹", "💧", "🧊", "🫖")
        ),
        IconSection(
            "Home Needs & Toiletries",
            listOf("🧼", "🧽", "🧴", "🪥", "🧻", "🪣", "🧹", "🧺", "🪒", "🕯️", "💡", "🔋", "🏠", "⚡", "🔥", "🛠️")
        ),
        IconSection(
            "Stationery & Office",
            listOf("✏️", "🖊️", "🖍️", "📏", "📐", "✂️", "📎", "📌", "📓", "📒", "🗂️", "🖨️")
        ),
        IconSection(
            "Shoes, Bags & Fashion",
            listOf("👟", "👞", "👠", "👡", "🥾", "🩴", "👜", "🎒", "💼", "👝", "🧳", "👕", "👗", "👖", "🧥", "🧢")
        ),
        IconSection(
            "Personal & Everyday",
            listOf("🚬", "💈", "💇", "💅", "🕶️", "⌚", "🔑", "☂️", "💄", "💍", "🎁", "🛒")
        ),
        IconSection(
            "Transport & Travel",
            listOf("🚌", "🚗", "🏍️", "🚕", "⛽", "🚆", "✈️", "🚲", "🛣️", "🅿️", "🗺️", "🏨")
        ),
        IconSection(
            "Finance & Work",
            listOf("💰", "💵", "🏦", "💳", "🐷", "📈", "🧾", "🪙", "🤝", "📊", "🔄", "🏷️")
        ),
        IconSection(
            "Health & Wellness",
            listOf("🩺", "🏥", "💊", "🩹", "🏋️", "⚽", "🧘", "🦷", "🏃", "🚴", "❤️", "🌡️")
        ),
        IconSection(
            "Family, Education & Fun",
            listOf("👨‍👩‍👧", "👶", "🎓", "📚", "🕌", "🎮", "🎬", "🎵", "📷", "📱", "💻", "🐾")
        )
    )

    val AVAILABLE_EMOJIS: List<String> = ICON_SECTIONS.flatMap { it.emojis }.distinct()

    private val KEYWORD_ICON_CATALOG: List<Pair<List<String>, String>> = listOf(
        // Stationery
        listOf("stationery", "stationary", "pencil", "eraser", "sharpener", "school supply") to "✏️",
        listOf("pen", "ballpoint", "marker", "highlighter", "ink") to "🖊️",
        listOf("crayon", "color", "colour", "paint", "drawing", "art") to "🖍️",
        listOf("ruler", "scale", "geometry") to "📏",
        listOf("scissor", "scissors", "cutter") to "✂️",
        listOf("notebook", "diary", "exercise book", "copy", "journal", "paper", "a4") to "📓",
        listOf("file", "folder", "binder", "clip", "stapler", "office") to "🗂️",
        listOf("printer", "print", "photocopy", "xerox", "toner") to "🖨️",
        // Vegetables & Fruits
        listOf("vegetable", "vegetables", "veg", "veggie", "broccoli", "greens", "salad") to "🥦",
        listOf("carrot") to "🥕",
        listOf("tomato") to "🍅",
        listOf("onion", "shallot") to "🧅",
        listOf("garlic", "ginger") to "🧄",
        listOf("potato", "chips") to "🥔",
        listOf("chilli", "chili", "pepper", "spicy") to "🌶️",
        listOf("cabbage", "spinach", "lettuce", "leaf", "leaves") to "🥬",
        listOf("cucumber", "beans", "okra", "peas") to "🥒",
        listOf("corn", "maize") to "🌽",
        listOf("brinjal", "eggplant") to "🍆",
        listOf("apple", "fruit", "fruits") to "🍎",
        listOf("banana", "plantain") to "🍌",
        listOf("mango") to "🥭",
        listOf("grape", "grapes") to "🍇",
        listOf("coconut", "king coconut", "thambili") to "🥥",
        // Non-Veg
        listOf("non veg", "non-veg", "nonveg", "chicken", "broiler", "drumstick", "kfc") to "🍗",
        listOf("meat", "mutton", "beef", "lamb", "steak", "butcher") to "🥩",
        listOf("fish", "tuna", "salmon", "seafood", "dry fish", "sprats") to "🐟",
        listOf("prawn", "shrimp") to "🦐",
        listOf("crab", "lobster") to "🦀",
        listOf("squid", "cuttlefish", "octopus") to "🦑",
        listOf("sausage", "hotdog", "meatball") to "🌭",
        listOf("egg", "eggs") to "🥚",
        // Drinks
        listOf("drink", "drinks", "soda", "cola", "coke", "pepsi", "sprite", "fanta", "soft drink", "cold drink") to "🥤",
        listOf("juice", "orange juice", "mango juice", "pack juice") to "🧃",
        listOf("beverage", "beverages", "cocktail", "mocktail", "faluda", "smoothie") to "🍹",
        listOf("coffee", "espresso", "latte", "cappuccino", "nescafe") to "☕",
        listOf("tea", "chai", "green tea", "milk tea") to "🍵",
        listOf("milk", "dairy", "curd", "yogurt", "lassi", "milo") to "🥛",
        listOf("boba", "bubble tea", "shake", "milkshake") to "🧋",
        listOf("water", "mineral water", "drinking water") to "💧",
        // Home Needs & Soap / Toiletries
        listOf("soap", "bath soap", "handwash", "hand wash", "lux", "lifebuoy", "dettol", "detergent", "washing") to "🧼",
        listOf("shampoo", "conditioner", "lotion", "cream", "moisturizer", "face wash", "body wash", "oil", "perfume", "deodorant") to "🧴",
        listOf("sponge", "dishwash", "vim", "scrubber") to "🧽",
        listOf("toothbrush", "toothpaste", "dental", "mouthwash") to "🪥",
        listOf("tissue", "toilet paper", "napkin", "diaper", "pampers", "sanitary") to "🧻",
        listOf("broom", "mop", "clean", "cleaning", "home need", "home needs", "household") to "🧹",
        listOf("bucket", "tub") to "🪣",
        listOf("laundry", "clothes wash", "ironing") to "🧺",
        listOf("razor", "shave", "shaving") to "🪒",
        listOf("bulb", "led", "light", "lamp") to "💡",
        listOf("battery", "cell", "charger") to "🔋",
        listOf("candle", "incense", "mosquito", "coil", "repellent") to "🕯️",
        // Cigarette & Personal
        listOf("cigarette", "cigarettes", "cigar", "smoke", "smoking", "tobacco", "vape", "gold leaf", "dunhill", "benson", "lighter") to "🚬",
        listOf("barber", "haircut", "salon", "grooming") to "💈",
        listOf("umbrella", "raincoat") to "☂️",
        listOf("watch", "clock") to "⌚",
        listOf("glasses", "sunglass", "spectacles") to "🕶️",
        // Shoes & Bags
        listOf("shoe", "shoes", "sneaker", "sneakers", "trainer", "footwear", "sport shoe") to "👟",
        listOf("leather shoe", "formal shoe", "office shoe") to "👞",
        listOf("heel", "heels", "ladies shoe") to "👠",
        listOf("sandal", "sandals") to "👡",
        listOf("boot", "boots") to "🥾",
        listOf("slipper", "slippers", "flip flop", "chappal", "bata") to "🩴",
        listOf("bag", "bags", "handbag", "purse", "tote", "shopping bag") to "👜",
        listOf("backpack", "school bag", "rucksack", "college bag") to "🎒",
        listOf("briefcase", "office bag", "laptop bag") to "💼",
        listOf("suitcase", "luggage", "travel bag", "trolley") to "🧳",
        listOf("shirt", "tshirt", "cloth", "clothes", "clothing", "uniform", "fashion") to "👕",
        listOf("dress", "saree", "frock", "abaya") to "👗",
        listOf("jeans", "pant", "pants", "trouser", "shorts") to "👖",
        listOf("cap", "hat") to "🧢"
    )

    fun init(context: Context) {
        if (initialized) return
        reloadFromPrefs(context)
    }

    fun reloadFromPrefs(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_STYLES_JSON, null)
        customStyles.clear()
        parentCategories.clear()
        categoryTypes.clear()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val entry = obj.optJSONObject(k) ?: continue
                    val emoji = entry.optString("emoji").trim()
                    val color = entry.optInt("color", 0)
                    if (emoji.isNotEmpty() && color != 0) {
                        customStyles[k.lowercase()] = emoji to color
                    }
                }
            }
        }
        prefs.getString(KEY_PARENTS_JSON, null)?.let { pRaw ->
            runCatching {
                val obj = JSONObject(pRaw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k).trim()
                    if (v.isNotBlank()) parentCategories[k.lowercase()] = v
                }
            }
        }
        prefs.getString(KEY_TYPES_JSON, null)?.let { tRaw ->
            runCatching {
                val obj = JSONObject(tRaw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k).trim()
                    if (v.isNotBlank()) categoryTypes[k.lowercase()] = v
                }
            }
        }
        initialized = true
    }

    private fun scopedCategoryKey(categoryName: String, type: String?): String {
        val nameKey = categoryName.trim().lowercase()
        val typeKey = type?.trim()?.lowercase().orEmpty()
        return if (typeKey == "income" || typeKey == "expense") "$typeKey::$nameKey" else nameKey
    }

    private const val NO_PARENT_SENTINEL = "__rss_no_parent__"

    fun getParentCategory(context: Context, categoryName: String, type: String? = null): String {
        init(context)
        if (!type.isNullOrBlank()) {
            val scopedValue = parentCategories[scopedCategoryKey(categoryName, type)]
            if (scopedValue == NO_PARENT_SENTINEL) return ""
            if (!scopedValue.isNullOrBlank()) return scopedValue
        }
        return parentCategories[categoryName.trim().lowercase()].orEmpty()
    }

    fun setParentCategory(context: Context, categoryName: String, parentName: String, type: String? = null) {
        init(context)
        val key = scopedCategoryKey(categoryName, type)
        if (key.isEmpty()) return
        if (parentName.isBlank() || parentName.equals(categoryName, ignoreCase = true)) {
            if (type.isNullOrBlank()) parentCategories.remove(key) else parentCategories[key] = NO_PARENT_SENTINEL
        } else parentCategories[key] = parentName.trim()
        persistMeta(context)
    }

    fun getCategoryType(context: Context, categoryName: String): String {
        init(context)
        val stored = categoryTypes[categoryName.trim().lowercase()]
        if (!stored.isNullOrBlank()) return stored
        val lower = categoryName.trim().lowercase()
        return if (lower in listOf("salary", "bonus", "allowance", "commission", "freelance", "interest", "dividend", "refund", "gift received")) {
            "Income"
        } else {
            "Expense"
        }
    }

    fun setCategoryType(context: Context, categoryName: String, type: String, scopeType: String? = null) {
        init(context)
        val key = scopedCategoryKey(categoryName, scopeType)
        if (key.isEmpty()) return
        categoryTypes[key] = if (type.equals("Income", ignoreCase = true)) "Income" else "Expense"
        persistMeta(context)
    }

    private fun persistMeta(context: Context) {
        val parentsObj = JSONObject()
        parentCategories.forEach { (k, v) -> parentsObj.put(k, v) }
        val typesObj = JSONObject()
        categoryTypes.forEach { (k, v) -> typesObj.put(k, v) }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PARENTS_JSON, parentsObj.toString())
            .putString(KEY_TYPES_JSON, typesObj.toString())
            .apply()
    }

    fun saveCustomStyle(context: Context, categoryName: String, emoji: String, accentColor: Int, type: String? = null) {
        init(context)
        val key = scopedCategoryKey(categoryName, type)
        if (key.isEmpty()) return
        customStyles[key] = emoji to accentColor
        persistStyles(context)
    }

    fun renameCustomStyle(context: Context, oldName: String, newName: String, type: String? = null) {
        init(context)
        val oldKey = scopedCategoryKey(oldName, type)
        val newKey = scopedCategoryKey(newName, type)
        val existing = customStyles.remove(oldKey)
        if (existing != null && newKey.isNotEmpty()) {
            customStyles[newKey] = existing
            persistStyles(context)
        }
        val oldParent = parentCategories.remove(oldKey)
        if (oldParent != null && newKey.isNotEmpty()) parentCategories[newKey] = oldParent
        val oldType = categoryTypes.remove(oldKey)
        if (oldType != null && newKey.isNotEmpty()) categoryTypes[newKey] = oldType
        persistMeta(context)
    }

    fun deleteCustomStyle(context: Context, categoryName: String, type: String? = null) {
        init(context)
        val key = scopedCategoryKey(categoryName, type)
        if (customStyles.remove(key) != null) persistStyles(context)
        parentCategories.remove(key)
        categoryTypes.remove(key)
        persistMeta(context)
    }

    private fun persistStyles(context: Context) {
        val root = JSONObject()
        customStyles.forEach { (k, pair) ->
            root.put(k, JSONObject().apply {
                put("emoji", pair.first)
                put("color", pair.second)
            })
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STYLES_JSON, root.toString())
            .apply()
    }

    fun softTintFromAccent(accentColor: Int): Int {
        val r = (Color.red(accentColor) * 0.16f + 255 * 0.84f).toInt().coerceIn(0, 255)
        val g = (Color.green(accentColor) * 0.16f + 255 * 0.84f).toInt().coerceIn(0, 255)
        val b = (Color.blue(accentColor) * 0.16f + 255 * 0.84f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun colorfulBadgeDrawable(badge: CategoryBadge, solidVibrant: Boolean = true): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (solidVibrant) {
                setColor(badge.accentColor)
            } else {
                setColor(badge.softBgColor)
                setStroke(2, badge.accentColor)
            }
        }
    }

    fun badgeForCategory(category: String, context: Context? = null, type: String? = null): CategoryBadge {
        if (context != null && !initialized) init(context)
        val key = category.trim().lowercase()
        val scoped = if (type.isNullOrBlank()) null else customStyles[scopedCategoryKey(category, type)]
        val custom = scoped ?: customStyles[key]
        if (custom != null) return CategoryBadge(custom.first, custom.second, softTintFromAccent(custom.second))
        return suggestBadgeForName(category)
    }

    fun badgeForItem(itemName: String): CategoryBadge = suggestBadgeForName(itemName)

    fun isGenericFallbackBadge(badge: CategoryBadge): Boolean = badge.emoji == "🏷️"

    /**
     * Searches the rich local keyword icon catalog for matching colorful icons.
     */
    fun searchLocalIcons(query: String, limit: Int = 12): List<String> {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return emptyList()
        val results = linkedSetOf<String>()
        val direct = suggestBadgeForName(clean)
        if (!isGenericFallbackBadge(direct)) {
            results.add(direct.emoji)
        }
        KEYWORD_ICON_CATALOG.forEach { (keywords, emoji) ->
            if (keywords.any { kw -> clean.contains(kw) || kw.contains(clean) }) {
                results.add(emoji)
            }
        }
        return results.take(limit)
    }

    /**
     * Automatically suggests the best matching colorful icon and vibrant color for any category
     * or item name as the user types.
     */
    fun suggestBadgeForName(name: String): CategoryBadge {
        val key = name.trim().lowercase()
        return when {
            // Cigarette & smoking (check before personal/generic)
            key.contains("cigarette") || key.contains("cigar") || key.contains("smoke") ||
                key.contains("tobacco") || key.contains("vape") || key.contains("gold leaf") ||
                key.contains("dunhill") || key.contains("benson") ->
                badge("🚬", "#F97316")

            // Soap, toiletries & home needs
            key.contains("soap") || key.contains("handwash") || key.contains("hand wash") ||
                key.contains("detergent") || key.contains("washing powder") || key.contains("lifebuoy") ||
                key.contains("dettol") || key.contains("lux") ->
                badge("🧼", "#06B6D4")
            key.contains("shampoo") || key.contains("lotion") || key.contains("cream") ||
                key.contains("perfume") || key.contains("deodorant") || key.contains("face wash") ||
                key.contains("body wash") ->
                badge("🧴", "#EC4899")
            key.contains("toothpaste") || key.contains("toothbrush") || key.contains("dental") ->
                badge("🪥", "#0EA5E9")
            key.contains("tissue") || key.contains("toilet paper") || key.contains("diaper") || key.contains("pampers") ->
                badge("🧻", "#14B8A6")
            key.contains("dishwash") || key.contains("sponge") || key.contains("scrubber") ->
                badge("🧽", "#F59E0B")
            key.contains("home need") || key.contains("household") || key.contains("broom") ||
                key.contains("mop") || key.contains("clean") ->
                badge("🧹", "#8B5CF6")
            key.contains("laundry") || key.contains("ironing") ->
                badge("🧺", "#6366F1")
            key.contains("bulb") || key.contains("lamp") || key.contains("light") ->
                badge("💡", "#F59E0B")
            key.contains("battery") || key.contains("charger") ->
                badge("🔋", "#10B981")

            // Stationery & Office
            key.contains("stationery") || key.contains("stationary") || key.contains("pencil") ||
                key.contains("eraser") || key.contains("sharpener") ->
                badge("✏️", "#6366F1")
            key.contains("pen") || key.contains("marker") || key.contains("highlighter") ||
                Regex("\\bink\\b").containsMatchIn(key) ->
                badge("🖊️", "#2563EB")
            key.contains("notebook") || key.contains("diary") || key.contains("paper") || key.contains("exercise book") ->
                badge("📓", "#0EA5E9")
            key.contains("scissor") || key.contains("cutter") ->
                badge("✂️", "#EF4444")
            key.contains("ruler") || key.contains("scale") || key.contains("geometry") ->
                badge("📏", "#F59E0B")
            key.contains("crayon") || key.contains("paint") || key.contains("drawing") ->
                badge("🖍️", "#EC4899")
            key.contains("folder") || key.contains("file") || key.contains("stapler") || key.contains("office") ->
                badge("🗂️", "#14B8A6")
            key.contains("print") || key.contains("photocopy") || key.contains("xerox") ->
                badge("🖨️", "#64748B")

            // Shoes & Bags
            key.contains("slipper") || key.contains("flip flop") || key.contains("chappal") ->
                badge("🩴", "#06B6D4")
            key.contains("sandal") ->
                badge("👡", "#EC4899")
            key.contains("heel") ->
                badge("👠", "#E11D48")
            key.contains("boot") ->
                badge("🥾", "#92400E")
            key.contains("shoe") || key.contains("sneaker") || key.contains("footwear") || key.contains("bata") ->
                badge("👟", "#2563EB")
            key.contains("backpack") || key.contains("school bag") ->
                badge("🎒", "#F97316")
            key.contains("luggage") || key.contains("suitcase") || key.contains("trolley") ->
                badge("🧳", "#0EA5E9")
            key.contains("briefcase") || key.contains("laptop bag") ->
                badge("💼", "#4F46E5")
            key.contains("bag") || key.contains("handbag") || key.contains("purse") || key.contains("tote") ->
                badge("👜", "#9333EA")

            // Non-Veg (check before generic "veg" so "non veg" never matches vegetables!)
            key.contains("non veg") || key.contains("non-veg") || key.contains("nonveg") ||
                key.contains("chicken") || key.contains("drumstick") || key.contains("kfc") ->
                badge("🍗", "#EA580C")
            key.contains("mutton") || key.contains("beef") || key.contains("meat") ||
                key.contains("steak") || key.contains("lamb") ->
                badge("🥩", "#DC2626")
            key.contains("prawn") || key.contains("shrimp") ->
                badge("🦐", "#F97316")
            key.contains("crab") || key.contains("lobster") ->
                badge("🦀", "#EF4444")
            key.contains("squid") || key.contains("cuttlefish") ->
                badge("🦑", "#EC4899")
            key.contains("fish") || key.contains("tuna") || key.contains("salmon") || key.contains("seafood") ->
                badge("🐟", "#0284C7")
            key.contains("egg") ->
                badge("🥚", "#F59E0B")

            // Specific Vegetables & Fruits
            key.contains("carrot") ->
                badge("🥕", "#F97316")
            key.contains("tomato") ->
                badge("🍅", "#EF4444")
            key.contains("onion") ->
                badge("🧅", "#9333EA")
            key.contains("garlic") || key.contains("ginger") ->
                badge("🧄", "#D97706")
            key.contains("potato") ->
                badge("🥔", "#CA8A04")
            key.contains("chilli") || key.contains("chili") || key.contains("pepper") ->
                badge("🌶️", "#DC2626")
            key.contains("cabbage") || key.contains("spinach") || key.contains("lettuce") ->
                badge("🥬", "#16A34A")
            key.contains("cucumber") || key.contains("beans") ->
                badge("🥒", "#22C55E")
            key.contains("corn") ->
                badge("🌽", "#EAB308")
            key.contains("brinjal") || key.contains("eggplant") ->
                badge("🍆", "#7C3AED")
            key.contains("banana") ->
                badge("🍌", "#EAB308")
            key.contains("mango") ->
                badge("🥭", "#F59E0B")
            key.contains("coconut") || key.contains("thambili") ->
                badge("🥥", "#16A34A")
            key.contains("apple") || key.contains("fruit") ->
                badge("🍎", "#EF4444")
            key.contains("veg") || key.contains("grocer") || key.contains("market") ->
                badge("🥦", "#16A34A")

            // Drinks & Beverages
            key.contains("coffee") || key.contains("cafe") || key.contains("espresso") || key.contains("latte") ->
                badge("☕", "#92400E")
            key.contains("tea") || key.contains("chai") ->
                badge("🍵", "#16A34A")
            key.contains("juice") ->
                badge("🧃", "#F97316")
            key.contains("milk") || key.contains("curd") || key.contains("yogurt") || key.contains("milo") ->
                badge("🥛", "#0EA5E9")
            key.contains("soda") || key.contains("cola") || key.contains("coke") ||
                key.contains("pepsi") || key.contains("sprite") || key.contains("fanta") ||
                key.contains("soft drink") || key.contains("cold drink") || key.contains("drink") ->
                badge("🥤", "#EF4444")
            key.contains("beverage") || key.contains("faluda") || key.contains("smoothie") ->
                badge("🍹", "#F97316")

            // Food & Meals
            key.contains("breakfast") || key.contains("lunch") || key.contains("dinner") ||
                key.contains("food") || key.contains("dining") || key.contains("meal") ||
                key.contains("eat") || key.contains("restaurant") ->
                badge("🍽️", "#F59E0B")
            key.contains("curry") || key.contains("rice") || key.contains("biryani") || key.contains("kottu") ->
                badge("🍛", "#F97316")
            key.contains("bread") || key.contains("bakery") || key.contains("bun") || key.contains("roti") ->
                badge("🍞", "#D97706")
            key.contains("pizza") ->
                badge("🍕", "#EF4444")
            key.contains("burger") ->
                badge("🍔", "#EA580C")
            key.contains("toffee") || key.contains("kaju") || key.contains("snack") ||
                key.contains("sweet") || key.contains("chocolate") || key.contains("cake") ->
                badge("🍬", "#E11D48")

            // Utilities & Home
            key.contains("gas") || key.contains("cylinder") ->
                badge("🔥", "#EF4444")
            key.contains("house") || key.contains("home") || key.contains("rent") ->
                badge("🏠", "#8B5CF6")
            key.contains("electric") || key.contains("power") || key.contains("ceb") ->
                badge("⚡", "#F59E0B")
            key.contains("water") ->
                badge("💧", "#0EA5E9")
            key.contains("wifi") || key.contains("internet") || key.contains("broadband") || key.contains("data") ->
                badge("📶", "#2563EB")
            key.contains("mobitel") || key.contains("dialog") || key.contains("airtel") ||
                key.contains("hutch") || key.contains("phone") || key.contains("mobile") || key.contains("reload") ->
                badge("📱", "#10B981")
            key.contains("bill") || key.contains("util") || key.contains("tax") ->
                badge("🧾", "#14B8A6")

            // Transport & Travel
            key.contains("bus") || key.contains("transport") || key.contains("trans") ||
                key.contains("work") || key.contains("commute") ->
                badge("🚌", "#EC4899")
            key.contains("car") || key.contains("taxi") || key.contains("uber") || key.contains("pickme") || key.contains("tuk") ->
                badge("🚕", "#F59E0B")
            key.contains("fuel") || key.contains("petrol") || key.contains("diesel") ->
                badge("⛽", "#EF4444")
            key.contains("travel") || key.contains("flight") || key.contains("trip") || key.contains("hotel") ->
                badge("✈️", "#0EA5E9")

            // Shopping & Fashion
            key.contains("shop") || key.contains("super") || key.contains("mall") ->
                badge("🛒", "#9C27B0")
            key.contains("dress") || key.contains("saree") ->
                badge("👗", "#EC4899")
            key.contains("jeans") || key.contains("pant") || key.contains("trouser") ->
                badge("👖", "#2563EB")
            key.contains("cloth") || key.contains("shirt") || key.contains("fashion") || key.contains("uniform") ->
                badge("👕", "#0284C7")
            key.contains("gift") || key.contains("present") || key.contains("party") ->
                badge("🎁", "#F59E0B")

            // Finance
            key.contains("salary") || key.contains("income") || key.contains("wage") || key.contains("pay") ->
                badge("💰", "#10B981")
            key.contains("bonus") || key.contains("tip") || key.contains("profit") || key.contains("commission") ->
                badge("💵", "#7C3AED")
            key.contains("loan") || key.contains("repay") || key.contains("finance") || key.contains("emi") || key.contains("installment") ->
                badge("🔄", "#65A30D")
            key.contains("credit") || key.contains("card") || key.contains("debt") ->
                badge("💳", "#0EA5E9")
            key.contains("bank") || key.contains("saving") || key.contains("deposit") ->
                badge("🏦", "#2563EB")

            // Health, Education, Family, Fun
            key.contains("clinic") || key.contains("doctor") || key.contains("hospital") || key.contains("health") || key.contains("med") ->
                badge("🩺", "#EF4444")
            key.contains("pharmacy") || key.contains("drug") || key.contains("tablet") ->
                badge("💊", "#E11D48")
            key.contains("school") || key.contains("class") || key.contains("tuition") || key.contains("book") || key.contains("educat") ->
                badge("🎓", "#6366F1")
            key.contains("madrasa") || key.contains("mosque") || key.contains("charity") || key.contains("zakat") || key.contains("donat") ->
                badge("🕌", "#10B981")
            key.contains("kid") || key.contains("child") || key.contains("baby") || key.contains("razeen") || key.contains("raashed") || key.contains("family") ->
                badge("👨‍👩‍👧", "#F97316")
            key.contains("barber") || key.contains("haircut") || key.contains("salon") ->
                badge("💈", "#0EA5E9")
            key.contains("personal") || key.contains("riyaz") || key.contains("self") ->
                badge("🌟", "#FF9800")
            key.contains("sport") || key.contains("gym") || key.contains("fit") ->
                badge("🏋️", "#0EA5E9")
            key.contains("digital") || key.contains("tech") || key.contains("laptop") || key.contains("computer") ->
                badge("💻", "#6366F1")
            key.contains("game") || key.contains("movie") || key.contains("music") || key.contains("entertain") ->
                badge("🎮", "#9C27B0")
            key.contains("pet") || key.contains("dog") || key.contains("cat") ->
                badge("🐾", "#F59E0B")
            key.contains("transfer") ->
                badge("⇄", "#3B82F6")
            else -> {
                // Deterministic vibrant color based on name hash so every custom category is colorful!
                val color = if (key.isEmpty()) Color.parseColor("#0EA5E9")
                else COLOR_PALETTE[(key.hashCode() and 0x7FFFFFFF) % COLOR_PALETTE.size]
                CategoryBadge("🏷️", color, softTintFromAccent(color))
            }
        }
    }

    val WALLET_ICONS = listOf(
        "💵", "🏦", "💳", "🐷", "👛", "💰", "🪙", "📈",
        "📱", "🧾", "💎", "🏛️", "💼", "🛡️", "🪙", "🌍",
        "🏠", "🚗", "🎓", "✈️", "🎁", "🛒", "⚡", "🌟"
    ).distinct()

    fun badgeForWallet(typeOrName: String, customEmoji: String = "", customColor: Int = 0): CategoryBadge {
        if (customEmoji.isNotBlank() && customColor != 0) {
            return CategoryBadge(customEmoji, customColor, softTintFromAccent(customColor))
        }
        val base = defaultBadgeForWallet(typeOrName)
        val resolvedEmoji = customEmoji.ifBlank { base.emoji }
        val resolvedColor = if (customColor != 0) customColor else base.accentColor
        return CategoryBadge(resolvedEmoji, resolvedColor, softTintFromAccent(resolvedColor))
    }

    private fun defaultBadgeForWallet(typeOrName: String): CategoryBadge {
        val key = typeOrName.trim().lowercase()
        return when {
            key.contains("cash") -> badge("💵", "#FF5722")
            key.contains("commercial") || key.contains("bank") || key.contains("boc") || key.contains("nsb") || key.contains("frimi") ->
                badge("🏦", "#03A9F4")
            key.contains("saving") || key.contains("till") || key.contains("roundup") ->
                badge("🐷", "#E91E63")
            key.contains("credit") || key.contains("genie") || key.contains("card") || key.contains("loan") ->
                badge("💳", "#F44336")
            key.contains("payable") || key.contains("debt") ->
                badge("🧾", "#607D8B")
            key.contains("invest") ->
                badge("📈", "#10B981")
            key.contains("mobile") ->
                badge("📱", "#8B5CF6")
            else -> badge("👛", "#7C3AED")
        }
    }

    private fun badge(emoji: String, hexColor: String): CategoryBadge {
        val color = Color.parseColor(hexColor)
        return CategoryBadge(emoji, color, softTintFromAccent(color))
    }

    val DEFAULT_CATEGORIES: List<String> = listOf(
        "Dining", "Beverages", "Transport", "House Expenses",
        "Bills", "Shopping", "Groceries", "Health",
        "Sports", "Digital", "Salary", "Other"
    )

    fun isDefaultCategory(categoryName: String): Boolean {
        val trimmed = categoryName.trim()
        return trimmed.isNotEmpty() && DEFAULT_CATEGORIES.any { it.equals(trimmed, ignoreCase = true) }
    }

    fun loadOrderedCategories(context: Context, type: String? = null): List<String> {
        val prefs = context.applicationContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        val legacyRaw = prefs.getString("categories", prefs.getString("categories_json", null))
        val legacy = mutableListOf<String>()
        if (!legacyRaw.isNullOrBlank()) runCatching {
            val arr = org.json.JSONArray(legacyRaw)
            for (i in 0 until arr.length()) {
                val c = arr.optString(i).trim()
                if (c.isNotEmpty() && !legacy.any { it.equals(c, true) }) legacy.add(c)
            }
        }
        val normalized = when {
            type.equals("Income", true) -> "income"
            type.equals("Expense", true) -> "expense"
            else -> null
        }
        if (normalized == null) return if (legacy.isNotEmpty()) legacy else DEFAULT_CATEGORIES.toList()
        val typedRaw = prefs.getString("categories_${normalized}_json", null)
        if (!typedRaw.isNullOrBlank()) {
            val typed = mutableListOf<String>()
            runCatching {
                val arr = org.json.JSONArray(typedRaw)
                for (i in 0 until arr.length()) {
                    val c = arr.optString(i).trim()
                    if (c.isNotEmpty() && !typed.any { it.equals(c, true) }) typed.add(c)
                }
            }
            return typed
        }
        val label = if (normalized == "income") "Income" else "Expense"
        val migrated = if (legacy.isNotEmpty()) legacy.filter { getCategoryType(context, it).equals(label, true) }
            else DEFAULT_CATEGORIES.filter { getCategoryType(context, it).equals(label, true) }
        saveOrderedCategories(context, migrated, label)
        return migrated
    }

    fun saveOrderedCategories(context: Context, categories: List<String>, type: String? = null) {
        val cleaned = categories.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        val json = org.json.JSONArray(cleaned).toString()
        val edit = context.applicationContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit()
        when {
            type.equals("Income", true) -> edit.putString("categories_income_json", json)
            type.equals("Expense", true) -> edit.putString("categories_expense_json", json)
            else -> edit.putString("categories", json).putString("categories_json", json)
        }
        edit.apply()
    }

    fun formatCategoryWithParent(context: Context, categoryName: String, type: String? = null): String {
        val clean = categoryName.trim()
        if (clean.isEmpty()) return ""
        val parent = getParentCategory(context, clean, type)
        return if (parent.isNotBlank()) "$parent › $clean" else clean
    }

    /**
     * Resolves the best matching Expense category (and subcategory) for a transfer fee
     * charged on [fromWallet].
     * Example: if wallet is "Commercial Bank" and category "Bank › Commercial Bank" exists,
     * returns "Commercial Bank" (preserving its "Bank" parent subcategory).
     */
    fun resolveTransferFeeCategory(
        context: Context,
        fromWallet: String,
        orderedCategories: List<String> = loadOrderedCategories(context)
    ): String {
        init(context)
        val cleanWallet = fromWallet.trim()
        if (cleanWallet.isNotEmpty()) {
            // 1. Exact category match for source wallet name (e.g., "Commercial Bank")
            orderedCategories.firstOrNull { it.equals(cleanWallet, ignoreCase = true) }?.let { return it }
            // Check parent-mapped children even if temporarily unlisted
            parentCategories.keys.firstOrNull { it.equals(cleanWallet, ignoreCase = true) }?.let { return cleanWallet }

            // 2. Partial match prioritizing categories that have a parent (subcategories)
            orderedCategories.firstOrNull { cat ->
                getParentCategory(context, cat).isNotBlank() &&
                    (cat.contains(cleanWallet, ignoreCase = true) || cleanWallet.contains(cat, ignoreCase = true))
            }?.let { return it }

            orderedCategories.firstOrNull { cat ->
                cat.contains(cleanWallet, ignoreCase = true) ||
                    (cleanWallet.length >= 4 && cleanWallet.contains(cat, ignoreCase = true))
            }?.let { return it }
        }

        // 3. Existing Transfer Fee / Bank Fee category if present
        orderedCategories.firstOrNull {
            it.equals("Transfer Fee", ignoreCase = true) || it.equals("Bank Fee", ignoreCase = true)
        }?.let { return it }

        return "Transfer Fee"
    }
}
