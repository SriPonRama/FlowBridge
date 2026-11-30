package com.flowbridge.companion.ui.screens

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WisprReplyTestStateHolderTest {

    @Test
    fun `initial state is empty and waiting for dictation`() {
        val holder = WisprReplyTestStateHolder()
        val state = holder.uiState

        assertEquals("", state.fieldValue.text)
        assertEquals(0, state.characterCount)
        assertEquals(WisprTestStatus.WAITING_FOR_DICTATION, state.status)
        assertFalse(state.isPreviewVisible)
        assertNull(state.previewText)
        assertFalse(state.emptyPreviewNotice)
    }

    @Test
    fun `text insertion updates state, character count, and preserves cursor selection`() {
        val holder = WisprReplyTestStateHolder()
        val inserted = TextFieldValue(
            text = "On my way home now.",
            selection = TextRange(19),
        )

        holder.onValueChange(inserted)

        val state = holder.uiState
        assertEquals("On my way home now.", state.fieldValue.text)
        assertEquals(TextRange(19), state.fieldValue.selection)
        assertEquals(19, state.characterCount)
        assertEquals(WisprTestStatus.TEXT_RECEIVED, state.status)
        assertFalse(state.isPreviewVisible)
    }

    @Test
    fun `preview displays current text and transitions status to Preview ready`() {
        val holder = WisprReplyTestStateHolder()
        holder.onValueChange(TextFieldValue("Running five minutes late", TextRange(25)))

        holder.preview()

        val state = holder.uiState
        assertTrue(state.isPreviewVisible)
        assertEquals("Running five minutes late", state.previewText)
        assertEquals(WisprTestStatus.PREVIEW_READY, state.status)
        assertFalse(state.emptyPreviewNotice)
    }

    @Test
    fun `preview on empty or blank text keeps preview hidden and shows safe notice`() {
        val holder = WisprReplyTestStateHolder()
        holder.onValueChange(TextFieldValue("   ", TextRange(3)))

        holder.preview()

        val state = holder.uiState
        assertFalse(state.isPreviewVisible)
        assertNull(state.previewText)
        assertTrue(state.emptyPreviewNotice)
        assertEquals(WisprTestStatus.WAITING_FOR_DICTATION, state.status)
    }

    @Test
    fun `clear resets field, hides preview, and returns status to Waiting for dictation`() {
        val holder = WisprReplyTestStateHolder()
        holder.onValueChange(TextFieldValue("Dictated reply", TextRange(14)))
        holder.preview()
        assertTrue(holder.uiState.isPreviewVisible)

        holder.clear()

        val state = holder.uiState
        assertEquals("", state.fieldValue.text)
        assertEquals(0, state.characterCount)
        assertFalse(state.isPreviewVisible)
        assertNull(state.previewText)
        assertFalse(state.emptyPreviewNotice)
        assertEquals(WisprTestStatus.WAITING_FOR_DICTATION, state.status)
    }
}
