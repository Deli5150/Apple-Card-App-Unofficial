package dev.cardwallet.applecard

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import dev.cardwallet.applecard.ui.AccountScreen
import dev.cardwallet.applecard.ui.ActivityScreen
import dev.cardwallet.applecard.ui.BalanceScreen
import dev.cardwallet.applecard.ui.CardInfoScreen
import dev.cardwallet.applecard.ui.GroupScreen
import dev.cardwallet.applecard.ui.HomeScreen
import dev.cardwallet.applecard.ui.InspectorScreen
import dev.cardwallet.applecard.ui.InstallmentsScreen
import dev.cardwallet.applecard.ui.LockScreen
import dev.cardwallet.applecard.ui.PayScreen
import dev.cardwallet.applecard.ui.RecurringScreen
import dev.cardwallet.applecard.ui.RewardsScreen
import dev.cardwallet.applecard.ui.SavingsScreen
import dev.cardwallet.applecard.ui.SearchScreen
import dev.cardwallet.applecard.ui.StatementScreen
import dev.cardwallet.applecard.ui.TxDetailScreen
import dev.cardwallet.applecard.ui.TxListScreen
import dev.cardwallet.applecard.ui.Wallet
import dev.cardwallet.applecard.ui.WalletTheme
import dev.cardwallet.applecard.ui.WebSessionScreen

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()
    private val unlocked = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Financial data: keep it out of screenshots and the recent-apps preview (release builds).
        val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            WalletTheme {
                Box(Modifier.fillMaxSize().background(Wallet.Bg)) {
                    if (vm.loaded.value) {
                        val needLock = vm.repo.settings.value.biometricLock && !unlocked.value
                        if (needLock) LockScreen(onUnlock = ::authenticate) else AppRoot(vm, onExit = { finish() })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Look for app updates whenever the app comes to the foreground (always on launch, then every 15 minutes).
        lifecycleScope.launch { dev.cardwallet.applecard.update.Updater.autoCheck(applicationContext) }
        if (vm.loaded.value && vm.repo.settings.value.biometricLock && !unlocked.value) authenticate()
        vm.foreground.value = true
    }

    override fun onStop() {
        super.onStop()
        vm.foreground.value = false
        if (!isChangingConfigurations) unlocked.value = false
    }

    fun authenticate() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlocked.value = true; return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked.value = true }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock AC Wallet").setAllowedAuthenticators(auth).build())
    }
}

@Composable
fun AppRoot(vm: AppViewModel, onExit: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val toast = vm.toast.value
    LaunchedEffect(toast) {
        if (toast != null) { Toast.makeText(context, toast, Toast.LENGTH_SHORT).show(); vm.toast.value = null }
    }
    BackHandler(enabled = vm.stack.size > 1) { vm.back() }

    var lastDepth by remember { mutableStateOf(1) }
    val depth = vm.stack.size
    val screen = vm.current
    if (vm.liveSyncActive) dev.cardwallet.applecard.ui.LiveSync(vm)
    dev.cardwallet.applecard.ui.WelcomeSheetHost()
    dev.cardwallet.applecard.ui.UpdateSheetHost()
    // While the app stays open, keep looking for new releases so the Update button shows up on its own.
    if (vm.foreground.value) LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(15 * 60 * 1000L)
            dev.cardwallet.applecard.update.Updater.autoCheck(context.applicationContext)
        }
    }
    dev.cardwallet.applecard.ui.LogoLoader.enabled = vm.repo.settings.collectAsState().value.showLogos
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val forward = depth >= lastDepth
            val modal = targetState is Screen.Pay || targetState is Screen.InstallmentPay ||
                ((initialState is Screen.Pay || initialState is Screen.InstallmentPay) && !forward)
            if (modal) {
                if (forward) slideInVertically(tween(320)) { it } + fadeIn() togetherWith fadeOut(tween(200))
                else fadeIn(tween(200)) togetherWith slideOutVertically(tween(280)) { it } + fadeOut()
            } else if (forward) {
                slideInHorizontally(tween(300)) { it } togetherWith slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(300))
            } else {
                slideInHorizontally(tween(300)) { -it / 4 } + fadeIn() togetherWith slideOutHorizontally(tween(300)) { it }
            }
        },
        label = "nav",
    ) { s ->
        LaunchedEffect(s) { lastDepth = depth }
        when (s) {
            Screen.Home -> HomeScreen(vm, onExit)
            Screen.Pay -> PayScreen(vm)
            is Screen.Activity -> ActivityScreen(vm, s.period)
            Screen.Balance -> BalanceScreen(vm)
            Screen.Savings -> SavingsScreen(vm)
            is Screen.TxList -> TxListScreen(vm, s.year, s.month)
            is Screen.TxDetail -> TxDetailScreen(vm, s.id)
            is Screen.Statement -> StatementScreen(vm, s.year, s.month)
            is Screen.Group -> GroupScreen(vm, s)
            Screen.Search -> SearchScreen(vm)
            Screen.Account -> AccountScreen(vm)
            Screen.Inspector -> InspectorScreen(vm)
            Screen.Recurring -> RecurringScreen(vm)
            Screen.Installments -> InstallmentsScreen(vm)
            is Screen.Installment -> dev.cardwallet.applecard.ui.InstallmentDetailScreen(vm, s.id)
            is Screen.InstallmentPay -> dev.cardwallet.applecard.ui.InstallmentPayScreen(vm, s.id)
            Screen.Rewards -> RewardsScreen(vm)
            Screen.Payments -> dev.cardwallet.applecard.ui.PaymentsScreen(vm)
            Screen.Support -> dev.cardwallet.applecard.ui.SupportScreen(vm)
            Screen.CardInfo -> CardInfoScreen(vm)
            is Screen.Web -> WebSessionScreen(vm, s)
            is Screen.Payment -> dev.cardwallet.applecard.ui.PaymentFlowScreen(vm, s)
        }
    }
}
