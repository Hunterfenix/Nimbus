package io.github.hunterfenix.nimbus.core.data.repository

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Il JSON meteo è molto ripetitivo (numeri simili, nomi di colonna): gzip lo riduce di 6-8×.
 * 16 giorni orari ≈ 150 KB → ≈ 20 KB per località sul disco.
 */
internal object Gzip {
    fun compress(text: String): ByteArray {
        val out = ByteArrayOutputStream(text.length / 4)
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    fun decompress(bytes: ByteArray): String =
        GZIPInputStream(bytes.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }
}
