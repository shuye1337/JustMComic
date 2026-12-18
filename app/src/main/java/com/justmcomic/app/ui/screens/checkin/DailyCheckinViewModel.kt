package com.justmcomic.app.ui.screens.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmCheckinStatus
import com.justmcomic.jm.JmDailyInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DailyCheckinUiState(
    val info: JmDailyInfo? = null,
    val isLoading: Boolean = true,
    val isCheckingIn: Boolean = false,
    val error: UiErrorInfo? = null,
    val checkinBanner: String? = null,
    val isAlreadyCheckedIn: Boolean = false,
)

class DailyCheckinViewModel(
    private val clientManager: JmClientManager,
    private val authSessionRepository: AuthSessionRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(DailyCheckinUiState())
    val state: StateFlow<DailyCheckinUiState> = _state.asStateFlow()

    val isLoggedIn: Boolean
        get() = authSessionRepository.current?.let { !it.isExpired } == true

    init {
        loadDailyInfo()
    }

    fun loadDailyInfo() {
        val session = authSessionRepository.current
        if (session == null || session.isExpired) {
            _state.value = DailyCheckinUiState(
                isLoading = false,
                error = UiErrorInfo(
                    title = "需要登录",
                    message = "每日签到需先登录账号以关联你的 UID。",
                    isAuthExpired = true,
                ),
            )
            return
        }

        _state.value = _state.value.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                val info = clientManager.currentClient().getDaily(userId = session.uid)
                _state.value = _state.value.copy(
                    info = info,
                    isLoading = false,
                    error = null,
                    isAlreadyCheckedIn = info.isFinishedToday || _state.value.isAlreadyCheckedIn,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = JmErrorMapper.map(t),
                )
            }
        }
    }

    fun performCheckin() {
        val session = authSessionRepository.current ?: return
        val info = _state.value.info
        if (_state.value.isCheckingIn) return

        _state.value = _state.value.copy(isCheckingIn = true)
        viewModelScope.launch {
            try {
                val res = clientManager.currentClient().dailyCheckin(
                    dailyId = info?.dailyId,
                    userId = session.uid,
                    oldStep = info?.oldStep ?: 1,
                )
                _state.value = _state.value.copy(
                    isCheckingIn = false,
                    checkinBanner = res.message.ifBlank {
                        if (res.status == JmCheckinStatus.SUCCESS) "签到成功！" else "今日已签到"
                    },
                    isAlreadyCheckedIn = true,
                )
                loadDailyInfo()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(
                    isCheckingIn = false,
                    checkinBanner = JmErrorMapper.map(t).message,
                )
            }
        }
    }
}
