package com.rajatnagpure.pcmplayerconverter

import android.content.Intent
import android.util.Log
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import com.rajatnagpure.pcmplayerconverter.ui.navigation.AppNavigation
import com.rajatnagpure.pcmplayerconverter.ui.viewmodel.MainViewModel
import com.rajatnagpure.pcmplayerconverter.ui.theme.PCMPlayerConverterTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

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
                    AppNavigation(viewModel)
                }
            }
        }
        
        val isFromRecents = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        processIntent(intent, isReturning = savedInstanceState != null || isFromRecents)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        processIntent(intent)
    }

    /** Opens the file that another app sent with Share or Open with. */
    private fun processIntent(intent: Intent, isReturning: Boolean = false) {
        val uri = try {
            when (intent.action) {
                // Most apps put the file in the clip data; older ones only in the extra
                Intent.ACTION_SEND -> intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                Intent.ACTION_VIEW -> intent.data
                else -> return
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "The other app sent something unreadable", e)
            null
        }

        if (uri != null) {
            viewModel.openFromOutside(intent, uri, isReturning)
        } else if (!isReturning) {
            Toast.makeText(this, "There's no file in what was shared", Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
