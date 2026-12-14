package com.huskydg.MicOLAN

import android.Manifest
import android.app.LocaleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            MaterialTheme(colorScheme = colors) { Screen() }
        }
    }

    private fun required(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
    }.toTypedArray()

    private fun granted() = required().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun setLanguage(tag: String) {
        getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
    }

    @Composable
    private fun Screen() {
        val state by MicService.state.collectAsState()
        var denoise by rememberSaveable { mutableStateOf(true) }
        var denied by rememberSaveable { mutableStateOf(false) }

        fun start() = startForegroundService(
            Intent(this, MicService::class.java).putExtra(MicService.EXTRA_DENOISE, denoise)
        )

        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            denied = !granted()
            if (!denied) start()
        }

        Scaffold { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displayMedium)
                Text(stringResource(R.string.tagline))

                Button(
                    onClick = {
                        if (state.running) stopService(Intent(this@MainActivity, MicService::class.java))
                        else if (granted()) start()
                        else launcher.launch(required() + Manifest.permission.POST_NOTIFICATIONS)
                    },
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                ) {
                    Text(stringResource(if (state.running) R.string.stop else R.string.start),
                        style = MaterialTheme.typography.titleLarge)
                }

                if (denied) Text(stringResource(R.string.denied), color = MaterialTheme.colorScheme.error)
                if (state.error) Text(stringResource(R.string.error), color = MaterialTheme.colorScheme.error)

                if (state.running) {
                    LinearProgressIndicator(progress = { state.level }, modifier = Modifier.fillMaxWidth())
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.open_hint))
                            if (state.urls.isEmpty()) Text(stringResource(R.string.no_wifi))
                            state.urls.forEach { url ->
                                TextButton(onClick = {
                                    getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(ClipData.newPlainText("URL", url))
                                }) { Text(url, style = MaterialTheme.typography.titleLarge) }
                            }
                            Text("PIN: ${state.pin}", style = MaterialTheme.typography.headlineMedium)
                            Text(stringResource(R.string.listeners, state.listeners))
                        }
                    }
                    FilterChip(
                        selected = state.muted,
                        onClick = { MicService.state.update { it.copy(muted = !it.muted) } },
                        label = { Text(stringResource(R.string.mute)) },
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.denoise), Modifier.weight(1f))
                        Switch(checked = denoise, onCheckedChange = { denoise = it })
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { setLanguage("en") }) { Text("English") }
                    OutlinedButton(onClick = { setLanguage("vi") }) { Text("Tiếng Việt") }
                }
            }
        }
    }
}
