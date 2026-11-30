package com.riyaz.rssmoneymanager

import android.Manifest
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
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
 * 3. Full-screen Forgot Password -> OTP -> Set New Password flow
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
    private var otpFlowMode: OtpFlowMode = OtpFlowMode.REGISTER
    private var pendingEmail: String = ""
    private var pendingName: String = ""
    private var activeOtpCode: String = ""
    private var pendingNotificationPayload: Triple<String, String, String>? = null
    private var resendTimer: CountDownTimer? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val payload = pendingNotificationPayload
        pendingNotificationPayload = null
        if (granted && payload != null) {
            OtpNotificationHelper.showOtpNotification(
                context = applicationContext,
                otpCode = payload.first,
                recipientEmail = payload.second,
                purposeLabel = payload.third
            )
        }
    }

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
                applyAuthModeUi()
            }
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
            binding.authNameGroup.visibility = View.GONE
            binding.authConfirmPasswordGroup.visibility = View.GONE
            binding.authForgotPasswordButton.visibility = View.VISIBLE
            binding.authTermsCheckbox.visibility = View.GONE
            binding.authPasswordInput.imeOptions = EditorInfo.IME_ACTION_DONE
            binding.authSubmitButton.text = "Sign In & Send OTP"
        } else {
            ThemeManager.applyAccentPill(binding.authTabRegister)
            binding.authTabRegister.setTypeface(null, Typeface.BOLD)
            binding.authTabLogin.background = null
            binding.authTabLogin.setTextColor(muted)
            binding.authTabLogin.setTypeface(null, Typeface.NORMAL)

            binding.authHeading.text = "Create Your Account"
            binding.authNameGroup.visibility = View.VISIBLE
            binding.authConfirmPasswordGroup.visibility = View.VISIBLE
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
        binding.authRestoreOtpButton.setOnClickListener {
            handleRestoreViaOtpAndRssCore()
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
        val password = binding.authPasswordInput.text.toString()
        val confirmPassword = binding.authConfirmPasswordInput.text.toString()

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
        if (confirmPassword.isEmpty()) {
            showCredentialsError("Please confirm your password.")
            return
        }
        if (password != confirmPassword) {
            showCredentialsError("Passwords do not match.")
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

        binding.authStatusBanner.visibility = View.GONE
        binding.authRestoreOtpButton.visibility = View.GONE
        setCredentialsLoading(true)

        lifecycleScope.launch {
            val remoteLookup = withContext(Dispatchers.IO) {
                rssKitClient.lookupAccount(email)
            }
            if (isFinishing || isDestroyed) return@launch

            if (remoteLookup.registered && remoteLookup.verified) {
                authStore.restoreOrSyncAccount(
                    email = remoteLookup.email.ifBlank { email },
                    displayName = remoteLookup.displayName.ifBlank { fullName },
                    password = password,
                    verified = true
                )
                setCredentialsLoading(false)
                isLoginMode = true
                applyAuthModeUi(clearBanner = false)
                showCredentialsSuccess("✓ Already registered & verified on RSS Core! Tap Sign In & Send OTP.")
                return@launch
            }

            withContext(Dispatchers.IO) {
                rssKitClient.register(fullName, email, termsAccepted = true)
            }
            if (isFinishing || isDestroyed) return@launch

            val account = authStore.registerPendingAccount(fullName, email, password)
            pendingEmail = account.email
            pendingName = account.displayName
            otpFlowMode = OtpFlowMode.REGISTER
            sendOtpAndProceed()
        }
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

        binding.authRestoreOtpButton.visibility = View.GONE
        val existing = authStore.findAccount(email)
        if (existing != null) {
            if (!authStore.verifyPassword(existing, password)) {
                showCredentialsError("Incorrect password. Tap Forgot Password? to reset it.")
                return
            }
            pendingEmail = existing.email
            pendingName = existing.displayName
            otpFlowMode = if (existing.verified) OtpFlowMode.LOGIN else OtpFlowMode.REGISTER
            setCredentialsLoading(true)
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    rssKitClient.registerOrSyncAccount(existing.displayName, existing.email, termsAccepted = true)
                }
                if (isFinishing || isDestroyed) return@launch
                sendOtpAndProceed()
            }
            return
        }

        if (password.length < 6) {
            showCredentialsError("Password must be at least 6 characters.")
            return
        }

        binding.authStatusBanner.visibility = View.GONE
        setCredentialsLoading(true)

        lifecycleScope.launch {
            val remote = withContext(Dispatchers.IO) {
                rssKitClient.lookupAccount(email)
            }
            if (isFinishing || isDestroyed) return@launch

            if (remote.registered || remote.verified) {
                val restored = authStore.restoreOrSyncAccount(
                    email = remote.email.ifBlank { email },
                    displayName = remote.displayName,
                    password = password,
                    verified = remote.verified
                )
                withContext(Dispatchers.IO) {
                    if (rssKitClient.appKey().isNotBlank()) {
                        rssKitClient.createSession()
                    }
                }
                if (isFinishing || isDestroyed) return@launch
                pendingEmail = restored.email
                pendingName = restored.displayName
                otpFlowMode = OtpFlowMode.LOGIN
                sendOtpAndProceed(customBannerPrefix = "✓ RSS Core account found! ")
            } else {
                setCredentialsLoading(false)
                val statusNotice = if (remote.networkReachable) {
                    "Account not synced to RSS Core on this install yet. Tap below to verify your email via OTP and sign in without creating a new account."
                } else {
                    "Could not reach RSS Core right now. Tap below to verify your email via OTP and sign in on this device."
                }
                showCredentialsError(statusNotice)
                binding.authRestoreOtpButton.visibility = View.VISIBLE
            }
        }
    }

    private fun handleRestoreViaOtpAndRssCore() {
        val email = binding.authEmailInput.text.toString().trim()
        val password = binding.authPasswordInput.text.toString()

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showCredentialsError("Please enter your registered email address.")
            return
        }
        if (password.length < 6) {
            showCredentialsError("Password must be at least 6 characters.")
            return
        }

        binding.authStatusBanner.visibility = View.GONE
        binding.authRestoreOtpButton.visibility = View.GONE
        setCredentialsLoading(true)

        lifecycleScope.launch {
            val remote = withContext(Dispatchers.IO) {
                val candidateName = authStore.deriveDisplayNameFromEmail(email)
                rssKitClient.registerOrSyncAccount(candidateName, email, termsAccepted = true)
            }
            if (isFinishing || isDestroyed) return@launch

            val restored = authStore.restoreOrSyncAccount(
                email = remote.email.ifBlank { email },
                displayName = remote.displayName,
                password = password,
                verified = remote.verified
            )
            pendingEmail = restored.email
            pendingName = restored.displayName
            otpFlowMode = OtpFlowMode.LOGIN
            sendOtpAndProceed()
        }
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
            if (existing != null) {
                pendingEmail = existing.email
                pendingName = existing.displayName
                otpFlowMode = OtpFlowMode.FORGOT_PASSWORD
                sendForgotPasswordOtpAndProceed()
                return@setOnClickListener
            }

            binding.forgotProgress.visibility = View.VISIBLE
            binding.forgotSendOtpButton.isEnabled = false
            binding.forgotSendOtpButton.alpha = 0.6f
            binding.forgotStatusBanner.visibility = View.GONE

            lifecycleScope.launch {
                val remote = withContext(Dispatchers.IO) {
                    rssKitClient.lookupAccount(email)
                }
                if (isFinishing || isDestroyed) return@launch

                val restored = authStore.restoreOrSyncAccount(
                    email = remote.email.ifBlank { email },
                    displayName = remote.displayName,
                    password = null,
                    verified = remote.verified
                )
                pendingEmail = restored.email
                pendingName = restored.displayName
                otpFlowMode = OtpFlowMode.FORGOT_PASSWORD
                sendForgotPasswordOtpAndProceed()
            }
        }
    }

    private fun sendForgotPasswordOtpAndProceed() {
        binding.forgotProgress.visibility = View.VISIBLE
        binding.forgotSendOtpButton.isEnabled = false
        binding.forgotSendOtpButton.alpha = 0.6f
        binding.forgotStatusBanner.visibility = View.GONE

        val otpCode = authStore.generateAndStoreOtp(pendingEmail, "reset_password")
        activeOtpCode = otpCode
        dispatchOtpBarNotification(otpCode, pendingEmail, "Password Reset")

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                AuthEmailService.sendOtpEmail(
                    context = applicationContext,
                    recipientEmail = pendingEmail,
                    recipientName = pendingName,
                    otpCode = otpCode,
                    purposeLabel = "Password Reset"
                )
            }
            binding.forgotProgress.visibility = View.GONE
            binding.forgotSendOtpButton.isEnabled = true
            binding.forgotSendOtpButton.alpha = 1f
            showOtpStep(
                bannerMessage = if (result.deliveredViaNetwork) {
                    "✓ OTP sent to $pendingEmail & notification bar."
                } else {
                    "✓ OTP ready in notification bar & prepared for $pendingEmail."
                },
                isError = false
            )
        }
    }

    private fun setupResetPasswordActions() {
        binding.resetBackButton.setOnClickListener {
            showForgotPasswordPage()
        }
        binding.resetSubmitButton.setOnClickListener {
            val newPassword = binding.resetNewPasswordInput.text.toString()
            val confirmPassword = binding.resetConfirmPasswordInput.text.toString()

            if (newPassword.length < 6) {
                showResetError("New password must be at least 6 characters.")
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

            val updated = authStore.resetPassword(pendingEmail, newPassword)
            if (updated == null) {
                showResetError("Account not found. Please try again.")
                return@setOnClickListener
            }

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
            applyAuthModeUi(clearBanner = false)
            showCredentialsSuccess("✓ Password updated! Sign in with your new password.")
            showCredentialsPage()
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
        val purposeLabel = when (otpFlowMode) {
            OtpFlowMode.LOGIN -> "Sign In"
            OtpFlowMode.FORGOT_PASSWORD -> "Password Reset"
            OtpFlowMode.REGISTER -> "Account Registration"
        }
        val otpCode = authStore.generateAndStoreOtp(pendingEmail, purpose)
        activeOtpCode = otpCode
        dispatchOtpBarNotification(otpCode, pendingEmail, purposeLabel)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                AuthEmailService.sendOtpEmail(
                    context = applicationContext,
                    recipientEmail = pendingEmail,
                    recipientName = pendingName,
                    otpCode = otpCode,
                    purposeLabel = purposeLabel
                )
            }
            if (isFinishing || isDestroyed) return@launch
            setCredentialsLoading(false)
            val coreMessage = if (result.deliveredViaNetwork) {
                "6-digit OTP sent to $pendingEmail & notification bar."
            } else {
                "6-digit OTP ready in notification bar (${result.message})."
            }
            val fullMessage = if (customBannerPrefix.isNotBlank()) {
                "$customBannerPrefix$coreMessage"
            } else {
                "✓ $coreMessage"
            }
            showOtpStep(bannerMessage = fullMessage, isError = false)
        }
    }

    private fun dispatchOtpBarNotification(otpCode: String, email: String, purposeLabel: String) {
        if (OtpNotificationHelper.hasNotificationPermission(this)) {
            OtpNotificationHelper.showOtpNotification(
                context = applicationContext,
                otpCode = otpCode,
                recipientEmail = email,
                purposeLabel = purposeLabel
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingNotificationPayload = Triple(otpCode, email, purposeLabel)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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

    private fun showOtpStep(bannerMessage: String, isError: Boolean) {
        binding.otpSentSubtitle.text = "Code sent to $pendingEmail"
        binding.otpCodeInput.setText("")
        showOtpBanner(bannerMessage, isError)
        transitionStep(
            hide = allPages() - binding.authOtpPage,
            show = binding.authOtpPage
        )
        startResendCountdown()
    }

    private fun setupOtpActions() {
        binding.otpBackButton.setOnClickListener {
            resendTimer?.cancel()
            if (otpFlowMode == OtpFlowMode.FORGOT_PASSWORD) {
                showForgotPasswordPage()
            } else {
                showCredentialsPage()
            }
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
                    if (otpFlowMode == OtpFlowMode.FORGOT_PASSWORD) {
                        showResetPasswordPage()
                    } else {
                        completeVerificationAndCelebrate()
                    }
                }
            }
        }

        binding.otpCopyButton.setOnClickListener {
            val codeToCopy = activeOtpCode.ifBlank { binding.otpCodeInput.text.toString().trim() }
            if (codeToCopy.length == 6 && OtpNotificationHelper.copyOtpToClipboard(this, codeToCopy)) {
                binding.otpCodeInput.setText(codeToCopy)
                binding.otpCodeInput.setSelection(codeToCopy.length)
                Toast.makeText(this, "OTP $codeToCopy copied to clipboard", Toast.LENGTH_SHORT).show()
                showOtpBanner("✓ OTP $codeToCopy copied to clipboard (ready to verify).", isError = false)
            } else {
                showOtpBanner("Request or enter a 6-digit OTP first.", isError = true)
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

        binding.otpEmailAppButton.setOnClickListener {
            val codeToEmail = activeOtpCode.ifBlank { binding.otpCodeInput.text.toString().trim() }
            if (codeToEmail.length == 6) {
                val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                    data = android.net.Uri.parse("mailto:$pendingEmail")
                    putExtra(Intent.EXTRA_SUBJECT, "RSS Money Manager Verification Code ($codeToEmail)")
                    putExtra(Intent.EXTRA_TEXT, "Assalamu Alaikum / Hello,\n\nYour 6-digit verification code for RSS Money Manager ($pendingEmail) is: $codeToEmail\n\nValid for 10 minutes.\n\nRazeen Smart Solution\nwww.rssapps.net")
                }
                runCatching {
                    startActivity(Intent.createChooser(emailIntent, "Send OTP via Email App"))
                }.onFailure {
                    Toast.makeText(this, "No email app found on device", Toast.LENGTH_SHORT).show()
                }
            } else {
                showOtpBanner("Request or enter a 6-digit OTP first.", isError = true)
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
            val purpose = when (otpFlowMode) {
                OtpFlowMode.LOGIN -> "login"
                OtpFlowMode.FORGOT_PASSWORD -> "reset_password"
                OtpFlowMode.REGISTER -> "register"
            }
            val purposeLabel = when (otpFlowMode) {
                OtpFlowMode.LOGIN -> "Sign In"
                OtpFlowMode.FORGOT_PASSWORD -> "Password Reset"
                OtpFlowMode.REGISTER -> "Account Registration"
            }
            val newCode = authStore.generateAndStoreOtp(pendingEmail, purpose)
            activeOtpCode = newCode
            dispatchOtpBarNotification(newCode, pendingEmail, purposeLabel)

            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    AuthEmailService.sendOtpEmail(
                        context = applicationContext,
                        recipientEmail = pendingEmail,
                        recipientName = pendingName,
                        otpCode = newCode,
                        purposeLabel = purposeLabel
                    )
                }
                binding.otpProgress.visibility = View.GONE
                showOtpBanner("✓ ${result.message} • Notification updated", isError = false)
                startResendCountdown()
            }
        }
    }

    private fun completeVerificationAndCelebrate() {
        val isReturning = otpFlowMode == OtpFlowMode.LOGIN
        val account = if (isReturning) {
            authStore.recordReturningSignIn(pendingEmail)
        } else {
            authStore.markAccountVerifiedAndSignIn(pendingEmail)
        }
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

        transitionStep(
            hide = allPages() - binding.authCelebrationPage,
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
            val deviceLabel = AuthEmailService.resolveDeviceModelLabel()
            val (emailResult, syncResult) = withContext(Dispatchers.IO) {
                val synced = rssKitClient.registerOrSyncAccount(displayName, pendingEmail, termsAccepted = true)
                val appKey = rssKitClient.appKey().ifBlank { synced.appKey }
                if (appKey.isNotBlank()) {
                    rssKitClient.createSession()
                    com.riyaz.rsscore.RssCoreEntitlementClient(applicationContext).checkPremium(pendingEmail, appKey) { }
                }
                RssDynamicPricing.refresh(applicationContext)
                val cloudSync = RssCoreSyncManager.syncWithRssCore(
                    context = applicationContext,
                    preferRemoteOnEmpty = true
                )
                val emailRes = if (isReturning) {
                    AuthEmailService.sendLoginSuccessAlertEmail(applicationContext, pendingEmail, displayName, deviceLabel)
                } else {
                    AuthEmailService.sendWelcomeRegistrationEmail(applicationContext, pendingEmail, displayName)
                }
                emailRes to cloudSync
            }
            if (!isFinishing && !isDestroyed) {
                if (syncResult.ok && syncResult.dataChangedLocally) {
                    binding.celebrationSubtitle.text = "✓ Synced ${syncResult.accountCount} account${if (syncResult.accountCount == 1) "" else "s"} (${syncResult.transactionCount} transactions) from RSS Core."
                    binding.celebrationEnterButton.text = "Open Synced Dashboard →"
                }
                val syncTag = if (syncResult.ok) " • ☁️ RSS Core synced" else ""
                binding.celebrationEmailStatus.text = "✉ ${emailResult.message}$syncTag"
            }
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
