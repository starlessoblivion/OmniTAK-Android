package soy.engindearing.omnitak.mobile.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

/**
 * One Android Auto session = one head-unit connection. Its lifecycle is the
 * natural mount/dismount trigger for the dash (concept §12): created on
 * connect, destroyed on disconnect.
 *
 * The root (and, for the spike, only) screen is [DashMapScreen]. Node-list,
 * selection, and messaging screens layer on top in later PRs.
 */
class OmniTakCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = DashMapScreen(carContext)
}
