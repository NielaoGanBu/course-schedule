package top.nyqking.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.nyqking.kb.ui.clockRange
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ScheduleDeviceTimeTest {
    private val losAngeles = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.parse("2026-12-07")

    private fun schedule(start: LocalTime, end: LocalTime) = Schedule(
        courses = listOf(Schedule.Course("程序设计", "C204", "", 1, 1, 1, setOf(1))),
        periods = mapOf(1 to Schedule.Period(start, end)),
        termMonday = monday,
        mustAll = emptyMap(),
        mustOne = emptyMap(),
    )

    @Test
    fun mondayClassAppearsOnLocalSundayWithoutMovingTheSchoolGrid() {
        val schedule = schedule(LocalTime.of(8, 5), LocalTime.of(8, 50))
        val sunday = monday.minusDays(1)
        val slot = schedule.slotsOn(sunday, losAngeles).single()
        assertEquals(monday, slot.date)
        assertEquals(LocalTime.of(8, 5), slot.start)
        assertEquals(LocalTime.of(16, 5), slot.startInstant.atZone(losAngeles).toLocalTime())
        assertEquals(1, schedule.weekView(1).items.single().column)
        assertTrue(schedule.slotsOn(monday, losAngeles).isEmpty())
        assertEquals(slot, schedule.liveAt(Instant.parse("2026-12-07T00:30:00Z")))

        val widget = WidgetUpdater.Content.of(schedule, Instant.parse("2026-12-06T23:00:00Z").atZone(losAngeles))
        assertEquals("16:05–16:50", widget.time)
        assertEquals("下一节", widget.shortState)

        val share = ShareCodec.parse(ShareCodec.occurrences(schedule, emptyList(), sunday, sunday, "", "", losAngeles))
            as ShareCodec.Shared.Occurrences
        assertEquals(sunday, share.items.single().date)
        assertEquals("16:05", share.items.single().start)
    }

    @Test
    fun classThatOverlapsMidnightRemainsLiveOnBothDates() {
        val schedule = schedule(LocalTime.of(15, 30), LocalTime.of(16, 30))
        val sunday = monday.minusDays(1)
        val slot = schedule.slotsOn(sunday, losAngeles).single()
        assertEquals(slot, schedule.slotsOn(monday, losAngeles).single())
        assertEquals(slot, schedule.liveAt(monday.atTime(0, 10).atZone(losAngeles).toInstant()))
        assertEquals("23:30–12月7日 00:30", clockRange(slot.startInstant, slot.endInstant, losAngeles))
        assertEquals(null, schedule.nextClassDay(sunday, losAngeles))
    }

    @Test
    fun deviceDaylightSavingDoesNotChangeSchoolInstants() {
        val winter = schedule(LocalTime.of(8, 5), LocalTime.of(8, 50)).slotsOn(monday).single()
        val summer = Schedule.Slot(winter.course, LocalDate.parse("2026-07-06"), 1, winter.start, winter.end)
        assertEquals(Instant.parse("2026-07-06T00:05:00Z"), summer.startInstant)
        assertEquals(LocalTime.of(16, 5), winter.startInstant.atZone(losAngeles).toLocalTime())
        assertEquals(LocalTime.of(17, 5), summer.startInstant.atZone(losAngeles).toLocalTime())
    }

    @Test
    fun agendaLeadMinutesStayAccurateAcrossDaylightSavingTransition() {
        val event = AgendaItem(
            kind = AgendaItem.Kind.EVENT,
            title = "个人日程",
            date = LocalDate.parse("2026-03-08"),
            start = LocalTime.of(3, 10),
            remind = 30,
        )
        val reminder = ClassReminders.agendaEvents(
            listOf(event), Instant.parse("2026-03-08T09:30:00Z"), losAngeles,
        ).single()
        assertEquals(Instant.parse("2026-03-08T09:40:00Z"), reminder.fireInstant(losAngeles))
        assertEquals(Instant.parse("2026-03-08T10:10:00Z"), reminder.startInstant(losAngeles))
    }
}
