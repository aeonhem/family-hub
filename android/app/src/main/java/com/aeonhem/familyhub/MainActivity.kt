package com.aeonhem.familyhub

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.aeonhem.familyhub.ui.FamilyHubApp
import com.aeonhem.familyhub.ui.Hub
import com.aeonhem.familyhub.ui.HubTheme
import com.aeonhem.familyhub.ui.HubViewModel
import com.aeonhem.familyhub.ui.Palette
import com.aeonhem.familyhub.ui.WEATHER_CHECK
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vm: HubViewModel by viewModels()

    private val calendarPerms = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    // Memo notifications need asking for on Android 13+. The app still works without them.
    private val notifyPerms: Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("familyhub", Context.MODE_PRIVATE)
        Hub.palette = Palette.named(prefs.getString("theme", null))
        // Weather check only while the app is on screen, so it costs nothing in the background.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    vm.weatherIfStale()
                    delay(WEATHER_CHECK)
                }
            }
        }
        setContent {
            // Both system bars and the window follow the picked theme.
            val palette = Hub.palette
            SideEffect {
                window.statusBarColor = palette.ground.toArgb()
                window.navigationBarColor = palette.ground.toArgb()
                window.setBackgroundDrawable(ColorDrawable(palette.ground.toArgb()))
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !palette.dark
                    isAppearanceLightNavigationBars = !palette.dark
                }
            }

            val launcher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) {
                val allowed = granted(calendarPerms)
                vm.onPermission(allowed)
                // After two refusals Android answers no at once, without asking, and the button
                // would seem to do nothing. A person takes longer, so then open the settings page.
                val answeredItself = SystemClock.elapsedRealtime() - buttonTappedAt < 1_000L
                if (!allowed && answeredItself && calendarPerms.none { shouldShowRequestPermissionRationale(it) }) openAppSettings()
            }

            LaunchedEffect(Unit) {
                if (granted(calendarPerms)) {
                    if (!vm.state.value.hasPermission) vm.onPermission(true)
                    // Ask once for phones that granted calendar access before memos notified.
                    if (!granted(notifyPerms) && !prefs.getBoolean("askedNotify", false)) {
                        prefs.edit().putBoolean("askedNotify", true).apply()
                        launcher.launch(notifyPerms)
                    }
                } else {
                    prefs.edit().putBoolean("askedNotify", true).apply()
                    launcher.launch(calendarPerms + notifyPerms)
                }
            }

            HubTheme {
                FamilyHubApp(vm = vm, onRequestPermission = {
                    buttonTappedAt = SystemClock.elapsedRealtime()
                    launcher.launch(calendarPerms + notifyPerms)
                })
            }
        }
    }

    private var buttonTappedAt = -1_000L // "Allow calendar access"

    override fun onResume() {
        super.onResume()
        if (!granted(calendarPerms)) return
        // Access can be switched on in Android's settings while the app waits on its first screen.
        if (vm.state.value.hasPermission) vm.refresh() else vm.onPermission(true)
    }

    private fun openAppSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }

    private fun granted(perms: Array<String>) = perms.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }
}
