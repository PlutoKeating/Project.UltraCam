package com.ultracam.app.ui.components

import com.ultracam.app.core.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionPresentationTest {

    @Test
    fun explainPresentsOneLocalProcessingRationaleAndOneRequestAction() {
        val presentation = permissionPresentation(PermissionUiState.EXPLAIN)

        assertNotNull(presentation)
        assertEquals(R.string.permission_title, presentation?.titleRes)
        assertEquals(R.string.permission_body, presentation?.bodyRes)
        assertEquals(R.string.permission_action, presentation?.primaryAction?.labelRes)
        assertEquals(PermissionAction.REQUEST_CAMERA, presentation?.primaryAction?.action)
        assertTrue(presentation?.primaryAction?.enabled == true)
    }

    @Test
    fun requestingKeepsTheSingleRequestActionDisabled() {
        val presentation = permissionPresentation(PermissionUiState.REQUESTING)

        assertEquals(PermissionAction.REQUEST_CAMERA, presentation?.primaryAction?.action)
        assertFalse(presentation?.primaryAction?.enabled ?: true)
    }

    @Test
    fun deniedPresentsRetryThroughTheRequestAction() {
        val presentation = permissionPresentation(PermissionUiState.DENIED)

        assertEquals(R.string.permission_denied_body, presentation?.bodyRes)
        assertEquals(R.string.action_retry, presentation?.primaryAction?.labelRes)
        assertEquals(PermissionAction.REQUEST_CAMERA, presentation?.primaryAction?.action)
        assertTrue(presentation?.primaryAction?.enabled == true)
    }

    @Test
    fun permanentlyDeniedPresentsOnlyTheSettingsAction() {
        val presentation = permissionPresentation(PermissionUiState.PERMANENTLY_DENIED)

        assertEquals(R.string.permission_settings_hint, presentation?.bodyRes)
        assertEquals(R.string.permission_open_settings, presentation?.primaryAction?.labelRes)
        assertEquals(PermissionAction.OPEN_SETTINGS, presentation?.primaryAction?.action)
        assertTrue(presentation?.primaryAction?.enabled == true)
    }

    @Test
    fun everyVisibleGateStateHasExactlyOnePrimaryAction() {
        val visibleStates = PermissionUiState.entries - PermissionUiState.GRANTED

        visibleStates.forEach { state ->
            assertNotNull("$state must expose one primary action", permissionPresentation(state)?.primaryAction)
        }
        assertNull(permissionPresentation(PermissionUiState.GRANTED))
    }
}
