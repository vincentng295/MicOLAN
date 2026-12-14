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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MicService.config.value = Config.load(this)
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
        val config by MicService.config.collectAsState()
        var denied by rememberSaveable { mutableStateOf(false) }

        fun change(new: Config) {
            MicService.config.value = new
            new.save(this)
        }

        fun start() = startForegroundService(Intent(this, MicService::class.java))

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
                    enabled = state.running || config.valid,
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
                    var port by rememberSaveable { mutableStateOf(config.port.toString()) }
                    OutlinedTextField(
                        value = port,
                        onValueChange = { v ->
                            port = v.filter { it in '0'..'9' }.take(5)
                            change(config.copy(port = port.toIntOrNull() ?: 0))
                        },
                        label = { Text(stringResource(R.string.port)) },
                        supportingText = { Text("1024–65535") },
                        isError = config.port !in 1024..65535,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.pin,
                        onValueChange = { v -> change(config.copy(pin = v.filter { it in '0'..'9' }.take(8))) },
                        label = { Text("PIN") },
                        supportingText = { Text(stringResource(R.string.pin_hint)) },
                        isError = config.pin.length in 1..3,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Both controls apply immediately, also while the mic is on.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.denoise), Modifier.weight(1f))
                    Switch(checked = config.denoise, onCheckedChange = { change(config.copy(denoise = it)) })
                }
                Column(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.gate, (config.gate * 100).roundToInt()))
                    Slider(value = config.gate, onValueChange = { change(config.copy(gate = it)) })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { setLanguage("en") }) { Text("English") }
                    OutlinedButton(onClick = { setLanguage("vi") }) { Text("Tiếng Việt") }
                }
            }
        }
    }
}
