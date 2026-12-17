package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

class MonthCalendarLogicTest {

    @Nested
    class CalendarGridGenerationTests {

        static Stream<Arguments> calendarMonthCases() {
            Map<Integer, Integer> septCounts = Map.of(1, 2, 15, 4, 30, 1);
            Map<Integer, Integer> marchCounts = Map.of(1, 1, 10, 3, 31, 5);
            Map<Integer, Integer> leapFebCounts = Map.of(29, 2);
            Map<Integer, Integer> aprilCountsWithInvalidDay = new HashMap<>();
            aprilCountsWithInvalidDay.put(30, 3);
            aprilCountsWithInvalidDay.put(12, null);

            return Stream.of(
                    Arguments.of(
                            "Month starting on Monday with today and selected day matching",
                            YearMonth.of(2025, 9),
                            septCounts,
                            LocalDate.of(2025, 9, 15),
                            15,
                            0xFF1976D2,
                            LocalDate.of(2025, 9, 1)
                    ),
                    Arguments.of(
                            "Month starting on Sunday has 6 leading days from February",
                            YearMonth.of(2026, 3),
                            marchCounts,
                            LocalDate.of(2026, 3, 10),
                            31,
                            0xFF00897B,
                            LocalDate.of(2026, 2, 23)
                    ),
                    Arguments.of(
                            "Leap-year February preserves 29th with task count",
                            YearMonth.of(2024, 2),
                            leapFebCounts,
                            LocalDate.of(2024, 2, 29),
                            29,
                            0xFF5E35B1,
                            LocalDate.of(2024, 1, 29)
                    ),
                    Arguments.of(
                            "Common-year February with no selection",
                            YearMonth.of(2026, 2),
                            Map.of(14, 1),
                            LocalDate.of(2026, 2, 1),
                            null,
                            0xFF616161,
                            LocalDate.of(2026, 1, 26)
                    ),
                    Arguments.of(
                            "Year boundary includes today even when today falls in trailing next-year cells",
                            YearMonth.of(2025, 12),
                            Map.of(1, 1),
                            LocalDate.of(2026, 1, 2),
                            1,
                            0xFFD81B60,
                            LocalDate.of(2025, 12, 1)
                    ),
                    Arguments.of(
                            "Selected day applies only to current month (not leading March 30 in April grid) and handles null map values",
                            YearMonth.of(2026, 4),
                            aprilCountsWithInvalidDay,
                            LocalDate.of(2026, 4, 5),
                            30,
                            0xFF455A64,
                            LocalDate.of(2026, 3, 30)
                    )
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("calendarMonthCases")
        void buildCalendarDays_produces42OrderedCellsWithAccurateStateFlags(
                String scenario,
                YearMonth targetMonth,
                Map<Integer, Integer> taskCounts,
                LocalDate today,
                Integer selectedDay,
                int accentColor,
                LocalDate expectedFirstCellDate
        ) {
            List<MonthFragment.CalendarDayItem> cells = MonthFragment.buildCalendarDays(
                    targetMonth,
                    taskCounts,
                    today,
                    selectedDay,
                    accentColor
            );

            assertAll(
                    scenario,
                    () -> assertEquals(42, cells.size()),
                    () -> assertEquals(expectedFirstCellDate, cells.get(0).date()),
                    () -> assertEquals(DayOfWeek.MONDAY, cells.get(0).date().getDayOfWeek()),
                    () -> {
                        for (int i = 0; i < cells.size(); i++) {
                            MonthFragment.CalendarDayItem cell = cells.get(i);
                            if (i > 0) {
                                assertEquals(cells.get(i - 1).date().plusDays(1), cell.date(),
                                        "Sequential date mismatch at index " + i);
                            }
                            boolean expectedInMonth = YearMonth.from(cell.date()).equals(targetMonth);
                            assertEquals(expectedInMonth, cell.isCurrentMonth(),
                                    "isCurrentMonth mismatch for " + cell.date());

                            Integer rawCount = expectedInMonth ? taskCounts.get(cell.date().getDayOfMonth()) : null;
                            int expectedCount = rawCount != null ? Math.max(0, rawCount) : 0;
                            assertEquals(expectedCount, cell.taskCount(),
                                    "taskCount mismatch for " + cell.date());

                            boolean expectedToday = cell.date().equals(today);
                            assertEquals(expectedToday, cell.isToday(),
                                    "isToday mismatch for " + cell.date());

                            boolean expectedSelected = expectedInMonth
                                    && selectedDay != null
                                    && cell.date().getDayOfMonth() == selectedDay;
                            assertEquals(expectedSelected, cell.isSelected(),
                                    "isSelected mismatch for " + cell.date());

                            assertEquals(accentColor, cell.accentColor());
                        }
                        long selectedCount = cells.stream()
                                .filter(MonthFragment.CalendarDayItem::isSelected)
                                .count();
                        assertEquals(selectedDay != null ? 1L : 0L, selectedCount,
                                "Unexpected number of selected cells");

                        long todayCount = cells.stream()
                                .filter(MonthFragment.CalendarDayItem::isToday)
                                .count();
                        boolean todayVisibleIn42Cells = !today.isBefore(cells.get(0).date())
                                && !today.isAfter(cells.get(cells.size() - 1).date());
                        assertEquals(todayVisibleIn42Cells ? 1L : 0L, todayCount);
                    }
            );
        }
    }

    @Nested
    class CalendarDayDiffCallbackTests {

        static Stream<Arguments> diffCases() {
            LocalDate d1 = LocalDate.of(2026, 5, 10);
            LocalDate d2 = LocalDate.of(2026, 5, 11);

            MonthFragment.CalendarDayItem base =
                    new MonthFragment.CalendarDayItem(d1, true, 2, false, false, 0xFF1976D2);

            return Stream.of(
                    Arguments.of("Identical items match identity and contents",
                            base,
                            new MonthFragment.CalendarDayItem(d1, true, 2, false, false, 0xFF1976D2),
                            true, true),
                    Arguments.of("Selection toggle preserves identity but invalidates contents",
                            base,
                            new MonthFragment.CalendarDayItem(d1, true, 2, false, true, 0xFF1976D2),
                            true, false),
                    Arguments.of("Task count change preserves identity but invalidates contents",
                            base,
                            new MonthFragment.CalendarDayItem(d1, true, 3, false, false, 0xFF1976D2),
                            true, false),
                    Arguments.of("Today flag change preserves identity but invalidates contents",
                            base,
                            new MonthFragment.CalendarDayItem(d1, true, 2, true, false, 0xFF1976D2),
                            true, false),
                    Arguments.of("In-month flag change preserves identity but invalidates contents",
                            base,
                            new MonthFragment.CalendarDayItem(d1, false, 2, false, false, 0xFF1976D2),
                            true, false),
                    Arguments.of("Accent color change preserves identity but invalidates contents",
                            base,
                            new MonthFragment.CalendarDayItem(d1, true, 2, false, false, 0xFFE53935),
                            true, false),
                    Arguments.of("Different dates are distinct items",
                            base,
                            new MonthFragment.CalendarDayItem(d2, true, 2, false, false, 0xFF1976D2),
                            false, false)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("diffCases")
        void calendarDayDiffCallback_detectsIdentityAndContentChanges(
                String scenario,
                MonthFragment.CalendarDayItem oldItem,
                MonthFragment.CalendarDayItem newItem,
                boolean expectedSameItem,
                boolean expectedSameContent
        ) {
            assertAll(
                    scenario,
                    () -> assertEquals(expectedSameItem,
                            MonthFragment.CALENDAR_DAY_DIFF_CALLBACK.areItemsTheSame(oldItem, newItem)),
                    () -> assertEquals(expectedSameContent,
                            MonthFragment.CALENDAR_DAY_DIFF_CALLBACK.areContentsTheSame(oldItem, newItem))
            );
        }
    }
}
