package soy.engindearing.omnitak.mobile.car

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import soy.engindearing.omnitak.mobile.BuildConfig
import soy.engindearing.omnitak.mobile.R

/**
 * Android Auto entry point.
 *
 * The Android Auto host binds to this service and drives the [Session] it
 * returns. It lives in the same process as [soy.engindearing.omnitak.mobile.OmniTAKApp],
 * so the dash reads the *same* app-scoped stores the phone UI already drives
 * (`OmniTAKApp.contactStore`, `OmniTAKApp.locationProvider`) — no new data
 * plumbing, no refactor of the phone app.
 *
 * FEASIBILITY-SPIKE NOTE: this service is declared in the main manifest so it
 * works under Android Auto developer mode on a sideloaded debug build. Before
 * any upstream merge it should move behind an `auto` product flavor so the
 * Play `release` build does NOT declare a NAVIGATION car app (which would
 * trigger Auto-specific Play review on the production listing). See
 * tak-android-auto-buildplan.md §Phase 0.
 */
class OmniTakCarAppService : CarAppService() {

    override fun onCreateSession(): Session = OmniTakCarSession()

    override fun createHostValidator(): HostValidator =
        if (BuildConfig.DEBUG) {
            // Dev/DHU: accept any host so the Desktop Head Unit can bind.
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            // Shipped builds: only the known Android Auto / Automotive hosts.
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(R.array.car_template_hosts_allowlist)
                .build()
        }
}
