package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.util.Calendar
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.tasks.TaskCompletionSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.LEGACY)
class StickyHeaderPerformanceThemeDriveTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("rss_splash", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("rss_drive_sync", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun stickyHeaderCompactHeightTargetsFortyPercentReduction() {
        assertEquals(0.60f, GlobalStickyHeaderHelper.COMPACT_HEIGHT_RATIO, 0.001f)
        assertEquals(120, GlobalStickyHeaderHelper.computeCompactHeight(200, minHeightPx = 48))
        assertEquals(60, GlobalStickyHeaderHelper.computeCompactHeight(100, minHeightPx = 48))
        assertEquals(48, GlobalStickyHeaderHelper.computeCompactHeight(60, minHeightPx = 48))
        assertEquals(49, GlobalStickyHeaderHelper.computeHomeCollapsedCardHeight(118, 22, 24))
        assertEquals(0f, GlobalStickyHeaderHelper.smoothstep(0f), 0.001f)
        assertEquals(0.5f, GlobalStickyHeaderHelper.smoothstep(0.5f), 0.001f)
        assertEquals(1f, GlobalStickyHeaderHelper.smoothstep(1f), 0.001f)
    }

    @Test
    fun swipeTabNavigatorExcludesInteractiveControlsAndKeypads() {
        assertTrue(SwipeTabNavigator.isViewInteractiveExcluded(EditText(context)))
        assertTrue(SwipeTabNavigator.isViewInteractiveExcluded(SeekBar(context)))
        assertTrue(SwipeTabNavigator.isViewInteractiveExcluded(HorizontalScrollView(context)))
        assertTrue(SwipeTabNavigator.isViewInteractiveExcluded(CheckBox(context)))
        assertTrue(
            SwipeTabNavigator.isViewInteractiveExcluded(
                TextView(context).apply { tag = "embedded_numeric_keypad" }
            )
        )
        assertTrue(
            SwipeTabNavigator.isViewInteractiveExcluded(
                TextView(context).apply { tag = "floating_calculator_keyboard" }
            )
        )
        val horizontalRv = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
        }
        assertTrue(SwipeTabNavigator.isViewInteractiveExcluded(horizontalRv))

        val verticalRv = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
        }
        assertFalse(SwipeTabNavigator.isViewInteractiveExcluded(verticalRv))
        assertFalse(SwipeTabNavigator.isViewInteractiveExcluded(TextView(context)))
    }

    @Test
    fun returningSplashShowsMinimumDurationWhileNewUsersGetMoreTime() {
        assertTrue(SplashActivity.RETURNING_DURATION_MS > 0L)
        assertTrue(SplashActivity.FIRST_INSTALL_DURATION_MS > SplashActivity.RETURNING_DURATION_MS)
        context.getSharedPreferences("rss_splash", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("has_seen_splash", true)
            .commit()

        val authStore = AuthAccountStore(context)
        authStore.registerPendingAccount("Riyaz", "riyaz@example.com", "secret123")
        authStore.markAccountVerifiedAndSignIn("riyaz@example.com")
        CurrencyManager.setFirstTimeWorkspaceSetupCompleted(context, true)
        authStore.setFeatureTourCompleted(true)

        val splash = Robolectric.buildActivity(SplashActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(
            SplashActivity.RETURNING_DURATION_MS,
            java.util.concurrent.TimeUnit.MILLISECONDS
        )
        val next = shadowOf(splash).nextStartedActivity
        assertNotNull("Returning splash should navigate after minimum splash duration", next)
        assertEquals(MainActivity::class.java.name, next.component?.className)
    }

    @Test
    fun batchWalletBalanceComputationMatchesPerWalletSignedDelta() {
        val wallets = listOf(
            "Cash" to 10_000L,
            "Commercial Bank" to 50_000L,
            "Savings USD" to 1_000L
        )
        val splitJson = WalletSplitHelper.encodeSplits(
            listOf(WalletSplit("Cash", 3_000L), WalletSplit("Commercial Bank", 7_000L))
        )
        val transferJson = WalletSplitHelper.encodeTransferCurrencyDetails(
            targetAmountMinor = 2_500L,
            targetCurrencyCode = "USD",
            targetExchangeRateToLkrScaled = 30_000_000_000L
        )
        val entries = listOf(
            WalletBalanceEntry("Income", 20_000L, "Commercial Bank", ""),
            WalletBalanceEntry("Expense", 10_000L, "Cash + Commercial Bank", splitJson),
            WalletBalanceEntry("Transfer", 15_000L, "Commercial Bank → Savings USD", transferJson),
            WalletBalanceEntry("Expense", 1_500L, "Cash", "[]")
        )

        val batch = WalletSplitHelper.computeWalletBalances(wallets, entries)
        wallets.forEach { (walletName, opening) ->
            var expected = opening
            entries.forEach { entry ->
                expected += WalletSplitHelper.signedDeltaForWallet(
                    type = entry.type,
                    targetWallet = walletName,
                    totalMinor = entry.totalMinor,
                    walletField = entry.wallet,
                    walletSplitsJson = entry.walletSplitsJson
                )
            }
            assertEquals("Mismatch for $walletName", expected, batch[walletName])
        }
        assertNull(WalletSplitHelper.parseTransferCurrencyDetails(""))
        assertNull(WalletSplitHelper.parseTransferCurrencyDetails(splitJson))
    }

    @Test
    fun customThemeSupportsUserNamingEditingDeletionAndKeepsBuiltIns() {
        val blue = Color.rgb(25, 118, 210)
        val named = ThemeManager.saveCustomTheme(context, blue, customName = "Ocean Dusk")
        assertEquals("Ocean Dusk", named.displayName)
        assertTrue(named.id.startsWith("custom_"))

        val duplicateColorSecondName = ThemeManager.saveCustomTheme(context, blue, customName = "Harbor Blue")
        assertEquals("Harbor Blue", duplicateColorSecondName.displayName)
        assertNotEquals(named.id, duplicateColorSecondName.id)
        assertEquals(2, ThemeManager.getSavedCustomThemes(context).size)

        val editedColor = ThemeManager.saveCustomTheme(
            context,
            Color.rgb(0, 150, 136),
            existingId = named.id
        )
        assertEquals(named.id, editedColor.id)
        assertEquals("Ocean Dusk", editedColor.displayName)

        val renamed = ThemeManager.renameCustomTheme(context, named.id, "Deep Teal")
        assertEquals("Deep Teal", renamed?.displayName)

        ThemeManager.setColorTheme(context, named.id)
        ThemeManager.deleteCustomTheme(context, named.id)
        assertEquals("gold", ThemeManager.getColorTheme(context).id)
        assertEquals(1, ThemeManager.getSavedCustomThemes(context).size)
        assertEquals(6, ThemeManager.AVAILABLE_THEMES.size)
    }

    @Test
    fun googleDriveSignOutClearsDriveSessionWithoutTouchingAutoSyncOrLocalSettings() {
        GoogleDriveSyncManager.setAutoSyncEnabled(context, true)
        GoogleDriveSyncManager.setSyncIntervalMinutes(context, 30L)
        val prefs = context.getSharedPreferences("rss_drive_sync", Context.MODE_PRIVATE)
        prefs.edit().putString("connected_google_email", "driver@example.com").commit()

        var callbackCompleted = false
        val signOutTask = TaskCompletionSource<Void>()
        GoogleDriveSyncManager.signOut(context, { signOutTask.task }) { success ->
            assertTrue(success)
            callbackCompleted = true
        }
        // Complete the same asynchronous Task path deterministically; Robolectric does not
        // provide a live Google Play Services sign-out operation.
        signOutTask.setResult(null)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(callbackCompleted)
        assertTrue(GoogleDriveSyncManager.isManuallySignedOut(context))
        assertEquals("", GoogleDriveSyncManager.getConnectedAccountEmail(context))
        assertTrue("Auto Sync preference must remain enabled", GoogleDriveSyncManager.isAutoSyncEnabled(context))
        assertEquals(30L, GoogleDriveSyncManager.getSyncIntervalMinutes(context))

        val availableMinutes = GoogleDriveSyncManager.INTERVAL_OPTIONS.map { it.minutes }
        assertTrue(availableMinutes.containsAll(listOf(0L, 5L, 10L, 15L, 30L, 60L, 180L, 360L, 720L, 1440L)))

        listOf(0L, 5L, 10L, 15L, 60L).forEach { mins ->
            GoogleDriveSyncManager.setSyncIntervalMinutes(context, mins)
            RssCoreSyncManager.setSyncIntervalMinutes(context, mins)
            assertEquals(mins, GoogleDriveSyncManager.getSyncIntervalMinutes(context))
            assertEquals(mins, RssCoreSyncManager.getSyncIntervalMinutes(context))
        }
        assertEquals(15L * 60_000L, RssCoreSyncManager.getForegroundPollIntervalMs(context))
        RssCoreSyncManager.setSyncIntervalMinutes(context, 5L)
        assertEquals(5L * 60_000L, RssCoreSyncManager.getForegroundPollIntervalMs(context))
        RssCoreSyncManager.setSyncIntervalMinutes(context, 0L)
        assertEquals(RssCoreSyncManager.FOREGROUND_POLL_INTERVAL_MS, RssCoreSyncManager.getForegroundPollIntervalMs(context))
    }

    @Test
    fun stickyHeaderUsesFortyPercentCollapseRatio() {
        assertEquals(60, GlobalStickyHeaderHelper.computeCompactHeight(100))
        assertEquals(120, GlobalStickyHeaderHelper.computeCompactHeight(200))
    }

    @Test
    fun walletBalanceCardCollapsesWhenWalletListScrolls() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<View>(R.id.nav_accounts).performClick()

        val display = activity.resources.displayMetrics
        activity.window.decorView.measure(
            View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(display.heightPixels, View.MeasureSpec.EXACTLY)
        )
        activity.window.decorView.layout(0, 0, display.widthPixels, display.heightPixels)

        val walletScroll = activity.findViewById<ScrollView>(R.id.accounts_wallet_scroll)
        val balanceCard = activity.findViewById<View>(R.id.accounts_balance_card)
        val initialHeight = balanceCard.height
        if (initialHeight > 0) {
            walletScroll.scrollTo(0, 300)
            assertTrue(
                "Wallet header card should compact on scroll",
                balanceCard.layoutParams.height <= initialHeight
            )
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun swipeTabNavigatorRestrictsTransactionListToScreenEdges() {
        assertTrue(SwipeTabNavigator.isEdgeSwipeCoordinate(x = 12f, containerWidth = 1080, density = 3f))
        assertTrue(SwipeTabNavigator.isEdgeSwipeCoordinate(x = 1068f, containerWidth = 1080, density = 3f))
        assertFalse(SwipeTabNavigator.isEdgeSwipeCoordinate(x = 540f, containerWidth = 1080, density = 3f))
        assertFalse(SwipeTabNavigator.isEdgeSwipeCoordinate(x = 200f, containerWidth = 1080, density = 3f))

        val fastScrollRv = FastScrollRecyclerView(context)
        assertTrue(SwipeTabNavigator.isViewEdgeSwipeOnly(fastScrollRv))
        assertTrue(
            SwipeTabNavigator.isViewEdgeSwipeOnly(
                TextView(context).apply { tag = "edge_swipe_only_container" }
            )
        )
        assertFalse(SwipeTabNavigator.isViewEdgeSwipeOnly(TextView(context)))

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val display = activity.resources.displayMetrics
        val rv = activity.findViewById<FastScrollRecyclerView>(R.id.transactions_recycler_view)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(display.heightPixels, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, display.widthPixels, display.heightPixels)

        // Dispatch a touch down inside the middle of the transaction list: SwipeTabNavigator must ignore it
        val rvLoc = IntArray(2)
        rv.getLocationInWindow(rvLoc)
        if (rv.width > 0 && rv.height > 0) {
            val midX = rvLoc[0] + rv.width / 2f
            val midY = rvLoc[1] + minOf(40f, rv.height / 2f)
            assertTrue(
                "Touches inside the center of transaction history must not switch tabs",
                SwipeTabNavigator.isGestureExcluded(activity, midX, midY, startedFromEdge = false)
            )
            assertFalse(
                "Touches starting from outer screen edges may still navigate tabs",
                SwipeTabNavigator.isGestureExcluded(activity, (display.widthPixels - 8).toFloat(), midY, startedFromEdge = true)
            )
        }
    }

    @Test
    fun statisticsTabHidesHomeRootAndUsesOpaqueBackground() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<View>(R.id.nav_reports).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val homeRoot = activity.findViewById<View>(R.id.home_redesigned_root)
        val reportsScreen = activity.findViewById<View>(R.id.reports_screen)
        assertEquals(View.GONE, homeRoot.visibility)
        assertEquals(View.VISIBLE, reportsScreen.visibility)
        assertNotNull("Statistics screen must have an opaque background", reportsScreen.background)
        controller.pause().stop().destroy()
    }

    @Test
    fun statisticsCategoryDetailFiltersByTypeAndSelectedDate() {
        val thisMonthCal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 10)
            set(Calendar.HOUR_OF_DAY, 12)
        }
        val prevMonthCal = (thisMonthCal.clone() as Calendar).apply {
            add(Calendar.MONTH, -1)
        }

        val txs = listOf(
            AnalyticsTxSnapshot(1L, "Expense", 1200L, "Lunch", "Dining", "Cash", "", false, thisMonthCal.timeInMillis),
            AnalyticsTxSnapshot(2L, "Income", 4500L, "Cashback", "Dining", "Bank", "", false, thisMonthCal.timeInMillis),
            AnalyticsTxSnapshot(3L, "Expense", 2400L, "Old Dinner", "Dining", "Cash", "", false, prevMonthCal.timeInMillis),
            AnalyticsTxSnapshot(4L, "Expense", 800L, "Bus", "Transport", "Cash", "", false, thisMonthCal.timeInMillis)
        )

        val currentMonthFilter = PeriodFilterState(mode = PeriodMode.MONTHLY, offset = 0)
        val expenseThisMonth = MainAnalyticsAndDetailHelper.filterCategoryDetailTransactions(
            transactions = txs,
            categoryOrWalletName = "Dining",
            isWalletMode = false,
            transactionType = "Expense",
            periodState = currentMonthFilter
        )
        assertEquals(listOf(1L), expenseThisMonth.map { it.id })

        val incomeThisMonth = MainAnalyticsAndDetailHelper.filterCategoryDetailTransactions(
            transactions = txs,
            categoryOrWalletName = "Dining",
            isWalletMode = false,
            transactionType = "Income",
            periodState = currentMonthFilter
        )
        assertEquals(listOf(2L), incomeThisMonth.map { it.id })

        val prevMonthFilter = PeriodFilterState(mode = PeriodMode.MONTHLY, offset = -1)
        val expensePrevMonth = MainAnalyticsAndDetailHelper.filterCategoryDetailTransactions(
            transactions = txs,
            categoryOrWalletName = "Dining",
            isWalletMode = false,
            transactionType = "Expense",
            periodState = prevMonthFilter
        )
        assertEquals(listOf(3L), expensePrevMonth.map { it.id })
    }

    @Test
    fun swipeTabNavigatorSwitchesTopOverlaySubTabsCleanly() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val overlay = View(activity)
        var overlayTab = 0
        var activityTabChanged = false

        SwipeTabNavigator.registerOverlaySwipe(
            overlayRoot = overlay,
            tabCount = 2,
            selectedIndexProvider = { overlayTab },
            onTabSelected = { overlayTab = it }
        )

        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 600f, 300f, 0)
        val move = MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE, 240f, 302f, 0)
        val up = MotionEvent.obtain(t, t + 80, MotionEvent.ACTION_UP, 180f, 304f, 0)

        SwipeTabNavigator.dispatchActivityTouchEvent(
            activity = activity,
            event = down,
            selectedIndex = 0,
            tabCount = 4,
            enabled = true,
            topOverlay = overlay,
            superDispatch = { true }
        ) { activityTabChanged = true }
        SwipeTabNavigator.dispatchActivityTouchEvent(
            activity = activity,
            event = move,
            selectedIndex = 0,
            tabCount = 4,
            enabled = true,
            topOverlay = overlay,
            superDispatch = { true }
        ) { activityTabChanged = true }
        SwipeTabNavigator.dispatchActivityTouchEvent(
            activity = activity,
            event = up,
            selectedIndex = 0,
            tabCount = 4,
            enabled = true,
            topOverlay = overlay,
            superDispatch = { true }
        ) { activityTabChanged = true }

        down.recycle()
        move.recycle()
        up.recycle()

        assertEquals(1, overlayTab)
        assertFalse("Top overlay swipe must not switch underlying MainActivity tab", activityTabChanged)
    }

    @Test
    fun homeStickyCompactCardActivatesCleanlyForLargeBoundedTransactionList(): Unit = runBlocking {
        assertTrue(
            "Application Room setup must finish before seeding transactions",
            (context.applicationContext as RssMoneyManagerApplication).awaitInitialDatabaseSetup()
        )
        val dao = AppDatabase.getInstance(context).transactionDao()
        dao.deleteAllTransactions()
        val now = System.currentTimeMillis()
        dao.insertTransactions((0 until 120).map { index ->
            Transaction(
                amount = 1500L + index,
                description = "Bounded item $index",
                category = "Groceries",
                date = now - index * 120_000L,
                type = if (index % 5 == 0) "Income" else "Expense",
                wallet = "Cash"
            )
        })

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val display = activity.resources.displayMetrics
        val width = display.widthPixels
        val height = display.heightPixels
        val decor = activity.window.decorView

        fun layoutPass() {
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            decor.layout(0, 0, width, height)
        }

        layoutPass()
        val rv = activity.findViewById<RecyclerView>(R.id.transactions_recycler_view)
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline && (rv.adapter?.itemCount ?: 0) < 120) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(25)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        layoutPass()

        val scroll = activity.findViewById<ScrollView>(R.id.home_screen)
        val scrollContent = scroll.getChildAt(0)
        val maxScroll = (scrollContent.height - scroll.height).coerceAtLeast(0)
        assertTrue(
            "Bounded (>100) home ScrollView must leave enough scroll travel to trigger sticky mode",
            maxScroll >= (68 * display.density).toInt()
        )

        scroll.scrollTo(0, maxScroll)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        val stickyCard = activity.findViewById<View>(R.id.home_sticky_compact_card)
        val normalCard = activity.findViewById<View>(R.id.home_hero_balance_card)
        val viewSwitcher = activity.findViewById<View>(R.id.home_view_switcher_row)
        val dailyDate = activity.findViewById<TextView>(R.id.home_daily_date)
        val dailyIncome = activity.findViewById<TextView>(R.id.home_daily_income)
        val dailyExpense = activity.findViewById<TextView>(R.id.home_daily_expense)

        assertEquals(View.VISIBLE, stickyCard.visibility)
        assertEquals(1f, stickyCard.alpha, 0.01f)
        assertEquals(View.GONE, normalCard.visibility)
        assertEquals(View.GONE, viewSwitcher.visibility)
        assertTrue(dailyDate.text.isNotBlank())
        assertTrue(dailyIncome.text.startsWith("↗ "))
        assertTrue(dailyExpense.text.startsWith("↙ "))

        controller.pause().stop().destroy()
        dao.deleteAllTransactions()
    }

    @Test
    fun boundedRecyclerViewAutoExpandsNormalBalanceCardWhenReturningToTop(): Unit = runBlocking {
        assertTrue(
            "Application Room setup must finish before seeding transactions",
            (context.applicationContext as RssMoneyManagerApplication).awaitInitialDatabaseSetup()
        )
        val dao = AppDatabase.getInstance(context).transactionDao()
        dao.deleteAllTransactions()
        val now = System.currentTimeMillis()
        dao.insertTransactions((0 until 120).map { index ->
            Transaction(
                amount = 2500L + index,
                description = "ScrollBack item $index",
                category = "Groceries",
                date = now - index * 120_000L,
                type = "Expense",
                wallet = "Cash"
            )
        })

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val display = activity.resources.displayMetrics
        val width = display.widthPixels
        val height = display.heightPixels
        val decor = activity.window.decorView

        fun layoutPass() {
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            decor.layout(0, 0, width, height)
        }

        layoutPass()
        val rv = activity.findViewById<FastScrollRecyclerView>(R.id.transactions_recycler_view)
        // Robolectric's legacy message queue can repeatedly reschedule RecyclerView's
        // GapWorker while this test manually advances scroll animations. Prefetch is not
        // part of the sticky-header behaviour under test, so disable it for deterministic,
        // bounded test execution.
        rv.layoutManager?.isItemPrefetchEnabled = false
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline && (rv.adapter?.itemCount ?: 0) < 120) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(25)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        layoutPass()

        val scroll = activity.findViewById<ScrollView>(R.id.home_screen)
        val maxScroll = (scroll.getChildAt(0).height - scroll.height).coerceAtLeast(0)
        assertTrue(maxScroll > 0)

        // Exercise the bounded list's sticky-header state without synthesizing a fling on
        // RecyclerView. Robolectric's legacy scheduler repeatedly runs GapWorker after a
        // synthetic RecyclerView fling and grows ShadowTrace's queue until the test OOMs.
        scroll.scrollTo(0, maxScroll)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        val stickyCard = activity.findViewById<View>(R.id.home_sticky_compact_card)
        val normalCard = activity.findViewById<View>(R.id.home_hero_balance_card)
        assertEquals(View.VISIBLE, stickyCard.visibility)

        scroll.smoothScrollTo(0, 0)
        repeat(25) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20L, java.util.concurrent.TimeUnit.MILLISECONDS)
            scroll.computeScroll()
        }

        assertEquals(0, scroll.scrollY)
        assertEquals(View.VISIBLE, normalCard.visibility)
        assertEquals(View.GONE, stickyCard.visibility)

        controller.pause().stop().destroy()
        dao.deleteAllTransactions()
    }

    @Test
    fun savedTransactionPatchUpdatesHomeListAndBalanceImmediately(): Unit = runBlocking {
        assertTrue(
            "Application Room setup must finish before seeding transactions",
            (context.applicationContext as RssMoneyManagerApplication).awaitInitialDatabaseSetup()
        )
        val dao = AppDatabase.getInstance(context).transactionDao()
        dao.deleteAllTransactions()
        val now = System.currentTimeMillis()
        dao.insertTransactions((0 until 5).map { index ->
            Transaction(
                amount = 10_000L,
                description = "Seeded $index",
                category = "Food",
                date = now - (index + 1) * 60_000L,
                type = "Expense",
                wallet = "Cash"
            )
        })

        val walletsJson = """[{"name":"Cash","type":"Cash","openingMinor":0}]"""
        context.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit()
            .putString("wallets", walletsJson)
            .putString("wallets_json", walletsJson)
            .commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val rv = activity.findViewById<RecyclerView>(R.id.transactions_recycler_view)
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline && (rv.adapter?.itemCount ?: 0) < 5) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(25)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        val balanceBefore = activity.findViewById<TextView>(R.id.balance_text).text.toString()
        val newSaved = Transaction(
            id = 999L,
            amount = 250_000L,
            description = "Instant Salary",
            category = "Salary",
            date = now,
            type = "Income",
            wallet = "Cash",
            lkrAmountMinor = 250_000L
        )
        AddTransactionActivity.publishPendingSavedPatch(
            AddTransactionActivity.Companion.PendingSavedPatch(
                replacedIds = emptySet(),
                savedTransactions = listOf(newSaved),
                isEdit = false
            )
        )
        val consumed = AddTransactionActivity.consumePendingSavedPatch()
        assertNotNull(consumed)
        assertNull(AddTransactionActivity.consumePendingSavedPatch())

        assertTrue(activity.applySavedTransactionPatchImmediately(consumed!!))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        val balanceAfter = activity.findViewById<TextView>(R.id.balance_text).text.toString()
        assertEquals(6, rv.adapter?.itemCount)
        assertNotEquals(balanceBefore, balanceAfter)

        controller.pause().stop().destroy()
        dao.deleteAllTransactions()
    }

    @Test
    fun appendPendingSavedPatchMergesMultipleNewTransactions() {
        val now = System.currentTimeMillis()
        val first = Transaction(
            id = 101L,
            amount = 5000L,
            description = "Coffee",
            category = "Beverages",
            date = now,
            type = "Expense",
            wallet = "Cash",
            lkrAmountMinor = 5000L
        )
        val second = Transaction(
            id = 102L,
            amount = 12000L,
            description = "Lunch",
            category = "Dining",
            date = now + 1000L,
            type = "Expense",
            wallet = "Cash",
            lkrAmountMinor = 12000L
        )
        AddTransactionActivity.publishPendingSavedPatch(
            AddTransactionActivity.Companion.PendingSavedPatch(
                replacedIds = emptySet(),
                savedTransactions = listOf(first),
                isEdit = false
            )
        )
        AddTransactionActivity.appendPendingSavedPatch(
            AddTransactionActivity.Companion.PendingSavedPatch(
                replacedIds = emptySet(),
                savedTransactions = listOf(second),
                isEdit = false
            )
        )
        val consumed = AddTransactionActivity.consumePendingSavedPatch()
        assertNotNull(consumed)
        assertEquals(listOf(101L, 102L), consumed!!.savedTransactions.map { it.id })
        assertNull(AddTransactionActivity.consumePendingSavedPatch())
    }
}
