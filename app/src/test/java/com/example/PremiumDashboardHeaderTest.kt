package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.UserProfile
import com.example.ui.components.DashboardHeaderFormatter
import com.example.ui.components.DashboardQuickMenuContent
import com.example.ui.components.PremiumDashboardHeroHeader
import com.example.ui.theme.FinMoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PremiumDashboardHeaderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun formatCurrency_handlesPositiveZeroNegativeAndNonFiniteSafely() {
        assertEquals("₹8,452.75", DashboardHeaderFormatter.formatCurrency(8452.75, "₹"))
        assertEquals("-₹1,250.50", DashboardHeaderFormatter.formatCurrency(-1250.50, "₹"))
        assertEquals("₹0.00", DashboardHeaderFormatter.formatCurrency(0.0, "₹"))
        assertEquals("₹0.00", DashboardHeaderFormatter.formatCurrency(Double.NaN, "₹"))
        assertEquals("₹0.00", DashboardHeaderFormatter.formatCurrency(Double.POSITIVE_INFINITY, "₹"))
    }

    @Test
    fun computeTrend_handlesSavingsOverspendZeroAndInvalidNumbers() {
        val positive = DashboardHeaderFormatter.computeTrend(10000.0, 4000.0, 6000.0)
        assertTrue(positive.isPositive)
        assertEquals("60.0% saved of income", positive.label)

        val negative = DashboardHeaderFormatter.computeTrend(10000.0, 12500.0, -2500.0)
        assertFalse(negative.isPositive)
        assertEquals("25.0% over monthly income", negative.label)

        val empty = DashboardHeaderFormatter.computeTrend(0.0, 0.0, 0.0)
        assertTrue(empty.isPositive)
        assertEquals("Ready to track this month", empty.label)

        val expenseOnly = DashboardHeaderFormatter.computeTrend(0.0, 500.0, -500.0)
        assertFalse(expenseOnly.isPositive)
        assertEquals("Add income to track savings rate", expenseOnly.label)

        val nanSafe = DashboardHeaderFormatter.computeTrend(Double.NaN, Double.POSITIVE_INFINITY, Double.NaN)
        assertFalse(nanSafe.label.contains("NaN"))
        assertFalse(nanSafe.label.contains("Infinity"))
    }

    @Test
    fun ui_heroHeaderRendersReferenceElementsTogglesPrivacyAndRoutesActions() {
        var privacyVisible by mutableStateOf(true)
        var activeTab by mutableStateOf("DEBITS")
        var menuClicks = 0
        var periodClicks = 0
        var notificationClicks = 0

        composeTestRule.setContent {
            FinMoneyTheme {
                PremiumDashboardHeroHeader(
                    periodLabel = "Oct 2026",
                    currencySymbol = "₹",
                    currentBalance = 8452.75,
                    totalIncome = 12850.00,
                    totalExpenses = 4397.25,
                    isPrivacyVisible = privacyVisible,
                    activeLedgerTab = activeTab,
                    unreadAlertsCount = 2,
                    needsAutoTrackPermission = false,
                    onOpenMenu = { menuClicks++ },
                    onOpenPeriodPicker = { periodClicks++ },
                    onOpenNotifications = { notificationClicks++ },
                    onTogglePrivacy = { privacyVisible = !privacyVisible },
                    onSelectIncomeCard = { activeTab = "CREDITS" },
                    onSelectExpensesCard = { activeTab = "DEBITS" }
                )
            }
        }

        // Core hero elements visible
        composeTestRule.onNodeWithTag("premium_dashboard_hero").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_hero_balance_text").assertTextContains("₹8,452.75")
        composeTestRule.onNodeWithTag("dashboard_income_summary_card").assertTextContains("₹12,850.00", substring = true)
        composeTestRule.onNodeWithTag("dashboard_expense_summary_card").assertTextContains("₹4,397.25", substring = true)
        composeTestRule.onNodeWithTag("calendar_header_button").assertTextContains("Oct 2026", substring = true)

        // Removed action buttons are absent
        composeTestRule.onNodeWithTag("add_entry_dashboard_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("import_statement_dashboard_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("prefill_recurring_dashboard_button").assertDoesNotExist()

        // Privacy toggle masks & unmasks cleanly
        composeTestRule.onNodeWithTag("dashboard_privacy_toggle").performClick()
        composeTestRule.onNodeWithTag("dashboard_hero_balance_text").assertTextContains("₹••••••")
        composeTestRule.onNodeWithTag("dashboard_privacy_toggle").performClick()
        composeTestRule.onNodeWithTag("dashboard_hero_balance_text").assertTextContains("₹8,452.75")

        // All interactive callbacks fire
        composeTestRule.onNodeWithTag("dashboard_menu_button").performClick()
        composeTestRule.onNodeWithTag("calendar_header_button").performClick()
        composeTestRule.onNodeWithTag("notifications_button").performClick()
        composeTestRule.onNodeWithTag("dashboard_income_summary_card").performClick()
        assertEquals("CREDITS", activeTab)
        composeTestRule.onNodeWithTag("dashboard_expense_summary_card").performClick()
        assertEquals("DEBITS", activeTab)

        assertEquals(1, menuClicks)
        assertEquals(1, periodClicks)
        assertEquals(1, notificationClicks)
    }

    @Test
    fun ui_quickMenuSheetPreservesImportPrefillProfileSalaryAndCategories() {
        var importClicked = false
        var prefillClicked = false
        var profileClicked = false

        composeTestRule.setContent {
            FinMoneyTheme {
                DashboardQuickMenuContent(
                    userProfile = UserProfile(name = "Amaresh", email = "amaresh@example.com"),
                    periodLabel = "Oct 2026",
                    onDismiss = {},
                    onOpenProfile = { profileClicked = true },
                    onImportStatement = { importClicked = true },
                    onPrefillRecurring = { prefillClicked = true },
                    onManageIncomeSalary = {},
                    onManageCustomCategories = {},
                    onPreviousMonth = {},
                    onNextMonth = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("dashboard_quick_menu_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_open_profile_item").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("menu_import_statement_item").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("menu_prefill_recurring_item").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("menu_manage_salary_item").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_custom_categories_item").performScrollTo().assertIsDisplayed()

        assertTrue(profileClicked)
        assertTrue(importClicked)
        assertTrue(prefillClicked)
    }
}
