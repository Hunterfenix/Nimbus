package io.github.hunterfenix.nimbus.feature.radar

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.RadarTimeline
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import androidx.core.graphics.toColorInt
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** Inizializzazione una tantum di MapLibre (va fatta prima di creare una MapView). */
internal object MapLibreSetup {
    @Volatile private var done = false

    fun ensure(context: Context, userAgent: String) {
        if (done) return
        synchronized(this) {
            if (done) return
            MapLibre.getInstance(context.applicationContext)
            // La policy dei tile di openstreetmap.org chiede uno User-Agent che identifichi l'app.
            // Niente dati del dispositivo: solo nome e versione, come per le API meteo.
            HttpRequestUtil.setOkHttpClient(
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
                    }
                    .build(),
            )
            done = true
        }
    }
}

/**
 * Stile di base: solo i tile raster di OpenStreetMap. In tema scuro la mappa viene
 * "spenta" con le proprietà raster di MapLibre (luminosità e saturazione), senza un
 * secondo stile da scaricare.
 */
internal fun baseStyleJson(dark: Boolean): String {
    val paint = if (dark) {
        """{"raster-brightness-max":0.45,"raster-saturation":-0.6,"raster-contrast":0.15}"""
    } else {
        """{"raster-saturation":-0.25}"""
    }
    return """
    {"version":8,
     "sources":{"osm":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
        "tileSize":256,"maxzoom":19,"attribution":"© OpenStreetMap contributors"}},
     "layers":[{"id":"osm","type":"raster","source":"osm","paint":$paint}]}
    """.trimIndent()
}

/**
 * Tiene il riferimento alla mappa e applica le modifiche quando lo stile è pronto.
 * Ogni fotogramma è una sorgente + uno strato raster; si mostra cambiando solo l'opacità:
 * MapLibre carica comunque i tile degli strati a opacità 0, quindi l'animazione non scatta.
 */
internal class RadarMapController {
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var timeline: RadarTimeline? = null
    private var layerIds: List<String> = emptyList()
    private var frame = 0
    private var opacity = 0.75f
    private var places: List<SavedLocation> = emptyList()

    fun attach(map: MapLibreMap, style: Style) {
        this.map = map
        this.style = style
        applyTimeline()
        applyPlaces()
    }

    fun setTimeline(t: RadarTimeline?) {
        if (t == timeline) return
        timeline = t
        applyTimeline()
    }

    fun show(frame: Int, opacity: Float) {
        this.frame = frame
        this.opacity = opacity
        applyOpacity()
    }

    fun setPlaces(list: List<SavedLocation>) {
        places = list
        applyPlaces()
    }

    fun center(p: GeoPoint, zoom: Double) {
        map?.cameraPosition = CameraPosition.Builder().target(LatLng(p.latitude, p.longitude)).zoom(zoom).build()
    }

    private fun applyTimeline() {
        val style = style ?: return
        val map = map ?: return
        layerIds.forEach { id ->
            style.removeLayer(id)
            style.removeSource(id)
        }
        val t = timeline ?: run { layerIds = emptyList(); return }
        layerIds = t.frames.mapIndexed { i, f ->
            val id = "radar-$i"
            val tiles = TileSet("2.2.0", f.tileUrl).apply {
                maxZoom = t.maxZoom.toFloat() // oltre: MapLibre ingrandisce l'ultimo livello
                t.coverage?.let { b -> setBounds(b.west.toFloat(), b.south.toFloat(), b.east.toFloat(), b.north.toFloat()) }
            }
            style.addSource(RasterSource(id, tiles, 256))
            // Sotto i segnaposto delle località (se già presenti), sopra la mappa.
            val layer = RasterLayer(id, id).withProperties(
                PropertyFactory.rasterOpacity(0f),
                PropertyFactory.rasterFadeDuration(0f),
            )
            if (style.getLayer(PLACES) != null) style.addLayerBelow(layer, PLACES) else style.addLayer(layer)
            id
        }
        // Zoom fino al massimo della sorgente (+1 di ingrandimento: oltre i pixel diventano mattoni).
        map.setMaxZoomPreference(t.maxZoom + 1.0)
        applyOpacity()
    }

    private fun applyOpacity() {
        val style = style ?: return
        layerIds.forEachIndexed { i, id ->
            style.getLayerAs<RasterLayer>(id)?.setProperties(PropertyFactory.rasterOpacity(if (i == frame) opacity else 0f))
        }
    }

    private fun applyPlaces() {
        val style = style ?: return
        val features = places.map { loc ->
            Feature.fromGeometry(Point.fromLngLat(loc.point.longitude, loc.point.latitude)).apply {
                addBooleanProperty("device", loc.isDeviceLocation)
            }
        }
        val fc = FeatureCollection.fromFeatures(features)
        val source = style.getSourceAs<GeoJsonSource>(PLACES)
        if (source != null) {
            source.setGeoJson(fc)
            return
        }
        style.addSource(GeoJsonSource(PLACES, fc))
        style.addLayer(
            CircleLayer(PLACES, PLACES).withProperties(
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleColor(
                    org.maplibre.android.style.expressions.Expression.switchCase(
                        org.maplibre.android.style.expressions.Expression.get("device"),
                        org.maplibre.android.style.expressions.Expression.color("#1E88E5".toColorInt()),
                        org.maplibre.android.style.expressions.Expression.color("#E53935".toColorInt()),
                    ),
                ),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f),
            ),
        )
    }

    companion object {
        const val PLACES = "places"
    }
}

/**
 * MapView di MapLibre dentro Compose. La MapView ha un proprio ciclo di vita (onStart,
 * onStop, onDestroy…): lo inoltriamo da quello del composable, altrimenti il rendering
 * OpenGL/Vulkan continuerebbe in background e le risorse native non verrebbero liberate.
 */
@Composable
internal fun RadarMap(
    controller: RadarMapController,
    dark: Boolean,
    initialCenter: GeoPoint,
    userAgent: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibreSetup.ensure(context, userAgent)
        MapView(context).apply { onCreate(null) }
    }

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView, dark) {
        mapView.getMapAsync { map ->
            map.uiSettings.isRotateGesturesEnabled = false // nord sempre in alto: si legge meglio
            map.uiSettings.isTiltGesturesEnabled = false
            map.setMinZoomPreference(3.0)
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(initialCenter.latitude, initialCenter.longitude))
                .zoom(7.0)
                .build()
            map.setStyle(Style.Builder().fromJson(baseStyleJson(dark))) { style -> controller.attach(map, style) }
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
