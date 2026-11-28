package io.github.hunterfenix.nimbus.widget.radar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.repository.RadarRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import java.io.File
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Risultato salvato su file e letto dal widget. */
internal data class RadarSnapshot(val file: File, val frameTime: Instant, val placeName: String, val isDevice: Boolean)

/**
 * Compone l'immagine del widget radar: mappa OSM (in cache su file) + ultimo frame radar
 * osservato + segnaposto, centrata sulla località principale.
 */
internal class RadarSnapshotRenderer(
    private val context: Context,
    private val http: HttpClient,
    private val radar: RadarRepository,
    private val locations: LocationRepository,
    private val settings: SettingsRepository,
) {
    suspend fun render(): RadarSnapshot? = withContext(Dispatchers.IO) {
        val place = locations.primary() ?: return@withContext null
        val provider = settings.radar.first().provider
        val timeline = radar.timeline(provider)
        val frame = timeline.frames.lastOrNull { !it.nowcast } ?: return@withContext null
        // Zoom 8 (~600 m/pixel alle nostre latitudini, ~300 km di lato): una vista "regionale".
        // RainViewer non va oltre 7.
        val z = minOf(8, timeline.maxZoom)
        val (cx, cy) = TileMath.pixel(place.point.latitude, place.point.longitude, z)
        val left = cx - SIZE / 2.0
        val top = cy - SIZE / 2.0
        val tiles = tilesCovering(left, top, z)
        tilesZoom = z

        val out = createBitmap(SIZE, SIZE)
        val canvas = Canvas(out)
        canvas.drawBitmap(baseMap(place.point, z, left, top, tiles), 0f, 0f, null)

        val radarPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 220 }
        drawTiles(canvas, tiles, left, top, radarPaint) { x, y -> TileMath.fill(frame.tileUrl, z, x, y) }

        // Segnaposto al centro: punto con bordo bianco, visibile su mappa e pioggia.
        val r = 9f
        canvas.drawCircle(SIZE / 2f, SIZE / 2f, r + 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
        canvas.drawCircle(SIZE / 2f, SIZE / 2f, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE53935.toInt() })

        val file = File(context.filesDir, "radar_widget.png")
        val tmp = File(context.filesDir, "radar_widget.png.tmp")
        tmp.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(file) // scrittura atomica: il widget non legge mai un file a metà
        val name = if (place.isDeviceLocation) context.getString(io.github.hunterfenix.nimbus.core.ui.R.string.my_location) else place.name
        RadarSnapshot(file, frame.time, name, place.isDeviceLocation)
    }

    /** Tile che coprono l'immagine. x NON riavvolto (serve a posizionarlo); si riavvolge solo nell'URL. */
    private var tilesZoom = 8

    private fun tilesCovering(left: Double, top: Double, z: Int): List<Pair<Int, Int>> {
        val max = (1 shl z) - 1
        return (TileMath.tileOf(top)..TileMath.tileOf(top + SIZE - 1)).filter { it in 0..max }.flatMap { y ->
            (TileMath.tileOf(left)..TileMath.tileOf(left + SIZE - 1)).map { x -> x to y }
        }
    }

    /**
     * Mappa di base: cambia solo se cambia il centro, quindi si scarica una volta e si tiene
     * su file (anche per rispetto della policy dei tile di openstreetmap.org).
     */
    private suspend fun baseMap(center: GeoPoint, z: Int, left: Double, top: Double, tiles: List<Pair<Int, Int>>): Bitmap {
        val key = "%d_%.3f_%.3f".format(java.util.Locale.ROOT, z, center.latitude, center.longitude)
        val cached = File(context.cacheDir, "radar_base_$key.png")
        if (cached.exists()) BitmapFactory.decodeFile(cached.path)?.let { return it }
        val base = createBitmap(SIZE, SIZE)
        val canvas = Canvas(base)
        canvas.drawColor(0xFFE8ECEF.toInt())
        // Mappa leggermente desaturata: il radar colorato deve risaltare.
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.35f) })
        }
        val ok = drawTiles(canvas, tiles, left, top, paint) { x, y -> "https://tile.openstreetmap.org/$z/$x/$y.png" }
        if (ok == tiles.size) {
            context.cacheDir.listFiles { f -> f.name.startsWith("radar_base_") }?.forEach { it.delete() }
            cached.outputStream().use { base.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return base
    }

    /** Scarica i tile in parallelo e li disegna; restituisce quanti sono riusciti. */
    private suspend fun drawTiles(
        canvas: Canvas,
        tiles: List<Pair<Int, Int>>,
        left: Double,
        top: Double,
        paint: Paint,
        url: (Int, Int) -> String,
    ): Int = coroutineScope {
        // Attorno all'antimeridiano x esce da [0, 2^z): nell'URL lo riportiamo nel mondo (modulo).
        val world = 1 shl tilesZoom
        val images = tiles.map { (x, y) -> async { (x to y) to fetchBitmap(url(Math.floorMod(x, world), y)) } }.awaitAll()
        images.count { (xy, bmp) ->
            if (bmp == null) return@count false
            val (x, y) = xy
            val dx = x * TileMath.TILE - left
            val dy = y * TileMath.TILE - top
            canvas.drawBitmap(bmp, dx.toFloat(), dy.toFloat(), paint)
            true
        }
    }

    private suspend fun fetchBitmap(url: String): Bitmap? = try {
        val response = http.get(url)
        if (response.status.isSuccess()) response.readRawBytes().let { BitmapFactory.decodeByteArray(it, 0, it.size) } else null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null // un tile mancante lascia un buco, non fa fallire tutta l'immagine
    }

    companion object {
        const val SIZE = 512
    }
}
