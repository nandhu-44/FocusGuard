package com.focusguard.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.focusguard.core.model.RuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import java.io.File

class StateStore(private val store: DataStore<RuntimeState>) {

    val state: Flow<RuntimeState> = store.data

    suspend fun update(transform: (RuntimeState) -> RuntimeState): RuntimeState =
        store.updateData { current -> transform(current).copy(schemaVersion = RuntimeState.CURRENT_SCHEMA) }

    companion object {
        const val FILE_NAME = "state.json"

        fun create(context: Context, scope: CoroutineScope): StateStore =
            StateStore(createStore(File(context.filesDir, "datastore/$FILE_NAME"), scope))

        fun createStore(file: File, scope: CoroutineScope): DataStore<RuntimeState> =
            DataStoreFactory.create(
                serializer = JsonFileSerializer(RuntimeState.serializer(), RuntimeState()),
                corruptionHandler = ReplaceFileCorruptionHandler { RuntimeState() },
                scope = scope,
                produceFile = { file },
            )
    }
}
