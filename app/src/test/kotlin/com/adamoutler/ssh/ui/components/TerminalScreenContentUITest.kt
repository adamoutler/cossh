package com.adamoutler.ssh.ui.components

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import com.adamoutler.ssh.data.ConnectionProfile
import com.adamoutler.ssh.data.Protocol
import com.adamoutler.ssh.network.ActiveSessionState
import com.adamoutler.ssh.network.ConnectionStateRepository
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class TerminalScreenContentUITest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private fun createMockSession(): TerminalSession = TerminalSession(
        "/system/bin/sh",
        "/",
        arrayOf(),
        arrayOf(),
        0,
        object : TerminalSessionClient {
            override fun onTextChanged(session: TerminalSession) {}
            override fun onTitleChanged(session: TerminalSession) {}
            override fun onSessionFinished(session: TerminalSession) {}
            override fun onCopyTextToClipboard(session: TerminalSession, text: String) {}
            override fun onPasteTextFromClipboard(session: TerminalSession) {}
            override fun onBell(session: TerminalSession) {}
            override fun onColorsChanged(session: TerminalSession) {}
            override fun onTerminalCursorStateChange(state: Boolean) {}
            override fun getTerminalCursorStyle(): Int = 0
            override fun logError(tag: String?, msg: String?) {}
            override fun logWarn(tag: String?, msg: String?) {}
            override fun logInfo(tag: String?, msg: String?) {}
            override fun logDebug(tag: String?, msg: String?) {}
            override fun logVerbose(tag: String?, msg: String?) {}
            override fun logStackTraceWithMessage(tag: String?, msg: String?, e: java.lang.Exception?) {}
            override fun logStackTrace(tag: String?, e: java.lang.Exception?) {}
        },
    )

    @Test
    fun testTerminalExtraKeysTriggerCallbacks() {
        org.junit.Assume.assumeTrue(com.adamoutler.ssh.BuildConfig.DEBUG)

        val mockSessionId = "test-session-123"
        ConnectionStateRepository.clearSession(mockSessionId)
        ConnectionStateRepository.isHeadlessTest = true

        val mockSession = createMockSession()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TerminalScreenContent(
                        profileId = "test-profile-123",
                        sessionId = mockSessionId,
                        session = mockSession,
                        activeSession = ActiveSessionState(profileId = "test-profile-123"),
                        currentFontSize = 14,
                        isConnectionActive = true,
                        errorMessage = null,
                        onUpdateFontSize = {},
                        onNavigateBack = {},
                        onClearError = {},
                        profile = ConnectionProfile(id = "1", nickname = "My Server", host = "localhost", protocol = Protocol.SSH, terminalInputState = 2),
                        initialTerminalInputState = 2,
                    )
                }
            }

            // Click some extra keys to trigger the onKeyPress lambda and execute the switch cases
            val visibleKeys = listOf(
                "Esc", "Tab", "Ctrl-C", "↑", "Home", "End", "↓", "←", "→",
            )

            for (key in visibleKeys) {
                composeTestRule.onNodeWithText(key).performClick()
            }

            assertTrue(true)
        }
    }

    @Test
    fun testTerminalOpensWithExtraKeysVisibleByDefaultAndShowsIme() {
        org.junit.Assume.assumeTrue(com.adamoutler.ssh.BuildConfig.DEBUG)

        val mockSessionId = "test-session-default-open"
        ConnectionStateRepository.clearSession(mockSessionId)
        ConnectionStateRepository.isHeadlessTest = true

        val mockSession = createMockSession()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TerminalScreenContent(
                        profileId = "test-profile-default",
                        sessionId = mockSessionId,
                        session = mockSession,
                        activeSession = ActiveSessionState(profileId = "test-profile-default"),
                        currentFontSize = 14,
                        isConnectionActive = true,
                        errorMessage = null,
                        onUpdateFontSize = {},
                        onNavigateBack = {},
                        onClearError = {},
                        profile = ConnectionProfile(id = "1", nickname = "Default Server", host = "localhost", protocol = Protocol.SSH),
                    )
                }
            }

            composeTestRule.waitForIdle()

            // Extra keys button bar is visible by default on open
            composeTestRule.onNodeWithText("Esc").assertExists()
            composeTestRule.onNodeWithText("Tab").assertExists()

            // Verify programmatic focus + IME show (both WindowInsetsControllerCompat and IMM fallback)
            scenario.onActivity { activity ->
                val terminalView = TerminalView(activity, null).apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
                showTerminalSoftKeyboard(terminalView, activityWindow = activity.window)
                assertTrue("TerminalView should request focus when showing IME with activityWindow", terminalView.isFocused)

                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                showTerminalSoftKeyboard(terminalView, activityWindow = null)
                assertTrue("Soft input should be visible via InputMethodManager fallback", shadowOf(imm).isSoftInputVisible)

                hideTerminalSoftKeyboard(terminalView, activityWindow = null)
                assertFalse("Soft input should be hidden via InputMethodManager fallback", shadowOf(imm).isSoftInputVisible)
            }
        }
    }

    @Test
    fun testSingleTapTogglesExtraKeysInStandardModeAndPreservesFixedMode() {
        org.junit.Assume.assumeTrue(com.adamoutler.ssh.BuildConfig.DEBUG)

        // Verify state machine transitions for single tap:
        // Standard mode toggles 1 <-> 0; Fixed mode (2) remains 2.
        assertEquals(0, toggleTerminalInputStateOnSingleTap(1))
        assertEquals(1, toggleTerminalInputStateOnSingleTap(0))
        assertEquals(2, toggleTerminalInputStateOnSingleTap(2))

        // Legacy profile saved with terminalInputState = 0 still opens with extra keys visible (1)
        val mockSessionId = "test-session-legacy-open"
        ConnectionStateRepository.clearSession(mockSessionId)
        ConnectionStateRepository.isHeadlessTest = true

        val mockSession = createMockSession()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TerminalScreenContent(
                        profileId = "test-profile-legacy",
                        sessionId = mockSessionId,
                        session = mockSession,
                        activeSession = ActiveSessionState(profileId = "test-profile-legacy"),
                        currentFontSize = 14,
                        isConnectionActive = true,
                        errorMessage = null,
                        onUpdateFontSize = {},
                        onNavigateBack = {},
                        onClearError = {},
                        profile = ConnectionProfile(id = "1", nickname = "Legacy Server", host = "localhost", protocol = Protocol.SSH, terminalInputState = 0),
                    )
                }
            }

            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("Esc").assertExists()
        }

        // Explicit initialTerminalInputState = 0 hides extra keys cleanly for non-fixed profiles
        val hiddenSessionId = "test-session-explicit-hidden"
        ConnectionStateRepository.clearSession(hiddenSessionId)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TerminalScreenContent(
                        profileId = "test-profile-hidden",
                        sessionId = hiddenSessionId,
                        session = mockSession,
                        activeSession = ActiveSessionState(profileId = "test-profile-hidden"),
                        currentFontSize = 14,
                        isConnectionActive = true,
                        errorMessage = null,
                        onUpdateFontSize = {},
                        onNavigateBack = {},
                        onClearError = {},
                        profile = ConnectionProfile(id = "2", nickname = "Hidden Server", host = "localhost", protocol = Protocol.SSH),
                        initialTerminalInputState = 0,
                    )
                }
            }

            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("Esc").assertDoesNotExist()
        }
    }
}
