package soy.engindearing.omnitak.mobile.car

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.MainThread
import androidx.car.app.CarContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import soy.engindearing.omnitak.mobile.OmniTAKApp
import soy.engindearing.omnitak.mobile.data.CoTEvent
import soy.engindearing.omnitak.mobile.data.SelfFix
import kotlin.math.ln

/**
 * Owns the MapLibre [MapView] hosted on the Android Auto surface: builds it,
 * loads a dark tactical basemap, and continuously mirrors the app's live
 * [OmniTAKApp.contactStore] tracks and [OmniTAKApp.locationProvider] self-fix
 * onto it.
 *
 * SPIKE SCOPE: base map + contacts as plain circle markers + self-follow
 * camera. Typed MIL/2525 symbology, staleness greying, selection, and routing
 * are later PRs — this exists to prove the surface renders the live store.
 */
class CarMapContainer(private val carContext: CarContext) {

    private val app get() = carContext.applicationContext as OmniTAKApp

    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var styleReady = false

    // Latest values cached so we can apply them once the style finishes loading.
    private var latestContacts: Map<String, CoTEvent> = emptyMap()
    private var latestSelf: SelfFix? = null

    private var followSelf = true
    private var hasCenteredOnce = false

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    @MainThread
    fun buildMapView(): View {
        MapLibre.getInstance(carContext)
        val view = MapView(carContext, MapLibreMapOptions.createFromAttributes(carContext)).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, Paint())
            onStart()
            getMapAsync { mlMap ->
                map = mlMap
                mlMap.uiSettings.isAttributionEnabled = true
                mlMap.uiSettings.isLogoEnabled = false
                mlMap.setStyle(Style.Builder().fromJson(DARK_TACTICAL_STYLE)) { style ->
                    onStyleLoaded(style)
                }
            }
        }
        mapView = view
        // Ensure the location provider is running so self-fix flows even when
        // the AA session is what brought the process up (idempotent).
        runCatching { app.locationProvider.start() }
        observeStores()
        return view
    }

    private fun onStyleLoaded(style: Style) {
        style.addSource(GeoJsonSource(SRC_CONTACTS))
        style.addLayer(
            CircleLayer(LYR_CONTACTS, SRC_CONTACTS).withProperties(
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleColor(Color.parseColor("#FFB300")), // amber tracks
                PropertyFactory.circleStrokeWidth(1.5f),
                PropertyFactory.circleStrokeColor(Color.parseColor("#000000")),
            ),
        )
        style.addSource(GeoJsonSource(SRC_SELF))
        style.addLayer(
            CircleLayer(LYR_SELF, SRC_SELF).withProperties(
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleColor(Color.parseColor("#00E5FF")), // cyan self
                PropertyFactory.circleStrokeWidth(2f),
                PropertyFactory.circleStrokeColor(Color.parseColor("#001014")),
            ),
        )
        styleReady = true
        pushContacts(latestContacts)
        pushSelf(latestSelf)
    }

    private fun observeStores() {
        scope.launch {
            app.contactStore.contacts.collect { contacts ->
                latestContacts = contacts
                pushContacts(contacts)
            }
        }
        scope.launch {
            app.locationProvider.fix.collect { fix ->
                latestSelf = fix
                pushSelf(fix)
            }
        }
    }

    private fun pushContacts(contacts: Map<String, CoTEvent>) {
        val style = map?.style ?: return
        if (!styleReady || !style.isFullyLoaded) return
        val features = contacts.values
            .filter { it.lat != 0.0 || it.lon != 0.0 }
            .map { c ->
                Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat)).apply {
                    addStringProperty("uid", c.uid)
                    c.callsign?.let { addStringProperty("callsign", it) }
                }
            }
        style.getSourceAs<GeoJsonSource>(SRC_CONTACTS)
            ?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun pushSelf(fix: SelfFix?) {
        val mlMap = map ?: return
        val style = mlMap.style ?: return
        if (!styleReady || !style.isFullyLoaded || fix == null) return
        style.getSourceAs<GeoJsonSource>(SRC_SELF)?.setGeoJson(
            Feature.fromGeometry(Point.fromLngLat(fix.lon, fix.lat)),
        )
        if (followSelf || !hasCenteredOnce) {
            val target = LatLng(fix.lat, fix.lon)
            if (!hasCenteredOnce) {
                mlMap.cameraPosition = CameraPosition.Builder().target(target).zoom(14.0).build()
                hasCenteredOnce = true
            } else {
                mlMap.animateCamera(CameraUpdateFactory.newLatLng(target), 600)
            }
        }
    }

    fun recenterOnSelf() {
        followSelf = true
        val fix = latestSelf ?: return
        map?.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(fix.lat, fix.lon), 14.0), 600,
        )
    }

    fun scrollBy(x: Float, y: Float) {
        followSelf = false // a manual pan suspends auto-follow until Recenter
        map?.scrollBy(-x, -y, 0)
    }

    /** Discrete zoom step centered on (focusX, focusY), animated locally. */
    fun zoomBy(delta: Double, focusX: Float, focusY: Float) {
        val mlMap = map ?: return
        val current = mlMap.cameraPosition.zoom
        ValueAnimator.ofFloat(current.toFloat(), (current + delta).toFloat()).apply {
            duration = 250
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                mlMap.setZoom((a.animatedValue as Float).toDouble(), PointF(focusX, focusY), 0)
            }
        }.start()
    }

    /** Non-button pinch path (only active in PAN mode). */
    fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        val mlMap = map ?: return
        val z = mlMap.cameraPosition.zoom
        val add = (ln(scaleFactor.toDouble()) / ln(Math.PI / 2)) * 0.65
        mlMap.setZoom(z + add, PointF(focusX, focusY), 0)
    }

    @MainThread
    fun cleanUp() {
        scope.cancel()
        styleReady = false
        map = null
        mapView?.run { onStop(); onDestroy() }
        mapView = null
    }

    companion object {
        private const val SRC_CONTACTS = "tak-contacts-src"
        private const val LYR_CONTACTS = "tak-contacts-layer"
        private const val SRC_SELF = "tak-self-src"
        private const val LYR_SELF = "tak-self-layer"

        // Self-contained dark raster basemap (matches PARITY GAP-010 dark
        // tactical look) so the spike needs no style asset or API key. A later
        // PR swaps this for the app's own buildTacticalStyle for full fidelity.
        private const val DARK_TACTICAL_STYLE = """
{
  "version": 8,
  "sources": {
    "carto-dark": {
      "type": "raster",
      "tiles": [
        "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
        "https://b.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
        "https://c.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png"
      ],
      "tileSize": 256,
      "attribution": "© OpenStreetMap contributors © CARTO"
    }
  },
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "#0b0f14" } },
    { "id": "carto-dark", "type": "raster", "source": "carto-dark" }
  ]
}
"""
    }
}
