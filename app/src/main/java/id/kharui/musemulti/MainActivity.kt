package id.kharui.musemulti

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import id.kharui.musemulti.data.drive.DriveSyncWorker
import id.kharui.musemulti.data.ops.UpdateWorker
import id.kharui.musemulti.presentation.manager.ManagerViewModel
import id.kharui.musemulti.presentation.navigation.KharuiNavHost
import id.kharui.musemulti.presentation.theme.KharuiMuseTheme

/** Manager akun di proses utama. Activity ini tidak pernah membuat WebView. */
class MainActivity : FragmentActivity() {
    private val app: KharuiMuseApp get() = application as KharuiMuseApp
    private val managerViewModel: ManagerViewModel by viewModels {
        ManagerViewModel.factory(app.container)
    }

    private var unlocked by mutableStateOf(false)
    private var unlockedAtMs: Long = 0L
    private var routeInitialized = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!routeInitialized) {
            routeInitialized = true
            app.container.routeController?.initialize()
            val currentSettings = app.container.settingsDataSource.load()
            if (currentSettings.updateAutoCheck) {
                UpdateWorker.schedule(this)
            } else {
                UpdateWorker.cancel(this)
            }
            if (currentSettings.driveSyncEnabled) {
                DriveSyncWorker.schedule(this)
            }
        }
        unlocked = !app.container.appLockStore.isEnabled()
        setContent {
            KharuiMuseTheme {
                if (unlocked) {
                    KharuiNavHost(
                        context = this@MainActivity,
                        managerViewModel = managerViewModel,
                        container = app.container,
                    )
                } else {
                    LockScreen(
                        biometricEnabled = app.container.appLockStore.isBiometricEnabled(),
                        onPin = { pin ->
                            if (app.container.appLockStore.verifyPin(pin)) {
                                markUnlocked()
                                true
                            } else false
                        },
                        onBiometric = { promptBiometric() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (app.container.appLockStore.isEnabled() && unlocked &&
            System.currentTimeMillis() - unlockedAtMs > LOCK_TIMEOUT_MS
        ) {
            unlocked = false
        }
        managerViewModel.refreshAccounts()
    }

    private fun markUnlocked() {
        unlocked = true
        unlockedAtMs = System.currentTimeMillis()
    }

    private fun promptBiometric() {
        val manager = BiometricManager.from(this)
        val can = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) return
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    markUnlocked()
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka KharuiMuse")
            .setSubtitle("Gunakan biometrik untuk melanjutkan")
            .setNegativeButtonText("Gunakan PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
        prompt.authenticate(info)
    }

    companion object {
        private const val LOCK_TIMEOUT_MS = 5 * 60 * 1000L
    }
}

@Composable
private fun LockScreen(
    biometricEnabled: Boolean,
    onPin: (String) -> Boolean,
    onBiometric: () -> Unit,
) {
    var pin by androidx.compose.runtime.remember { mutableStateOf("") }
    var error by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("KharuiMuse terkunci", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.filter(Char::isDigit).take(12); error = null },
            label = { Text("PIN") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            isError = error != null,
            supportingText = { error?.let { Text(it) } },
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            if (!onPin(pin)) error = "PIN salah."
            pin = ""
        }) { Text("Buka kunci") }
        if (biometricEnabled) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onBiometric) { Text("Gunakan biometrik") }
        }
    }
    }
}
