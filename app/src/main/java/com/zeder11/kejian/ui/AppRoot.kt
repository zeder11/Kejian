package com.zeder11.kejian.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarViewMonth
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.zeder11.kejian.data.AppUpdateChecker
import com.zeder11.kejian.data.BackgroundImageStorage
import com.zeder11.kejian.data.BackgroundScope
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.reminder.ReminderScheduler
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class DetailRequest(
    val course: CourseEntity,
    val session: SessionEntity?,
    val date: LocalDate?
)

@Composable
fun AppRoot(
    viewModel: AppViewModel,
    initialShortcutUrl: String? = null,
    onConsumeShortcutUrl: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsState()
    val updatesEnabled = AppUpdateChecker.isEnabledForBuild()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    runCatching { ReminderScheduler.syncIfWindowStale(context) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var snackbarJob by remember { mutableStateOf<Job?>(null) }
    var editorVisible by remember { mutableStateOf(false) }
    var editingCourse by remember { mutableStateOf<CourseEntity?>(null) }
    var initialCourseKind by remember { mutableStateOf(CourseKind.SCHEDULED) }
    var initialSlot by remember { mutableStateOf<SessionInput?>(null) }
    var detailRequest by remember { mutableStateOf<DetailRequest?>(null) }
    var overrideManagerVisible by remember { mutableStateOf(false) }
    var overrideInitialDate by remember { mutableStateOf<LocalDate?>(null) }
    var examEditorVisible by remember { mutableStateOf(false) }
    var editingExam by remember { mutableStateOf<ExamEntity?>(null) }
    var portalInitialUrl by remember { mutableStateOf<String?>(null) }
    var portalRecoveringEcard by remember { mutableStateOf(false) }
    var portalGuidedTask by remember { mutableStateOf<GuidedPortalTask?>(null) }
    var payCodeDialogVisible by remember { mutableStateOf(false) }
    var gradeEditorVisible by remember { mutableStateOf(false) }
    var editingGrade by remember { mutableStateOf<GradeEntity?>(null) }
    var editingActivity by remember { mutableStateOf<CampusActivityEntity?>(null) }

    if (updatesEnabled) {
        LaunchedEffect(viewModel, lifecycleOwner) {
            lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            viewModel.startAutomaticUpdateCheck()
        }
    }

    LaunchedEffect(initialShortcutUrl) {
        if (!initialShortcutUrl.isNullOrBlank()) {
            when {
                initialShortcutUrl == "shortcut://week" -> viewModel.openCurrentWeekTab()
                initialShortcutUrl == "shortcut://today" -> viewModel.selectTab(0)
                initialShortcutUrl == SitPortalUrls.ECARD_QRCODE && EcardPaymentCodeClient.hasKey() ->
                    payCodeDialogVisible = true
                else -> {
                    if (initialShortcutUrl != SitPortalUrls.ECARD_QRCODE) viewModel.selectTab(2)
                    portalRecoveringEcard = false
                    portalGuidedTask = null
                    portalInitialUrl = initialShortcutUrl
                }
            }
            onConsumeShortcutUrl()
        }
    }

    val message: (String) -> Unit = {
        snackbarJob?.cancel()
        snackbar.currentSnackbarData?.dismiss()
        snackbarJob = scope.launch {
            snackbar.showSnackbar(it)
        }
    }
    val openPortal: (String) -> Unit = { url ->
        portalRecoveringEcard = false
        portalGuidedTask = null
        portalInitialUrl = url.ifBlank { SitPortalUrls.EPORTAL_HOME }
    }
    val openGuidedPortal: (GuidedPortalTask) -> Unit = { task ->
        portalRecoveringEcard = false
        portalGuidedTask = task
        portalInitialUrl = task.entryUrl
    }
    val recoverEcard: () -> Unit = {
        portalRecoveringEcard = false
        portalGuidedTask = GuidedPortalTask.ECARD_SYNC
        portalInitialUrl = SitPortalUrls.EPORTAL_HOME
    }
    val openGradeEditor: (GradeEntity?) -> Unit = { grade ->
        editingGrade = grade
        gradeEditorVisible = true
    }
    val editCourse: (CourseEntity?) -> Unit = {
        editingCourse = it
        initialCourseKind = it?.kind ?: CourseKind.SCHEDULED
        initialSlot = null
        editorVisible = true
    }
    val openNewOnlineCourse: () -> Unit = {
        editingCourse = null
        initialCourseKind = CourseKind.ONLINE
        initialSlot = null
        editorVisible = true
    }
    val openOccurrenceDetail: (CourseEntity, SessionEntity?, LocalDate?) -> Unit = { course, session, date ->
        detailRequest = DetailRequest(course, session, date)
    }
    val openOverrides: (LocalDate?) -> Unit = { initialDate ->
        overrideInitialDate = initialDate
        overrideManagerVisible = true
    }
    val openExamEditor: (ExamEntity?) -> Unit = { exam ->
        editingExam = exam
        examEditorVisible = true
    }
    val openEmptySlot: (Int, Int, Int) -> Unit = { weekday, startPeriod, endPeriod ->
        editingCourse = null
        initialCourseKind = CourseKind.SCHEDULED
        initialSlot = SessionInput(
            weekday = weekday,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weekType = WeekType.ALL,
            weekText = "1-${state.settings.totalWeeks}"
        )
        editorVisible = true
    }

    val appearance = state.appearanceSettings
    val bgBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = appearance.backgroundImagePath,
        key2 = appearance.customBackgroundEnabled
    ) {
        value = if (appearance.customBackgroundEnabled && appearance.backgroundImagePath.isNotBlank()) {
            withContext(Dispatchers.IO) {
                BackgroundImageStorage.loadBackgroundBitmap(appearance.backgroundImagePath)?.asImageBitmap()
            }
        } else {
            null
        }
    }
    val bgActive = appearance.customBackgroundEnabled &&
        bgBitmap != null &&
        (appearance.backgroundScope == BackgroundScope.ALL_TABS || state.selectedTab == 0 || state.selectedTab == 1)
    val effectiveCardAlpha = if (bgActive) appearance.cardAlpha.coerceIn(0.65f, 1f) else 1f

    CompositionLocalProvider(LocalCardAlpha provides effectiveCardAlpha) {
    Box(Modifier.fillMaxSize()) {
        val loadedBg = bgBitmap
        if (bgActive && loadedBg != null) {
            Image(
                bitmap = loadedBg,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = appearance.backgroundDimAlpha.coerceIn(0.15f, 0.85f)))
            )
        }
    Scaffold(
        containerColor = if (bgActive) Color.Transparent else MaterialTheme.colorScheme.background,
        snackbarHost = { if (detailRequest == null) SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(
                containerColor = if (bgActive) {
                    MaterialTheme.colorScheme.surface.copy(alpha = (effectiveCardAlpha + 0.06f).coerceAtMost(0.96f))
                } else {
                    MaterialTheme.colorScheme.surface
                }
            ) {
                val items = listOf(
                    Triple("今日", Icons.Filled.Today, "今日课程"),
                    Triple("课表", Icons.Filled.CalendarViewMonth, "每周课表"),
                    Triple("校园", Icons.Filled.AccountBalanceWallet, "校园生活"),
                    Triple("我的", Icons.Filled.Person, "课程与设置")
                )
                items.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = state.selectedTab == index,
                        onClick = { viewModel.selectTab(index) },
                        icon = { Icon(item.second, contentDescription = item.third) },
                        label = { Text(item.first) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            if (state.selectedTab == 1 && !state.loading) {
                FloatingActionButton(onClick = { editCourse(null) }) {
                    Icon(Icons.Filled.Add, contentDescription = "添加课程")
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                when (state.selectedTab) {
                    0 -> TodayScreen(
                        state = state,
                        onCourseOccurrence = openOccurrenceDetail,
                        onShowWeek = { viewModel.selectTab(1) },
                        onEditExam = openExamEditor,
                        onManageOverrides = openOverrides,
                        onEditCourse = editCourse,
                        onAddOnlineCourse = openNewOnlineCourse,
                        onToggleCourseTodo = viewModel::toggleCourseTodo,
                        onOpenCourseById = { courseId ->
                            state.courses.firstOrNull { it.id == courseId }?.let { target ->
                                detailRequest = DetailRequest(target, null, null)
                            }
                        },
                        onOpenPayCode = {
                            if (EcardPaymentCodeClient.hasKey()) {
                                payCodeDialogVisible = true
                            } else {
                                openPortal(SitPortalUrls.ECARD_QRCODE)
                            }
                        },
                        onOpenPortal = openPortal,
                        onImportScheduleGuided = { openGuidedPortal(GuidedPortalTask.JWXT_SCHEDULE) },
                        onEditActivity = { editingActivity = it }
                    )
                    1 -> WeekScreen(
                        state = state,
                        onWeek = viewModel::selectWeek,
                        onCourseOccurrence = openOccurrenceDetail,
                        onEmptySlot = openEmptySlot,
                        onManageOverrides = openOverrides,
                        onEditExam = openExamEditor,
                        onOpenPortal = openPortal,
                        onImportScheduleGuided = { openGuidedPortal(GuidedPortalTask.JWXT_SCHEDULE) },
                        onSyncJwxtAllGuided = { openGuidedPortal(GuidedPortalTask.JWXT_ALL) },
                        onEditCourse = editCourse,
                        onAddOnlineCourse = openNewOnlineCourse,
                        onUpdateAppearance = { updated ->
                            scope.launch { viewModel.saveAppearanceSettings(updated) }
                        },
                        onMessage = message,
                        onEditActivity = { editingActivity = it }
                    )
                    2 -> CampusScreen(
                        state = state,
                        viewModel = viewModel,
                        onOpenPortal = openPortal,
                        onOpenGuidedPortal = openGuidedPortal,
                        onRecoverEcard = recoverEcard,
                        onEditGrade = openGradeEditor,
                        message = message
                    )
                    else -> MyScreen(
                        state = state,
                        viewModel = viewModel,
                        onCourse = editCourse,
                        onEditExam = openExamEditor,
                        onManageOverrides = openOverrides,
                        message = message
                    )
                }
            }
        }
    }

    detailRequest?.let { req ->
        val course = state.courses.firstOrNull { it.id == req.course.id } ?: req.course
        val courseSessions = state.sessions.filter { it.courseId == course.id }
        val activeException = if (req.date != null && req.session != null) {
            state.sessionExceptions.firstOrNull { it.date == req.date.toString() && it.sessionId == req.session.id }
        } else {
            null
        }
        val courseTodos = state.courseTodos.filter { it.courseId == course.id }
        CourseDetailSheet(
            course = course,
            sessions = courseSessions,
            periods = state.settings.periods,
            selectedDate = req.date,
            selectedSession = req.session,
            sessionException = activeException,
            courseTodos = courseTodos,
            onSaveTodo = { title, dueDate, existing ->
                viewModel.saveCourseTodo(course.id, title, dueDate, existing)
            },
            onToggleTodo = viewModel::toggleCourseTodo,
            onDeleteTodo = viewModel::deleteCourseTodo,
            onCancelSingleSession = {
                if (req.date != null && req.session != null) {
                    viewModel.cancelSingleSession(req.date, req.session.id)
                    detailRequest = null
                    message("已设为 ${req.date.monthValue}月${req.date.dayOfMonth}日停课，可在「调休」中恢复")
                }
            },
            onChangeSingleLocation = { newLoc ->
                if (req.date != null && req.session != null) {
                    viewModel.saveSessionLocationOverride(req.date, req.session.id, newLoc)
                    message(if (newLoc.isBlank()) "已恢复默认教室" else "当日教室已临时改至 ${newLoc.trim()}")
                }
            },
            onDismiss = { detailRequest = null },
            onEdit = {
                detailRequest = null
                editCourse(course)
            }
        )
    }

    if (overrideManagerVisible) {
        ScheduleOverridesDialog(
            state = state,
            initialEditDate = overrideInitialDate,
            onDismiss = { overrideManagerVisible = false },
            onSaveOverride = viewModel::saveDayOverride,
            onImportSit2026Fall = viewModel::importSit2026FallOverrides,
            onDeleteOverride = viewModel::deleteDayOverride,
            onDeleteSessionException = viewModel::deleteSessionException,
            message = message
        )
    }

    if (examEditorVisible) {
        ExamEditorDialog(
            exam = editingExam,
            courses = state.courses,
            settings = state.settings,
            onDismiss = { examEditorVisible = false },
            onSave = { input ->
                val result = viewModel.saveExam(input)
                if (result.isSuccess) {
                    examEditorVisible = false
                    val base = if (editingExam == null) "考试已添加" else "考试已保存"
                    if (state.reminderSettings.examReminderEnabled && !ReminderScheduler.canPostNotifications(context)) {
                        message("$base（如需考前弹窗，请在「我的 → 提醒」开启通知权限）")
                    } else {
                        message(base)
                    }
                }
                result
            },
            onDelete = {
                editingExam?.let { viewModel.deleteExam(it.id) }
                examEditorVisible = false
                message("考试已删除")
            }
        )
    }

    if (editorVisible) {
        CourseEditorDialog(
            course = editingCourse,
            initialSession = initialSlot,
            initialKind = editingCourse?.kind ?: initialCourseKind,
            allSessions = state.sessions,
            periodCount = state.settings.periods.size,
            totalWeeks = state.settings.totalWeeks,
            onDismiss = { editorVisible = false },
            onSave = { input ->
                val result = viewModel.saveCourse(input)
                if (result.isSuccess) {
                    editorVisible = false
                    message(if (editingCourse == null) "课程已添加" else "课程已保存")
                }
                result
            },
            onDelete = {
                editingCourse?.let { viewModel.deleteCourse(it.id) }
                editorVisible = false
                message("课程已删除")
            }
        )
    }

    portalInitialUrl?.let { startUrl ->
        key(startUrl, portalGuidedTask) {
            SitPortalDialog(
                initialUrl = startUrl,
                recoverEcard = portalRecoveringEcard,
                guidedTask = portalGuidedTask,
                state = state,
                viewModel = viewModel,
                onDismiss = {
                    val shouldRefreshEcard = startUrl != SitPortalUrls.ECARD_QRCODE &&
                        startUrl.contains("ecard.sit.edu.cn", ignoreCase = true)
                    portalInitialUrl = null
                    portalRecoveringEcard = false
                    portalGuidedTask = null
                    if (shouldRefreshEcard) {
                        scope.launch { viewModel.syncEcardDirect(auto = true, force = true) }
                    }
                },
                message = message,
                snackbarHostState = snackbar
            )
        }
    }
    if (payCodeDialogVisible) {
        PaymentCodeDialog(
            onDismiss = { payCodeDialogVisible = false },
            message = message,
            defaultStudentId = state.campusProfile.studentId,
            onOpenWebPayCode = { openPortal(SitPortalUrls.ECARD_QRCODE) },
            readSessionEpoch = viewModel::readEcardSessionEpoch,
            onTokenRefreshed = viewModel::onPaymentTokenRefreshed,
            onCredentialsCleared = viewModel::clearEcardPaymentSession
        )
    }
    }

    if (gradeEditorVisible) {
        GradeEditorDialog(
            grade = editingGrade,
            gpaScale = state.campusProfile.gpaScale,
            onDismiss = { gradeEditorVisible = false },
            onSave = { input ->
                val result = viewModel.saveGrade(input)
                if (result.isSuccess) {
                    gradeEditorVisible = false
                    message(if (editingGrade == null) "成绩已添加" else "成绩已保存")
                }
                result
            },
            onDelete = {
                editingGrade?.let { viewModel.deleteGrade(it.id) }
                gradeEditorVisible = false
                message("成绩已删除")
            }
        )
    }

    editingActivity?.let { targetActivity ->
        CampusActivityEditorDialog(
            initial = targetActivity,
            state = state,
            onDismiss = { editingActivity = null },
            onDelete = {
                viewModel.deleteCampusActivity(targetActivity.id)
                message("已删除校园活动「${targetActivity.title}」")
            },
            onSave = { id, title, category, subCategory, dateText, startTimeText, endTimeText, location, expectedCreditsText, showInSchedule, reminderEnabled, remindEvaluate, schoolStatus, note ->
                viewModel.saveCampusActivity(
                    id = id,
                    title = title,
                    category = category,
                    subCategory = subCategory,
                    dateText = dateText,
                    startTimeText = startTimeText,
                    endTimeText = endTimeText,
                    location = location,
                    expectedCreditsText = expectedCreditsText,
                    showInSchedule = showInSchedule,
                    reminderEnabled = reminderEnabled,
                    remindEvaluate = remindEvaluate,
                    schoolStatus = schoolStatus,
                    note = note
                ).also { res ->
                    if (res.isSuccess) message("校园活动已保存")
                }
            }
        )
    }
    }

    if (updatesEnabled && !state.loading && !payCodeDialogVisible && portalInitialUrl == null &&
        !editorVisible && detailRequest == null && !examEditorVisible && !overrideManagerVisible &&
        !gradeEditorVisible && editingActivity == null
    ) {
        val availableUpdate by viewModel.availableUpdate.collectAsState()
        availableUpdate?.let { info ->
            AppUpdateDialog(
                info = info,
                onIgnore = { viewModel.ignoreUpdateVersion(info.versionName, message) },
                onDismiss = viewModel::dismissUpdateDialog,
                onDownload = {
                    val opened = openAppUpdateUrl(context, info.apkDownloadUrl ?: info.releasePageUrl)
                    viewModel.dismissUpdateDialog()
                    if (!opened) {
                        message("无法打开浏览器，请安装或启用浏览器后重试。")
                    }
                }
            )
        }
    }
}
