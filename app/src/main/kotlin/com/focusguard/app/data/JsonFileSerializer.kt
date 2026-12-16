package com.focusguard.app.data

import kotlinx.serialization.json.JsonObject
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

val StoreJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}

class JsonFileSerializer<T>(
    private val serializer: KSerializer<T>,
    override val defaultValue: T,
    private val migrate: (JsonObject) -> JsonObject = { it },
) : Serializer<T> {

    override suspend fun readFrom(input: InputStream): T {
        val text = input.readBytes().decodeToString()
        if (text.isBlank()) return defaultValue
        return try {
            val element = StoreJson.parseToJsonElement(text)
            StoreJson.decodeFromJsonElement(serializer, if (element is JsonObject) migrate(element) else element)
        } catch (e: SerializationException) {
            throw CorruptionException("Unreadable store file", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Invalid store contents", e)
        }
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        output.write(StoreJson.encodeToString(serializer, t).encodeToByteArray())
    }
}
