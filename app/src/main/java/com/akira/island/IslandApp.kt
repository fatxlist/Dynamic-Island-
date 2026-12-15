package com.akira.island

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.res.Configuration
import com.akira.island.core.IslandBus
import com.akira.island.core.Lang
import com.akira.island.data.SettingsRepo
import com.akira.island.ui.SetTimerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class IslandApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsRepo.init(this)
        com.akira.island.data.ExtrasRepo.init(this)
        com.akira.island.service.StepRepo.start(this, IslandBus.scope)
        Lang.init(this)
        // «Таймер от помощника»: выключено — остров не предлагается в списке, когда просят поставить таймер
        IslandBus.scope.launch {
            SettingsRepo.state.map { it.timerFromAssistant }.distinctUntilChanged().collect { on ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val cn = ComponentName(this@IslandApp, SetTimerActivity::class.java)
                        val desired = if (on) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        if (packageManager.getComponentEnabledSetting(cn) != desired) {
                            packageManager.setComponentEnabledSetting(cn, desired, PackageManager.DONT_KILL_APP)
                        }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        IslandBus.themeRevision.update { it + 1 }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level >= TRIM_MEMORY_BACKGROUND) {
            com.akira.island.service.NotificationParser.clearIconCache()
            com.akira.island.island.VinylDiscCache.clear()
            com.akira.island.ui.AppPickerCache.clear()
        }
    }
}
