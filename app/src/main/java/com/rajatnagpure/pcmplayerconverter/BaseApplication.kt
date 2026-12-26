package com.rajatnagpure.pcmplayerconverter

import android.app.Application
import com.rajatnagpure.pcmplayerconverter.analytics.FirebaseAnalyticsTracker
import com.rajatnagpure.pcmplayerconverter.data.repository.PromoRepository
import com.rajatnagpure.pcmplayerconverter.data.repository.RemoteConfigRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@HiltAndroidApp
class BaseApplication : Application() {

    @Inject lateinit var analyticsTracker: FirebaseAnalyticsTracker
    @Inject lateinit var promoRepository: PromoRepository
    @Inject lateinit var remoteConfigRepository: RemoteConfigRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Respect the user's opt-out (and keep debug builds out of production data)
        analyticsTracker.applyCollectionState()
        promoRepository.incrementSessionCount()
        // Fetched values apply on the next launch, so keep Firebase Remote Config + Installations
        // off the cold-start critical path until after the first frame settles.
        appScope.launch {
            delay(REMOTE_CONFIG_DELAY_MS)
            remoteConfigRepository.fetchAndActivate()
            pruneOldCacheFiles()
        }
    }

    private fun pruneOldCacheFiles() {
        val cutoff = System.currentTimeMillis() - CACHE_MAX_AGE_MS
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    private companion object {
        const val REMOTE_CONFIG_DELAY_MS = 3_000L
        const val CACHE_MAX_AGE_MS = 24L * 60 * 60 * 1000
    }
}
