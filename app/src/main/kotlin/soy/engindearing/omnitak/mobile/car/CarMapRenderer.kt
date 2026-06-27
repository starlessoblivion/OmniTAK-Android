package soy.engindearing.omnitak.mobile.car

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/**
 * Bridges the Android Auto drawing surface to a real MapLibre [MapView].
 *
 * Approach (adapted from `maplibre/MapLibre-Android-Auto-Sample`): the AA host
 * hands us a bare [android.view.Surface] via [onSurfaceAvailable]. We back a
 * [VirtualDisplay] with that surface and host a [Presentation] on it, whose
 * content view is a hardware-layer [MapView]. MapLibre then renders *natively*
 * onto the surface — NOT the naive offscreen-bitmap blit (which tops out ~8fps,
 * the perf trap called out in the concept doc). This is the path the spike
 * exists to validate on real hardware via the Desktop Head Unit (DHU).
 *
 * All map work happens on the main thread (MapLibre requirement); the host
 * delivers these callbacks on the main thread already.
 */
class CarMapRenderer(
    private val carContext: CarContext,
    serviceLifecycle: Lifecycle,
) : SurfaceCallback, DefaultLifecycleObserver {

    private val mapContainer = CarMapContainer(carContext)

    private var surfaceContainer: SurfaceContainer? = null
    private var presentation: Presentation? = null
    private var virtualDisplay: VirtualDisplay? = null

    private var lastStableArea = Rect()
    private var lastVisibleArea = Rect()

    init {
        serviceLifecycle.addObserver(this)
    }

    private val appManager: AppManager
        get() = carContext.getCarService(AppManager::class.java)

    override fun onCreate(owner: LifecycleOwner) {
        try {
            appManager.setSurfaceCallback(this)
        } catch (e: Exception) {
            Log.e(TAG, "setSurfaceCallback failed", e)
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        mapContainer.cleanUp()
        presentation?.dismiss()
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
        surfaceContainer = null
        try {
            appManager.setSurfaceCallback(null)
        } catch (e: Exception) {
            Log.e(TAG, "clear setSurfaceCallback failed", e)
        }
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        this.surfaceContainer = surfaceContainer
        val surface = surfaceContainer.surface ?: run {
            Log.w(TAG, "onSurfaceAvailable with null surface")
            return
        }
        val vd = carContext.getSystemService(DisplayManager::class.java)
            .createVirtualDisplay(
                "OmniTakCarDisplay",
                surfaceContainer.width.coerceAtLeast(1),
                surfaceContainer.height.coerceAtLeast(1),
                surfaceContainer.dpi.coerceAtLeast(1),
                surface,
                0,
            ).also { virtualDisplay = it }

        presentation = Presentation(carContext, vd.display).also { p ->
            p.setContentView(mapContainer.buildMapView())
            p.show()
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        mapContainer.cleanUp()
        presentation?.dismiss()
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
        this.surfaceContainer = null
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        if (visibleArea != lastVisibleArea) lastVisibleArea = visibleArea
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        if (stableArea != lastStableArea) lastStableArea = stableArea
    }

    // --- Discrete controls (buttons in the map action strip). Buttons are the
    //     primary control path; continuous gestures lag over the projection
    //     link (concept §8). ---

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) =
        mapContainer.onScale(focusX, focusY, scaleFactor)

    override fun onScroll(distanceX: Float, distanceY: Float) =
        mapContainer.scrollBy(distanceX, distanceY)

    fun zoomIn() {
        val cx = (surfaceContainer?.width ?: 0) / 2f
        val cy = (surfaceContainer?.height ?: 0) / 2f
        mapContainer.zoomBy(+1.0, cx, cy)
    }

    fun zoomOut() {
        val cx = (surfaceContainer?.width ?: 0) / 2f
        val cy = (surfaceContainer?.height ?: 0) / 2f
        mapContainer.zoomBy(-1.0, cx, cy)
    }

    /** Re-enable self-follow and snap the camera back to own position. */
    fun recenter() = mapContainer.recenterOnSelf()

    companion object {
        private const val TAG = "OmniTakCarMapRenderer"
    }
}
