package com.saferenttechnologies.android.core.session

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** "Open the Plans screen on this group's tab" from any screen (e.g. Add property, before the form). */
@Singleton
class BillingNavEvents @Inject constructor() {
    private val _openPlans = MutableSharedFlow<String>(extraBufferCapacity = 2)
    /** Billing group (RESIDENTIAL, PG, COMMERCIAL, LAND, ALL …). */
    val openPlans: SharedFlow<String> = _openPlans.asSharedFlow()

    fun openPlans(group: String) {
        _openPlans.tryEmit(group)
    }
}
