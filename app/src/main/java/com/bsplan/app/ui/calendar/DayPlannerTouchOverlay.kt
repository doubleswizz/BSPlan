package com.bsplan.app.ui.calendar

import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.bsplan.app.data.datastore.GlobalAppSettings
import com.bsplan.app.data.db.CalendarEvent
import com.bsplan.app.data.db.Task
import com.bsplan.app.data.db.TaskRepository
import com.bsplan.app.editor.DrawCanvas
import com.bsplan.app.editor.drawing.DayPlannerCanvasRenderer
import com.bsplan.app.ui.MainScreenRequest
import com.bsplan.app.ui.MainScreenRequests
import com.bsplan.app.ui.ScreenCentre
import com.bsplan.app.ui.SnackConf
import com.bsplan.app.ui.SnackState
import com.bsplan.app.ui.attention.SettingsAttention
import com.bsplan.app.ui.noRippleClickable
import com.bsplan.app.ui.theme.EInkTheme
import com.bsplan.app.viewmodel.EventsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Unified top header bar for BSPlan (`Month` and `Day` views).
 * Consolidates both headers into a single composable call so `MainScreen`'s root lambda stays
 * well below the 64 KB JVM / 16,383 DEX instruction limit.
 */
@Composable
fun UnifiedPlannerHeaderBar(
    year: Int,
    monthZeroBased: Int,
    selectedDate: String,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onTodayClick: () -> Unit,
    onPreferences: () -> Unit = {},
    onCalendarSettings: () -> Unit = {},
    onCalendarAccounts: () -> Unit = {},
    onVoiceSettings: () -> Unit = {},
    onDataBackup: () -> Unit = {},
    onBooxNotesSettings: () -> Unit = {},
    onAbout: () -> Unit = {},
    attention: SettingsAttention = SettingsAttention(),
    isStandaloneMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val addEvent = { com.bsplan.app.ui.dialogs.QuickWriteUi.openForEvent(selectedDate) }
    val addTask = { com.bsplan.app.ui.dialogs.QuickWriteUi.openForTask(selectedDate) }

    if (PlannerNavigationState.mode == PlannerViewMode.Month) {
        MonthPlannerHeaderBar(
            year = year,
            monthZeroBased = monthZeroBased,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth,
            onTodayClick = onTodayClick,
            onAddEventClick = addEvent,
            onAddTaskClick = addTask,
            onPreferences = onPreferences,
            onCalendarSettings = onCalendarSettings,
            onCalendarAccounts = onCalendarAccounts,
            onVoiceSettings = onVoiceSettings,
            onDataBackup = onDataBackup,
            onBooxNotesSettings = onBooxNotesSettings,
            onAbout = onAbout,
            attention = attention,
            isStandaloneMode = isStandaloneMode,
            modifier = modifier
        )
    } else {
        DayPlannerHeaderBar(
            selectedDate = selectedDate,
            onPreviousDay = onPreviousDay,
            onNextDay = onNextDay,
            onTodayClick = onTodayClick,
            onAddEventClick = addEvent,
            onAddTaskClick = addTask,
            onPreferences = onPreferences,
            onCalendarSettings = onCalendarSettings,
            onCalendarAccounts = onCalendarAccounts,
            onVoiceSettings = onVoiceSettings,
            onDataBackup = onDataBackup,
            onBooxNotesSettings = onBooxNotesSettings,
            onAbout = onAbout,
            attention = attention,
            isStandaloneMode = isStandaloneMode,
            modifier = modifier
        )
    }
}

/**
 * Top header bar for the Full-Page Day View (`< TUESDAY, JAN 5, 2027 >` + `[+ Event]` `[+ Task]` `[⚙]`).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DayPlannerHeaderBar(
    selectedDate: String,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onTodayClick: () -> Unit,
    onAddEventClick: () -> Unit,
    onAddTaskClick: () -> Unit,
    onPreferences: () -> Unit = {},
    onCalendarSettings: () -> Unit = {},
    onCalendarAccounts: () -> Unit = {},
    onVoiceSettings: () -> Unit = {},
    onDataBackup: () -> Unit = {},
    onBooxNotesSettings: () -> Unit = {},
    onAbout: () -> Unit = {},
    attention: SettingsAttention = SettingsAttention(),
    isStandaloneMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (PlannerNavigationState.mode != PlannerViewMode.Day) return

    var showSettingsMenu by remember { mutableStateOf(false) }
    var showMonthYearPicker by remember { mutableStateOf(false) }
    val parsedLocalDate = remember(selectedDate) {
        runCatching { LocalDate.parse(selectedDate) }.getOrDefault(LocalDate.now())
    }
    val formattedDate = remember(parsedLocalDate) {
        val formatter = DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy", Locale.getDefault())
        parsedLocalDate.format(formatter).uppercase(Locale.getDefault())
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(EInkTheme.Colors.background)
            .pointerInteropFilter { event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    DrawCanvas.forceUnfreeze()
                }
                false
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = EInkTheme.Global.padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: < DAY_OF_WEEK, MONTH DAY, YEAR ▼ >
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(EInkTheme.Global.touchTarget)
                        .noRippleClickable {
                            DrawCanvas.forceUnfreeze()
                            onPreviousDay()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Previous Day",
                        tint = EInkTheme.Colors.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .height(EInkTheme.Global.touchTarget)
                            .noRippleClickable {
                                DrawCanvas.forceUnfreeze()
                                showMonthYearPicker = !showMonthYearPicker
                            }
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = formattedDate,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = EInkTheme.Colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Select Month and Year",
                            tint = EInkTheme.Colors.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    if (showMonthYearPicker) {
                        MonthYearPickerPopup(
                            currentYear = parsedLocalDate.year,
                            currentMonthZeroBased = parsedLocalDate.monthValue - 1,
                            onSelectMonthYear = { selectedYear, selectedMonth ->
                                showMonthYearPicker = false
                                PlannerNavigationState.onSelectMonthYear?.invoke(selectedYear, selectedMonth)
                                PlannerNavigationState.mode = PlannerViewMode.Month
                            },
                            onJumpToToday = {
                                showMonthYearPicker = false
                                onTodayClick()
                            },
                            onDismiss = { showMonthYearPicker = false }
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(EInkTheme.Global.touchTarget)
                        .noRippleClickable {
                            DrawCanvas.forceUnfreeze()
                            onNextDay()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Next Day",
                        tint = EInkTheme.Colors.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Right: [+ Event]  [+ Task]  [Settings]
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlannerHeaderActionButton(
                    label = "Event",
                    accentColor = Color(0xFF2563EB), // Royal Blue
                    tintBgColor = Color(0xFFDBEAFE),
                    onClick = {
                        DrawCanvas.forceUnfreeze()
                        onAddEventClick()
                    }
                )

                PlannerHeaderActionButton(
                    label = "Task",
                    accentColor = Color(0xFF059669), // Emerald Green
                    tintBgColor = Color(0xFFD1FAE5),
                    onClick = {
                        DrawCanvas.forceUnfreeze()
                        onAddTaskClick()
                    }
                )

                Box(
                    modifier = Modifier
                        .size(EInkTheme.Global.touchTarget)
                        .noRippleClickable {
                            DrawCanvas.forceUnfreeze()
                            showSettingsMenu = !showSettingsMenu
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = EInkTheme.Colors.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    val pendingCount = attention.count
                    if (pendingCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(16.dp)
                                .background(EInkTheme.Colors.primary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = pendingCount.toString(),
                                color = EInkTheme.Colors.white,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        if (showSettingsMenu) {
            SettingsMenu(
                onPreferences = {
                    showSettingsMenu = false
                    onPreferences()
                },
                onCalendarSettings = {
                    showSettingsMenu = false
                    onCalendarSettings()
                },
                onCalendarAccounts = {
                    showSettingsMenu = false
                    onCalendarAccounts()
                },
                onVoiceSettings = {
                    showSettingsMenu = false
                    onVoiceSettings()
                },
                onDataBackup = {
                    showSettingsMenu = false
                    onDataBackup()
                },
                onBooxNotesSettings = {
                    showSettingsMenu = false
                    onBooxNotesSettings()
                },
                onAbout = {
                    showSettingsMenu = false
                    onAbout()
                },
                onClose = { showSettingsMenu = false },
                attention = attention,
                isStandaloneMode = isStandaloneMode
            )
        }

        // Solid bottom border
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(EInkTheme.Global.borderWidth)
                .background(EInkTheme.Colors.borderStrong)
        )
    }
}

/**
 * Synchronizes [DayPlannerState.currentDayModel] with the selected date's Google Calendar events
 * and Google Tasks, and triggers an E-Ink canvas redraw whenever the Day View model changes.
 */
@Composable
fun DayPlannerEffects(
    selectedDate: String,
    currentTasks: List<Task>,
    eventsViewModel: EventsViewModel
) {
    val context = LocalContext.current
    val taskRepository = remember { TaskRepository(context.applicationContext) }
    val todayStr = LocalDate.now().toString()

    val eventsForDay by remember(selectedDate, eventsViewModel) {
        eventsViewModel.getEventsForDate(selectedDate)
    }.collectAsState(initial = emptyList())

    val pendingPastDueTasks by remember(todayStr, taskRepository) {
        taskRepository.getPendingPastDueTasksFlow(todayStr)
    }.collectAsState(initial = emptyList())

    val mode = PlannerNavigationState.mode
    LaunchedEffect(selectedDate, eventsForDay, currentTasks, pendingPastDueTasks, mode) {
        if (mode != PlannerViewMode.Day) return@LaunchedEffect
        val previous = DayPlannerState.currentDayModel
        val model = DayPlannerState.buildModel(
            dateStr = selectedDate,
            events = eventsForDay,
            tasks = currentTasks,
            pendingPastDueTasks = pendingPastDueTasks
        )
        DayPlannerState.currentDayModel = model
        if (PlannerNavigationState.mode == PlannerViewMode.Day && !dayModelVisuallyEqual(previous, model)) {
            DrawCanvas.forceUpdate.emit(null)
        }
    }
}

private fun dayModelVisuallyEqual(a: DayPlannerModel?, b: DayPlannerModel): Boolean {
    if (a == null) return false
    if (a.dateStr != b.dateStr || a.isTuesday != b.isTuesday) return false
    if (a.scheduleRows.size != b.scheduleRows.size ||
        a.taskRows.size != b.taskRows.size ||
        a.pendingTasks.size != b.pendingTasks.size
    ) return false
    val scheduleEqual = a.scheduleRows.indices.all { i ->
        val sa = a.scheduleRows[i]
        val sb = b.scheduleRows[i]
        sa.timeText == sb.timeText &&
            sa.title == sb.title &&
            sa.event.colorHex == sb.event.colorHex &&
            sa.event.isAllDay == sb.event.isAllDay
    }
    if (!scheduleEqual) return false
    val tasksEqual = a.taskRows.indices.all { i ->
        val ta = a.taskRows[i]
        val tb = b.taskRows[i]
        ta.title == tb.title && ta.isCompleted == tb.isCompleted && ta.task.priority == tb.task.priority
    }
    if (!tasksEqual) return false
    return a.pendingTasks.indices.all { i ->
        val pa = a.pendingTasks[i]
        val pb = b.pendingTasks[i]
        pa.title == pb.title && pa.dueOrDayDate == pb.dueOrDayDate && pa.priority == pb.priority
    }
}

/**
 * Transparent touch overlay over the Full-Page Day View canvas:
 * - Ignores [PointerType.Stylus] and [PointerType.Eraser] so the user can write with zero lag
 *   anywhere over the Day Page (including over the Schedule, Tasks, and Tuesday/Notes sections).
 * - Handles finger taps ([PointerType.Touch]) in the Top 25% Dashboard:
 *   - Left column (`TODAY'S SCHEDULE`): opens the tapped event's management popup ([MainScreenRequest.ShowEvent]).
 *   - Right column (`GOOGLE TASKS`): tapping a checkbox toggles task completion; tapping the task title
 *     or `[>]` opens the Day Task Management Popup.
 */
@Composable
fun DayPlannerTouchOverlay(
    dayModel: DayPlannerModel?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val checkboxZoneWidthPx = remember(density) { with(density) { 48.dp.toPx() } }
    val scope = rememberCoroutineScope()
    val currentModelState = rememberUpdatedState(dayModel)
    val taskRepository = remember { TaskRepository(context.applicationContext) }
    var managingTaskRow by remember { mutableStateOf<DayTaskRow?>(null) }
    var showPendingTasksPopup by remember { mutableStateOf(false) }
    var reopenPendingAfterManage by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .plannerFingerTap { upPos, overlaySize ->
                val widthPx = overlaySize.width.toFloat()
                val heightPx = overlaySize.height.toFloat()
                val dashboardBottomY = DayPlannerCanvasRenderer.dashboardBottomY(heightPx)
                val rowsTopY = DayPlannerCanvasRenderer.SECTION_HEADER_HEIGHT_PX

                // Only intercept finger taps inside the Top Dashboard rows
                if (upPos.y < rowsTopY || upPos.y > dashboardBottomY || widthPx <= 0f) {
                    return@plannerFingerTap
                }

                val rowsAreaHeight = (dashboardBottomY - rowsTopY - 4f).coerceAtLeast(50f)
                val rowHeight = rowsAreaHeight / DayPlannerCanvasRenderer.DASHBOARD_MAX_ROWS
                val rowIndex = ((upPos.y - rowsTopY) / rowHeight).toInt()
                    .coerceIn(0, DayPlannerCanvasRenderer.DASHBOARD_MAX_ROWS - 1)

                val midX = widthPx * 0.5f
                val model = currentModelState.value ?: return@plannerFingerTap

                if (upPos.x < midX) {
                    // Left column: TODAY'S SCHEDULE
                    val scheduleRow = model.scheduleRows.getOrNull(rowIndex) ?: return@plannerFingerTap
                    DrawCanvas.forceUnfreeze()
                    MainScreenRequests.request(MainScreenRequest.ShowEvent(scheduleRow.event))
                } else {
                    // Right column: GOOGLE TASKS
                    val hasPendingEntry = model.pendingTasks.isNotEmpty()
                    if (hasPendingEntry && rowIndex == 0) {
                        DrawCanvas.forceUnfreeze()
                        showPendingTasksPopup = true
                        return@plannerFingerTap
                    }

                    val taskIndex = if (hasPendingEntry) rowIndex - 1 else rowIndex
                    val taskRow = model.taskRows.getOrNull(taskIndex) ?: return@plannerFingerTap
                    DrawCanvas.forceUnfreeze()
                    val checkboxZoneRightX = midX + checkboxZoneWidthPx
                    if (upPos.x <= checkboxZoneRightX) {
                        // Toggle task completion directly
                        val targetTask = taskRow.task
                        val nextCompleted = !targetTask.isCompleted
                        scope.launch(Dispatchers.IO) {
                            taskRepository.setCompleted(targetTask.id, nextCompleted)
                            MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                        }
                    } else {
                        // Open Task Management Popup
                        reopenPendingAfterManage = false
                        managingTaskRow = taskRow
                    }
                }
            }
    )

    if (showPendingTasksPopup) {
        PendingTasksPopup(
            pendingTasks = dayModel?.pendingTasks.orEmpty(),
            taskRepository = taskRepository,
            onManageTask = { item ->
                showPendingTasksPopup = false
                reopenPendingAfterManage = true
                managingTaskRow = DayTaskRow(
                    task = item.task,
                    title = item.title,
                    isCompleted = item.task.isCompleted
                )
            },
            onDismiss = { showPendingTasksPopup = false }
        )
    }

    managingTaskRow?.let { taskRow ->
        DayTaskManagePopup(
            taskRow = taskRow,
            taskRepository = taskRepository,
            onDismiss = {
                managingTaskRow = null
                if (reopenPendingAfterManage) {
                    reopenPendingAfterManage = false
                    showPendingTasksPopup = true
                }
            }
        )
    }
}

/**
 * E-Ink Task Management Popup opened when tapping a task row (`[>]`) in the Full-Page Day View.
 * Allows editing task text, toggling completion, setting priority, moving to tomorrow/next week, or deleting.
 */
@Composable
private fun DayTaskManagePopup(
    taskRow: DayTaskRow,
    taskRepository: TaskRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val task = taskRow.task
    var editedText by remember(task.id) { mutableStateOf(task.typedText ?: taskRow.title) }
    var selectedPriority by remember(task.id) { mutableStateOf(task.priority) }
    var isCompleted by remember(task.id) { mutableStateOf(task.isCompleted) }

    // Pause raw drawing while modal popup is open
    androidx.compose.runtime.DisposableEffect(Unit) {
        DrawCanvas.acquireModalBlock("day_task_manage")
        onDispose {
            DrawCanvas.releaseModalBlock("day_task_manage")
        }
    }

    Popup(
        popupPositionProvider = ScreenCentre,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .background(EInkTheme.Colors.background, RoundedCornerShape(EInkTheme.Global.cornerRadius))
                .border(2.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(EInkTheme.Global.cornerRadius))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "MANAGE TASK",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = EInkTheme.Colors.primary
            )

            // Editable task title
            BasicTextField(
                value = editedText,
                onValueChange = { editedText = it.replace("\n", "") },
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = EInkTheme.Colors.primary
                ),
                cursorBrush = SolidColor(EInkTheme.Colors.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                    .background(Color.White, RoundedCornerShape(4.dp))
                    .padding(12.dp)
            )

            // Status & Priority row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Complete toggle button
                Row(
                    modifier = Modifier
                        .height(44.dp)
                        .border(1.5.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                        .background(
                            if (isCompleted) EInkTheme.Colors.primary else Color.White,
                            RoundedCornerShape(4.dp)
                        )
                        .noRippleClickable { isCompleted = !isCompleted }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = if (isCompleted) "Completed" else "Mark Complete",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isCompleted) Color.White else EInkTheme.Colors.primary
                    )
                }

                // Priority chips: None, A, B, C
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("" to "None", "A" to "A", "B" to "B", "C" to "C").forEach { (prio, label) ->
                        val active = selectedPriority == prio
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .border(1.5.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                                .background(
                                    if (active) EInkTheme.Colors.primary else Color.White,
                                    RoundedCornerShape(4.dp)
                                )
                                .noRippleClickable { selectedPriority = prio }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) Color.White else EInkTheme.Colors.primary
                            )
                        }
                    }
                }
            }

            // Quick Move Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val parsedDay = remember(task.dayDate) {
                    runCatching { LocalDate.parse(task.dayDate) }.getOrDefault(LocalDate.now())
                }
                val tomorrowDate = remember(parsedDay) { parsedDay.plusDays(1).toString() }
                val nextWeekDate = remember(parsedDay) { parsedDay.plusDays(7).toString() }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .border(1.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                        .noRippleClickable {
                            scope.launch(Dispatchers.IO) {
                                val canvasH = GlobalAppSettings.tasksCanvasHeight.takeIf { it > 0f } ?: 1200f
                                taskRepository.moveTaskWithStrokes(task, tomorrowDate, 0, canvasH, context)
                                MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                                SnackState.globalSnackFlow.tryEmit(
                                    SnackConf(text = "Moved task to tomorrow ($tomorrowDate)", duration = SnackConf.DURATION_QUICK)
                                )
                                withContext(Dispatchers.Main) { onDismiss() }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                ) {
                    Text("Move", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = EInkTheme.Colors.primary)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = EInkTheme.Colors.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text("Tomorrow", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = EInkTheme.Colors.primary)
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .border(1.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                        .noRippleClickable {
                            scope.launch(Dispatchers.IO) {
                                val canvasH = GlobalAppSettings.tasksCanvasHeight.takeIf { it > 0f } ?: 1200f
                                taskRepository.moveTaskWithStrokes(task, nextWeekDate, 0, canvasH, context)
                                MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                                SnackState.globalSnackFlow.tryEmit(
                                    SnackConf(text = "Moved task to +7 days ($nextWeekDate)", duration = SnackConf.DURATION_QUICK)
                                )
                                withContext(Dispatchers.Main) { onDismiss() }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                ) {
                    Text("Move", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = EInkTheme.Colors.primary)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = EInkTheme.Colors.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text("Next Week", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = EInkTheme.Colors.primary)
                }
            }

            // Footer: Delete | Cancel | Save
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .border(1.5.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                        .noRippleClickable {
                            scope.launch(Dispatchers.IO) {
                                val canvasH = GlobalAppSettings.tasksCanvasHeight.takeIf { it > 0f } ?: 1200f
                                taskRepository.clearTaskSlot(task, canvasH)
                                MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                                withContext(Dispatchers.Main) { onDismiss() }
                            }
                        }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Delete", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = EInkTheme.Colors.primary)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .border(1.5.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                            .noRippleClickable { onDismiss() }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Cancel", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = EInkTheme.Colors.primary)
                    }

                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .background(EInkTheme.Colors.primary, RoundedCornerShape(4.dp))
                            .noRippleClickable {
                                val cleanTitle = editedText.trim()
                                scope.launch(Dispatchers.IO) {
                                    val canvasH = GlobalAppSettings.tasksCanvasHeight.takeIf { it > 0f } ?: 1200f
                                    if (cleanTitle.isNotEmpty()) {
                                        taskRepository.setTypedText(task.id, cleanTitle)
                                    }
                                    taskRepository.setCompleted(task.id, isCompleted)
                                    taskRepository.setPriority(task.id, selectedPriority, canvasH)
                                    MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                                    withContext(Dispatchers.Main) { onDismiss() }
                                }
                            }
                            .padding(horizontal = 22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Save", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Popup dialog showing all past-due (pending) incomplete Google/Tablet tasks.
 * Lets the user mark tasks complete, move any task directly to Today, or edit/delete it.
 */
@Composable
private fun PendingTasksPopup(
    pendingTasks: List<PendingTaskRow>,
    taskRepository: TaskRepository,
    onManageTask: (PendingTaskRow) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    val todayStr = remember(today) { today.toString() }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        DrawCanvas.acquireModalBlock("pending_tasks_popup")
        onDispose {
            DrawCanvas.releaseModalBlock("pending_tasks_popup")
        }
    }

    Popup(
        popupPositionProvider = ScreenCentre,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .background(EInkTheme.Colors.background, RoundedCornerShape(EInkTheme.Global.cornerRadius))
                .border(2.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(EInkTheme.Global.cornerRadius))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "PENDING TASKS (PAST DUE)",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = EInkTheme.Colors.primary
                    )
                    if (pendingTasks.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .background(Color(0xFFFEF3C7), RoundedCornerShape(6.dp))
                                .border(1.dp, Color(0xFFD97706), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${pendingTasks.size}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF92400E)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .border(1.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                        .noRippleClickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = EInkTheme.Colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (pendingTasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No pending past-due tasks.",
                        fontSize = 16.sp,
                        color = EInkTheme.Colors.darkGray
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 500.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(pendingTasks, key = { it.task.id }) { item ->
                        val parsedDue = remember(item.dueOrDayDate) {
                            runCatching { LocalDate.parse(item.dueOrDayDate) }.getOrNull()
                        }
                        val overdueLabel = remember(parsedDue, today, item.dueOrDayDate) {
                            if (parsedDue == null) {
                                item.dueOrDayDate
                            } else {
                                val daysOverdue = ChronoUnit.DAYS.between(parsedDue, today).coerceAtLeast(1)
                                "${dateFormatter.format(parsedDue)} (${daysOverdue}d overdue)"
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.5.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(6.dp))
                                .background(Color.White, RoundedCornerShape(6.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Checkbox to mark complete immediately (44.dp touch target around crisp 28.dp box)
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .noRippleClickable {
                                        scope.launch(Dispatchers.IO) {
                                            taskRepository.setCompleted(item.task.id, true)
                                            MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .border(2.dp, Color(0xFF059669), RoundedCornerShape(5.dp))
                                        .background(Color.White, RoundedCornerShape(5.dp))
                                )
                            }

                            // Task title & overdue date (tap to manage/edit)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .noRippleClickable { onManageTask(item) },
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (item.priority.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .background(EInkTheme.Colors.primary, RoundedCornerShape(3.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = item.priority,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = EInkTheme.Colors.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = overdueLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFFB45309)
                                )
                            }

                            // Quick button to move task to Today
                            Row(
                                modifier = Modifier
                                    .height(44.dp)
                                    .border(1.dp, EInkTheme.Colors.borderStrong, RoundedCornerShape(4.dp))
                                    .noRippleClickable {
                                        scope.launch(Dispatchers.IO) {
                                            val canvasH = GlobalAppSettings.tasksCanvasHeight.takeIf { it > 0f } ?: 1200f
                                            val res = taskRepository.moveTaskWithStrokes(item.task, todayStr, 0, canvasH, context)
                                            if (res.success) {
                                                MainScreenRequests.request(MainScreenRequest.ReloadTasks)
                                                SnackState.globalSnackFlow.tryEmit(
                                                    SnackConf(
                                                        text = "Moved task to today ($todayStr)",
                                                        duration = SnackConf.DURATION_QUICK
                                                    )
                                                )
                                            } else {
                                                SnackState.globalSnackFlow.tryEmit(
                                                    SnackConf(
                                                        text = "Could not move task to today",
                                                        duration = SnackConf.DURATION_QUICK
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = EInkTheme.Colors.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Today",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = EInkTheme.Colors.primary
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .background(EInkTheme.Colors.primary, RoundedCornerShape(4.dp))
                        .noRippleClickable { onDismiss() }
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Close", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}
