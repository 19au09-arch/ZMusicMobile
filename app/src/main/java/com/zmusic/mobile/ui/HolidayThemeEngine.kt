package com.zmusic.mobile.ui

import androidx.compose.ui.graphics.Color
import java.util.Calendar

data class HolidayGreeting(
    val id: String,
    val icon: String,
    val title: String,
    val subtitle: String,
    val accentColor: Color,
    val secondaryColor: Color,
    val showSnow: Boolean = false
)

object HolidayThemeEngine {

    /**
     * Возвращает тематическое поздравление для конкретной даты (`month` 1..12, `day` 1..31),
     * либо `null` в обычный день.
     */
    fun resolveHolidayForDate(month: Int, day: Int, year: Int): HolidayGreeting? {
        return when {
            month == 12 && day in 28..31 -> {
                val targetYear = year + 1
                HolidayGreeting(
                    id = "new_year_$targetYear",
                    icon = "❄",
                    title = "С Новым $targetYear годом!",
                    subtitle = "Пусть каждый трек попадает в настроение",
                    accentColor = Color(0xFF8BE9FF),
                    secondaryColor = Color(0xFFFFD97D),
                    showSnow = true
                )
            }
            month == 1 && day in 1..6 -> {
                HolidayGreeting(
                    id = "new_year_$year",
                    icon = "❄",
                    title = "С Новым $year годом!",
                    subtitle = "Пусть каждый трек попадает в настроение",
                    accentColor = Color(0xFF8BE9FF),
                    secondaryColor = Color(0xFFFFD97D),
                    showSnow = true
                )
            }
            month == 1 && day == 7 -> HolidayGreeting(
                id = "christmas_$year",
                icon = "✨",
                title = "С Рождеством!",
                subtitle = "Тёплой музыки и светлого настроения",
                accentColor = Color(0xFFFFD97D),
                secondaryColor = Color(0xFFA8ECFF),
                showSnow = true
            )
            month == 1 && day in 13..14 -> HolidayGreeting(
                id = "old_new_year_$year",
                icon = "❄",
                title = "Со Старым Новым годом!",
                subtitle = "Ещё один повод включить любимую волну",
                accentColor = Color(0xFF9BE8FF),
                secondaryColor = Color(0xFFFFD97D),
                showSnow = true
            )
            month == 2 && day == 14 -> HolidayGreeting(
                id = "valentine_$year",
                icon = "♥",
                title = "С Днём всех влюблённых!",
                subtitle = "Пусть рядом звучит любимая музыка",
                accentColor = Color(0xFFFF5A8A),
                secondaryColor = Color(0xFFFFB3D1)
            )
            month == 2 && day == 23 -> HolidayGreeting(
                id = "defender_$year",
                icon = "★",
                title = "С 23 февраля!",
                subtitle = "Сил, уверенности и мощного бита",
                accentColor = Color(0xFF5CAEFF),
                secondaryColor = Color(0xFFF5C451)
            )
            month == 3 && day == 8 -> HolidayGreeting(
                id = "women_day_$year",
                icon = "❀",
                title = "С 8 Марта!",
                subtitle = "Весны, лёгкости и вдохновения в каждом треке",
                accentColor = Color(0xFFFF7AB8),
                secondaryColor = Color(0xFFFFE082)
            )
            month == 4 && day == 12 -> HolidayGreeting(
                id = "cosmonautics_$year",
                icon = "✦",
                title = "С Днём космонавтики!",
                subtitle = "Поехали — звук на полную орбиту",
                accentColor = Color(0xFF8E7CFF),
                secondaryColor = Color(0xFF4CEEFF)
            )
            month == 5 && day == 1 -> HolidayGreeting(
                id = "may_day_$year",
                icon = "☀",
                title = "С 1 Мая!",
                subtitle = "Тёплой весны и отличного ритма",
                accentColor = Color(0xFF4CD98B),
                secondaryColor = Color(0xFFFFD54F)
            )
            month == 5 && day == 9 -> HolidayGreeting(
                id = "victory_day_$year",
                icon = "★",
                title = "С Днём Победы!",
                subtitle = "Светлой памяти, мира и благодарности",
                accentColor = Color(0xFFFF9E3D),
                secondaryColor = Color(0xFFFFD166)
            )
            month == 6 && day == 12 -> HolidayGreeting(
                id = "russia_day_$year",
                icon = "✦",
                title = "С Днём России!",
                subtitle = "Яркого лета и любимой музыки",
                accentColor = Color(0xFF52B2FF),
                secondaryColor = Color(0xFFFF6B7A)
            )
            month == 9 && day == 1 -> HolidayGreeting(
                id = "knowledge_day_$year",
                icon = "♪",
                title = "С 1 сентября!",
                subtitle = "Отличного старта и правильного саундтрека",
                accentColor = Color(0xFFFFB74D),
                secondaryColor = Color(0xFF64D2FF)
            )
            month == 10 && day == 31 -> HolidayGreeting(
                id = "halloween_$year",
                icon = "☾",
                title = "С Хэллоуином!",
                subtitle = "Тёмной эстетики и глубокого баса",
                accentColor = Color(0xFFFF7A2F),
                secondaryColor = Color(0xFF9D6BFF)
            )
            else -> null
        }
    }

    fun currentHoliday(cal: Calendar = Calendar.getInstance()): HolidayGreeting? {
        return resolveHolidayForDate(
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
            year = cal.get(Calendar.YEAR)
        )
    }

    fun currentHolidayOrWinterFallback(cal: Calendar = Calendar.getInstance()): HolidayGreeting {
        currentHoliday(cal)?.let { return it }
        val year = cal.get(Calendar.YEAR)
        val displayYear = if (cal.get(Calendar.MONTH) == Calendar.DECEMBER) year + 1 else year
        return HolidayGreeting(
            id = "winter_$displayYear",
            icon = "❄",
            title = "С Новым $displayYear годом!",
            subtitle = "Пусть каждый трек попадает в настроение",
            accentColor = Color(0xFF8BE9FF),
            secondaryColor = Color(0xFFFFD97D),
            showSnow = true
        )
    }
}
