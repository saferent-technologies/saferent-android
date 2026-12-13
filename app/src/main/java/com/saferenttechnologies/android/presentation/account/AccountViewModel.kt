package com.saferenttechnologies.android.presentation.account

import androidx.lifecycle.viewModelScope
import com.saferenttechnologies.android.core.mvi.MviViewModel
import com.saferenttechnologies.android.core.mvi.UiEffect
import com.saferenttechnologies.android.core.mvi.UiIntent
import com.saferenttechnologies.android.core.mvi.UiState
import com.saferenttechnologies.android.core.session.SessionEvent
import com.saferenttechnologies.android.core.session.SessionEvents
import com.saferenttechnologies.android.domain.model.LegalSettings
import com.saferenttechnologies.android.domain.model.SupportSettings
import com.saferenttechnologies.android.domain.repository.ConfigRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountState(
    val isOpen: Boolean = false,
    val support: SupportSettings = SupportSettings(),
    val legal: LegalSettings = LegalSettings(),
    val confirmSignOut: Boolean = false,
    /** Delete account: confirm dialog, call running, server message when refused (e.g. active lease). */
    val confirmDelete: Boolean = false,
    val deleting: Boolean = false,
    /** Typed confirmation: Delete works only once this is "DELETE". */
    val deleteInput: String = "",
    val deleteError: String? = null,
    /** Deleted on the server → the screen signs out. */
    val deleted: Boolean = false,
) : UiState

sealed interface AccountIntent : UiIntent {
    data object Open : AccountIntent
    data object Close : AccountIntent
    data class AskSignOut(val show: Boolean) : AccountIntent
    data class AskDelete(val show: Boolean) : AccountIntent
    data class DeleteText(val text: String) : AccountIntent
    data object ConfirmDelete : AccountIntent
    data object DismissDeleteError : AccountIntent
}

sealed interface AccountEffect : UiEffect

/** Profile tab: who I am, role switch, shortcuts, help, legal, sign out. Support / legal come from app config. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val config: ConfigRepository,
    private val account: com.saferenttechnologies.android.domain.repository.AccountRepository,
    sessionEvents: SessionEvents,
) : MviViewModel<AccountState, AccountIntent, AccountEffect>(AccountState()) {

    init {
        viewModelScope.launch { sessionEvents.events.collect { if (it == SessionEvent.SignedOut) setState { AccountState() } } }
    }

    override suspend fun handleIntent(intent: AccountIntent) {
        when (intent) {
            AccountIntent.Open -> {
                setState { copy(isOpen = true, confirmSignOut = false) }
                runCatching { config.getConfig() }.getOrNull()?.let { c -> setState { copy(support = c.support, legal = c.legal) } }
            }
            AccountIntent.Close -> setState { copy(isOpen = false, confirmSignOut = false) }
            is AccountIntent.AskSignOut -> setState { copy(confirmSignOut = intent.show) }
            is AccountIntent.AskDelete -> when {
                currentState.deleting -> Unit
                !intent.show -> setState { copy(confirmDelete = false, deleteInput = "") }
                else -> {
                    // Ask the server first: an active lease / pending payment blocks deletion (its message is shown).
                    setState { copy(deleting = true, deleteError = null) }
                    when (val r = account.deletionBlocker()) {
                        is com.saferenttechnologies.android.domain.model.AppResult.Success ->
                            setState { if (r.data != null) copy(deleting = false, deleteError = r.data) else copy(deleting = false, confirmDelete = true, deleteInput = "") }
                        is com.saferenttechnologies.android.domain.model.AppResult.Failure -> setState { copy(deleting = false, deleteError = r.error.message) }
                    }
                }
            }
            is AccountIntent.DeleteText -> setState { copy(deleteInput = intent.text.take(10)) }
            AccountIntent.DismissDeleteError -> setState { copy(deleteError = null) }
            AccountIntent.ConfirmDelete -> if (!currentState.deleting && currentState.deleteInput.trim() == "DELETE") {
                setState { copy(confirmDelete = false, deleting = true, deleteError = null) }
                when (val r = account.deleteAccount()) {
                    is com.saferenttechnologies.android.domain.model.AppResult.Success -> setState { copy(deleting = false, deleted = true) }
                    is com.saferenttechnologies.android.domain.model.AppResult.Failure -> setState { copy(deleting = false, deleteError = r.error.message) }
                }
            }
        }
    }
}
