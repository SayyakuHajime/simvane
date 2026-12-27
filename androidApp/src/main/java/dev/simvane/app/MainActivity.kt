package dev.simvane.app

import android.Manifest
import android.app.Application
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.simvane.app.data.AndroidLiveSnapshotCache
import dev.simvane.app.data.AndroidSimHardwareDetector
import dev.simvane.app.data.AndroidSimvanePrefs
import dev.simvane.app.data.AndroidUsageHistoryStore
import dev.simvane.app.data.KeystoreLinkedSessionStore
import dev.simvane.app.data.SimvaneRepository
import dev.simvane.app.ui.screens.SimvaneRoot
import dev.simvane.app.ui.theme.SkyThemeMode
import dev.simvane.core.telco.ByuClientConfig
import dev.simvane.core.telco.ByuDriver
import dev.simvane.core.telco.IndosatClientConfig
import dev.simvane.core.telco.IndosatDriver
import dev.simvane.core.telco.OkHttpTransport
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.TelkomselClientConfig
import dev.simvane.core.telco.TelkomselDriver

class SimvaneViewModel(application: Application) : AndroidViewModel(application) {
    private val httpTransport = OkHttpTransport()

    val repository: SimvaneRepository = SimvaneRepository(
        prefs = AndroidSimvanePrefs.from(application),
        hardwareDetector = AndroidSimHardwareDetector(application),
        sessionStore = KeystoreLinkedSessionStore.from(application),
        usageHistoryStore = AndroidUsageHistoryStore.from(application),
        snapshotCache = AndroidLiveSnapshotCache.from(application),
        httpTransport = httpTransport,
        drivers = mapOf(
            Operator.TELKOMSEL to TelkomselDriver(
                transport = httpTransport,
                config = TelkomselClientConfig(
                    clientId = BuildConfig.TELKOMSEL_CLIENT_ID,
                    clientSecret = BuildConfig.TELKOMSEL_CLIENT_SECRET,
                    aesPassword = BuildConfig.TELKOMSEL_AES_PASSWORD,
                ),
            ),
            Operator.BYU to ByuDriver(
                transport = httpTransport,
                config = ByuClientConfig(
                    configAesKey = BuildConfig.BYU_CONFIG_AES_KEY,
                ),
            ),
            Operator.IM3 to IndosatDriver(
                transport = httpTransport,
                config = IndosatClientConfig(
                    deviceId = BuildConfig.INDOSAT_DEVICE_ID,
                    bui = BuildConfig.INDOSAT_BUI,
                    serviceKey = BuildConfig.INDOSAT_SERVICE_KEY,
                    authorizationHeader = BuildConfig.INDOSAT_AUTH_HEADER,
                ),
            ),
        ),
        syncLogger = { Log.d("SimvaneSync", it) },
    )

    override fun onCleared() {
        super.onCleared()
        repository.close()
    }
}

class MainActivity : ComponentActivity() {
    private val viewModel: SimvaneViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        viewModel.repository.refreshDetectedSims()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by viewModel.repository.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (state.skyTheme) {
                SkyThemeMode.DARK -> true
                SkyThemeMode.LIGHT -> false
                SkyThemeMode.SYSTEM -> systemDark
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                viewModel.repository.refreshDetectedSims(notifyOnResult = granted)
                if (!granted) {
                    viewModel.repository.showToast("Phone permission skipped, enter your number manually")
                }
            }

            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        AndroidColor.TRANSPARENT,
                        AndroidColor.TRANSPARENT,
                    )
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
            }

            SimvaneRoot(
                state = state,
                repository = viewModel.repository,
                onRequestPhonePermission = {
                    permissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                },
            )
        }
    }
}
