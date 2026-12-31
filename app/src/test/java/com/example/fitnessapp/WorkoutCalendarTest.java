package com.example.fitnessapp;

import com.example.fitnessapp.model.CalendarDay;
import com.example.fitnessapp.model.SessionSummary;
import com.example.fitnessapp.util.WorkoutCalendar;

import org.junit.Test;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

public class WorkoutCalendarTest {
    private Calendar firstOf(int year, int month) {
        Calendar first = Calendar.getInstance(TimeZone.getTimeZone("Europe/Berlin"));
        first.clear();
        first.set(year, month, 1);
        return first;
    }

    private SessionSummary session(long id, long ms) {
        return new SessionSummary(id, Long.toString(ms), null, 1, 1, 10, "Push");
    }

    @Test public void leapDayStartsAfterThursdayOffsetAndEndsInFullWeek() {
        Calendar first = firstOf(2024, Calendar.FEBRUARY);
        List<CalendarDay> days = WorkoutCalendar.month(first, Collections.emptyList());
        assertEquals(35, days.size());
        assertFalse(days.get(2).isCurrentMonth());
        assertEquals(1, days.get(3).getDay());
        assertEquals(29, days.get(31).getDay());
        assertFalse(days.get(32).isCurrentMonth());
    }

    @Test public void monthMaySpanFourOrSixRows() {
        List<CalendarDay> feb = WorkoutCalendar.month(firstOf(2021, Calendar.FEBRUARY), Collections.emptyList());
        assertEquals(28, feb.size());
        assertEquals(1, feb.get(0).getDay());
        List<CalendarDay> may = WorkoutCalendar.month(firstOf(2022, Calendar.MAY), Collections.emptyList());
        assertEquals(42, may.size());
        assertEquals(1, may.get(6).getDay());
    }

    @Test public void groupsMultipleSessionsAcrossClockChangeWithoutLeakingAdjacentMonths() {
        Calendar first = firstOf(2024, Calendar.MARCH);
        long april = firstOf(2024, Calendar.APRIL).getTimeInMillis();
        SessionSummary early = session(1, april - 23 * 3600000L);
        SessionSummary late = session(2, april - 1);
        List<CalendarDay> days = WorkoutCalendar.month(first, Arrays.asList(
                session(3, april), late, early, session(4, first.getTimeInMillis() - 1)));
        assertEquals(Arrays.asList(late, early), days.get(34).getSessions());
        assertTrue(days.get(4).getSessions().isEmpty());
        assertTrue(days.get(32).getSessions().isEmpty());
        assertEquals(1, first.get(Calendar.DAY_OF_MONTH));
    }
}
