package com.riyaz.rssmoneymanager

import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.util.Patterns
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.riyaz.rssmoneymanager.databinding.ActivityAuthBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-page Authentication & Real Email Verification Activity:
 * 1. Register / Sign In form with Razeen Smart Solutions brand logo and app version in footer
 * 2. Real 6-digit Email OTP verification (sent via AuthEmailService / Resend API)
 * 3. Welcome celebration + First-Time Setup (Currency, Account, Start Money, More Settings)
 */
class AuthActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAuthBinding
    private lateinit var authStore: AuthAccountStore

    private var isLoginMode: Boolean = false
    private var pendingEmail: String = ""
    private var pendingName: String = ""
    private var pendingReturningCustomer: Boolean = false
    private var resendTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityAuthBinding.inflate(layoutInflater)
        setContentView(binding.root)

        authStore = AuthAccountStore(this)
        isLoginMode = intent.getStringExtra(EXTRA_INITIAL_MODE) == MODE_LOGIN

        ThemeManager.applyAccentPill(binding.authSubmitButton)
        ThemeManager.applyAccentPill(binding.otpVerifyButton)
        ThemeManager.applyAccentPill(binding.celebrationPill)
        ThemeManager.applyAccentPill(binding.celebrationEnterButton)

        val versionLabel = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        binding.authFooterBrand.text = "Razeen Smart Solution"
        binding.authFooterVersion.text = versionLabel
        binding.otpFooterBrand.text = "Razeen Smart Solution"
        binding.otpFooterVersion.text = versionLabel
        binding.celebrationFooterBrand.text = "Razeen Smart Solution"
        binding.celebrationFooterVersion.text = versionLabel

        setupModeSwitcher()
        setupCredentialsActions()
        setupOtpActions()
        setupCelebrationActions()
        applyAuthModeUi()
    }

    private fun setupModeSwitcher() {
        binding.authTabRegister.setOnClickListener {
            if (isLoginMode) {
                isLoginMode = false
                applyAuthModeUi()
            }
        }
        binding.authTabLogin.setOnClickListener {
            if (!isLoginMode) {
                isLoginMode = true
                applyAuthModeUi()
            }
        }
    }

    private fun applyAuthModeUi() {
        val muted = ContextCompat.getColor(this, R.color.rss_muted)
        binding.authStatusBanner.visibility = View.GONE

        if (isLoginMode) {
            ThemeManager.applyAccentPill(binding.authTabLogin)
            binding.authTabLogin.setTypeface(null, Typeface.BOLD)
            binding.authTabRegister.background = null
            binding.authTabRegister.setTextColor(muted)
            binding.authTabRegister.setTypeface(null, Typeface.NORMAL)

            binding.authHeading.text = "Welcome Back"
            binding.authNameGroup.visibility = View.GONE
            binding.authTermsCheckbox.visibility = View.GONE
            binding.authSubmitButton.text = "Sign In & Send OTP"
        } else {
            ThemeManager.applyAccentPill(binding.authTabRegister)
            binding.authTabRegister.setTypeface(null, Typeface.BOLD)
            binding.authTabLogin.background = null
            binding.authTabLogin.setTextColor(muted)
            binding.authTabLogin.setTypeface(null, Typeface.NORMAL)

            binding.authHeading.text = "Create Your Account"
            binding.authNameGroup.visibility = View.VISIBLE
            binding.authTermsCheckbox.visibility = View.VISIBLE
            binding.authSubmitButton.text = "Create Account & Send OTP"
        }
    }

    private fun setupCredentialsActions() {
        binding.authSubmitButton.setOnClickListener {
            if (isLoginMode) handleLoginSubmit() else handleRegisterSubmit()
        }
    }

    private fun handleRegisterSubmit() {
        val fullName = binding.authNameInput.text.toString().trim()
        val email = binding.authEmailInput.text.toString().trim()
        val password = binding.authPasswordInput.text.toString()

        if (fullName.length < 2) {
            showCredentialsError("Please enter your full name.")
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showCredentialsError("Please enter a valid email address.")
            return
        }
        if (password.length < 6) {
            showCredentialsError("Password must be at least 6 characters.")
            return
        }
        if (!binding.authTermsCheckbox.isChecked) {
            showCredentialsError("Please accept the Terms & Privacy Policy.")
            return
        }

        val existing = authStore.findAccount(email)
        if (existing != null && existing.verified) {
            showCredentialsError("This email is already registered. Switch to Sign In.")
            return
        }

        val account = authStore.registerPendingAccount(fullName, email, password)
        pendingEmail = account.email
        pendingName = account.displayName
        pendingReturningCustomer = false
        sendOtpAndProceed()
    }

    private fun handleLoginSubmit() {
        val email = binding.authEmailInput.text.toString().trim()
        val password = binding.authPasswordInput.text.toString()

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showCredentialsError("Please enter your registered email address.")
            return
        }
        if (password.isBlank()) {
            showCredentialsError("Please enter your password.")
            return
        }

        val existing = authStore.findAccount(email)
        if (existing == null) {
            showCredentialsError("No account found for this email. Switch to Register.")
            return
        }
        if (!authStore.verifyPassword(existing, password)) {
            showCredentialsError("Incorrect password.")
            return
        }

        pendingEmail = existing.email
        pendingName = existing.displayName
        pendingReturningCustomer = existing.verified
        sendOtpAndProceed()
    }

    private fun sendOtpAndProceed() {
        setCredentialsLoading(true)
        binding.authStatusBanner.visibility = View.GONE

        val purpose = if (pendingReturningCustomer) "login" else "register"
        val otpCode = authStore.generateAndStoreOtp(pendingEmail, purpose)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                AuthEmailService.sendOtpEmail(
                    context = applicationContext,
                    recipientEmail = pendingEmail,
                    recipientName = pendingName,
                    otpCode = otpCode,
                    purposeLabel = if (pendingReturningCustomer) "Sign In" else "Account Registration"
                )
            }
            setCredentialsLoading(false)
            showOtpStep(
                bannerMessage = if (result.deliveredViaNetwork) {
                    "✓ 6-digit OTP sent to $pendingEmail."
                } else {
                    "✓ ${result.message}"
                },
                isError = false
            )
        }
    }

    private fun showOtpStep(bannerMessage: String, isError: Boolean) {
        binding.otpSentSubtitle.text = "Code sent to $pendingEmail"
        binding.otpCodeInput.setText("")
        showOtpBanner(bannerMessage, isError)
        transitionStep(
            hide = listOf(binding.authCredentialsPage, binding.authCelebrationPage),
            show = binding.authOtpPage
        )
        startResendCountdown()
    }

    private fun setupOtpActions() {
        binding.otpBackButton.setOnClickListener {
            resendTimer?.cancel()
            transitionStep(
                hide = listOf(binding.authOtpPage, binding.authCelebrationPage),
                show = binding.authCredentialsPage
            )
        }

        binding.otpVerifyButton.setOnClickListener {
            val entered = binding.otpCodeInput.text.toString().trim()
            if (entered.length != 6) {
                showOtpBanner("Please enter the 6-digit OTP code.", isError = true)
                return@setOnClickListener
            }

            when (val verification = authStore.verifyOtp(pendingEmail, entered)) {
                is AuthAccountStore.OtpVerificationResult.Failure -> {
                    showOtpBanner(verification.reason, isError = true)
                }
                is AuthAccountStore.OtpVerificationResult.Success -> {
                    resendTimer?.cancel()
                    completeVerificationAndCelebrate()
                }
            }
        }

        binding.otpResendButton.setOnClickListener {
            val waitSeconds = authStore.secondsUntilResendAllowed()
            if (waitSeconds > 0) {
                showOtpBanner("Please wait ${waitSeconds}s before requesting another OTP.", isError = true)
                return@setOnClickListener
            }
            binding.otpProgress.visibility = View.VISIBLE
            binding.otpResendButton.isEnabled = false
            val purpose = if (pendingReturningCustomer) "login" else "register"
            val newCode = authStore.generateAndStoreOtp(pendingEmail, purpose)

            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    AuthEmailService.sendOtpEmail(
                        context = applicationContext,
                        recipientEmail = pendingEmail,
                        recipientName = pendingName,
                        otpCode = newCode,
                        purposeLabel = if (pendingReturningCustomer) "Sign In" else "Account Registration"
                    )
                }
                binding.otpProgress.visibility = View.GONE
                showOtpBanner("✓ ${result.message}", isError = false)
                startResendCountdown()
            }
        }
    }

    private fun completeVerificationAndCelebrate() {
        val account = if (pendingReturningCustomer) {
            authStore.recordReturningSignIn(pendingEmail)
        } else {
            authStore.markAccountVerifiedAndSignIn(pendingEmail)
        }
        val displayName = account?.displayName?.ifBlank { pendingName } ?: pendingName

        if (pendingReturningCustomer) {
            binding.celebrationPill.text = "✓ WELCOME BACK"
            binding.celebrationTitle.text = "Welcome Back, $displayName!"
            binding.celebrationSubtitle.text = "Your account is verified."
            binding.celebrationEnterButton.text = "Continue to Dashboard →"
        } else {
            binding.celebrationPill.text = "✓ EMAIL VERIFIED"
            binding.celebrationTitle.text = "Welcome, $displayName!"
            binding.celebrationSubtitle.text = "Next: Set your Currency, Primary Account & Start Money."
            binding.celebrationEnterButton.text = "Configure Currency & Start Money →"
        }

        transitionStep(
            hide = listOf(binding.authCredentialsPage, binding.authOtpPage),
            show = binding.authCelebrationPage
        )

        binding.celebrationBadgeContainer.scaleX = 0.85f
        binding.celebrationBadgeContainer.scaleY = 0.85f
        binding.celebrationBadgeContainer.alpha = 0f
        binding.celebrationBadgeContainer.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(140L)
            .start()

        lifecycleScope.launch {
            val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}"
            val result = withContext(Dispatchers.IO) {
                if (pendingReturningCustomer) {
                    AuthEmailService.sendLoginSuccessAlertEmail(applicationContext, pendingEmail, displayName, deviceLabel)
                } else {
                    AuthEmailService.sendWelcomeRegistrationEmail(applicationContext, pendingEmail, displayName)
                }
            }
            binding.celebrationEmailStatus.text = "✉ ${result.message}"
        }
    }

    private fun setupCelebrationActions() {
        binding.celebrationEnterButton.setOnClickListener {
            if (!CurrencyManager.isFirstTimeWorkspaceSetupCompleted(this)) {
                FirstTimeSetupHelper.showSetupDialog(
                    activity = this,
                    isInitialLaunch = true,
                    onCompleted = {
                        launchMainDashboard()
                    }
                )
            } else {
                launchMainDashboard()
            }
        }
    }

    private fun launchMainDashboard() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    private fun startResendCountdown() {
        resendTimer?.cancel()
        val seconds = authStore.secondsUntilResendAllowed().coerceAtLeast(30)
        binding.otpResendButton.isEnabled = false
        resendTimer = object : CountDownTimer(seconds * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val sec = ((millisUntilFinished + 999L) / 1000L).toInt()
                binding.otpResendButton.text = "Resend OTP in ${sec}s"
            }

            override fun onFinish() {
                binding.otpResendButton.isEnabled = true
                binding.otpResendButton.text = "Resend OTP"
            }
        }.start()
    }

    private fun setCredentialsLoading(loading: Boolean) {
        binding.authProgress.visibility = if (loading) View.VISIBLE else View.GONE
        binding.authSubmitButton.isEnabled = !loading
        binding.authSubmitButton.alpha = if (loading) 0.6f else 1f
    }

    private fun showCredentialsError(message: String) {
        binding.authStatusBanner.text = message
        binding.authStatusBanner.setTextColor(ContextCompat.getColor(this, R.color.rss_expense))
        binding.authStatusBanner.visibility = View.VISIBLE
    }

    private fun showOtpBanner(message: String, isError: Boolean) {
        binding.otpStatusBanner.text = message
        binding.otpStatusBanner.setTextColor(
            ContextCompat.getColor(this, if (isError) R.color.rss_expense else R.color.rss_income)
        )
        binding.otpStatusBanner.visibility = View.VISIBLE
    }

    private fun transitionStep(hide: List<View>, show: View) {
        hide.forEach { it.visibility = View.GONE }
        show.alpha = 0f
        show.translationY = 12f
        show.visibility = View.VISIBLE
        show.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(140L)
            .start()
    }

    override fun onDestroy() {
        resendTimer?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_INITIAL_MODE = "extra_initial_mode"
        const val MODE_REGISTER = "register"
        const val MODE_LOGIN = "login"
    }
}
