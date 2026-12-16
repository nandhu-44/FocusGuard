package com.focusguard.core.model

import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.catalog.ServiceCategory
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TemplatesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val installed = ServiceCatalog.services.flatMap { it.packages }.toSet()

    @Test fun everyTemplateIsAValidUnsavedList() {
        ListTemplate.entries.forEach { t ->
            val list = Templates.build(t, installed)
            assertEquals("", list.id)
            assertTrue(list.enabled)
            assertTrue(list.services.isNotEmpty(), t.name)
            list.services.forEach { id -> assertTrue(ServiceCatalog.byId(id)!!.category in Templates.categories(t)) }
            when (val a = list.activation) {
                is Activation.Limited -> assertTrue(a.limit.isValid)
                is Activation.Scheduled -> assertTrue(a.schedule.ranges.isNotEmpty())
                Activation.Always -> error("templates are never always-on")
            }
        }
    }

    @Test fun onlyInstalledServicesArePicked() {
        val instagram = ServiceCatalog.byId("instagram")!!.packages
        val list = Templates.build(ListTemplate.SOCIAL_LIMIT, instagram)
        assertEquals(setOf("instagram"), list.services)
    }

    @Test fun withNothingInstalledTheTemplateStillCarriesItsNameAndTiming() {
        ListTemplate.entries.forEach { t ->
            val list = Templates.build(t, emptySet())
            assertTrue(list.isEmpty)
            assertEquals(Templates.listName(t), list.name)
            assertEquals(Templates.activation(t), list.activation)
        }
    }

    @Test fun nightWindDownRunsOvernightEveryDay() {
        val schedule = (Templates.activation(ListTemplate.NIGHT_WIND_DOWN) as Activation.Scheduled).schedule
        assertTrue(schedule.isActiveAt(at(14, 23, 30), zone))
        assertTrue(schedule.isActiveAt(at(15, 6, 59), zone))
        assertFalse(schedule.isActiveAt(at(15, 7, 0), zone))
        assertFalse(schedule.isActiveAt(at(15, 21, 59), zone))
    }

    @Test fun studyHoursAreWeekdaysOnly() {
        val schedule = (Templates.activation(ListTemplate.STUDY_HOURS) as Activation.Scheduled).schedule
        assertTrue(schedule.isActiveAt(at(16, 10), zone))
        assertFalse(schedule.isActiveAt(at(19, 10), zone))
        assertFalse(schedule.isActiveAt(at(16, 17, 0), zone))
    }

    @Test fun socialTemplateSkipsGamesAndVideo() {
        val list = Templates.build(ListTemplate.SOCIAL_LIMIT, installed)
        assertTrue(list.services.none { ServiceCatalog.byId(it)!!.category in setOf(ServiceCategory.GAMES, ServiceCategory.VIDEO) })
        assertEquals(30, ((list.activation as Activation.Limited).limit.minutes))
    }
}
