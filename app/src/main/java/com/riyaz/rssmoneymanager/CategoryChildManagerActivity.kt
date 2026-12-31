package com.riyaz.rssmoneymanager

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CategoryChildManagerActivity : AppCompatActivity() {
    private lateinit var parentName: String
    private lateinit var categoryType: String
    private lateinit var list: RecyclerView
    private lateinit var adapter: ChildAdapter
    private val children = mutableListOf<String>()
    private val activeOverlays = mutableListOf<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        parentName = intent.getStringExtra(EXTRA_PARENT).orEmpty()
        categoryType = intent.getStringExtra(EXTRA_TYPE).orEmpty().ifBlank { "Expense" }
        if (parentName.isBlank()) { finish(); return }
        val surfaceColor = ContextCompat.getColor(this, R.color.rss_surface)
        val textColor = ContextCompat.getColor(this, R.color.rss_text)
        val mutedColor = ContextCompat.getColor(this, R.color.rss_muted)
        val borderColor = ContextCompat.getColor(this, R.color.rss_card_border)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(surfaceColor) }
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        toolbar.addView(TextView(this).apply { text = "←"; textSize = 25f; gravity = Gravity.CENTER; setTextColor(textColor); layoutParams = LinearLayout.LayoutParams(dp(44), dp(48)); setOnClickListener { finish() } })
        toolbar.addView(TextView(this).apply { text = parentName; textSize = 19f; setTypeface(null, Typeface.BOLD); setTextColor(textColor); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        toolbar.addView(TextView(this).apply { text = "+"; textSize = 28f; gravity = Gravity.CENTER; setTextColor(textColor); layoutParams = LinearLayout.LayoutParams(dp(44), dp(48)); setOnClickListener { addChild() } })
        root.addView(toolbar)
        root.addView(View(this).apply { setBackgroundColor(borderColor); layoutParams = LinearLayout.LayoutParams(-1, dp(1)) })
        list = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@CategoryChildManagerActivity); setPadding(dp(12), dp(8), dp(12), dp(8)); clipToPadding = false }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        adapter = ChildAdapter()
        list.adapter = adapter
        val callback = object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = vh.bindingAdapterPosition; val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                val item = children.removeAt(from); children.add(to, item); adapter.notifyItemMoved(from, to); return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit
            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) { super.clearView(rv, vh); saveOrder() }
        }
        ItemTouchHelper(callback).attachToRecyclerView(list)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeOverlays.isNotEmpty()) {
                    val top = activeOverlays.removeAt(activeOverlays.lastIndex)
                    (top.parent as? android.view.ViewGroup)?.removeView(top)
                } else {
                    finish()
                }
            }
        })
        loadChildren()
    }

    override fun onResume() { super.onResume(); if (::adapter.isInitialized) loadChildren() }

    private fun loadChildren() {
        children.clear()
        children.addAll(CategoryIconHelper.loadOrderedCategories(this, categoryType).filter {
            CategoryIconHelper.getParentCategory(this, it, categoryType).equals(parentName, true)
        })
        adapter.notifyDataSetChanged()
    }

    private fun saveOrder() {
        val all = CategoryIconHelper.loadOrderedCategories(this, categoryType).toMutableList()
        val slots = all.indices.filter { CategoryIconHelper.getParentCategory(this, all[it], categoryType).equals(parentName, true) }
        slots.forEachIndexed { index, slot -> all[slot] = children[index] }
        CategoryIconHelper.saveOrderedCategories(this, all, categoryType)
        RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
    }

    private fun addChild() {
        val root = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
        val input = IconColorPickerHelper.styledEditText(this, "Child category name")
        lateinit var handle: IconColorPickerHelper.FullScreenOverlayHandle
        handle = IconColorPickerHelper.openFullScreenOverlay(
            context = this,
            root = root,
            activeOverlays = activeOverlays,
            title = "Add child category",
            screenTag = "add_child_category_fullscreen",
            bottomButtonLabel = "Save",
            onBottomButton = {
                val name = input.text.toString().trim()
                val all = CategoryIconHelper.loadOrderedCategories(this, categoryType).toMutableList()
                if (name.isBlank() || all.any { it.equals(name, true) }) {
                    Toast.makeText(this, "Enter a unique category name", Toast.LENGTH_SHORT).show()
                } else {
                    all.add(name)
                    CategoryIconHelper.setCategoryType(this, name, categoryType, categoryType)
                    CategoryIconHelper.setParentCategory(this, name, parentName, categoryType)
                    CategoryIconHelper.saveOrderedCategories(this, all, categoryType)
                    RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
                    handle.dismiss()
                    loadChildren()
                }
            },
            elevationDp = 42f
        )
        handle.content.addView(input)
    }

    private fun editChild(name: String) {
        startActivity(Intent(this, CategoryManagerActivity::class.java).apply {
            putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, false)
            putExtra(CategoryManagerActivity.EXTRA_INITIAL_TYPE, categoryType)
            putExtra(CategoryManagerActivity.EXTRA_EDIT_CATEGORY, name)
        })
    }

    private fun deleteChild(name: String) {
        IconColorPickerHelper.showActionConfirm(
            context = this,
            icon = "🗑️",
            title = "Delete child category?",
            message = "Delete '$name'?",
            confirmLabel = "Delete",
            danger = true
        ) {
            lifecycleScope.launch {
                val used = withContext(Dispatchers.IO) {
                    AppDatabase.getInstance(applicationContext).transactionDao().getAllTransactionsSnapshot()
                        .any { it.category.equals(name, true) && it.type.equals(categoryType, true) }
                }
                if (used) { Toast.makeText(this@CategoryChildManagerActivity, "Cannot delete: transactions use this category.", Toast.LENGTH_LONG).show(); return@launch }
                val all = CategoryIconHelper.loadOrderedCategories(this@CategoryChildManagerActivity, categoryType).toMutableList()
                all.removeAll { it.equals(name, true) }
                CategoryIconHelper.deleteCustomStyle(this@CategoryChildManagerActivity, name, categoryType)
                CategoryIconHelper.saveOrderedCategories(this@CategoryChildManagerActivity, all, categoryType)
                RssCoreSyncManager.markLocalDataChanged(applicationContext, triggerPush = true)
                loadChildren()
            }
        }
    }

    private inner class ChildAdapter : RecyclerView.Adapter<ChildAdapter.Holder>() {
        inner class Holder(val row: LinearLayout) : RecyclerView.ViewHolder(row)
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
            val row = LinearLayout(this@CategoryChildManagerActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8))
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(ContextCompat.getColor(this@CategoryChildManagerActivity, R.color.rss_surface)); setStroke(dp(1), ContextCompat.getColor(this@CategoryChildManagerActivity, R.color.rss_card_border)) }
            }
            return Holder(row)
        }
        override fun getItemCount() = children.size
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val name = children[position]; val badge = CategoryIconHelper.badgeForCategory(name, this@CategoryChildManagerActivity, categoryType)
            val row = holder.row; row.removeAllViews()
            row.addView(TextView(this@CategoryChildManagerActivity).apply { text = "⠿"; textSize = 23f; gravity = Gravity.CENTER; setTextColor(ContextCompat.getColor(this@CategoryChildManagerActivity, R.color.rss_muted)); layoutParams = LinearLayout.LayoutParams(dp(34), dp(46)); contentDescription = "Drag to reorder" })
            row.addView(TextView(this@CategoryChildManagerActivity).apply { text = badge.emoji; textSize = 20f; gravity = Gravity.CENTER; background = CategoryIconHelper.colorfulBadgeDrawable(badge, true); layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(10) } })
            row.addView(TextView(this@CategoryChildManagerActivity).apply { text = name; textSize = 15f; setTextColor(ContextCompat.getColor(this@CategoryChildManagerActivity, R.color.rss_text)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
            row.addView(action("✎", "Edit $name") { editChild(name) })
            row.addView(action("▤", "Delete $name") { deleteChild(name) })
            holder.itemView.setPadding(0, 0, 0, dp(8))
        }
    }

    private fun action(symbol: String, description: String, click: () -> Unit) = TextView(this).apply {
        text = symbol; textSize = 22f; gravity = Gravity.CENTER; setTextColor(Color.DKGRAY); contentDescription = description
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(44)); setOnClickListener { click() }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object { const val EXTRA_PARENT = "extra_category_parent"; const val EXTRA_TYPE = "extra_category_type" }
}
