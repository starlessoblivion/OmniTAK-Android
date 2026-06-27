package soy.engindearing.omnitak.mobile.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import soy.engindearing.omnitak.mobile.R

/**
 * Root dash screen: a [NavigationTemplate] whose surface is driven by
 * [CarMapRenderer]. Two action strips (concept §9):
 *  - primary strip: Recenter + Menu
 *  - map action strip: PAN (enables gesture interactivity) + Zoom in/out
 *
 * Menu is a placeholder for the spike; the node-list / selection / messaging
 * screens it will open are later PRs.
 */
class DashMapScreen(carContext: CarContext) : Screen(carContext) {

    private val renderer = CarMapRenderer(carContext, lifecycle)

    override fun onGetTemplate(): Template {
        val builder = NavigationTemplate.Builder()
            .setActionStrip(buildPrimaryStrip())
        if (carContext.carAppApiLevel >= 2) {
            builder.setMapActionStrip(buildMapStrip())
        }
        return builder.build()
    }

    private fun icon(resId: Int): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(carContext, resId)).build()

    private fun buildPrimaryStrip(): ActionStrip =
        ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setIcon(icon(R.drawable.ic_car_recenter))
                    .setOnClickListener { renderer.recenter() }
                    .build(),
            )
            .addAction(
                Action.Builder()
                    .setIcon(icon(R.drawable.ic_car_menu))
                    .setOnClickListener {
                        // PR 3 replaces this with the node-list screen.
                        CarToast.makeText(
                            carContext,
                            "Node list — coming soon",
                            CarToast.LENGTH_SHORT,
                        ).show()
                    }
                    .build(),
            )
            .build()

    private fun buildMapStrip(): ActionStrip =
        ActionStrip.Builder()
            .addAction(Action.PAN) // required to enable pan/zoom gestures on the surface
            .addAction(
                Action.Builder()
                    .setIcon(icon(R.drawable.ic_car_zoom_in))
                    .setOnClickListener { renderer.zoomIn() }
                    .build(),
            )
            .addAction(
                Action.Builder()
                    .setIcon(icon(R.drawable.ic_car_zoom_out))
                    .setOnClickListener { renderer.zoomOut() }
                    .build(),
            )
            .build()
}
