package com.riyaz.rssmoneymanager

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Reusable global sticky-header coordinator across all scrollable balance screens:
 * - Home / Transactions & Calendar (`StickyBalanceScrollView` + `home_hero_balance_card`)
 * - Wallets (`accounts_wallet_scroll` + `accounts_balance_card`)
 * - Statistics / Reports (`reports_screen` + Balance summary card)
 * - Wallet Detail (`showWalletDetailScreen` hero card + `ScrollView`)
 *
 * Transitions smoothly between the full expanded card and a full-width compact
 * sticky bar (40% height reduction, `COMPACT_HEIGHT_RATIO = 0.60f`) without
 * shifting downstream RecyclerViews or re-measuring long lists during scroll.
 */
object GlobalStickyHeaderHelper {

    const val COMPACT_HEIGHT_RATIO = 0.60f
    private const val CORNER_RADIUS_EXPANDED_DP = 20f
    private const val CORNER_RADIUS_COMPACT_BOTTOM_DP = 14f

    fun computeCompactHeight(expandedHeight: Int, minHeightPx: Int = 1): Int {
        if (expandedHeight <= 0) return minHeightPx
        return (expandedHeight * COMPACT_HEIGHT_RATIO).roundToInt()
            .coerceIn(minHeightPx.coerceAtMost(expandedHeight), expandedHeight)
    }

    /**
     * Home keeps the daily summary row at its authored height and font size.
     * Only the balance card gives up height so the complete group still reaches
     * exactly 60% of its expanded height.
     */
    fun computeHomeCollapsedCardHeight(
        expandedGroupHeight: Int,
        dailySummaryHeight: Int,
        minCardHeight: Int = 1
    ): Int {
        val compactGroupHeight = computeCompactHeight(expandedGroupHeight, dailySummaryHeight + minCardHeight)
        return (compactGroupHeight - dailySummaryHeight).coerceAtLeast(minCardHeight)
    }

    fun smoothstep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    fun lerp(start: Float, end: Float, progress: Float): Float =
        start + (end - start) * progress

    /**
     * Pins Home navigation controls and keeps the 96dp balance card plus its daily
     * date/income/expense line attached. The complete balance group collapses by 40%.
     *
     * Sticky surfaces become opaque while pinned so transaction text cannot bleed
     * through. This avoids pretending that simple alpha blending is backdrop blur.
     */
    fun attachInScrollStickyCard(
        scroll: StickyBalanceScrollView,
        summary: ViewGroup,
        stickyTopPx: Float = 0f
    ) {
        val density = summary.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val scrollContent = scroll.getChildAt(0) as? ViewGroup
        scroll.clipChildren = false
        scroll.clipToPadding = false
        scrollContent?.clipChildren = false
        scrollContent?.clipToPadding = false
        summary.clipChildren = true
        summary.clipToOutline = true

        val surfaceColor = ContextCompat.getColor(summary.context, R.color.rss_surface)
        val borderColor = ContextCompat.getColor(summary.context, R.color.rss_card_border)
        val cardDrawable = StickySurfaceDrawable(
            fillColor = surfaceColor,
            strokeColor = borderColor,
            strokeWidthPx = (1f * density).coerceAtLeast(1f),
            cornerRadiusPx = CORNER_RADIUS_EXPANDED_DP * density
        )
        summary.background = cardDrawable

        val headerRow = summary.getChildAt(0) as? ViewGroup
        val balanceLabel = headerRow?.getChildAt(0) as? TextView
        val visibilityToggle = headerRow?.getChildAt(1) as? ImageView
        val balanceAmount = summary.findViewById<TextView>(R.id.balance_text)
        val divider = summary.getChildAt(2)
        val statsRow = summary.getChildAt(3) as? ViewGroup
        val expenseColumn = statsRow?.getChildAt(0) as? ViewGroup
        val incomeColumn = statsRow?.getChildAt(1) as? ViewGroup

        val expandedElevation = 0f
        val stickyElevation = dp(1f).toFloat()
        summary.elevation = stickyElevation

        var expandedHeight = 0
        var lastAppliedVisualHeight = -1
        var lastBottomCornerPx = CORNER_RADIUS_EXPANDED_DP * density

        val outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val w = view.width.coerceAtLeast(1)
                val h = if (lastAppliedVisualHeight > 0) lastAppliedVisualHeight else view.height.coerceAtLeast(1)
                outline.setRoundRect(0, 0, w, h, lastBottomCornerPx)
            }
        }
        summary.outlineProvider = outlineProvider

        val clipRect = Rect()

        fun updateSummary(scrollY: Int) {
            val summaryTop = summary.top.toFloat()
            val translation = if (summaryTop <= stickyTopPx && scrollY == 0) {
                0f
            } else {
                (scrollY - summaryTop + stickyTopPx).coerceAtLeast(0f)
            }
            summary.translationY = translation

            if (summary.height <= 0 || summary.width <= 0) return
            if (expandedHeight == 0) {
                expandedHeight = summary.height
            }
            val minCompact = dp(48f).coerceAtMost(expandedHeight)
            val compactHeight = computeCompactHeight(expandedHeight, minCompact)
            val heightDelta = (expandedHeight - compactHeight).coerceAtLeast(0)
            val compactDistance = heightDelta.coerceAtLeast(dp(48f))

            val pinThreshold = (summaryTop - stickyTopPx).coerceAtLeast(0f)
            val linearProgress = ((scrollY - pinThreshold) / compactDistance).coerceIn(0f, 1f)
            val progress = smoothstep(linearProgress)

            // Use linearProgress for height so the card's bottom edge rises at the exact same
            // pixel rate as the scrolled list below it (zero gap, zero overlap).
            val visualHeight = lerp(expandedHeight.toFloat(), compactHeight.toFloat(), linearProgress)
                .roundToInt()
                .coerceIn(1, expandedHeight)

            val topCorner = lerp(CORNER_RADIUS_EXPANDED_DP * density, 0f, progress)
            val bottomCorner = lerp(
                CORNER_RADIUS_EXPANDED_DP * density,
                CORNER_RADIUS_COMPACT_BOTTOM_DP * density,
                progress
            )
            cardDrawable.update(
                visualHeight = visualHeight,
                topCornerPx = topCorner,
                bottomCornerPx = bottomCorner,
                fillAlpha = if (scrollY > pinThreshold) 232 else 255
            )

            lastBottomCornerPx = bottomCorner
            if (lastAppliedVisualHeight != visualHeight) {
                lastAppliedVisualHeight = visualHeight
                if (visualHeight < expandedHeight) {
                    clipRect.set(0, 0, summary.width, visualHeight)
                    summary.clipBounds = clipRect
                } else {
                    summary.clipBounds = null
                }
                summary.invalidateOutline()
            }

            summary.elevation = if (scrollY > pinThreshold) stickyElevation else maxOf(expandedElevation, dp(2f).toFloat())

            // Pure GPU transforms inside the card (zero requestLayout during scroll)
            val compactPadTop = dp(5f).toFloat()
            val headerVisualTop = lerp(headerRow?.top?.toFloat() ?: dp(16f).toFloat(), compactPadTop, progress)
            if (headerRow != null) {
                headerRow.translationY = headerVisualTop - headerRow.top
                balanceLabel?.let { lbl ->
                    lbl.pivotX = 0f
                    lbl.pivotY = 0f
                    val s = lerp(1f, 0.85f, progress)
                    lbl.scaleX = s
                    lbl.scaleY = s
                }
                visibilityToggle?.let { toggle ->
                    toggle.pivotX = toggle.width.toFloat()
                    toggle.pivotY = 0f
                    val s = lerp(1f, 0.82f, progress)
                    toggle.scaleX = s
                    toggle.scaleY = s
                }
            }

            if (balanceAmount != null) {
                val targetBalTop = dp(20f).toFloat()
                val balTop = lerp(balanceAmount.top.toFloat(), targetBalTop, progress)
                balanceAmount.translationY = balTop - balanceAmount.top
                balanceAmount.pivotX = balanceAmount.width / 2f
                balanceAmount.pivotY = 0f
                val s = lerp(1f, 0.72f, progress)
                balanceAmount.scaleX = s
                balanceAmount.scaleY = s
            }

            if (divider != null) {
                val targetDivTop = dp(53f).toFloat()
                val divTop = lerp(divider.top.toFloat(), targetDivTop, progress)
                divider.translationY = divTop - divider.top
                divider.alpha = lerp(1f, 0.55f, progress)
            }

            if (statsRow != null) {
                val targetStatsTop = dp(58f).toFloat()
                val statsTop = lerp(statsRow.top.toFloat(), targetStatsTop, progress)
                statsRow.translationY = statsTop - statsRow.top
                val s = lerp(1f, 0.82f, progress)
                expenseColumn?.let {
                    it.pivotX = 0f
                    it.pivotY = 0f
                    it.scaleX = s
                    it.scaleY = s
                }
                incomeColumn?.let {
                    it.pivotX = 0f
                    it.pivotY = 0f
                    it.scaleX = s
                    it.scaleY = s
                }
            }
        }

        scroll.onScrollYChanged = { scrollY -> updateSummary(scrollY) }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            if (scroll.scrollY == 0 && summary.height > 0 && lastAppliedVisualHeight == -1) {
                expandedHeight = summary.height
            }
            updateSummary(scroll.scrollY)
        }
        scroll.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        summary.post {
            if (summary.isAttachedToWindow && summary.height > 0) {
                expandedHeight = summary.height
                updateSummary(scroll.scrollY)
            }
        }
    }

    /**
     * Attaches smooth 40%-reduced collapsible sticky behavior to a header [card] that sits
     * directly above a sibling [ScrollView] (used on Wallets screen & Wallet Detail screen).
     */
    fun attachSiblingCollapsibleHeader(
        scroll: ScrollView,
        card: ViewGroup,
        brandViewsToFade: List<View> = emptyList(),
        fullWidthHorizontalMarginPx: Int = 0
    ) {
        val density = card.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val surfaceColor = ContextCompat.getColor(card.context, R.color.rss_surface)
        val borderColor = ContextCompat.getColor(card.context, R.color.rss_card_border)
        val baseBackground = card.background
        val usesSurfaceCard = baseBackground == null || baseBackground !is android.graphics.drawable.GradientDrawable ||
            card.id == R.id.accounts_balance_card
        val dynamicDrawable = if (usesSurfaceCard) {
            StickySurfaceDrawable(
                fillColor = surfaceColor,
                strokeColor = borderColor,
                strokeWidthPx = (1f * density).coerceAtLeast(1f),
                cornerRadiusPx = CORNER_RADIUS_EXPANDED_DP * density
            ).also { card.background = it }
        } else null

        card.clipChildren = true
        card.clipToPadding = true
        card.clipToOutline = true
        card.elevation = dp(1f).toFloat()

        // Ensure edge-to-edge full width on card container
        (card.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            if (fullWidthHorizontalMarginPx != 0) {
                lp.marginStart = fullWidthHorizontalMarginPx
                lp.marginEnd = fullWidthHorizontalMarginPx
                card.layoutParams = lp
            }
        }

        val scrollContent = scroll.getChildAt(0) as? ViewGroup
        val baseBottomPadding = scrollContent?.paddingBottom ?: 0
        var expandedHeight = 0
        var lastAppliedHeight = -1
        var isApplying = false
        val collapseDistance = dp(120f).toFloat()

        val isAccountsCard = card.id == R.id.accounts_balance_card
        val titleView = if (isAccountsCard) card.findViewById<TextView>(R.id.accounts_balance_title) else null
        val subtitleView = if (isAccountsCard) card.findViewById<TextView>(R.id.accounts_balance_subtitle) else null
        val netAssetsView = if (isAccountsCard) card.findViewById<TextView>(R.id.net_assets_text) else null
        val assetsDebtsRow = if (isAccountsCard) card.findViewById<ViewGroup>(R.id.accounts_assets_debts_row) else null

        val childInitialTops = HashMap<View, Int>()

        fun applyProgress(progress: Float) {
            if (expandedHeight <= 0 || isApplying) return
            isApplying = true
            try {
                val minCompact = dp(if (isAccountsCard) 64f else 48f).coerceAtMost(expandedHeight)
                val compactHeight = computeCompactHeight(expandedHeight, minCompact)
                val targetHeight = lerp(expandedHeight.toFloat(), compactHeight.toFloat(), progress)
                    .roundToInt()
                    .coerceIn(compactHeight, expandedHeight)

                if (targetHeight != lastAppliedHeight) {
                    lastAppliedHeight = targetHeight
                    val lp = card.layoutParams
                    if (lp != null && lp.height != targetHeight) {
                        lp.height = targetHeight
                        card.layoutParams = lp
                    }
                }

                // Bottom cushion in scroll content prevents layout-clamp oscillation near the end
                // when collapsing the header increases the ScrollView's viewport height.
                val maxDelta = (expandedHeight - compactHeight).coerceAtLeast(0)
                scrollContent?.let { sc ->
                    val desiredBottom = baseBottomPadding + maxDelta
                    if (sc.paddingBottom != desiredBottom) {
                        sc.setPadding(sc.paddingLeft, sc.paddingTop, sc.paddingRight, desiredBottom)
                    }
                }

                val topCorner = lerp(CORNER_RADIUS_EXPANDED_DP * density, 0f, progress)
                val bottomCorner = lerp(
                    CORNER_RADIUS_EXPANDED_DP * density,
                    CORNER_RADIUS_COMPACT_BOTTOM_DP * density,
                    progress
                )
                dynamicDrawable?.update(
                    visualHeight = targetHeight,
                    topCornerPx = topCorner,
                    bottomCornerPx = bottomCorner,
                    fillAlpha = if (progress > 0.01f) 232 else 255
                )
                card.elevation = lerp(dp(1f).toFloat(), dp(2f).toFloat(), progress)

                // Fade decorative branding/dividers cleanly so financial figures remain crisp
                val brandAlpha = (1f - progress * 2.2f).coerceIn(0f, 1f)
                brandViewsToFade.forEach { v ->
                    v.alpha = brandAlpha
                }

                if (isAccountsCard) {
                    fun initialTop(v: View): Int = childInitialTops.getOrPut(v) { v.top }
                    titleView?.let { v ->
                        val base = initialTop(v)
                        val target = dp(5f).toFloat()
                        v.translationY = lerp(base.toFloat(), target, progress) - v.top
                        v.pivotX = v.width / 2f
                        v.pivotY = 0f
                        val s = lerp(1f, 0.88f, progress)
                        v.scaleX = s
                        v.scaleY = s
                    }
                    subtitleView?.let { v ->
                        val base = initialTop(v)
                        val target = dp(20f).toFloat()
                        v.translationY = lerp(base.toFloat(), target, progress) - v.top
                        v.pivotX = v.width / 2f
                        v.pivotY = 0f
                        val s = lerp(1f, 0.90f, progress)
                        v.scaleX = s
                        v.scaleY = s
                    }
                    netAssetsView?.let { v ->
                        val base = initialTop(v)
                        val target = dp(33f).toFloat()
                        v.translationY = lerp(base.toFloat(), target, progress) - v.top
                        v.pivotX = v.width / 2f
                        v.pivotY = 0f
                        val s = lerp(1f, 0.72f, progress)
                        v.scaleX = s
                        v.scaleY = s
                    }
                    assetsDebtsRow?.let { v ->
                        val base = initialTop(v)
                        val target = lerp(base.toFloat(), (compactHeight * 0.48f), progress)
                        v.translationY = target - v.top
                        v.pivotX = v.width / 2f
                        v.pivotY = 0f
                        val s = lerp(1f, 0.84f, progress)
                        v.scaleX = s
                        v.scaleY = s
                    }
                } else {
                    // Generic compacting for Wallet Detail hero card or Balance summary card
                    var cursorY = dp(8f).toFloat()
                    for (i in 0 until card.childCount) {
                        val child = card.getChildAt(i)
                        if (child.visibility == View.GONE || child in brandViewsToFade) continue
                        val base = childInitialTops.getOrPut(child) { child.top }
                        val s = if (child is TextView && child.textSize >= 20f * density) {
                            lerp(1f, 0.75f, progress)
                        } else {
                            lerp(1f, 0.86f, progress)
                        }
                        child.pivotX = 0f
                        child.pivotY = 0f
                        child.scaleX = s
                        child.scaleY = s
                        child.translationY = lerp(base.toFloat(), cursorY, progress) - child.top
                        cursorY += (child.height * 0.86f) + dp(3f)
                    }
                }
            } finally {
                isApplying = false
            }
        }

        scroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            if (expandedHeight <= 0) return@setOnScrollChangeListener
            val raw = (scrollY / collapseDistance).coerceIn(0f, 1f)
            applyProgress(smoothstep(raw))
        }

        card.post {
            if (card.height > 0 && expandedHeight == 0) {
                expandedHeight = card.height
                for (i in 0 until card.childCount) {
                    val c = card.getChildAt(i)
                    childInitialTops[c] = c.top
                }
                applyProgress(smoothstep((scroll.scrollY / collapseDistance).coerceIn(0f, 1f)))
            }
        }
    }

    /**
     * Pins and compacts the Balance summary card inside Reports (`reports_screen`)
     * when scrolling through analytics sections.
     */
    fun attachReportsStickyBalanceCard(
        reportsScroll: ScrollView,
        cardsContainer: ViewGroup
    ) {
        val density = reportsScroll.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val stickyElevation = dp(1f).toFloat()
        reportsScroll.clipChildren = false
        reportsScroll.clipToPadding = false
        (reportsScroll.getChildAt(0) as? ViewGroup)?.apply {
            clipChildren = false
            clipToPadding = false
        }
        cardsContainer.clipChildren = false
        cardsContainer.clipToPadding = false

        var expandedHeight = 0
        var lastVisualHeight = -1
        var activeDrawable: StickySurfaceDrawable? = null
        var boundCard: ViewGroup? = null
        val clipRect = Rect()

        fun ensureCardBound(): ViewGroup? {
            val card = cardsContainer.getChildAt(0) as? ViewGroup ?: return null
            if (boundCard !== card) {
                boundCard = card
                expandedHeight = 0
                lastVisualHeight = -1
                card.clipChildren = true
                card.clipToOutline = true
                card.elevation = stickyElevation
                val surfaceColor = ContextCompat.getColor(card.context, R.color.rss_surface)
                val borderColor = ContextCompat.getColor(card.context, R.color.rss_card_border)
                activeDrawable = StickySurfaceDrawable(
                    fillColor = surfaceColor,
                    strokeColor = borderColor,
                    strokeWidthPx = (1f * density).coerceAtLeast(1f),
                    cornerRadiusPx = CORNER_RADIUS_EXPANDED_DP * density
                ).also { card.background = it }
            }
            return card
        }

        fun updateReportsSticky(scrollY: Int) {
            val card = ensureCardBound() ?: return
            val absoluteTop = (cardsContainer.top + card.top).toFloat()
            val translation = if (absoluteTop <= 0f && scrollY == 0) {
                0f
            } else {
                (scrollY - absoluteTop).coerceAtLeast(0f)
            }
            card.translationY = translation

            if (card.height <= 0 || card.width <= 0) return
            if (expandedHeight == 0) expandedHeight = card.height

            val compactHeight = computeCompactHeight(expandedHeight, dp(48f).coerceAtMost(expandedHeight))
            val compactDistance = (expandedHeight - compactHeight).coerceAtLeast(dp(42f))
            val linear = ((scrollY - absoluteTop.coerceAtLeast(0f)) / compactDistance).coerceIn(0f, 1f)
            val progress = smoothstep(linear)

            val visualHeight = lerp(expandedHeight.toFloat(), compactHeight.toFloat(), linear)
                .roundToInt()
                .coerceIn(1, expandedHeight)
            val topCorner = lerp(CORNER_RADIUS_EXPANDED_DP * density, 0f, progress)
            val bottomCorner = lerp(
                CORNER_RADIUS_EXPANDED_DP * density,
                CORNER_RADIUS_COMPACT_BOTTOM_DP * density,
                progress
            )
            activeDrawable?.update(
                visualHeight,
                topCorner,
                bottomCorner,
                fillAlpha = 255
            )

            if (lastVisualHeight != visualHeight) {
                lastVisualHeight = visualHeight
                if (visualHeight < expandedHeight) {
                    clipRect.set(0, 0, card.width, visualHeight)
                    card.clipBounds = clipRect
                } else {
                    card.clipBounds = null
                }
            }

            // Expand to full screen width smoothly when pinned (counters reports container 18dp horizontal padding)
            val marginExpand = lerp(0f, -dp(18f).toFloat(), progress)
            val scaleW = if (card.width > 0 && progress > 0.01f) {
                (card.width + (-marginExpand * 2f)) / card.width.toFloat()
            } else 1f
            card.pivotX = card.width / 2f
            card.pivotY = 0f
            card.scaleX = scaleW
            card.scaleY = 1f

            // Compact internal children smoothly
            val headerTv = card.getChildAt(0) as? TextView
            val cols = card.getChildAt(1) as? ViewGroup
            val noteTv = card.getChildAt(2) as? TextView
            headerTv?.let {
                val targetTop = dp(5f).toFloat()
                it.translationY = lerp(it.top.toFloat(), targetTop, progress) - it.top
                it.pivotX = 0f
                it.pivotY = 0f
                val s = lerp(1f, 0.86f, progress)
                it.scaleX = s
                it.scaleY = s
            }
            cols?.let {
                val targetTop = dp(24f).toFloat()
                it.translationY = lerp(it.top.toFloat(), targetTop, progress) - it.top
                it.pivotX = it.width / 2f
                it.pivotY = 0f
                val s = lerp(1f, 0.84f, progress)
                it.scaleX = s
                it.scaleY = s
            }
            noteTv?.alpha = (1f - progress * 2.5f).coerceIn(0f, 1f)
        }

        reportsScroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            updateReportsSticky(scrollY)
        }
        cardsContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            ensureCardBound()?.post { updateReportsSticky(reportsScroll.scrollY) }
        }
    }

    /**
     * Flicker-free pinned sticky-header coordinator for any scrollable balance/summary screen.
     * Both [normalCard] and [compactCard] sit inside an overlaid [stickyHeader] at Gravity.TOP
     * over [scroll]. Un-scrolled [scrollContent] top padding stays synced to the expanded header
     * height while scroll-time swaps mutate only GPU properties (visibility/alpha/translation/scale)
     * with zero requestLayout() calls during scroll.
     */
    fun attachOverlayStickySwap(
        scroll: ScrollView,
        scrollContent: View,
        stickyHeader: ViewGroup,
        normalCard: View,
        compactCard: View,
        collapseRangeDp: Int = 64,
        extraTopGapDp: Int = 6
    ) {
        val density = scroll.resources.displayMetrics.density
        fun dp(value: Float): Int = (value * density).roundToInt()

        val slidePx = dp(10f).toFloat()
        val collapseStartPx = dp(4f).toFloat()
        val baseCollapseRangePx = dp(collapseRangeDp.toFloat()).toFloat().coerceAtLeast(1f)
        val interpolator = androidx.interpolator.view.animation.FastOutSlowInInterpolator()

        normalCard.pivotY = 0f
        compactCard.pivotY = 0f
        normalCard.visibility = View.VISIBLE
        normalCard.alpha = 1f
        normalCard.translationY = 0f
        normalCard.scaleX = 1f
        normalCard.scaleY = 1f
        compactCard.visibility = View.GONE
        compactCard.alpha = 0f
        compactCard.translationY = 0f
        compactCard.scaleX = 1f
        compactCard.scaleY = 1f

        var isSticky = false
        var lastElevated = false
        var lastHeaderHeight = 0

        fun applyScroll(scrollY: Int) {
            val maxScrollPx = if (scroll.height > 0 && scrollContent.height > 0) {
                (scrollContent.height - scroll.height).coerceAtLeast(0)
            } else {
                0
            }
            val progress = if (maxScrollPx in 1 until dp(16f)) {
                0f
            } else {
                val rangeCap = collapseStartPx + baseCollapseRangePx
                val effectiveRangePx = if (maxScrollPx > 0 && maxScrollPx < rangeCap) {
                    (maxScrollPx - collapseStartPx).coerceAtLeast(dp(12f).toFloat())
                } else {
                    baseCollapseRangePx
                }
                ((scrollY - collapseStartPx) / effectiveRangePx).coerceIn(0f, 1f)
            }
            isSticky = progress >= 0.5f

            if (progress <= 0.01f) {
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (compactCard.visibility != View.GONE) compactCard.visibility = View.GONE
                normalCard.alpha = 1f
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                compactCard.alpha = 0f
                compactCard.translationY = 0f
                compactCard.scaleX = 1f
                compactCard.scaleY = 1f
            } else if (progress >= 0.99f) {
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (compactCard.visibility != View.VISIBLE) compactCard.visibility = View.VISIBLE
                normalCard.alpha = 0f
                normalCard.translationY = 0f
                normalCard.scaleX = 1f
                normalCard.scaleY = 1f
                compactCard.alpha = 1f
                compactCard.translationY = 0f
                compactCard.scaleX = 1f
                compactCard.scaleY = 1f
            } else if (progress < 0.5f) {
                val phase = (progress / 0.5f).coerceIn(0f, 1f)
                if (normalCard.visibility != View.VISIBLE) normalCard.visibility = View.VISIBLE
                if (compactCard.visibility != View.GONE) compactCard.visibility = View.GONE
                normalCard.alpha = 1f - phase
                normalCard.translationY = -slidePx * phase
                val s = 1f - 0.03f * phase
                normalCard.scaleX = s
                normalCard.scaleY = s
                compactCard.alpha = 0f
            } else {
                val phase = ((progress - 0.5f) / 0.5f).coerceIn(0f, 1f)
                if (normalCard.visibility != View.GONE) normalCard.visibility = View.GONE
                if (compactCard.visibility != View.VISIBLE) compactCard.visibility = View.VISIBLE
                compactCard.alpha = phase
                compactCard.translationY = slidePx * (1f - phase)
                val s = 0.97f + 0.03f * phase
                compactCard.scaleX = s
                compactCard.scaleY = s
                normalCard.alpha = 0f
            }

            val elevated = scrollY > 4
            if (elevated != lastElevated) {
                lastElevated = elevated
                stickyHeader.animate().cancel()
                stickyHeader.animate()
                    .translationZ(if (elevated) dp(2f).toFloat() else 0f)
                    .setDuration(140L)
                    .setInterpolator(interpolator)
                    .start()
            }
        }

        fun syncPadding() {
            val h = stickyHeader.height
            if (h <= 0) return
            val targetPad = h + dp(extraTopGapDp.toFloat())
            if (!isSticky && scroll.scrollY <= dp(12f) && targetPad != lastHeaderHeight) {
                lastHeaderHeight = targetPad
                scrollContent.setPadding(
                    scrollContent.paddingLeft,
                    targetPad,
                    scrollContent.paddingRight,
                    scrollContent.paddingBottom
                )
            }
        }

        stickyHeader.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncPadding() }
        stickyHeader.post {
            syncPadding()
            applyScroll(scroll.scrollY)
        }
        scroll.setOnScrollChangeListener { _, _, scrollY, _, _ -> applyScroll(scrollY) }
    }

    /**
     * Reveals a compact sticky summary bar over [scroll] once the user scrolls past
     * a tall hero/chart card (e.g. the Donut chart in Structure view), while clamping the
     * reveal threshold on shorter lists so the sticky card always completes its fade-in.
     */
    fun attachScrollRevealStickyBar(
        scroll: ScrollView,
        stickyBar: View,
        thresholdPxProvider: () -> Int
    ) {
        val density = scroll.resources.displayMetrics.density
        val slidePx = (8f * density)
        stickyBar.visibility = View.GONE
        stickyBar.alpha = 0f
        stickyBar.translationY = -slidePx

        fun applyScroll(scrollY: Int) {
            val rawThreshold = thresholdPxProvider().coerceAtLeast((72f * density).roundToInt())
            val content = scroll.getChildAt(0)
            val maxScrollPx = if (content != null && scroll.height > 0 && content.height > 0) {
                (content.height - scroll.height).coerceAtLeast(0)
            } else {
                0
            }
            if (maxScrollPx in 1 until (24f * density).roundToInt()) {
                if (stickyBar.visibility != View.GONE) stickyBar.visibility = View.GONE
                stickyBar.alpha = 0f
                stickyBar.translationY = -slidePx
                return
            }
            val threshold = if (maxScrollPx > (36f * density).roundToInt()) {
                minOf(rawThreshold, maxOf((36f * density).roundToInt(), (maxScrollPx * 0.45f).roundToInt()))
            } else {
                rawThreshold
            }
            val fadeSpan = if (maxScrollPx > threshold) {
                minOf(36f * density, maxOf(14f * density, (maxScrollPx - threshold).toFloat()))
            } else {
                36f * density
            }
            val progress = ((scrollY - threshold) / fadeSpan).coerceIn(0f, 1f)
            if (progress <= 0.01f) {
                if (stickyBar.visibility != View.GONE) stickyBar.visibility = View.GONE
                stickyBar.alpha = 0f
                stickyBar.translationY = -slidePx
            } else {
                if (stickyBar.visibility != View.VISIBLE) stickyBar.visibility = View.VISIBLE
                val eased = smoothstep(progress)
                stickyBar.alpha = eased
                stickyBar.translationY = -slidePx * (1f - eased)
            }
        }

        scroll.setOnScrollChangeListener { _, _, scrollY, _, _ -> applyScroll(scrollY) }
        stickyBar.post { applyScroll(scroll.scrollY) }
    }

    /**
     * Drawable that renders a rounded-corner card surface whose visual height and
     * top/bottom radii animate smoothly without mutating View bounds or LayoutParams.
     */
    private class StickySurfaceDrawable(
        fillColor: Int,
        strokeColor: Int,
        private val strokeWidthPx: Float,
        cornerRadiusPx: Float
    ) : Drawable() {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = strokeColor
            strokeWidth = strokeWidthPx
        }
        private val rect = RectF()
        private val path = Path()
        private var visualHeight: Int = -1
        private var topRadius: Float = cornerRadiusPx
        private var bottomRadius: Float = cornerRadiusPx
        private var fillAlpha: Int = 255
        private val radii = FloatArray(8)

        fun update(
            visualHeight: Int,
            topCornerPx: Float,
            bottomCornerPx: Float,
            fillAlpha: Int = 255
        ) {
            val nextAlpha = fillAlpha.coerceIn(0, 255)
            if (this.visualHeight == visualHeight &&
                this.topRadius == topCornerPx &&
                this.bottomRadius == bottomCornerPx &&
                this.fillAlpha == nextAlpha
            ) return
            this.visualHeight = visualHeight
            this.topRadius = topCornerPx
            this.bottomRadius = bottomCornerPx
            this.fillAlpha = nextAlpha
            fillPaint.alpha = nextAlpha
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val targetBottom = if (visualHeight > 0) minOf(b.bottom, b.top + visualHeight) else b.bottom
            val halfStroke = strokeWidthPx / 2f
            rect.set(
                b.left + halfStroke,
                b.top + halfStroke,
                b.right - halfStroke,
                (targetBottom - halfStroke).coerceAtLeast(b.top + halfStroke + 1f)
            )
            radii[0] = topRadius; radii[1] = topRadius
            radii[2] = topRadius; radii[3] = topRadius
            radii[4] = bottomRadius; radii[5] = bottomRadius
            radii[6] = bottomRadius; radii[7] = bottomRadius
            path.reset()
            path.addRoundRect(rect, radii, Path.Direction.CW)
            canvas.drawPath(path, fillPaint)
            canvas.drawPath(path, strokePaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            strokePaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            strokePaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
