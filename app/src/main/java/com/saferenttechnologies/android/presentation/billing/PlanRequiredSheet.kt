package com.saferenttechnologies.android.presentation.billing

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.saferenttechnologies.android.R
import com.saferenttechnologies.android.core.ui.sdp
import com.saferenttechnologies.android.core.ui.ssp
import com.saferenttechnologies.android.domain.model.PlanRequiredInfo
import com.saferenttechnologies.android.presentation.auth.AuthColors
import com.saferenttechnologies.android.presentation.auth.AuthPrimaryButton
import com.saferenttechnologies.android.ui.theme.Inter
import com.saferenttechnologies.android.ui.theme.PlusJakartaSans

/** What the primary button of the 402 sheet does. */
enum class PlanRequiredAction { RENEW, UPGRADE, SEE_PLANS }

fun PlanRequiredInfo.action(): PlanRequiredAction = when (reason) {
    "EXPIRED" -> PlanRequiredAction.RENEW
    "UNIT_LIMIT" -> PlanRequiredAction.UPGRADE
    else -> PlanRequiredAction.SEE_PLANS
}

/** TYPE_NOT_COVERED also offers the plan that covers every type (SafeRent Complete). */
val PlanRequiredInfo.offersComplete: Boolean get() = reason == "TYPE_NOT_COVERED" || reason == "PLAN_NEEDED"

/** One sheet for every HTTP 402 PLAN_REQUIRED, from any screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanRequiredSheet(info: PlanRequiredInfo, onPrimary: (PlanRequiredAction) -> Unit, onComplete: () -> Unit, onDismiss: () -> Unit, inAppPurchase: Boolean = false) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AuthColors.Background) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.sdp, vertical = 8.sdp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(
                    when (info.reason) {
                        "UNIT_LIMIT" -> R.string.plan_req_unit_limit
                        "TYPE_NOT_COVERED" -> R.string.plan_req_type
                        "PLAN_NEEDED" -> R.string.plan_req_needed
                        "FREE_USED_UP" -> R.string.plan_req_free_used
                        "EXPIRED" -> R.string.plan_req_expired
                        else -> if (inAppPurchase) R.string.plan_req_feature else R.string.plan_req_type
                    },
                ),
                color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 20.ssp,
            )
            Spacer(Modifier.height(8.sdp))
            val body = when {
                info.message.isNotBlank() -> info.message
                info.reason == "PLAN_NEEDED" -> stringResource(
                    R.string.plan_req_needed_body,
                    info.typeLabel ?: stringResource(R.string.plan_req_this_property),
                    (info.groupLabel ?: stringResource(R.string.plan_req_this_type)).lowercase(),
                )
                else -> stringResource(if (inAppPurchase) R.string.plan_req_default else R.string.plan_req_default_info)
            }
            Text(body, color = AuthColors.Body, fontFamily = Inter, fontSize = 14.ssp)
            Spacer(Modifier.height(20.sdp))
            // No buying in the app: the server message and a plain OK (no plans / buy / website).
            if (!inAppPurchase) {
                AuthPrimaryButton(text = stringResource(android.R.string.ok), enabled = true, loading = false, onClick = onDismiss, fontSize = 16.ssp)
                Spacer(Modifier.height(8.sdp))
                return@Column
            }
            val action = info.action()
            AuthPrimaryButton(
                text = stringResource(
                    when (action) {
                        PlanRequiredAction.RENEW -> R.string.billing_renew
                        PlanRequiredAction.UPGRADE -> R.string.plan_req_upgrade
                        PlanRequiredAction.SEE_PLANS -> R.string.billing_see_plans
                    },
                ),
                enabled = true,
                loading = false,
                onClick = { onPrimary(action) },
                fontSize = 16.ssp,
            )
            if (info.offersComplete) {
                Spacer(Modifier.height(10.sdp))
                com.saferenttechnologies.android.presentation.property.OutlineAction(stringResource(if (inAppPurchase) R.string.plan_req_complete else R.string.plan_req_complete_info), modifier = Modifier.fillMaxWidth(), onClick = onComplete)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.billing_not_now), color = AuthColors.Body, fontFamily = Inter, fontSize = 15.ssp)
            }
            Spacer(Modifier.height(8.sdp))
        }
    }
}
