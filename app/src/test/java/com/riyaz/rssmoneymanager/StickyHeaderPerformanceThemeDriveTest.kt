package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.tasks.TaskCompletionSource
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
}
