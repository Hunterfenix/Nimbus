package io.github.hunterfenix.nimbus.core.domain.snow

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Immagine decodificata: un colore RGB (0xRRGGBB, senza alpha) per pixel. */
class RgbImage(val width: Int, val height: Int, private val rgb: IntArray) {
    fun rgbAt(x: Int, y: Int): Int = rgb[y * width + x]
}

/**
 * Decoder PNG minimale (specifica W3C PNG, 2ª ed.): palette a 1/2/4/8 bit, RGB e RGBA a 8 bit,
 * senza interlacciamento. Basta per i tile dei servizi cartografici.
 *
 * Perché non BitmapFactory: nei tile NASA della neve "nuvola", "niente neve", "notte" sono colori
 * di palette diversi ma tutti con alpha = 0. Il decoder di Android, a seconda della versione e
 * della premoltiplicazione, può azzerare l'RGB dei pixel trasparenti e renderli indistinguibili.
 * Qui si legge l'indice di palette così com'è, e il codice gira identico nei test JVM.
 */
object PngDecoder {
    private val SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun decode(bytes: ByteArray): RgbImage? = try {
        decodeOrThrow(bytes)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    } catch (_: DataFormatException) {
        null
    }

    private fun decodeOrThrow(b: ByteArray): RgbImage? {
        require(b.size > 8 && SIGNATURE.indices.all { b[it] == SIGNATURE[it] }) { "not a PNG" }
        var pos = 8
        var width = 0
        var height = 0
        var depth = 0
        var colorType = -1
        var palette = IntArray(0)
        val idat = ByteArrayOutputStream()
        while (pos + 8 <= b.size) {
            val len = b.int(pos)
            val type = String(b, pos + 4, 4, Charsets.US_ASCII)
            val data = pos + 8
            require(len >= 0 && data + len <= b.size) { "truncated" }
            when (type) {
                "IHDR" -> {
                    width = b.int(data)
                    height = b.int(data + 4)
                    depth = b[data + 8].toInt() and 0xFF
                    colorType = b[data + 9].toInt() and 0xFF
                    require(b[data + 12].toInt() == 0) { "interlaced PNG not supported" }
                    require(width in 1..4096 && height in 1..4096) { "size" }
                }
                "PLTE" -> palette = IntArray(len / 3) { i ->
                    val o = data + i * 3
                    ((b[o].toInt() and 0xFF) shl 16) or ((b[o + 1].toInt() and 0xFF) shl 8) or (b[o + 2].toInt() and 0xFF)
                }
                "IDAT" -> idat.write(b, data, len)
                "IEND" -> break
            }
            pos = data + len + 4 // + CRC
        }
        val channels = when (colorType) {
            3 -> 1.also { require(depth in setOf(1, 2, 4, 8) && palette.isNotEmpty()) { "palette" } }
            2 -> 3.also { require(depth == 8) { "depth" } }
            6 -> 4.also { require(depth == 8) { "depth" } }
            else -> throw IllegalArgumentException("color type $colorType")
        }
        val bitsPerPixel = channels * depth
        val stride = (width * bitsPerPixel + 7) / 8
        val bpp = maxOf(1, bitsPerPixel / 8) // byte di distanza per i filtri
        val raw = inflate(idat.toByteArray(), (stride + 1) * height)

        val out = IntArray(width * height)
        var prev = ByteArray(stride)
        var cur = ByteArray(stride)
        for (y in 0 until height) {
            val base = y * (stride + 1)
            val filter = raw[base].toInt()
            for (i in 0 until stride) {
                val x = raw[base + 1 + i].toInt() and 0xFF
                val a = if (i >= bpp) cur[i - bpp].toInt() and 0xFF else 0
                val up = prev[i].toInt() and 0xFF
                val c = if (i >= bpp) prev[i - bpp].toInt() and 0xFF else 0
                cur[i] = when (filter) {
                    0 -> x
                    1 -> x + a
                    2 -> x + up
                    3 -> x + (a + up) / 2
                    4 -> x + paeth(a, up, c)
                    else -> throw IllegalArgumentException("filter $filter")
                }.toByte()
            }
            for (px in 0 until width) {
                out[y * width + px] = when (colorType) {
                    3 -> {
                        val idx = if (depth == 8) {
                            cur[px].toInt() and 0xFF
                        } else {
                            val bit = px * depth
                            ((cur[bit / 8].toInt() and 0xFF) shr (8 - depth - bit % 8)) and ((1 shl depth) - 1)
                        }
                        palette.getOrElse(idx) { 0 }
                    }
                    else -> {
                        val o = px * channels
                        ((cur[o].toInt() and 0xFF) shl 16) or ((cur[o + 1].toInt() and 0xFF) shl 8) or (cur[o + 2].toInt() and 0xFF)
                    }
                }
            }
            val t = prev
            prev = cur
            cur = t
        }
        return RgbImage(width, height, out)
    }

    private fun inflate(data: ByteArray, expected: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArray(expected)
            var n = 0
            while (n < expected && !inflater.finished()) {
                val r = inflater.inflate(out, n, expected - n)
                if (r == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                n += r
            }
            require(n == expected) { "short image data" }
            return out
        } finally {
            inflater.end()
        }
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }

    private fun ByteArray.int(o: Int): Int =
        ((this[o].toInt() and 0xFF) shl 24) or ((this[o + 1].toInt() and 0xFF) shl 16) or
            ((this[o + 2].toInt() and 0xFF) shl 8) or (this[o + 3].toInt() and 0xFF)
}
