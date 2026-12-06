package com.saferenttechnologies.android.core.session

import com.saferenttechnologies.android.domain.model.PlanRequiredInfo
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Every HTTP 402 PLAN_REQUIRED from any API lands here → one bottom sheet in MainActivity. */
@Singleton
class PlanRequiredEvents @Inject constructor() {
    private val _events = MutableSharedFlow<PlanRequiredInfo>(extraBufferCapacity = 4)
    val events: SharedFlow<PlanRequiredInfo> = _events.asSharedFlow()

    fun emit(info: PlanRequiredInfo) {
        _events.tryEmit(info)
    }
}
