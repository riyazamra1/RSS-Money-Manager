package com.riyaz.rssmoneymanager

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.riyaz.rssmoneymanager.databinding.ActivityOnboardingBinding
import kotlin.math.abs

/**
 * Full-page animated App Features Flow shown immediately after Splash Screen.
 * Guides new users through RSS Money Manager capabilities before Login / Register.
 * Features automatic card timer playback, manual swipe, and Next button.
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var authStore: AuthAccountStore
    private val handler = Handler(Looper.getMainLooper())

    private val autoPlayRunnable = object : Runnable {
        override fun run() {
            val current = binding.onboardingPager.currentItem
            if (current < slides.lastIndex) {
                binding.onboardingPager.setCurrentItem(current + 1, true)
                handler.postDelayed(this, 3800L)
            }
        }
    }

    private data class FeatureSlide(
        val badge: String,
        val emoji: String,
        val title: String,
        val subtitle: String,
        val highlight1: String,
        val highlight2: String,
        val highlight3: String
    )

    private val slides = listOf(
        FeatureSlide(
            badge = "FAST ENTRY",
            emoji = "⚡",
            title = "Lightning-Fast Money Tracking",
            subtitle = "Log expenses, income, and wallet transfers on a full-page entry screen built for everyday speed.",
            highlight1 = "✓  Automatic Count × Amount = Total precision math",
            highlight2 = "✓  Optional line items & receipt photo attachments",
            highlight3 = "✓  Smart Memory auto-suggests categories as you type"
        ),
        FeatureSlide(
            badge = "CLEAR REPORTS",
            emoji = "📊",
            title = "Clear Reports & Smart Budgets",
            subtitle = "Understand exactly where every cent goes with live trend graphs, pie rankings, and spending alerts.",
            highlight1 = "✓  Daily trend curves and category pie breakdowns",
            highlight2 = "✓  Smart Budgets & Savings Goals with live progress",
            highlight3 = "✓  Instant search, filters & swipe-to-delete with confirmation"
        ),
        FeatureSlide(
            badge = "ALL ACCOUNTS",
            emoji = "👛",
            title = "All Wallets & Currencies Unified",
            subtitle = "Track Cash, Bank Cards, Savings, Credit Cards, and Debts cleanly across multiple currencies.",
            highlight1 = "✓  Net Assets summary with one-tap privacy masking",
            highlight2 = "✓  Seamless wallet-to-wallet transfers & debt tracking",
            highlight3 = "✓  CSV & JSON backups with checksum verification"
        ),
        FeatureSlide(
            badge = "PRIVATE & YOURS",
            emoji = "🛡️",
            title = "Secure, Branded & Customizable",
            subtitle = "Protected with real email OTP verification, PIN lock, Light/Dark appearance, and 6 rich color themes.",
            highlight1 = "✓  Real email OTP verification & welcome alerts",
            highlight2 = "✓  Offline-first database — your records stay private",
            highlight3 = "✓  Switch themes and Light/Dark appearance anytime"
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        authStore = AuthAccountStore(this)
        ThemeManager.applyAccentPill(binding.onboardingNextButton)

        setupPager()
        setupIndicators(0)
        setupButtons()
        // This tour follows successful RSS Core registration. Signed-in users do not
        // need a second sign-in link on the tour screen.
        if (authStore.isSignedIn()) {
            binding.onboardingLoginLink.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        handler.postDelayed(autoPlayRunnable, 3800L)
    }

    override fun onPause() {
        handler.removeCallbacks(autoPlayRunnable)
        super.onPause()
    }

    private fun setupPager() {
        binding.onboardingPager.adapter = FeaturePagerAdapter(slides)
        binding.onboardingPager.setPageTransformer { page, position ->
            val absPos = abs(position)
            page.alpha = (1f - absPos * 0.45f).coerceIn(0.3f, 1f)
            val scale = 0.90f + (1f - absPos.coerceAtMost(1f)) * 0.10f
            page.scaleX = scale
            page.scaleY = scale
            page.translationY = absPos * dp(18)
        }
        binding.onboardingPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                setupIndicators(position)
                val isLast = position == slides.lastIndex
                binding.onboardingNextButton.text = if (isLast) "Get Started  →" else "Next  →"
                binding.onboardingNextButton.animate()
                    .scaleX(0.97f).scaleY(0.97f).setDuration(90L)
                    .withEndAction {
                        binding.onboardingNextButton.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                    }.start()
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) {
                    handler.removeCallbacks(autoPlayRunnable)
                } else if (state == ViewPager2.SCROLL_STATE_IDLE) {
                    handler.removeCallbacks(autoPlayRunnable)
                    if (binding.onboardingPager.currentItem < slides.lastIndex) {
                        handler.postDelayed(autoPlayRunnable, 3800L)
                    }
                }
            }
        })
    }

    private fun setupIndicators(activeIndex: Int) {
        binding.onboardingDotsContainer.removeAllViews()
        val accent = ThemeManager.getColorTheme(this).accent
        val inactive = ContextCompat.getColor(this, R.color.rss_card_border)

        slides.indices.forEach { idx ->
            val active = idx == activeIndex
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(if (active) 28 else 9),
                    dp(9)
                ).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(9).toFloat()
                    setColor(if (active) accent else inactive)
                }
            }
            binding.onboardingDotsContainer.addView(dot)
        }
    }

    private fun setupButtons() {
        binding.onboardingSkipButton.setOnClickListener {
            finishFeatureTour()
        }
        binding.onboardingNextButton.setOnClickListener {
            handler.removeCallbacks(autoPlayRunnable)
            val current = binding.onboardingPager.currentItem
            if (current < slides.lastIndex) {
                binding.onboardingPager.setCurrentItem(current + 1, true)
                handler.postDelayed(autoPlayRunnable, 3800L)
            } else {
                finishFeatureTour()
            }
        }
        binding.onboardingLoginLink.setOnClickListener {
            proceedToAuth(AuthActivity.MODE_LOGIN)
        }
    }

    private fun finishFeatureTour() {
        authStore.setFeatureTourCompleted(true)
        if (authStore.isSignedIn()) {
            startActivity(Intent(this, SplashActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
            finish()
        } else {
            proceedToAuth(AuthActivity.MODE_REGISTER)
        }
    }

    private fun proceedToAuth(initialMode: String) {
        authStore.setOnboardingCompleted(true)
        startActivity(Intent(this, AuthActivity::class.java).apply {
            putExtra(AuthActivity.EXTRA_INITIAL_MODE, initialMode)
        })
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class FeaturePagerAdapter(
        private val items: List<FeatureSlide>
    ) : RecyclerView.Adapter<FeaturePagerAdapter.SlideViewHolder>() {

        inner class SlideViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val heroContainer: View = itemView.findViewById(R.id.slide_hero_container)
            val heroEmoji: TextView = itemView.findViewById(R.id.slide_hero_emoji)
            val badgePill: TextView = itemView.findViewById(R.id.slide_badge_pill)
            val title: TextView = itemView.findViewById(R.id.slide_title)
            val subtitle: TextView = itemView.findViewById(R.id.slide_subtitle)
            val highlight1: TextView = itemView.findViewById(R.id.slide_highlight_1)
            val highlight2: TextView = itemView.findViewById(R.id.slide_highlight_2)
            val highlight3: TextView = itemView.findViewById(R.id.slide_highlight_3)
            var floatAnimator: ObjectAnimator? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SlideViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_onboarding_page, parent, false)
            return SlideViewHolder(view)
        }

        override fun onBindViewHolder(holder: SlideViewHolder, position: Int) {
            val slide = items[position]
            holder.heroEmoji.text = slide.emoji
            holder.badgePill.text = slide.badge
            ThemeManager.applyAccentPill(holder.badgePill)
            holder.title.text = slide.title
            holder.subtitle.text = slide.subtitle
            holder.highlight1.text = slide.highlight1
            holder.highlight2.text = slide.highlight2
            holder.highlight3.text = slide.highlight3

            holder.floatAnimator?.cancel()
            holder.heroContainer.translationY = 0f
            holder.floatAnimator = ObjectAnimator.ofFloat(
                holder.heroContainer,
                View.TRANSLATION_Y,
                0f,
                -dp(8).toFloat(),
                0f
            ).apply {
                duration = 2600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        }

        override fun onViewRecycled(holder: SlideViewHolder) {
            holder.floatAnimator?.cancel()
            holder.floatAnimator = null
            super.onViewRecycled(holder)
        }

        override fun getItemCount(): Int = items.size
    }
}
