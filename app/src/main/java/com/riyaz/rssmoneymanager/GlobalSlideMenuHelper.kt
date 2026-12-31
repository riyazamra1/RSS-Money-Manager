package com.riyaz.rssmoneymanager

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Global left-side Slide Menu accessible from secondary screens (Add Transaction, Add Wallet,
 * Categories, Settings, etc.) so the slide menu can be opened anywhere in the app.
 */
object GlobalSlideMenuHelper {

    fun showSlideMenu(activity: Activity, activeScreenKey: String = "") {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_surface))
            setPadding(dp(20), dp(22), dp(20), dp(18))
            layoutParams = ViewGroup.LayoutParams(dp(304), ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Header: App Logo + Close button
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        headerRow.addView(ImageView(activity).apply {
            setImageResource(R.drawable.rss_logo)
            contentDescription = activity.getString(R.string.app_name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        })
        headerRow.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        headerRow.addView(TextView(activity).apply {
            text = "←"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setBackgroundResource(R.drawable.soft_pill)
            isClickable = true
            isFocusable = true
            contentDescription = "Close slide menu"
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(headerRow)

        val authStore = AuthAccountStore(activity)
        val displayName = authStore.currentDisplayName().ifBlank { "RSS Money Manager" }
        val email = authStore.currentEmail().ifBlank { "support@rssapps.net" }

        root.addView(TextView(activity).apply {
            text = displayName
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(0, dp(12), 0, 0)
        })
        root.addView(TextView(activity).apply {
            text = email
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.rss_muted))
            setPadding(0, dp(2), 0, dp(14))
        })
        root.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(10) }
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_card_border))
        })

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val itemsContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun navigateMain(openScreen: String) {
            dialog.dismiss()
            val intent = Intent(activity, MainActivity::class.java).apply {
                putExtra("open_screen", openScreen)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            activity.startActivity(intent)
            if (activity !is MainActivity) {
                activity.finish()
            }
        }

        fun addItem(key: String, emoji: String, title: String, accentHex: String, onClick: () -> Unit) {
            val isActive = activeScreenKey.equals(key, ignoreCase = true)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                minimumHeight = dp(48)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
                background = if (isActive) {
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(14).toFloat()
                        setColor(Color.parseColor("#FEF3C7"))
                        setStroke(dp(1), Color.parseColor("#F59E0B"))
                    }
                } else null
                setOnClickListener { onClick() }
            }
            row.addView(TextView(activity).apply {
                text = emoji
                textSize = 15f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(accentHex))
                }
            })
            row.addView(TextView(activity).apply {
                text = title
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(
                    if (isActive) ContextCompat.getColor(activity, R.color.rss_navy)
                    else ContextCompat.getColor(activity, R.color.rss_text)
                )
            })
            itemsContainer.addView(row)
        }

        val activeBook = AccountBookManager.getActiveAccount(activity)
        val totalAccounts = AccountBookManager.getAllAccounts(activity).size
        val accountLabel = if (totalAccounts > 1) {
            "Accounts: ${activeBook.name} ($totalAccounts)"
        } else {
            "Accounts & Sync (${activeBook.name})"
        }
        addItem("account_books", activeBook.icon, accountLabel, activeBook.colorHex) {
            dialog.dismiss()
            AccountBooksUiHelper.showAccountManagerSheet(activity) {
                navigateMain("transactions")
            }
        }
        addItem("transactions", "🧾", "Transactions", "#3B82F6") { navigateMain("transactions") }
        addItem("calendar", "📅", "Monthly Calendar", "#0EA5E9") { navigateMain("calendar") }
        addItem("add_transaction", "➕", "Add Transaction", "#10B981") {
            dialog.dismiss()
            if (activity !is AddTransactionActivity) {
                activity.startActivity(Intent(activity, AddTransactionActivity::class.java))
            }
        }
        addItem("categories", "🏷️", "Categories", "#F59E0B") {
            dialog.dismiss()
            if (activity !is CategoryManagerActivity) {
                activity.startActivity(Intent(activity, CategoryManagerActivity::class.java))
            }
        }
        addItem("wallets", "👛", "Wallets", "#8B5CF6") { navigateMain("accounts") }
        addItem("add_wallet", "🏦", "Add Wallet", "#EC4899") {
            dialog.dismiss()
            if (activity !is AddWalletActivity) {
                activity.startActivity(Intent(activity, AddWalletActivity::class.java))
            }
        }
        addItem("budgets", "📊", "Smart Budgets", "#14B8A6") { navigateMain("budgets") }
        addItem("goals", "🎯", "Savings Goals", "#6366F1") { navigateMain("goals") }
        addItem("debts", "🤝", "Debt Tracking", "#EF4444") { navigateMain("debts") }
        addItem("recurring", "🔄", "Recurring Schedules", "#0EA5E9") { navigateMain("recurring") }
        addItem("reports", "📈", "Statistic & Reports", "#8B5CF6") { navigateMain("reports") }
        addItem("backup", "☁️", "Backup & Drive (.rmm)", "#0284C7") { navigateMain("backup") }
        addItem("settings", "⚙️", "Settings", "#F97316") {
            dialog.dismiss()
            if (activity !is RssKitMenuActivity) {
                activity.startActivity(Intent(activity, RssKitMenuActivity::class.java))
            }
        }

        scroll.addView(itemsContainer)
        root.addView(scroll)

        // Footer: Razeen Smart Solution Brand Logo
        root.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
            setBackgroundColor(ContextCompat.getColor(activity, R.color.rss_card_border))
        })
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        footer.addView(ImageView(activity).apply {
            setImageResource(R.drawable.img_razeen_brand_logo)
            contentDescription = "Razeen Smart Solution"
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(dp(156), dp(44))
        })
        footer.addView(TextView(activity).apply {
            text = "Razeen Smart Solution"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.rss_text))
            setPadding(0, dp(4), 0, 0)
        })
        root.addView(footer)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.START)
            setLayout(dp(304), ViewGroup.LayoutParams.MATCH_PARENT)
            setWindowAnimations(android.R.style.Animation_Dialog)
        }
        dialog.show()
        FullScreenHelper.applyToWindow(dialog.window, root)
    }
}
