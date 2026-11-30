package com.flowbridge.companion.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel

enum class WisprTestStatus(val label: String) {
    WAITING_FOR_DICTATION("Waiting for dictation"),
    TEXT_RECEIVED("Text received"),
    PREVIEW_READY("Preview ready"),
}

/**
 * Controlled UI state for [WisprReplyTestScreen].
 */
data class WisprReplyTestUiState(
    val fieldValue: TextFieldValue = TextFieldValue(""),
    val previewText: String? = null,
    val isPreviewVisible: Boolean = false,
    val emptyPreviewNotice: Boolean = false,
    val status: WisprTestStatus = WisprTestStatus.WAITING_FOR_DICTATION,
) {
    val characterCount: Int
        get() = fieldValue.text.length
}

/**
 * Pure state transitions for the Wispr reply editor experiment.
 * Preserves [TextFieldValue] text, selection, and composition exactly as provided by Compose
 * so Accessibility / IME text insertion is never overwritten.
 */
class WisprReplyTestStateHolder {

    var uiState by mutableStateOf(WisprReplyTestUiState())
        private set

    fun onValueChange(newValue: TextFieldValue) {
        val hasText = newValue.text.isNotBlank()
        val textChanged = newValue.text != uiState.fieldValue.text

        val nextStatus = when {
            !hasText -> WisprTestStatus.WAITING_FOR_DICTATION
            textChanged -> WisprTestStatus.TEXT_RECEIVED
            else -> uiState.status
        }

        uiState = uiState.copy(
            fieldValue = newValue,
            isPreviewVisible = if (textChanged) false else uiState.isPreviewVisible,
            previewText = if (textChanged) null else uiState.previewText,
            emptyPreviewNotice = false,
            status = nextStatus,
        )
    }

    fun clear() {
        uiState = WisprReplyTestUiState(
            fieldValue = TextFieldValue(""),
            previewText = null,
            isPreviewVisible = false,
            emptyPreviewNotice = false,
            status = WisprTestStatus.WAITING_FOR_DICTATION,
        )
    }

    fun preview() {
        val currentText = uiState.fieldValue.text
        if (currentText.isBlank()) {
            uiState = uiState.copy(
                previewText = null,
                isPreviewVisible = false,
                emptyPreviewNotice = true,
                status = WisprTestStatus.WAITING_FOR_DICTATION,
            )
            return
        }

        uiState = uiState.copy(
            previewText = currentText,
            isPreviewVisible = true,
            emptyPreviewNotice = false,
            status = WisprTestStatus.PREVIEW_READY,
        )
    }
}

class WisprReplyTestViewModel : ViewModel() {
    val stateHolder = WisprReplyTestStateHolder()
}
