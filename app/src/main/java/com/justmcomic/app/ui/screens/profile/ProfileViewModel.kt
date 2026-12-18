package com.justmcomic.app.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.UserSession
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.SettingsRepository
import com.justmcomic.jm.JmUserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ProfileDetailState(
    val profile: JmUserProfile? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

class ProfileViewModel(
    private val authSessionRepository: AuthSessionRepository,
    settingsRepository: SettingsRepository,
    private val clientManager: JmClientManager,
) : ViewModel() {

    val session: StateFlow<UserSession?> = authSessionRepository.session
    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private val _profileDetail = MutableStateFlow(ProfileDetailState())
    val profileDetail: StateFlow<ProfileDetailState> = _profileDetail.asStateFlow()

    init {
        viewModelScope.launch {
            authSessionRepository.session.collect { sess ->
                if (sess != null && !sess.isExpired) {
                    refreshProfile()
                } else {
                    _profileDetail.value = ProfileDetailState()
                }
            }
        }
    }

    fun refreshProfile() {
        val sess = authSessionRepository.current ?: return
        if (sess.isExpired || _profileDetail.value.isLoading) return
        _profileDetail.value = _profileDetail.value.copy(isLoading = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val profile = clientManager.currentClient().getUserProfile(
                    userId = sess.uid,
                    username = sess.username,
                )
                _profileDetail.value = ProfileDetailState(profile = profile, isLoading = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _profileDetail.value = _profileDetail.value.copy(
                    isLoading = false,
                    errorMessage = t.message,
                )
            }
        }
    }

    fun logout() {
        clientManager.logout()
    }
}
