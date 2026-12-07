# Calendar screens: known bugs (phase 3)

Found while testing the calendar against the PIM bridge (e39-rpi-pim) with
its test calendar (`scripts/run-dev.sh --test-calendar`, the week of
2026-11-16; see e39-rpi-pim's `testdata/README.md`). Data, repositories and
the bridge are fine; these are in the screens and agenda layout. Each code
site has a `TODO` pointing here. GitHub issues: linster/e39-rpi #12–#19. File/line references are as of commit
d3d6d79 on `pim-calendar`.

## 1. Agenda layout crashes on events that span several days (#12) — fixed

`AgendaCalendarLayout` fed unsplit events to `SubdivisionCalculator` (which
keys its result map by the single-day pieces from `splitToMultipleEvents()`),
then looked up each unsplit event with `result[event]!!`, throwing
`NullPointerException` on any event spanning multiple days or ending at
midnight.

Fixed: `AgendaCalendarLayout` now splits events into single-day pieces up
front, filters to pieces whose `dayColumn()` is in the visible range, feeds
those pieces to `SubdivisionCalculator`, and draws them (with skip-and-log
guards instead of `!!`). `SubdivisionCalculator` also skips events with empty
hour slots. Pieces keep the original `onClick` and `eventRef`, so clicking
any piece opens the full event. Tested in `EventSplitterTest` and
`uitest/tests/calendar/test_02_agenda_boxes.py`.

## 2. Week view arrows don't load the days they move to (#13) — fixed

`WeekScreen` queried `weekViewRepo.getAgendaViewEvents(today, numberOfDays)` once from today while `AgendaScreen` kept its own `startDay` state, so pressing ⏴/⏵ moved the header and columns without loading the new range. `getLabelForDateRange` was also off by one (`start + numberOfDays` instead of `start + numberOfDays - 1`).

Fixed: `startDay` is hoisted into `WeekScreen`, `WeekScreen` keys `weekViewRepo.getAgendaViewEvents(startDay.value, numberOfDays)` on it, and `AgendaScreen` takes `startDay` and `onStartDayChanged`. `formatAgendaDateRange` now formats the inclusive last day (`start + numberOfDays - 1`). Tested in `AgendaDateRangeTest` and `uitest/tests/calendar/test_04_week_arrows_and_editor_preview.py`.

## 3. Day splitter breaks at the end of a month (#14) — fixed

The next day's piece was built with
`LocalDateTime(startTime.year, startTime.month, startTime.day + 1, ...)`,
which threw `IllegalArgumentException` on the last day of a month (day 32,
or Feb 29/30). It now starts at
`startTime.date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(...)`. Tested in
`desktopTest`, `EventSplitterTest` (month ends, Feb in leap and other years,
New Year).

More splitter bugs found and fixed alongside #14 (all tested in
`EventSplitterTest`):

- `isAllOnOneDay()` compared `dayOfYear`, so an event to the same date a
  year later counted as one day and wasn't split. Fixed: it compares the
  dates, and `splitIntoDays()` runs iteratively in a loop so multi-year
  events don't overflow the stack.
- `multiDayTotalParts` was never filled in: `it.all { isAllOnOneDay() }`
  asked the unsplit event, not each piece. Fixed: `splitToMultipleEvents()`
  sets the total once, and pieces show "(n / m)" with their own times as
  HH:MM (the last piece ends at the event's end, not 23:59). Seen in the
  event editor's preview, which splits the edited event.
- An event ending at exactly midnight got an empty piece on the next day
  (00:00–00:00), which `SubdivisionCalculator` threw
  `NoSuchElementException` on (`getConstituentSlots().min()`). Fixed:
  `splitToMultipleEvents()` drops empty pieces. (`CalendarMapper` ends
  all-day events at 23:59:59 to avoid this; that's no longer needed, but
  harmless.)
- `getConstituentSlots()` was `(start hour until end hour)`, so an event
  within one hour (10:00–10:30) or of no length covered no hours and
  `SubdivisionCalculator` threw on it, the same crash; 10:30–11:15 missed
  hour 11 and a piece ending at 23:59:59 missed hour 23. Fixed: an event
  covers every hour it touches. Overlap is still by whole hours:
  10:00–10:30 and 10:30–11:00 are drawn side by side.
- An event's box is drawn from below hour `getStartHour()`'s divider to
  above `getEndHour()`'s (`AgendaCalendarLayout`). For 10:00–10:30 both
  were 10, so the box's bottom was above its top (no height); a piece
  ending at 23:59:59 stopped above hour 23. Fixed: `getEndHour()` is the
  hour after the last one touched (24 for all-day events and pieces to
  the end of the day), and the layout has a divider under hour 23 for
  them. UI test: `uitest/tests/calendar/test_02_agenda_boxes.py` (with
  the PIM bridge).

## 4. Smaller things

- **Year boundaries in the agenda layout** (#15) — fixed.
  `isVisibleOnCalendar` and the layout's column compared `dayOfYear`, so
  a range crossing New Year (e.g. Dec 30 – Jan 2) misplaced or hid
  January's events, and the column was clamped with
  `coerceIn(0..numberOfDays)` (one past the last). Now
  `AgendaCalendarEventData.dayColumn()` is `startDay.daysUntil(...)`, null
  outside the view, and an event is visible if any of its pieces has a
  column. Tested in `EventSplitterTest`.
- **Event editor preview draws the edited event twice** (#16) — fixed.
  `CalendarEventEditScreen.previewEventsForEditor` now excludes the occurrence
  being edited (matching `eventRef` by `eventId`/`recurrenceId`/`calendarId`,
  or `eventUuid`) from the repo's events before adding the edited copy, and
  loads surrounding events for the preview's visible range
  (`calendarStartDate`, `calendarDaysVisible`). Tested in
  `CalendarEventEditPreviewTest` and
  `uitest/tests/calendar/test_04_week_arrows_and_editor_preview.py`.
- **Month view "today" ignores the year** (#17) — fixed. `CalendarDay` in
  `views/MonthScreen.kt` compared `dayOfYear` only, so Nov 12 of next or
  last year (visible when scrolling months) was also drawn as today. It now
  compares the whole `LocalDate` (UI test: `uitest/tests/calendar/test_01_month_today.py`).
- **The agenda can't scroll to 11 PM** (#94) — fixed.
  `DayHeaderChip`s now sit in a fixed header row above the scrollable hours
  (aligned with the day columns and never covering 11 PM), and
  `AgendaCalendarLayout` scrolls using the measured hour-divider positions
  (`slotTops`, clamped to `0..scrollState.maxValue`, re-applied when
  `maxValue` changes, with `maxScrollableStartHour` avoiding dead clicks past
  the bottom). Tested in `AgendaScrollTest` and
  `uitest/tests/calendar/test_02_agenda_boxes.py`.
- **The agenda's knob leaves ⏷ by itself while scrolling** (#95) — fixed.
  `CalendarEventBox` didn't set `.semantics { selected = isSelected }`, so
  `TestProbe`'s screenshot fallback matched `DayHeaderChip`'s white
  `chipHighlights` border across the bottom of an all-day event at the bottom
  of the scroll and reported it ahead of `⏷` (and couldn't see off-screen
  selected events). `CalendarEventBox` now sets `selected` semantics,
  `TestProbe` skips pixel-scanning layers that already have a semantically
  selected item, and `AgendaCalendarLayout` fires `onCalendarItemSelectedChange`
  in `LaunchedEffect` and scrolls an off-screen selected event into view.
  Tested in `uitest/tests/calendar/test_02_agenda_boxes.py`.
- **`TwoWeekScreen` is empty** (#18) — fixed.
  Implemented as a 4-week `SmoothScroll.GridScroll` (2 weeks visible at once,
  Sun–Sat) with a narrow first column per row (`W<n> ▸`) opening that week's
  7-day `WeekScreen`, and day cells showing all-day event strips and timed
  events that open that day's 1-day `WeekScreen`. Also wired into
  `CalendarScreen` and `CalendarOptionsMenu`. Tested in `TwoWeekScreenTest`
  and `uitest/tests/calendar/test_06_two_week.py`.
- **No error states on the calendar screens** (#19) — fixed.
  `RemoteCalendarRepository.status()` watches bridge availability, Akonadi's
  state, and whether any calendars exist; `CalendarStatusBanner` shows a
  one-line banner on `WeekScreen`, `MonthScreen`, and `TodoListScreen` when
  the bridge is unreachable, Akonadi isn't running yet or is broken, or no
  calendars have been added. Tested in `CalendarStatusBannerTest` and
  `uitest/tests/calendar/test_05_status_banner.py`.

## Shared widgets (found in phase 4, also not changed)

These affect other screens too, so they're listed here rather than fixed:

- **SmoothScroll resets the knob cursor to the first entry** whenever the
  list's data changes (e.g. after ticking a to-do). Its subcompose slot IDs
  are `index + maxAllocatedIndex` (`SmoothScroll.kt`), and
  `maxAllocatedIndex` grows with every allocation, so each recomposition
  gives every entry a new slot: all entries are disposed and re-created,
  each `KnobObserverBuilder` frees its index, and
  `AllocatedIdManager.removeId()` (`DynamicKnobListener.kt`) always moves the
  cursor to the minimum (`if (true)`). Fix ideas: slot IDs that don't change
  (the item index), and in `removeId` only move the cursor if the removed ID
  was the current one, to its neighbour.
- **`HalfScreenMenu.TwoColumn` keeps the items of its first composition**
  (`remember(knobListener) { mutableStateOf(circularList) }`), so changed
  labels and click handlers don't show. `TodoItemEditorScreen` works around
  it with `key(...)`.
- **`ScrollMenu` always adds the page counter row**: `ConjoinedScrollList`
  adds `pageIndicatorItem` regardless of
  `ScrollListOptions.isPageCountItemVisible` (while its item-count
  arithmetic does honour the flag).
