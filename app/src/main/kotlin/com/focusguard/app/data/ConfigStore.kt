package com.focusguard.app.data

import com.focusguard.core.model.ConfigMigrations
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.focusguard.core.model.Config
import com.focusguard.core.model.Goal
import com.focusguard.core.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import java.io.File

class ConfigStore(private val store: DataStore<Config>) {

    val config: Flow<Config> = store.data

    suspend fun update(transform: (Config) -> Config) {
        store.updateData { current -> transform(current).copy(schemaVersion = Config.CURRENT_SCHEMA) }
    }

    suspend fun completeOnboarding(goal: Goal) = update { it.copy(onboardingDone = true, goal = goal) }

    suspend fun setTheme(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    companion object {
        const val FILE_NAME = "config.json"

        fun create(context: Context, scope: CoroutineScope): ConfigStore =
            ConfigStore(createStore(File(context.filesDir, "datastore/$FILE_NAME"), scope))

        fun createStore(file: File, scope: CoroutineScope): DataStore<Config> =
            DataStoreFactory.create(
                serializer = JsonFileSerializer(Config.serializer(), Config(), ConfigMigrations::migrate),
                corruptionHandler = ReplaceFileCorruptionHandler { Config() },
                scope = scope,
                produceFile = { file },
            )
    }
}
