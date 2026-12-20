package org.aals.family.chore.feature.auth.presentation.qr_scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.qr_error_invalid
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.domain.model.PairingToken
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.SessionRepository
import org.aals.family.chore.core.presentation.UiText

class QrScannerViewModel(
    private val appPreferences: AppPreferencesRepository,
    private val sessionRepository: SessionRepository,
    private val logger: Logger
) : ViewModel() {

    // Starts with one request so the screen asks for the camera on entry (Android returns true at once,
    // without a dialog, when the permission is already granted). A denial resets the count to 0.
    private val _state = MutableStateFlow<QrScannerState>(QrScannerState.NoPermission(permissionRequestCount = 1))
    val state = _state.asStateFlow()

    private val _events = Channel<QrScannerEvent>()
    val events = _events.receiveAsFlow()

    fun onAction(action: QrScannerAction) {
        when (action) {
            is QrScannerAction.OnQrCodeScanned -> {
                if (_state.value is QrScannerState.Scanning) {
                    parseQrContent(action.content)
                }
            }
            QrScannerAction.OnBackClick -> {
                viewModelScope.launch {
                    _events.send(QrScannerEvent.NavigateBack)
                }
            }
            is QrScannerAction.OnPermissionResult -> {
                if (action.granted) {
                    _state.value = QrScannerState.Scanning()
                } else {
                    // Reset the counter so the screen's LaunchedEffect does not ask again on re-entry;
                    // the retry button asks again.
                    _state.value = QrScannerState.NoPermission(permissionRequestCount = 0)
                }
            }
            QrScannerAction.OnRetryPermissionClick -> {
                val currentState = _state.value as? QrScannerState.NoPermission
                // Ignore taps while a request is open: Android refuses a second launch with a denial, which
                // would drop the user's real grant (T44).
                if (currentState != null && currentState.permissionRequestCount == 0) {
                    _state.value = currentState.copy(
                        permissionRequestCount = currentState.permissionRequestCount + 1
                    )
                }
            }
        }
    }

    private fun parseQrContent(content: String) {
        try {
            logger.d { "Parsing QR content" }
            val pairingToken = Json.decodeFromString<PairingToken>(content)
            viewModelScope.launch {
                appPreferences.saveServerUrl(pairingToken.serverIp)
                sessionRepository.saveToken(pairingToken.token)
                pairingToken.familyId?.let { sessionRepository.saveFamilyId(it) }
                pairingToken.userId?.let { sessionRepository.saveUserId(it) }
                _events.send(QrScannerEvent.QrCodeDetected(pairingToken.serverIp, pairingToken.token, pairingToken.role))
            }
        } catch (e: Exception) {
            logger.e(e) { "Failed to parse QR content" }
            _state.value = QrScannerState.Scanning(error = UiText.StringResource(Res.string.qr_error_invalid))
        }
    }
}
