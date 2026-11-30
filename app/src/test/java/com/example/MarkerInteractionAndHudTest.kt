package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.FamilyMember
import com.example.ui.MARKER_HOLD_MENU_DELAY_MS
import com.example.ui.map.MemberFollowTrailHud
import com.example.ui.navigation.SubFamilyBubble
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarkerInteractionAndHudTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `marker hold delay is configured within 2 to 3 second window`() {
        assertTrue(
            "Expected MARKER_HOLD_MENU_DELAY_MS to be between 2000ms and 3000ms, got $MARKER_HOLD_MENU_DELAY_MS",
            MARKER_HOLD_MENU_DELAY_MS in 2000L..3000L
        )
        assertEquals(2200L, MARKER_HOLD_MENU_DELAY_MS)
    }

    @Test
    fun `follow hud renders quick actions pill and invokes callback when tapped`() {
        var actionsClicked = false
        val member = FamilyMember(
            id = "wife",
            name = "Annette",
            avatarColorHex = "#EC407A",
            x = -0.12,
            y = 51.5,
            statusText = "At Home"
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                MemberFollowTrailHud(
                    selectedMember = member,
                    isLocationPaused = false,
                    isFollowingSelectedMember = true,
                    onFollowMember = {},
                    onDismissMemberSelection = {},
                    isRouteTrailEnabled = false,
                    onToggleRouteTrail = {},
                    onOpenMemberActions = { actionsClicked = true },
                    routeTimeFilter = "today",
                    onSelectRouteTimeFilter = {}
                )
            }
        }

        composeTestRule.onNodeWithText("🎯 Following Annette", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("member_actions_button").assertIsDisplayed().performClick()
        assertTrue("Expected tapping member_actions_button to invoke onOpenMemberActions", actionsClicked)
    }

    @Test
    fun `follow hud hides quick actions pill when no member is selected`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                MemberFollowTrailHud(
                    selectedMember = null,
                    isLocationPaused = false,
                    isFollowingSelectedMember = false,
                    onFollowMember = {},
                    onDismissMemberSelection = {},
                    isRouteTrailEnabled = false,
                    onToggleRouteTrail = {},
                    onOpenMemberActions = {},
                    routeTimeFilter = "today",
                    onSelectRouteTimeFilter = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("member_actions_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("member_google_maps_button").assertDoesNotExist()
    }

    @Test
    fun `follow hud renders google maps pill and invokes callback when tapped`() {
        var mapsClicked = false
        val member = FamilyMember(
            id = "wife",
            name = "Annette",
            avatarColorHex = "#EC407A",
            x = -0.12,
            y = 51.5,
            statusText = "At Home"
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                MemberFollowTrailHud(
                    selectedMember = member,
                    isLocationPaused = false,
                    isFollowingSelectedMember = true,
                    onFollowMember = {},
                    onDismissMemberSelection = {},
                    isRouteTrailEnabled = false,
                    onToggleRouteTrail = {},
                    onOpenGoogleMaps = { mapsClicked = true },
                    onOpenMemberActions = {},
                    routeTimeFilter = "today",
                    onSelectRouteTimeFilter = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("member_google_maps_button").assertIsDisplayed().performClick()
        assertTrue("Expected tapping member_google_maps_button to invoke onOpenGoogleMaps", mapsClicked)
    }

    @Test
    fun `sub family bubble focuses tracker first on primary tap and opens google maps only on map icon tap`() {
        var focusedInTracker = false
        var openedGoogleMaps = false
        val member = FamilyMember(
            id = "wife",
            name = "Annette",
            avatarColorHex = "#EC407A",
            x = -0.12,
            y = 51.5,
            statusText = "At Home"
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                SubFamilyBubble(
                    member = member,
                    labelText = "Annette (Wife)",
                    isSelected = false,
                    onOpenGoogleMaps = { openedGoogleMaps = true },
                    onClick = { focusedInTracker = true }
                )
            }
        }

        composeTestRule.onNodeWithText("Annette (Wife)").assertIsDisplayed().performClick()
        assertTrue("Expected tapping member row to focus Kin-Tracker first", focusedInTracker)
        assertFalse("Expected tapping member row NOT to open Google Maps immediately", openedGoogleMaps)

        composeTestRule.onNodeWithTag("sub_family_google_maps_wife").assertIsDisplayed().performClick()
        assertTrue("Expected tapping Google Maps badge to invoke onOpenGoogleMaps", openedGoogleMaps)
    }
}
