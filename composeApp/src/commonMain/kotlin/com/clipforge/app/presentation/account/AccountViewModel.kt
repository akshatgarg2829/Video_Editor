package com.clipforge.app.presentation.account

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.repository.AccountRepository
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

data class AccountUiState(
    val name: String = "",
    val email: String = "",
    val nameError: String? = null,
    val isSavingName: Boolean = false,
    val currentPassword: String = "",
    val newPassword: String = "",
    val passwordError: String? = null,
    val isChangingPassword: Boolean = false,
    val confirmDelete: Boolean = false,
    val deletePassword: String = "",
    val deleteError: String? = null,
    val isDeleting: Boolean = false,
) {
    val canChangePassword: Boolean get() = currentPassword.isNotEmpty() && newPassword.isNotEmpty() && !isChangingPassword
}

sealed interface AccountEvent {
    data class NameChanged(val value: String) : AccountEvent
    data object SaveName : AccountEvent
    data class CurrentPasswordChanged(val value: String) : AccountEvent
    data class NewPasswordChanged(val value: String) : AccountEvent
    data object ChangePassword : AccountEvent
    data object DeleteClicked : AccountEvent
    data class DeletePasswordChanged(val value: String) : AccountEvent
    data object DeleteConfirmed : AccountEvent
    data object DeleteDismissed : AccountEvent
}

sealed interface AccountEffect {
    data class ShowMessage(val message: String) : AccountEffect
    /** The account is gone: back to the welcome screen. */
    data object AccountDeleted : AccountEffect
}

/** Change your name or password, or delete the account. */
class AccountViewModel(
    private val auth: AuthRepository,
    private val account: AccountRepository,
) : MviViewModel<AccountUiState, AccountEvent, AccountEffect>(
    AccountUiState(name = auth.currentUser.value?.name.orEmpty(), email = auth.currentUser.value?.email.orEmpty()),
) {
    override fun onEvent(event: AccountEvent) {
        when (event) {
            is AccountEvent.NameChanged -> setState { copy(name = event.value, nameError = null) }
            AccountEvent.SaveName -> saveName()
            is AccountEvent.CurrentPasswordChanged -> setState { copy(currentPassword = event.value, passwordError = null) }
            is AccountEvent.NewPasswordChanged -> setState { copy(newPassword = event.value, passwordError = null) }
            AccountEvent.ChangePassword -> changePassword()
            AccountEvent.DeleteClicked -> setState { copy(confirmDelete = true, deletePassword = "", deleteError = null) }
            is AccountEvent.DeletePasswordChanged -> setState { copy(deletePassword = event.value, deleteError = null) }
            AccountEvent.DeleteDismissed -> setState { copy(confirmDelete = false) }
            AccountEvent.DeleteConfirmed -> delete()
        }
    }

    private fun saveName() {
        val name = currentState.name.trim()
        if (name.isEmpty()) return setState { copy(nameError = Strings.Account.ERROR_NAME_BLANK) }
        if (currentState.isSavingName) return
        setState { copy(isSavingName = true) }
        viewModelScope.launch {
            account.updateName(name).fold(
                onSuccess = { user ->
                    setState { copy(isSavingName = false, name = user.name) }
                    sendEffect(AccountEffect.ShowMessage(Strings.Account.SAVED))
                },
                onFailure = { setState { copy(isSavingName = false, nameError = it.message ?: Strings.Errors.REQUEST_FAILED) } },
            )
        }
    }

    private fun changePassword() {
        val s = currentState
        if (!s.canChangePassword) return
        if (s.newPassword.length < MIN_PASSWORD) return setState { copy(passwordError = Strings.Login.errorPasswordTooShort(MIN_PASSWORD)) }
        setState { copy(isChangingPassword = true) }
        viewModelScope.launch {
            account.changePassword(s.currentPassword, s.newPassword).fold(
                onSuccess = {
                    setState { copy(isChangingPassword = false, currentPassword = "", newPassword = "") }
                    sendEffect(AccountEffect.ShowMessage(Strings.Account.PASSWORD_CHANGED))
                },
                onFailure = { setState { copy(isChangingPassword = false, passwordError = it.message ?: Strings.Errors.REQUEST_FAILED) } },
            )
        }
    }

    private fun delete() {
        val password = currentState.deletePassword
        if (password.isEmpty() || currentState.isDeleting) return
        setState { copy(isDeleting = true) }
        viewModelScope.launch {
            account.deleteAccount(password).fold(
                onSuccess = {
                    setState { copy(isDeleting = false, confirmDelete = false) }
                    sendEffect(AccountEffect.AccountDeleted)
                },
                onFailure = { setState { copy(isDeleting = false, deleteError = it.message ?: Strings.Errors.REQUEST_FAILED) } },
            )
        }
    }

    companion object {
        const val MIN_PASSWORD = 8
    }
}
