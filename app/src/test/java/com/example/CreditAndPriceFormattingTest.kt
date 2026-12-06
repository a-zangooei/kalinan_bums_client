package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.FoodOption
import com.example.data.model.MealItem
import com.example.data.model.MealType
import com.example.data.model.ReservationStatus
import com.example.data.model.SelfOption
import com.example.data.parser.ReservationHtmlParser
import com.example.ui.components.MealCard
import com.example.ui.components.PersianRtlLayout
import com.example.ui.screens.menu.ReservationBottomSheetContent
import com.example.ui.theme.CullinanTheme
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
class CreditAndPriceFormattingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun formatRials_formatsZeroOrNegativeAsFreeWithoutMosavab() {
        assertEquals("رایگان", ReservationHtmlParser.formatRials(0L))
        assertFalse(ReservationHtmlParser.formatRials(0L).contains("مصوب"))
        assertEquals("رایگان", ReservationHtmlParser.formatRials(-1000L))
        assertTrue(ReservationHtmlParser.formatRials(180000L).contains("180"))
        assertTrue(ReservationHtmlParser.formatRials(180000L).contains("ریال"))
    }

    @Test
    fun formatCredit_formatsNegativeAsDebtAndZeroWithoutFreeLabel() {
        val negative = ReservationHtmlParser.formatCredit(-360000L)
        assertTrue(negative.contains("بدهکار"))
        assertTrue(negative.contains("360"))
        assertFalse(negative.contains("رایگان"))

        val zero = ReservationHtmlParser.formatCredit(0L)
        assertFalse(zero.contains("رایگان"))
        assertFalse(zero.contains("بدهکار"))
        assertFalse(zero.contains("مصوب"))
        assertTrue(zero.contains("0"))
        assertTrue(zero.contains("ریال"))

        val positive = ReservationHtmlParser.formatCredit(590000L)
        assertTrue(positive.contains("590"))
        assertFalse(positive.contains("بدهکار"))
    }

    @Test
    fun parser_formatsZeroPriceMealWithoutMosavabAndPreservesNegativeCredit() {
        val html = """
            <label id="cphMain_lblWeekDate">1405/08/16 الی 1405/08/22</label>
            <label id="cphMain_lblCreditValue">اعتبار شما: 360,000- ریال</label>
            <table id="cphMain_grdReservationLunch">
                <tr class="HeaderStyle"><th>انتخاب</th><th>روز</th><th>سلف</th><th>غذا</th><th>تعداد</th><th>کالری</th><th>مبلغ</th></tr>
                <tr>
                    <td><input type="checkbox" name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}ctl02${'$'}chkReserve" /></td>
                    <td>دوشنبه 1405/08/18</td>
                    <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}ctl02${'$'}drpSelf"><option selected="selected" value="1">سلف پردیس</option></select></td>
                    <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}ctl02${'$'}drpFood"><option selected="selected" value="55">عدس پلو</option></select></td>
                    <td><select name="ctl00${'$'}cphMain${'$'}grdReservationLunch${'$'}ctl02${'$'}drpFoodCount"><option value="0">0</option></select></td>
                    <td><span>500</span></td>
                    <td><span>0</span></td>
                </tr>
            </table>
        """.trimIndent()

        val menu = ReservationHtmlParser.parse(html)
        assertEquals(-360000L, menu.creditValueRials)
        val mondayMeal = menu.days[2].meals[MealType.LUNCH]?.firstOrNull()
        assertEquals("عدس پلو", mondayMeal?.foodName)
        assertEquals(0L, mondayMeal?.priceRials)
        assertEquals("رایگان", mondayMeal?.priceFormatted)
    }

    @Test
    fun reservationSheet_negativeCredit_showsDebtLabelsWarningAndKeepsSubmitEnabled() {
        val paidMeal = MealItem(
            id = "wed_lunch",
            mealType = MealType.LUNCH,
            dayIndex = 4,
            foodName = "چلو جوجه کباب",
            diningHall = "سلف پردیس",
            priceRials = 180000L,
            priceFormatted = "180,000 ریال",
            calories = 650,
            status = ReservationStatus.NOT_RESERVED,
            count = 0,
            selectedFoodId = "89247",
            selectedSelfId = "1",
            availableFoodOptions = listOf(FoodOption("89247", "چلو جوجه کباب", 180000L)),
            availableSelfOptions = listOf(SelfOption("1", "سلف پردیس", isDefault = true))
        )

        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                PersianRtlLayout {
                    ReservationBottomSheetContent(
                        meal = paidMeal,
                        dayName = "چهارشنبه",
                        dateJalali = "1405/08/20",
                        currentCreditRials = -360000L,
                        onDismiss = {},
                        onConfirm = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reservation_current_credit_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("بدهکار", substring = true)
        composeRule.onNodeWithTag("reservation_remaining_credit_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("بدهکار", substring = true)
        composeRule.onNodeWithTag("reservation_remaining_credit_text")
            .assertTextContains("540", substring = true)
        composeRule.onNodeWithTag("reservation_negative_credit_warning")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("سقف بدهی", substring = true)
        composeRule.onNodeWithTag("submit_reservation_button")
            .performScrollTo()
            .assertIsEnabled()
        composeRule.onNodeWithText("رایگان / مصوب", substring = true).assertDoesNotExist()
    }

    @Test
    fun reservationSheet_zeroCreditWithPaidMeal_showsZeroRialsAndNegativeWarning() {
        val paidMeal = MealItem(
            id = "thu_lunch",
            mealType = MealType.LUNCH,
            dayIndex = 5,
            foodName = "زرشک پلو با مرغ",
            diningHall = "سلف پردیس",
            priceRials = 180000L,
            priceFormatted = "180,000 ریال",
            calories = 700,
            status = ReservationStatus.NOT_RESERVED,
            count = 0,
            selectedFoodId = "89250",
            selectedSelfId = "1",
            availableFoodOptions = listOf(FoodOption("89250", "زرشک پلو با مرغ", 180000L)),
            availableSelfOptions = listOf(SelfOption("1", "سلف پردیس", isDefault = true))
        )

        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                PersianRtlLayout {
                    ReservationBottomSheetContent(
                        meal = paidMeal,
                        dayName = "پنجشنبه",
                        dateJalali = "1405/08/21",
                        currentCreditRials = 0L,
                        onDismiss = {},
                        onConfirm = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("reservation_current_credit_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("0 ریال", substring = true)
        composeRule.onNodeWithTag("reservation_remaining_credit_text")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("180", substring = true)
        composeRule.onNodeWithTag("reservation_remaining_credit_text")
            .assertTextContains("بدهکار", substring = true)
        composeRule.onNodeWithTag("reservation_negative_credit_warning")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun mealCard_showsFreeChipOnlyForNamedFreeMealsAndHidesForPlaceholders() {
        val namedFreeMeal = MealItem(
            id = "free_named",
            mealType = MealType.LUNCH,
            dayIndex = 2,
            foodName = "عدس پلو",
            diningHall = "سلف پردیس",
            priceRials = 0L,
            priceFormatted = "رایگان",
            calories = 450,
            status = ReservationStatus.NOT_RESERVED,
            count = 0
        )
        val placeholderMeal = MealItem(
            id = "placeholder_unselected",
            mealType = MealType.DINNER,
            dayIndex = 2,
            foodName = "انتخاب غذا",
            diningHall = "سلف پردیس",
            priceRials = 0L,
            priceFormatted = "رایگان",
            calories = 0,
            status = ReservationStatus.NOT_RESERVED,
            count = 0
        )
        val paidMeal = MealItem(
            id = "paid_named",
            mealType = MealType.BREAKFAST,
            dayIndex = 2,
            foodName = "نان و پنیر و گردو",
            diningHall = "سلف پردیس",
            priceRials = 50000L,
            priceFormatted = "50,000 ریال",
            calories = 320,
            status = ReservationStatus.RESERVED,
            count = 1
        )

        composeRule.setContent {
            CullinanTheme(darkTheme = false) {
                PersianRtlLayout {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        MealCard(meal = namedFreeMeal)
                        MealCard(meal = placeholderMeal)
                        MealCard(meal = paidMeal)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("meal_price_chip_free_named")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("رایگان", substring = false)
        composeRule.onNodeWithTag("meal_price_chip_placeholder_unselected")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("meal_price_chip_paid_named")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("50,000 ریال", substring = false)
    }
}
