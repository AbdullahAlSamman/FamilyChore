package org.aals.family.chore.feature.auth.presentation.qr_scanner

sealed interface QrScannerEvent {
    /** [invitedUserId] is set when the invite was made for one member, who is then confirmed directly. */
    data class QrCodeDetected(val pairingToken: String, val invitedUserId: String?) : QrScannerEvent
    data object NavigateBack : QrScannerEvent
}
