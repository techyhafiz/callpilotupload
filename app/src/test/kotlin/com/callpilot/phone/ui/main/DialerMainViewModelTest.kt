package com.callpilot.phone.ui.main

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.extensions.config
import com.callpilot.phone.ui.components.RelayTab
import com.callpilot.phone.ui.components.computeAvatarInitials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.fossify.commons.extensions.getSharedPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DialerMainViewModelTest {

    private lateinit var app: Application
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPrefs().edit().clear().commit()
        app.config.defaultDialerPromptDismissed = false
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun savedStateHandleRestoresTabQueryFilterAndDialedNumber() {
        val handle = SavedStateHandle(
            mapOf(
                "selected_tab" to RelayTab.KEYPAD.name,
                "search_query" to "Alice",
                "active_filter" to RecentFilter.MISSED.name,
                "dialed_number" to "+1555",
            )
        )
        val vm = DialerMainViewModel(app, handle)
        val state = vm.uiState.value
        assertEquals(RelayTab.KEYPAD, state.selectedTab)
        assertEquals("Alice", state.searchQuery)
        assertEquals(RecentFilter.MISSED, state.activeFilter)
        assertEquals("+1555", state.dialedNumber)
    }

    @Test
    fun dialpadMutationsFilterCharactersPreservePauseWaitAndCapAt32() {
        val handle = SavedStateHandle()
        val vm = DialerMainViewModel(app, handle)

        vm.setDialedNumber("tel:+1 (555) 123-4567,9;1#*")
        assertEquals("+15551234567,9;1#*", vm.uiState.value.dialedNumber)
        assertEquals("+15551234567,9;1#*", handle.get<String>("dialed_number"))

        vm.setDialedNumber("1".repeat(50))
        assertEquals(24, vm.uiState.value.dialedNumber.length)

        vm.clearDialedNumber()
        assertEquals("", vm.uiState.value.dialedNumber)

        vm.appendDialChar('4')
        vm.appendDialChar('2')
        assertEquals("42", vm.uiState.value.dialedNumber)

        vm.deleteLastDialChar()
        assertEquals("4", vm.uiState.value.dialedNumber)
        vm.deleteLastDialChar()
        vm.deleteLastDialChar()
        assertEquals("", vm.uiState.value.dialedNumber)
    }

    @Test
    fun tabsFiltersAssistantAndScreeningSettingsPersistCleanly() {
        val handle = SavedStateHandle()
        val vm = DialerMainViewModel(app, handle)

        vm.selectTab(RelayTab.ASSISTANT)
        assertEquals(RelayTab.ASSISTANT, vm.uiState.value.selectedTab)

        vm.selectFilter(RecentFilter.AI_HANDLED)
        assertEquals(RecentFilter.AI_HANDLED, vm.uiState.value.activeFilter)
        assertEquals(null, vm.uiState.value.activeFilter.badge)

        vm.updateSearchQuery("9876")
        assertEquals("9876", vm.uiState.value.searchQuery)

        vm.dismissDefaultDialerBanner()
        assertTrue(vm.uiState.value.defaultDialerBannerDismissed)
        assertTrue(app.config.defaultDialerPromptDismissed)

        vm.setAssistantMode(AssistantMode.DRIVING)
        assertEquals(AssistantMode.DRIVING, vm.uiState.value.assistantMode)

        vm.setBlockUnknownNumbers(true)
        vm.setBlockHiddenNumbers(true)
        assertTrue(vm.uiState.value.blockUnknownNumbers)
        assertTrue(vm.uiState.value.blockHiddenNumbers)

        vm.refreshEnvironment(isDefaultDialer = true, hasCallScreeningRole = true)
        val deadline = System.currentTimeMillis() + 2000L
        while (!vm.uiState.value.hasCallScreeningRole && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L)
        }
        assertFalse(vm.uiState.value.defaultDialerBannerDismissed)
        assertTrue(vm.uiState.value.hasCallScreeningRole)
    }

    @Test
    fun computeAvatarInitialsHandlesSingleMultiSurrogateAndBlankStrings() {
        assertEquals("AL", computeAvatarInitials("Ada Lovelace", 2))
        assertEquals("A", computeAvatarInitials("  alice ", 2))
        assertEquals("A", computeAvatarInitials("Ada Lovelace", 1))
        assertEquals("#", computeAvatarInitials("   ", 2))
        assertEquals("#", computeAvatarInitials("📞🎉", 2))
        assertEquals("JD", computeAvatarInitials("  \uD83D\uDE00 John   Doe ", 2))
    }
}
