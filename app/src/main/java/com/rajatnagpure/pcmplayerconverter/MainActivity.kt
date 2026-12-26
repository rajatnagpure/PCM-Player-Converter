package com.rajatnagpure.pcmplayerconverter

import android.content.Intent
import android.util.Log
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.activity.viewModels
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.rajatnagpure.pcmplayerconverter.ui.navigation.AppNavigation
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.MainViewModel
import com.rajatnagpure.pcmplayerconverter.ui.theme.PCMPlayerConverterTheme
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsEvents
import com.rajatnagpure.pcmplayerconverter.analytics.AnalyticsTracker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    
    // Data class to ensure every intent triggers a LaunchedEffect, even if the route is same
    data class IntentRouteEvent(val route: String, val timestamp: Long = System.currentTimeMillis())
    
    private val _intentRouteEvent = androidx.compose.runtime.mutableStateOf<IntentRouteEvent?>(null)
    
    private val viewModel: MainViewModel by viewModels()

    @Inject
    lateinit var analytics: AnalyticsTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_PCMPlayerConverter)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.rajatnagpure.pcmplayerconverter.util.HapticsManager.load(this)
        
        setContent {
            val currentTheme by viewModel.currentTheme.collectAsState()
            val neuThemeConfig = when (currentTheme) {
                com.rajatnagpure.pcmplayerconverter.ui.theme.NeuTheme.CYBERPUNK -> com.rajatnagpure.pcmplayerconverter.ui.theme.CyberpunkTheme
                com.rajatnagpure.pcmplayerconverter.ui.theme.NeuTheme.MIDNIGHT -> com.rajatnagpure.pcmplayerconverter.ui.theme.MidnightTheme
                com.rajatnagpure.pcmplayerconverter.ui.theme.NeuTheme.DAYLIGHT -> com.rajatnagpure.pcmplayerconverter.ui.theme.DaylightTheme
                com.rajatnagpure.pcmplayerconverter.ui.theme.NeuTheme.SUNRISE -> com.rajatnagpure.pcmplayerconverter.ui.theme.SunriseTheme
            }
            
            PCMPlayerConverterTheme(neuThemeConfig = neuThemeConfig) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // Observe the custom state properly
                    val event = _intentRouteEvent.value
                    AppNavigation(intentRouteEvent = event)
                }
            }
        }
        
        // Process initial intent after setContent so navigation components are ready
        processIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        processIntent(intent)
    }

    private fun processIntent(intent: Intent?) {
        try {
            val action = intent?.action
            Log.d(TAG, "Processing intent: action=$action")
            
            val intentUri = when (action) {
                Intent.ACTION_SEND -> {
                    // Modern Android often puts the URI in ClipData
                    intent.clipData?.let { clipData ->
                        if (clipData.itemCount > 0) {
                            clipData.getItemAt(0).uri
                        } else null
                    } ?: androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                }
                Intent.ACTION_VIEW -> intent.data
                else -> null
            }

            intentUri?.let { uri ->
                Log.d(TAG, "Intent URI found: $uri")

                val encodedUri = android.net.Uri.encode(uri.toString())
                val mimeType = applicationContext.contentResolver.getType(uri) ?: intent?.type
                val route = resolveRouteForIntent(uri.toString(), mimeType, encodedUri)

                analytics.logEvent(
                    AnalyticsEvents.EXTERNAL_FILE_OPEN,
                    mapOf(
                        AnalyticsEvents.P_ACTION to if (action == Intent.ACTION_SEND) "send" else "view",
                        AnalyticsEvents.P_MIME_GROUP to (mimeType?.substringBefore('/') ?: "unknown"),
                        AnalyticsEvents.P_TARGET to route.substringBefore('?')
                    )
                )
                Log.d(TAG, "Generated intent route: $route")
                _intentRouteEvent.value = IntentRouteEvent(route)
            } ?: run {
                Log.d(TAG, "No URI found in intent")
                if (action == Intent.ACTION_SEND || action == Intent.ACTION_VIEW) {
                    android.widget.Toast.makeText(this, "Could not reveal file in intent", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing intent", e)
            android.widget.Toast.makeText(this, "Error processing shared file", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    
    companion object {
        private const val TAG = "MainActivity"

        internal fun resolveRouteForIntent(uriString: String, mimeType: String?, encodedUri: String): String {
            val lower = uriString.lowercase()
            val isPcm = lower.endsWith(".pcm") || mimeType?.contains("pcm", ignoreCase = true) == true
            return if (isPcm) "converter?uri=$encodedUri" else "generator?uri=$encodedUri"
        }
    }
}