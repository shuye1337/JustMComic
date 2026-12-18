package com.justmcomic.app.ui.screens.profile

import androidx.lifecycle.ViewModel
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.UserSession
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.SettingsRepository
import kotlinx.coroutines.flow.StateFlow

class ProfileViewModel(
    authSessionRepository: AuthSessionRepository,
    settingsRepository: SettingsRepository,
    private val clientManager: JmClientManager,
) : ViewModel() {

    val session: StateFlow<UserSession?> = authSessionRepository.session
    val settings: StateFlow<AppSettings> = settingsRepository.settings

    fun logout() {
        clientManager.logout()
    }
}
