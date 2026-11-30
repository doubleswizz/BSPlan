package com.bsplan.app.ui.permissions

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Permission buttons always do something: Android's prompt first, Settings only once
 * Android answers without showing it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PermissionAskTest {

    @Test
    fun promptFirstSettingsOnlyAfterAnInstantDenial() {
        assertEquals(AskState.GRANTED, PermissionAsks.stateFor(granted = true, instantDenialSeen = true))
        assertEquals(AskState.CAN_ASK, PermissionAsks.stateFor(granted = false, instantDenialSeen = false))
        assertEquals(AskState.OPEN_SETTINGS, PermissionAsks.stateFor(granted = false, instantDenialSeen = true))
    }

    @Test
    fun aDismissedOrRefusedPromptIsNotDeniedForGood() {
        // Instant: no prompt was on screen
        assertTrue(PermissionAsks.isInstantDenial(granted = false, answerAfterMs = 40))
        // The user saw the prompt and refused or dismissed it: ask again next time
        assertFalse(PermissionAsks.isInstantDenial(granted = false, answerAfterMs = 2_500))
        assertFalse(PermissionAsks.isInstantDenial(granted = true, answerAfterMs = 40))
    }
}
