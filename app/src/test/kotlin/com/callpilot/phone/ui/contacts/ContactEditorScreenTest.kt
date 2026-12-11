package com.callpilot.phone.ui.contacts

import android.provider.ContactsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.callpilot.phone.helpers.AccountUtils
import com.callpilot.phone.helpers.ContactCategoryHelper
import com.callpilot.phone.ui.theme.RelayTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class ContactEditorScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `new contact shows upfront fields with categories and collapsed more fields`() {
        val state = ContactEditorState(
            isNewContact = true,
            availableAccounts = listOf(
                AccountUtils.ContactAccount("", "", "Device storage (Local)"),
                AccountUtils.ContactAccount("alex@gmail.com", AccountUtils.GOOGLE_ACCOUNT_TYPE, "Google (alex@gmail.com)"),
            ),
            selectedAccountIndex = 1,
        )

        composeRule.setContent {
            RelayTheme {
                ContactEditorScreen(
                    state = state,
                    onStateChange = {},
                    onClose = {},
                    onSave = {},
                    onPickGoogleAccount = {},
                    onPickCallerBg = {},
                )
            }
        }

        composeRule.onNodeWithText("New Contact").assertIsDisplayed()
        composeRule.onNodeWithText("Google (alex@gmail.com)").assertIsDisplayed()
        composeRule.onNodeWithText("First name").assertIsDisplayed()
        composeRule.onNodeWithText("Last name").assertIsDisplayed()
        composeRule.onNodeWithText("Add number").assertIsDisplayed()
        composeRule.onNodeWithText("Family").assertIsDisplayed()
        composeRule.onNodeWithText("Relatives").assertIsDisplayed()
        composeRule.onNodeWithText("College").assertIsDisplayed()
        composeRule.onNodeWithText("More fields").assertIsDisplayed()

        // Secondary fields must be hidden until expanded
        composeRule.onNodeWithText("Email").assertDoesNotExist()
        composeRule.onNodeWithText("Company").assertDoesNotExist()
        composeRule.onNodeWithText("Notes").assertDoesNotExist()
        composeRule.onNodeWithText("Call wallpaper").assertDoesNotExist()
    }

    @Test
    fun `expanding more fields reveals email company notes and call wallpaper`() {
        var state by mutableStateOf(ContactEditorState(isNewContact = true))

        composeRule.setContent {
            RelayTheme {
                ContactEditorScreen(
                    state = state,
                    onStateChange = { state = it },
                    onClose = {},
                    onSave = {},
                    onPickGoogleAccount = {},
                    onPickCallerBg = {},
                )
            }
        }

        composeRule.onNodeWithText("More fields").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(500)

        composeRule.onNodeWithText("Email").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Company").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Notes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Call wallpaper").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `empty save displays validation error without invoking callback`() {
        var state by mutableStateOf(ContactEditorState(isNewContact = true))
        var submitted: ContactEditorSubmitData? = null

        composeRule.setContent {
            RelayTheme {
                ContactEditorScreen(
                    state = state,
                    onStateChange = { state = it },
                    onClose = {},
                    onSave = { submitted = it },
                    onPickGoogleAccount = {},
                    onPickCallerBg = {},
                )
            }
        }

        composeRule.onNodeWithText("Save").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertNull(submitted)
        composeRule.onNodeWithText("Enter a name or phone number").assertIsDisplayed()
    }

    @Test
    fun `category chips custom creation and full submit preserve exact data`() {
        var state by mutableStateOf(
            ContactEditorState(
                isNewContact = true,
                availableAccounts = listOf(
                    AccountUtils.ContactAccount("alex@gmail.com", AccountUtils.GOOGLE_ACCOUNT_TYPE, "Google (alex@gmail.com)"),
                ),
                selectedAccountIndex = 0,
            )
        )
        var addedCustom: String? = null
        var submitted: ContactEditorSubmitData? = null

        composeRule.setContent {
            RelayTheme {
                ContactEditorScreen(
                    state = state,
                    onStateChange = { state = it },
                    onClose = {},
                    onSave = { submitted = it },
                    onPickGoogleAccount = {},
                    onPickCallerBg = {},
                    onAddCustomCategory = { addedCustom = it },
                )
            }
        }

        composeRule.onNodeWithText("Enter first name").performTextInput("Aarav")
        composeRule.onNodeWithText("Enter last name").performTextInput("Sharma")
        composeRule.onNodeWithTag("phone_input_1").performTextInput("+919876543210")

        composeRule.onNodeWithText("College").performScrollTo().performClick()
        composeRule.onNodeWithText("Custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_category_input").performScrollTo().performTextInput("Gym")
        composeRule.onNodeWithText("Add").performScrollTo().performClick()

        composeRule.onNodeWithText("More fields").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithText("Company or organization").performScrollTo().performTextInput("Phonexa Labs")

        composeRule.onNodeWithText("Save").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals("Gym", addedCustom)
        val result = requireNotNull(submitted)
        assertEquals("Aarav", result.firstName)
        assertEquals("Sharma", result.lastName)
        assertEquals(listOf("+919876543210"), result.phones.map { it.number })
        assertEquals(ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, result.phones.first().type)
        assertEquals(listOf("College", "Gym"), result.selectedCategories)
        assertEquals("Phonexa Labs", result.company)
    }

    @Test
    fun `category helper filters internal groups and deduplicates options`() {
        assertTrue(ContactCategoryHelper.isSystemInternalGroup("My Contacts", "Contacts", 1, 0))
        assertTrue(ContactCategoryHelper.isSystemInternalGroup("Starred in Android", null, 0, 1))
        assertFalse(ContactCategoryHelper.isSystemInternalGroup("College", null, 0, 0))

        val merged = ContactCategoryHelper.mergeCategoryOptions(
            existingAccountGroupTitles = listOf("family", "Gym", "Android Dev"),
            customSavedCategories = setOf("Gym", "Hostel"),
            selectedCategories = listOf("College"),
        )
        assertEquals(
            listOf("Family", "Relatives", "College", "Faculties", "Friends", "Work", "Android Dev", "Gym", "Hostel"),
            merged,
        )
    }

    @Test
    fun `contact editor photo actions support pick and remove with unsaved change tracking`() {
        var state by mutableStateOf(
            ContactEditorState(
                isNewContact = false,
                firstName = "Meera",
                photoUri = "content://contacts/photo/77",
            ),
        )
        var pickCount = 0

        composeRule.setContent {
            RelayTheme {
                ContactEditorScreen(
                    state = state,
                    onStateChange = { state = it },
                    onClose = {},
                    onSave = {},
                    onPickGoogleAccount = {},
                    onPickCallerBg = {},
                    onPickPhoto = { pickCount++ },
                    onRemovePhoto = { state = state.copy(photoUri = null, isPhotoRemoved = true) },
                )
            }
        }

        composeRule.onNodeWithText("Change photo").assertIsDisplayed()
        composeRule.onNodeWithText("Remove photo").performClick()
        composeRule.waitForIdle()

        assertTrue(state.isPhotoRemoved)
        assertNull(state.photoUri)
        assertTrue(state.hasUnsavedChanges)

        composeRule.onNodeWithText("Add photo").performClick()
        composeRule.waitForIdle()
        assertEquals(1, pickCount)
    }

    @Test
    fun `typing custom category and tapping Save auto-commits without tapping Add`() {
        var state by mutableStateOf(ContactEditorState(isNewContact = true))
        var addedCustom: String? = null
        var submitted: ContactEditorSubmitData? = null

        composeRule.setContent {
            RelayTheme {
                ContactEditorScreen(
                    state = state,
                    onStateChange = { state = it },
                    onClose = {},
                    onSave = { submitted = it },
                    onPickGoogleAccount = {},
                    onPickCallerBg = {},
                    onAddCustomCategory = { addedCustom = it },
                )
            }
        }

        composeRule.onNodeWithText("Enter first name").performTextInput("Meera")
        composeRule.onNodeWithText("Custom").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_category_input").performScrollTo().performTextInput("Hostel")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()

        assertEquals("Hostel", addedCustom)
        assertEquals(listOf("Hostel"), submitted?.selectedCategories)
    }
}
