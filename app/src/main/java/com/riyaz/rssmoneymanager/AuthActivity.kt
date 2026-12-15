package com.riyaz.rssmoneymanager

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.CountDownTimer
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.riyaz.rssmoneymanager.databinding.ActivityAuthBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-page Authentication & Real Email Verification Activity:
 * 1. Register (with Confirm Password) / Sign In (with Forgot Password) + hide/view password with brief last-char reveal
 * 2. Real 6-digit Email OTP verification (for Register, Sign In, and Password Reset)
 * 3. Full-screen Forgot Password -> OTP -> account recovery confirmation (sign-in remains OTP-only)
 * 4. Welcome celebration + First-Time Setup (Currency, Account, Start Money, More Settings)
 */
class AuthActivity : AppCompatActivity() {

    private enum class OtpFlowMode {
        REGISTER,
        LOGIN,
        FORGOT_PASSWORD
    }

    private lateinit var binding: ActivityAuthBinding
    private lateinit var authStore: AuthAccountStore
    private lateinit var rssKitClient: RssKitAccountClient

    private lateinit var passwordController: PasswordFieldController
    private lateinit var confirmPasswordController: PasswordFieldController
    private lateinit var resetNewPasswordController: PasswordFieldController
    private lateinit var resetConfirmPasswordController: PasswordFieldController

    private var isLoginMode: Boolean = false
    private var isPasswordLoginMode: Boolean = false
    private var otpFlowMode: OtpFlowMode = OtpFlowMode.REGISTER
    private var pendingEmail: String = ""
    private var pendingName: String = ""
    private var pendingResetToken: String = ""
    private var pendingTermsAccepted: Boolean = false
    private var remoteConfirmedNotRegisteredEmail: String = ""
    private var resendTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applySavedAppearance(this)
        super.onCreate(savedInstanceState)
        binding = ActivityAuthBinding.inflate(layoutInflater)
        setContentView(binding.root)

        authStore = AuthAccountStore(this)
        rssKitClient = RssKitAccountClient(this)
        isLoginMode = intent.getStringExtra(EXTRA_INITIAL_MODE) == MODE_LOGIN

        ThemeManager.applyAccentPill(binding.authSubmitButton)
        ThemeManager.applyAccentPill(binding.otpVerifyButton)
        ThemeManager.applyAccentPill(binding.celebrationPill)
        ThemeManager.applyAccentPill(binding.celebrationEnterButton)
        ThemeManager.applyAccentPill(binding.forgotSendOtpButton)
        ThemeManager.applyAccentPill(binding.resetSubmitButton)

        val versionLabel = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        binding.authFooterBrand.text = "Razeen Smart Solution"
        binding.authFooterVersion.text = versionLabel
        binding.otpFooterBrand.text = "Razeen Smart Solution"
        binding.otpFooterVersion.text = versionLabel
        binding.celebrationFooterBrand.text = "Razeen Smart Solution"
        binding.celebrationFooterVersion.text = versionLabel

        setupPasswordControllers()
        setupModeSwitcher()
        setupCredentialsActions()
        setupForgotPasswordActions()
        setupResetPasswordActions()
        setupOtpActions()
        binding.authRestoreOtpButton.visibility = View.GONE
        setupCelebrationActions()
        setupBackNavigation()
        applyAuthModeUi()
    }

    private fun setupPasswordControllers() {
        passwordController = PasswordFieldController(binding.authPasswordInput, binding.authPasswordToggle)
        confirmPasswordController = PasswordFieldController(binding.authConfirmPasswordInput, binding.authConfirmPasswordToggle)
        resetNewPasswordController = PasswordFieldController(binding.resetNewPasswordInput, binding.resetNewPasswordToggle)
        resetConfirmPasswordController = PasswordFieldController(binding.resetConfirmPasswordInput, binding.resetConfirmPasswordToggle)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.authResetPasswordPage.visibility == View.VISIBLE -> {
                        pendingResetToken = ""
                        showForgotPasswordPage()
                    }
                    binding.authOtpPage.visibility == View.VISIBLE -> {
                        resendTimer?.cancel()
                        if (otpFlowMode == OtpFlowMode.FORGOT_PASSWORD) {
                            showForgotPasswordPage()
                        } else {
                            showCredentialsPage()
                        }
                    }
                    binding.authForgotPasswordPage.visibility == View.VISIBLE -> {
                        showCredentialsPage()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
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
                isPasswordLoginMode = false
                applyAuthModeUi()
            }
        }
        binding.authLoginOtpOption.setOnClickListener {
            isPasswordLoginMode = false
            applyAuthModeUi()
        }
        binding.authLoginPasswordOption.setOnClickListener {
            isPasswordLoginMode = true
            applyAuthModeUi()
        }
    }

    private fun applyAuthModeUi(clearBanner: Boolean = true) {
        val muted = ContextCompat.getColor(this, R.color.rss_muted)
        if (clearBanner) {
            binding.authStatusBanner.visibility = View.GONE
            binding.authRestoreOtpButton.visibility = View.GONE
        }

        if (isLoginMode) {
            ThemeManager.applyAccentPill(binding.authTabLogin)
            binding.authTabLogin.setTypeface(null, Typeface.BOLD)
            binding.authTabRegister.background = null
            binding.authTabRegister.setTextColor(muted)
            binding.authTabRegister.setTypeface(null, Typeface.NORMAL)

            binding.authHeading.text = "Welcome Back"
            binding.authEmailLabel.text = "EMAIL / USERNAME"
            binding.authNameGroup.visibility = View.GONE
            binding.authConfirmPasswordGroup.visibility = View.GONE
            binding.authLoginMethodGroup.visibility = View.VISIBLE
            binding.authLoginOtpOption.setTextColor(ContextCompat.getColor(this, if (isPasswordLoginMode) R.color.rss_muted else R.color.rss_text))
            binding.authLoginPasswordOption.setTextColor(ContextCompat.getColor(this, if (isPasswordLoginMode) R.color.rss_text else R.color.rss_muted))
            binding.authPasswordLabel.visibility = if (isPasswordLoginMode) View.VISIBLE else View.GONE
            binding.authPasswordFrame.visibility = if (isPasswordLoginMode) View.VISIBLE else View.GONE
            binding.authForgotPasswordButton.visibility = View.VISIBLE
            binding.authForgotPasswordButton.text = "Set / Forgot Password?"
            binding.authTermsCheckbox.visibility = View.GONE
            binding.authPasswordInput.imeOptions = EditorInfo.IME_ACTION_DONE
            binding.authSubmitButton.text = if (isPasswordLoginMode) "Sign In with Password" else "Sign In & Send OTP"
        } else {
            ThemeManager.applyAccentPill(binding.authTabRegister)
            binding.authTabRegister.setTypeface(null, Typeface.BOLD)
            binding.authTabLogin.background = null
            binding.authTabLogin.setTextColor(muted)
            binding.authTabLogin.setTypeface(null, Typeface.NORMAL)

            binding.authHeading.text = "Create Your Account"
            binding.authEmailLabel.text = "EMAIL ADDRESS"
            binding.authNameGroup.visibility = View.VISIBLE
            binding.authLoginMethodGroup.visibility = View.GONE
            binding.authConfirmPasswordGroup.visibility = View.GONE
            binding.authPasswordLabel.visibility = View.GONE
            binding.authPasswordFrame.visibility = View.GONE
            binding.authForgotPasswordButton.visibility = View.GONE
            binding.authTermsCheckbox.visibility = View.VISIBLE
            binding.authPasswordInput.imeOptions = EditorInfo.IME_ACTION_NEXT
            binding.authSubmitButton.text = "Create Account & Send OTP"
        }
    }

    private fun setupCredentialsActions() {
        binding.authSubmitButton.setOnClickListener {
            if (isLoginMode) handleLoginSubmit() else handleRegisterSubmit()
        }
        binding.authForgotPasswordButton.setOnClickListener {
            val typedEmail = binding.authEmailInput.text.toString().trim()
            if (typedEmail.isNotEmpty()) {
                binding.forgotEmailInput.setText(typedEmail)
            }
            binding.forgotStatusBanner.visibility = View.GONE
            showForgotPasswordPage()
        }
    }

    private fun handleRegisterSubmit() {
        val fullName = binding.authNameInput.text.toString().trim()
        val email = binding.authEmailInput.text.toString().trim()

        if (fullName.length < 2) {
            showCredentialsError("Please enter your full name.")
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showCredentialsError("Please enter a valid email address.")
            return
        }
        if (!binding.authTermsCheckbox.isChecked) {
            showCredentialsError("Please accept the Terms & Privacy Policy.")
            return
        }

        val existing = authStore.findAccount(email)
        val remoteAlreadyConfirmedNotRegistered = remoteConfirmedNotRegisteredEmail.equals(email, ignoreCase = true)
        if (existing != null && existing.verified && !remoteAlreadyConfirmedNotRegistered) {
            showCredentialsError("This email is already registered. Switch to Sign In.")
            return
        }

        binding.authStatusBanner.visibility = View.GONE
        binding.authRestoreOtpButton.visibility = View.GONE
        setCredentialsLoading(true)

        lifecycleScope.launch {
            val remoteLookup = withContext(Dispatchers.IO) {
                rssKitClient.lookupAccount(email)
            }
            if (isFinishing || isDestroyed) return@launch

            if (!remoteLookup.networkReachable) {
                setCredentialsLoading(false)
                showCredentialsError("Could not reach RSS Core. Check your connection and try again.")
                return@launch
            }

            if (remoteLookup.registered) {
                authStore.restoreOrSyncAccount(
                    email = remoteLookup.email.ifBlank { email },
                    displayName = remoteLookup.displayName.ifBlank { fullName },
                    password = null,
                    verified = remoteLookup.verified
                )
                setCredentialsLoading(false)
                isLoginMode = true
                applyAuthModeUi(clearBanner = false)
                showCredentialsSuccess("✓ Already registered on RSS Core! Tap Sign In & Send OTP.")
                return@launch
            }

            // Keep registration pending until RSS Core verifies the email OTP.
            remoteConfirmedNotRegisteredEmail = ""
            val account = authStore.registerPendingAccount(fullName, email)
            pendingEmail = account.email
            pendingName = account.displayName
            pendingTermsAccepted = true
            otpFlowMode = OtpFlowMode.REGISTER
            sendOtpAndProceed()
        }
    }

    private fun handleLoginSubmit() {
        if (isPasswordLoginMode) {
            handlePasswordLoginSubmit()
            return
        }
        val email = binding.authEmailInput.text.toString().trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showCredentialsError("Please enter your registered email address.")
            return
        }

        binding.authRestoreOtpButton.visibility = View.GONE
        binding.authStatusBanner.visibility = View.GONE
        setCredentialsLoading(true)

        lifecycleScope.launch {
            val remote = withContext(Dispatchers.IO) {
                rssKitClient.lookupAccount(email)
            }
            if (isFinishing || isDestroyed) return@launch

            if (!remote.networkReachable) {
                setCredentialsLoading(false)
                showCredentialsError("Could not connect to RSS Core. Check your internet connection and try again.")
                return@launch
            }

            if (!remote.registered) {
                setCredentialsLoading(false)
                showRegistrationForLogin(
                    email = email,
                    displayName = remote.displayName.ifBlank {
                        authStore.findAccount(email)?.displayName ?: email.substringBefore("@")
                    }
                )
                return@launch
            }

            // RSS Core confirms the account. A purpose-bound login OTP is the credential;
            // no local password hash or device-specific password can block this login.
            val restored = authStore.restoreOrSyncAccount(
                email = remote.email.ifBlank { email },
                displayName = remote.displayName.ifBlank {
                    authStore.findAccount(email)?.displayName ?: email.substringBefore("@")
                },
                password = null,
                verified = remote.verified
            )

            pendingEmail = restored.email
            pendingName = restored.displayName.ifBlank {
                remote.displayName.ifBlank { email.substringBefore("@") }
            }
            pendingTermsAccepted = false
            otpFlowMode = OtpFlowMode.LOGIN
            sendOtpAndProceed(
                customBannerPrefix = "RSS Core account found. Verify your email to sign in on this device. "
            )
        }
    }

    private fun handlePasswordLoginSubmit() {
        val email = binding.authEmailInput.text.toString().trim()
        val password = binding.authPasswordInput.text?.toString().orEmpty()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showCredentialsError("Enter your registered email address as the username.")
            return
        }
        if (password.length < 8) {
            showCredentialsError("Password must be at least 8 characters.")
            return
        }
        binding.authStatusBanner.visibility = View.GONE
        setCredentialsLoading(true)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                rssKitClient.loginWithPassword(email, password)
            }
            if (isFinishing || isDestroyed) return@launch
            setCredentialsLoading(false)
            if (!result.ok) {
                showCredentialsError(result.message)
                return@launch
            }
            pendingEmail = result.email.ifBlank { email }
            pendingName = result.displayName.ifBlank { email.substringBefore("@") }
            otpFlowMode = OtpFlowMode.LOGIN
            authStore.restoreOrSyncAccount(
                email = pendingEmail,
                displayName = pendingName,
                verified = true
            )
            setCredentialsLoading(true)
            val licenseError = withContext(Dispatchers.IO) {
                ensureRssCoreLicenseSessionReady()
            }
            setCredentialsLoading(false)
            if (!licenseError.isNullOrBlank()) {
                showCredentialsError(licenseError)
                return@launch
            }
            authStore.recordReturningSignIn(pendingEmail)
            completeVerificationAndCelebrate()
        }
    }

    private fun showRegistrationForLogin(email: String, displayName: String) {
        remoteConfirmedNotRegisteredEmail = email.trim()
        isLoginMode = false
        applyAuthModeUi(clearBanner = false)
        binding.authNameInput.setText(displayName)
        binding.authEmailInput.setText(email)
        // A login attempt never counts as Terms & Privacy Policy consent.
        binding.authTermsCheckbox.isChecked = false
        showCredentialsError(
            "This email is not registered with RSS Money Manager. Review and accept the Terms & Privacy Policy to create an account."
        )
    }

    private fun setupForgotPasswordActions() {
        binding.forgotBackButton.setOnClickListener {
            showCredentialsPage()
        }
        binding.forgotSendOtpButton.setOnClickListener {
            val email = binding.forgotEmailInput.text.toString().trim()
            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                showForgotError("Please enter a valid email address.")
                return@setOnClickListener
            }

            val existing = authStore.findAccount(email)
            pendingEmail = existing?.email ?: email
            pendingName = existing?.displayName.orEmpty()
            pendingTermsAccepted = false
            otpFlowMode = OtpFlowMode.FORGOT_PASSWORD
            sendForgotPasswordOtpAndProceed()
        }
    }

    private fun sendForgotPasswordOtpAndProceed() {
        binding.forgotProgress.visibility = View.VISIBLE
        binding.forgotSendOtpButton.isEnabled = false
        binding.forgotSendOtpButton.alpha = 0.6f
        binding.forgotStatusBanner.visibility = View.GONE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                rssKitClient.requestOtp(pendingEmail, pendingName, "reset_password")
            }
            if (isFinishing || isDestroyed) return@launch
            binding.forgotProgress.visibility = View.GONE
            binding.forgotSendOtpButton.isEnabled = true
            binding.forgotSendOtpButton.alpha = 1f
            if (result.ok) {
                showOtpStep(
                    "If an RSS Money Manager account exists for $pendingEmail, RSS Core will send a verification code.",
                    isError = false,
                    subtitleMessage = "Check your inbox if an account exists."
                )
            } else {
                showForgotError(result.message)
            }
        }
    }

    private fun setupResetPasswordActions() {
        binding.resetBackButton.setOnClickListener {
            pendingResetToken = ""
            showForgotPasswordPage()
        }
        binding.resetSubmitButton.setOnClickListener {
            val newPassword = binding.resetNewPasswordInput.text.toString()
            val confirmPassword = binding.resetConfirmPasswordInput.text.toString()

            if (newPassword.length < 8) {
                showResetError("New password must be at least 8 characters.")
                return@setOnClickListener
            }
            if (confirmPassword.isEmpty()) {
                showResetError("Please confirm your new password.")
                return@setOnClickListener
            }
            if (newPassword != confirmPassword) {
                showResetError("Passwords do not match.")
                return@setOnClickListener
            }

            if (pendingResetToken.isBlank()) {
                showResetError("Password reset authorization is missing. Request a new code.")
                return@setOnClickListener
            }
            binding.resetSubmitButton.isEnabled = false
            lifecycleScope.launch {
                val coreResult = withContext(Dispatchers.IO) {
                    rssKitClient.resetPassword(pendingEmail, pendingResetToken, newPassword)
                }
                if (isFinishing || isDestroyed) return@launch
                binding.resetSubmitButton.isEnabled = true
                if (!coreResult.ok) {
                    showResetError(coreResult.message)
                    return@launch
                }
                val updated = authStore.findAccount(pendingEmail)
                    ?: authStore.restoreOrSyncAccount(pendingEmail, pendingName, verified = true)
                pendingResetToken = ""

                // Clear sensitive fields and return to Sign In with success message
                binding.resetNewPasswordInput.setText("")
                binding.resetConfirmPasswordInput.setText("")
                resetNewPasswordController.resetToHidden()
                resetConfirmPasswordController.resetToHidden()

                binding.authEmailInput.setText(updated.email)
                binding.authPasswordInput.setText("")
                binding.authConfirmPasswordInput.setText("")
                passwordController.resetToHidden()
                confirmPasswordController.resetToHidden()

                isLoginMode = true
                isPasswordLoginMode = true
                applyAuthModeUi(clearBanner = false)
                showCredentialsSuccess("✓ Password updated! Sign in with your new password.")
                showCredentialsPage()
            }
        }
    }

    private fun sendOtpAndProceed(customBannerPrefix: String = "") {
        setCredentialsLoading(true)
        binding.authStatusBanner.visibility = View.GONE
        binding.authRestoreOtpButton.visibility = View.GONE
        val purpose = when (otpFlowMode) {
            OtpFlowMode.LOGIN -> "login"
            OtpFlowMode.FORGOT_PASSWORD -> "reset_password"
            OtpFlowMode.REGISTER -> "register"
        }
        val termsAccepted = otpFlowMode == OtpFlowMode.REGISTER && pendingTermsAccepted
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                rssKitClient.requestOtp(pendingEmail, pendingName, purpose, termsAccepted = termsAccepted)
            }
            if (isFinishing || isDestroyed) return@launch

            setCredentialsLoading(false)
            if (!result.ok) {
                showCredentialsError(result.message)
                return@launch
            }
            val prefix = if (customBannerPrefix.isBlank()) "" else customBannerPrefix
            val deliveryMessage = if (otpFlowMode == OtpFlowMode.REGISTER) {
                "A 6-digit verification code was sent by RSS Core to $pendingEmail."
            } else {
                "If an RSS Money Manager account exists for $pendingEmail, RSS Core will send a verification code."
            }
            val subtitle = if (otpFlowMode == OtpFlowMode.REGISTER) "Code sent to $pendingEmail" else "Check your inbox if an account exists."
            showOtpStep(prefix + deliveryMessage, isError = false, subtitleMessage = subtitle)
        }
    }

    private fun allPages(): List<View> = listOf(
        binding.authCredentialsPage,
        binding.authOtpPage,
        binding.authCelebrationPage,
        binding.authForgotPasswordPage,
        binding.authResetPasswordPage
    )

    private fun showCredentialsPage() {
        transitionStep(hide = allPages() - binding.authCredentialsPage, show = binding.authCredentialsPage)
    }

    private fun showForgotPasswordPage() {
        transitionStep(hide = allPages() - binding.authForgotPasswordPage, show = binding.authForgotPasswordPage)
    }

    private fun showResetPasswordPage() {
        binding.resetEmailSubtitle.text = "Set a new password for $pendingEmail"
        binding.resetNewPasswordInput.setText("")
        binding.resetConfirmPasswordInput.setText("")
        resetNewPasswordController.resetToHidden()
        resetConfirmPasswordController.resetToHidden()
        binding.resetStatusBanner.visibility = View.GONE
        transitionStep(hide = allPages() - binding.authResetPasswordPage, show = binding.authResetPasswordPage)
    }

    private fun showOtpStep(
        bannerMessage: String,
        isError: Boolean,
        subtitleMessage: String = "Code sent to $pendingEmail"
    ) {
        binding.otpSentSubtitle.text = subtitleMessage
        binding.otpCodeInput.setText("")
        showOtpBanner(bannerMessage, isError)
        transitionStep(
            hide = allPages() - binding.authOtpPage,
            show = binding.authOtpPage
        )
        startResendCountdown()
    }

    private fun setupOtpActions() {
        // RSS Core owns OTP generation, storage, delivery and verification.
        binding.otpQuickActionsRow.visibility = View.GONE
        binding.otpCopyButton.visibility = View.GONE
        binding.otpPasteButton.visibility = View.GONE
        binding.otpEmailAppButton.visibility = View.GONE
        binding.otpBackButton.setOnClickListener {
            resendTimer?.cancel()
            if (otpFlowMode == OtpFlowMode.FORGOT_PASSWORD) showForgotPasswordPage() else showCredentialsPage()
        }
        binding.otpVerifyButton.setOnClickListener {
            val entered = binding.otpCodeInput.text.toString().trim()
            if (entered.length != 6 || entered.any { !it.isDigit() }) {
                showOtpBanner("Please enter the 6-digit OTP code.", isError = true)
                return@setOnClickListener
            }
            binding.otpProgress.visibility = View.VISIBLE
            binding.otpVerifyButton.isEnabled = false
            val purpose = when (otpFlowMode) {
                OtpFlowMode.LOGIN -> "login"
                OtpFlowMode.FORGOT_PASSWORD -> "reset_password"
                OtpFlowMode.REGISTER -> "register"
            }
            lifecycleScope.launch {
                val verification = withContext(Dispatchers.IO) {
                    rssKitClient.verifyOtp(pendingEmail, entered, purpose)
                }
                if (isFinishing || isDestroyed) return@launch
                binding.otpProgress.visibility = View.GONE
                binding.otpVerifyButton.isEnabled = true
                if (!verification.ok) {
                    showOtpBanner(verification.message, isError = true)
                    return@launch
                }

                // OTP verification proves email ownership; it does not by itself prove that
                // the project licence/session was provisioned successfully. Do not mark the
                // local account signed in or open the app until RSS Core confirms that state.
                if (otpFlowMode != OtpFlowMode.FORGOT_PASSWORD) {
                    val licenseError = withContext(Dispatchers.IO) {
                        ensureRssCoreLicenseSessionReady()
                    }
                    if (!licenseError.isNullOrBlank()) {
                        showOtpBanner(licenseError, isError = true)
                        return@launch
                    }
                }

                resendTimer?.cancel()
                if (otpFlowMode == OtpFlowMode.FORGOT_PASSWORD) {
                    if (authStore.findAccount(pendingEmail) == null) {
                        authStore.restoreOrSyncAccount(
                            email = pendingEmail,
                            displayName = verification.displayName.ifBlank { pendingName },
                            password = null,
                            verified = true
                        )
                    }
                    pendingResetToken = verification.resetToken
                    if (pendingResetToken.isBlank()) {
                        showOtpBanner("RSS Core did not return account recovery authorization. Request a new code.", isError = true)
                        return@launch
                    }

                    pendingResetToken = verification.resetToken
                    if (pendingResetToken.isBlank()) {
                        showOtpBanner("RSS Core did not return account recovery authorization. Request a new code.", isError = true)
                        return@launch
                    }
                    binding.authEmailInput.setText(pendingEmail)
                    isLoginMode = true
                    isPasswordLoginMode = true
                    showResetPasswordPage()
                } else completeVerificationAndCelebrate()
            }
        }
        binding.otpPasteButton.setOnClickListener {
            val clipboardOtp = OtpNotificationHelper.readSixDigitOtpFromClipboard(this)
            if (clipboardOtp != null) {
                binding.otpCodeInput.setText(clipboardOtp)
                binding.otpCodeInput.setSelection(clipboardOtp.length)
                showOtpBanner("✓ Pasted 6-digit OTP from clipboard.", isError = false)
            } else {
                showOtpBanner("No 6-digit OTP found in clipboard yet.", isError = true)
            }
        }
        binding.otpResendButton.setOnClickListener {
            binding.otpProgress.visibility = View.VISIBLE
            binding.otpResendButton.isEnabled = false
            val purpose = when (otpFlowMode) {
                OtpFlowMode.LOGIN -> "login"
                OtpFlowMode.FORGOT_PASSWORD -> "reset_password"
                OtpFlowMode.REGISTER -> "register"
            }
            val termsAccepted = otpFlowMode == OtpFlowMode.REGISTER && pendingTermsAccepted
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    rssKitClient.requestOtp(pendingEmail, pendingName, purpose, termsAccepted = termsAccepted)
                }
                if (isFinishing || isDestroyed) return@launch
                binding.otpProgress.visibility = View.GONE
                binding.otpResendButton.isEnabled = true
                if (result.ok) {
                    binding.otpCodeInput.setText("")
                    val deliveryMessage = if (purpose == "register") {
                        "A new verification code was sent by RSS Core."
                    } else {
                        "If the account exists, RSS Core will send a new verification code."
                    }
                    showOtpBanner(deliveryMessage, isError = false)
                    startResendCountdown()
                } else {
                    showOtpBanner(result.message, isError = true)
                }
            }
        }
    }

    /**
     * Confirms that RSS Core has provisioned this project account and issued a valid
     * project App Key / Customer ID / device session before local sign-in is persisted.
     * A successful email OTP alone is not treated as successful app registration.
     */
    private fun ensureRssCoreLicenseSessionReady(): String? {
        val remote = rssKitClient.lookupAccount(pendingEmail)
        if (!remote.networkReachable) {
            return "Could not validate your RSS Core registration. Check your internet connection and retry."
        }
        if (!remote.registered || !remote.verified) {
            return "RSS Core has not confirmed this account registration yet. Please retry verification."
        }

        val appKey = remote.appKey.ifBlank { rssKitClient.appKey() }
        val customerId = remote.customerId.ifBlank { rssKitClient.customerId() }
        if (appKey.isBlank() || customerId.isBlank()) {
            return "RSS Core did not return the required Customer ID and project App Key. Please contact support."
        }

        val session = rssKitClient.createSession()
        if (!session.ok || !session.verified) {
            return session.message.ifBlank {
                "RSS Core could not activate this device session. Please retry."
            }
        }
        if (session.appKey.isBlank() || session.customerId.isBlank()) {
            return "RSS Core device registration is incomplete. Please retry or contact support."
        }
        return null
    }

    private fun completeVerificationAndCelebrate() {
        val isReturning = otpFlowMode == OtpFlowMode.LOGIN
        val account = if (isReturning) authStore.recordReturningSignIn(pendingEmail)
            else authStore.markAccountVerifiedAndSignIn(pendingEmail)
        val displayName = account?.displayName?.ifBlank { pendingName } ?: pendingName
        if (isReturning) {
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
        transitionStep(hide = allPages() - binding.authCelebrationPage, show = binding.authCelebrationPage)
        binding.celebrationBadgeContainer.scaleX = 0.85f
        binding.celebrationBadgeContainer.scaleY = 0.85f
        binding.celebrationBadgeContainer.alpha = 0f
        binding.celebrationBadgeContainer.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140L).start()
        lifecycleScope.launch {
            val syncResult = withContext(Dispatchers.IO) {
                val appKey = rssKitClient.appKey()
                if (appKey.isNotBlank()) {
                    com.riyaz.rsscore.RssCoreEntitlementClient(applicationContext)
                        .checkPremium(pendingEmail, appKey) { }
                }
                RssDynamicPricing.refresh(applicationContext)
                RssCoreSyncManager.syncWithRssCore(context = applicationContext, preferRemoteOnEmpty = true)
            }
            if (!isFinishing && !isDestroyed) {
                if (syncResult.ok && syncResult.dataChangedLocally) {
                    binding.celebrationSubtitle.text = "Your RSS Core account is synced."
                    binding.celebrationEnterButton.text = "Open Synced Dashboard →"
                }
                binding.celebrationEmailStatus.text = if (syncResult.ok) {
                    "✓ RSS Core verified your email and synced your account."
                } else {
                    "✓ RSS Core verified your email. Cloud sync will retry when online."
                }
            }
        }
    }

    private fun setupCelebrationActions() {
        binding.celebrationEnterButton.setOnClickListener {
            // Registration/login and RSS Core device-session validation are complete.
            // Show the project-specific feature tour only now, never before first registration.
            if (!authStore.isFeatureTourCompleted()) {
                startActivity(Intent(this, OnboardingActivity::class.java))
                finish()
                return@setOnClickListener
            }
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
        val seconds = 45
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
        binding.authRestoreOtpButton.isEnabled = !loading
    }

    private fun showCredentialsError(message: String) {
        binding.authStatusBanner.text = message
        binding.authStatusBanner.setTextColor(ContextCompat.getColor(this, R.color.rss_expense))
        binding.authStatusBanner.visibility = View.VISIBLE
    }

    private fun showCredentialsSuccess(message: String) {
        binding.authStatusBanner.text = message
        binding.authStatusBanner.setTextColor(ContextCompat.getColor(this, R.color.rss_income))
        binding.authStatusBanner.visibility = View.VISIBLE
    }

    private fun showForgotError(message: String) {
        binding.forgotStatusBanner.text = message
        binding.forgotStatusBanner.setTextColor(ContextCompat.getColor(this, R.color.rss_expense))
        binding.forgotStatusBanner.visibility = View.VISIBLE
    }

    private fun showResetError(message: String) {
        binding.resetStatusBanner.text = message
        binding.resetStatusBanner.setTextColor(ContextCompat.getColor(this, R.color.rss_expense))
        binding.resetStatusBanner.visibility = View.VISIBLE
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

    override fun onResume() {
        super.onResume()
        refreshPasteButtonLabel()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshPasteButtonLabel()
    }

    private fun refreshPasteButtonLabel() {
        if (!::binding.isInitialized) return
        val clipOtp = OtpNotificationHelper.readSixDigitOtpFromClipboard(this)
        binding.otpPasteButton.text = if (clipOtp != null) "Paste $clipOtp" else "Paste OTP"
    }

    override fun onDestroy() {
        resendTimer?.cancel()
        if (::passwordController.isInitialized) passwordController.release()
        if (::confirmPasswordController.isInitialized) confirmPasswordController.release()
        if (::resetNewPasswordController.isInitialized) resetNewPasswordController.release()
        if (::resetConfirmPasswordController.isInitialized) resetConfirmPasswordController.release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_INITIAL_MODE = "extra_initial_mode"
        const val MODE_REGISTER = "register"
        const val MODE_LOGIN = "login"
    }
}
