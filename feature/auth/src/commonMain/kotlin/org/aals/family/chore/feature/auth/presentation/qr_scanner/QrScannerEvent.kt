package org.aals.family.chore.feature.auth.presentation.qr_scanner

import org.aals.family.chore.core.domain.model.UserRole

sealed interface QrScannerEvent {
    data class QrCodeDetected(val serverUrl: String, val pairingToken: String, val role: UserRole?) : QrScannerEvent
    data object NavigateBack : QrScannerEvent
}
