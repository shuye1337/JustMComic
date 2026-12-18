package com.justmcomic.app.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.ui.components.JmErrorMapper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

class LoginViewModel(
    private val clientManager: JmClientManager,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    private val _loginSuccess = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val loginSuccess: SharedFlow<Unit> = _loginSuccess.asSharedFlow()

    val isApiMode: Boolean get() = clientManager.isApiMode

    fun onUsernameChange(value: String) {
        _state.value = _state.value.copy(username = value, errorMessage = null)
    }

    fun onPasswordChange(value: String) {
        _state.value = _state.value.copy(password = value, errorMessage = null)
    }

    fun submitLogin() {
        val cur = _state.value
        val u = cur.username.trim()
        val p = cur.password
        if (u.isEmpty() || p.isEmpty() || cur.isLoading) return

        _state.value = cur.copy(isLoading = true, errorMessage = null)
        viewModelScope.launch {
            try {
                clientManager.login(u, p)
                _state.value = _state.value.copy(isLoading = false)
                _loginSuccess.tryEmit(Unit)
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = JmErrorMapper.map(t).message,
                )
            }
        }
    }
}
