package com.example.fitnessapp.util;

import com.example.fitnessapp.model.CalendarDay;
import com.example.fitnessapp.model.SessionSummary;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** Monday-first grid. Group by local date, including days with a clock change. */
public final class WorkoutCalendar {
    private WorkoutCalendar() {}

    public static List<CalendarDay> month(Calendar first, List<SessionSummary> sessions) {
        int offset = (first.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7;
        int length = first.getActualMaximum(Calendar.DAY_OF_MONTH);
        List<CalendarDay> days = new ArrayList<>();
        for (int i = 0; i < offset; i++) days.add(blank());
        for (int day = 1; day <= length; day++) {
            days.add(new CalendarDay(day, true, new ArrayList<>()));
        }
        while (days.size() % 7 != 0) days.add(blank());

        Calendar date = (Calendar) first.clone();
        for (SessionSummary session : sessions) {
            date.setTimeInMillis(TimeUtils.parseTimeMs(session.getStartTime()));
            if (date.get(Calendar.YEAR) == first.get(Calendar.YEAR)
                    && date.get(Calendar.MONTH) == first.get(Calendar.MONTH)) {
                days.get(offset + date.get(Calendar.DAY_OF_MONTH) - 1).getSessions().add(session);
            }
        }
        return days;
    }

    private static CalendarDay blank() {
        return new CalendarDay(0, false, Collections.emptyList());
    }
}
