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
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import com.zeder11.kejian.data.AppUpdateChecker
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.data.BackgroundImageStorage
import com.zeder11.kejian.data.BackgroundScope
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.reminder.ReminderScheduler
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal data class DetailRequest(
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
    val state by remember(viewModel, lifecycleOwner) {
        viewModel.state.flowWithLifecycle(lifecycleOwner.lifecycle, Lifecycle.State.STARTED)
    }.collectAsState(initial = UiState())
    val tabState = rememberSaveableStateHolder()
    var tabReselect by remember { mutableIntStateOf(0) }
    var campusEditing by remember { mutableStateOf(false) }
    var jumpToExams by rememberSaveable { mutableStateOf(false) }
    var examsFromToday by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = examsFromToday && state.selectedTab == 3) {
        examsFromToday = false
        jumpToExams = false
        viewModel.selectTab(0)
    }
    val updatesEnabled = AppUpdateChecker.isEnabledForBuild()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !state.loading) {
                scope.launch {
                    runCatching { ReminderScheduler.syncIfWindowStale(context) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var snackbarJob by remember { mutableStateOf<Job?>(null) }
    val editors = composeViewModel<RootEditors>()
    val editing = editors.active != null
    val activeEditor = if (state.loading) null else editors.active

    var portalInitialUrl by remember { mutableStateOf<String?>(null) }
    var portalRecoveringEcard by remember { mutableStateOf(false) }
    var portalGuidedTask by remember { mutableStateOf<GuidedPortalTask?>(null) }
    var payCodeDialogVisible by remember { mutableStateOf(false) }

    if (updatesEnabled) {
        LaunchedEffect(viewModel, lifecycleOwner) {
            lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            viewModel.startAutomaticUpdateCheck()
        }
    }

    LaunchedEffect(initialShortcutUrl, campusEditing, editing) {
        if (campusEditing || editing) return@LaunchedEffect
        if (!initialShortcutUrl.isNullOrBlank()) {
            jumpToExams = false
            examsFromToday = false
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
    suspend fun deleteEntry(draft: EditorDraft, success: String, remove: suspend () -> Unit): Result<Unit> =
        editors.save(draft) {
            try {
                remove()
                Result.success(Unit)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Result.failure(IllegalStateException("删除失败，请重试"))
            }
        }.onSuccess { message(success) }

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
        editors.open(GradeDraft(grade, state.campusProfile.gpaScale))
    }
    fun openCourse(course: CourseEntity?, kind: CourseKind, slot: SessionInput? = null, makeupHint: String? = null) {
        editors.open(CourseDraft(course, slot, kind, state.sessions, state.settings.periods.size, state.settings.totalWeeks, makeupHint))
    }
    val editCourse: (CourseEntity?) -> Unit = { openCourse(it, it?.kind ?: CourseKind.SCHEDULED) }
    val openNewOnlineCourse: () -> Unit = { openCourse(null, CourseKind.ONLINE) }
    val openOccurrenceDetail: (CourseEntity, SessionEntity?, LocalDate?) -> Unit = { course, session, date ->
        editors.changeDetail(null, DetailRequest(course, session, date))
    }
    val openOverrides: (LocalDate?) -> Unit = open@{ initialDate ->
        if (editors.active != null || editors.detail != null || editors.showOverrides) return@open
        editors.showOverrides = true
        if (initialDate != null) {
            val current = state.dayOverrides.firstOrNull { it.date == initialDate.toString() }
            editors.open(OverrideDraft(initialDate, current, state.settings))
        }
    }
    val openExamEditor: (ExamEntity?) -> Unit = { editors.open(ExamDraft(it)) }
    val openEmptySlot: (SessionInput, String?) -> Unit = { slot, makeupHint ->
        openCourse(null, CourseKind.SCHEDULED, slot, makeupHint)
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
            // Protect text drawn directly over the image, particularly the title and status bar.
            val background = MaterialTheme.colorScheme.background
            val alpha = appearance.backgroundDimAlpha.coerceIn(0.15f, 0.85f)
            val header = background.copy(alpha = alpha.coerceAtLeast(0.80f))
            val fadeEnd = with(LocalDensity.current) { 144.dp.toPx() }
            val scrim = remember(background, alpha, fadeEnd) {
                Brush.verticalGradient(
                    0f to header, 0.48f to header, 1f to background.copy(alpha = alpha),
                    endY = fadeEnd
                )
            }
            Box(Modifier.fillMaxSize().background(scrim))
        }
    Scaffold(
        containerColor = if (bgActive) Color.Transparent else MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { if (editors.detail == null) SnackbarHost(snackbar) },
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
                        onClick = {
                            jumpToExams = false
                            examsFromToday = false
                            when {
                                state.selectedTab != index -> viewModel.selectTab(index)
                                index == 1 -> viewModel.openCurrentWeekTab()
                                else -> tabReselect++
                            }
                        },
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
                tabState.SaveableStateProvider(state.selectedTab) {
                    when (state.selectedTab) {
                        0 -> TodayScreen(
                            state = state,
                            tabReselect = tabReselect,
                            onCourseOccurrence = openOccurrenceDetail,
                            onShowWeek = viewModel::openCurrentWeekTab,
                            onShowExams = {
                                jumpToExams = true
                                examsFromToday = true
                                viewModel.selectTab(3)
                            },
                            onEditExam = openExamEditor,
                            onManageOverrides = openOverrides,
                            onEditCourse = editCourse,
                            onAddOnlineCourse = openNewOnlineCourse,
                            onToggleCourseTodo = viewModel::toggleCourseTodo,
                            onOpenCourseById = { courseId ->
                                state.courses.firstOrNull { it.id == courseId }?.let { target ->
                                    editors.changeDetail(null, DetailRequest(target, null, null))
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
                            onEditActivity = { editors.open(ActivityDraft(it)) }
                        )
                        1 -> WeekScreen(
                            state = state,
                            onWeek = viewModel::selectWeek,
                            onWeekSettled = viewModel::recordSettledWeek,
                            onCurrentWeek = viewModel::openCurrentWeekTab,
                            onCourseOccurrence = openOccurrenceDetail,
                            onEmptySlot = openEmptySlot,
                            onManageOverrides = openOverrides,
                            onEditExam = openExamEditor,
                            onOpenPortal = openPortal,
                            onImportScheduleGuided = { openGuidedPortal(GuidedPortalTask.JWXT_SCHEDULE) },
                            onSyncJwxtAllGuided = { openGuidedPortal(GuidedPortalTask.JWXT_ALL) },
                            onEditCourse = editCourse,
                            onAddOnlineCourse = openNewOnlineCourse,
                            onUpdateAppearance = { change ->
                                scope.launch {
                                    viewModel.updateAppearance(change).onFailure { message("课表显示设置未能保存，请重试") }
                                }
                            },
                            onMessage = message,
                            onEditActivity = { editors.open(ActivityDraft(it)) }
                        )
                        2 -> CampusScreen(
                            state = state,
                            tabReselect = tabReselect,
                            viewModel = viewModel,
                            onOpenPortal = openPortal,
                            onOpenGuidedPortal = openGuidedPortal,
                            onRecoverEcard = recoverEcard,
                            onEditing = { campusEditing = it },
                            onEditGrade = openGradeEditor,
                            onEditActivity = { editors.open(ActivityDraft(it)) },
                            onEditRecord = { editors.open(SecondClassRecordDraft(it)) },
                            message = message
                        )
                        else -> MyScreen(
                            state = state,
                            tabReselect = tabReselect,
                            openExams = jumpToExams,
                            onExamsOpened = { jumpToExams = false },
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
    }

    if (!state.loading) editors.detail?.let { req ->
        val course = state.courses.firstOrNull { it.id == req.course.id } ?: req.course
        val courseSessions = state.sessions.filter { it.courseId == course.id }
        val activeException = if (req.date != null && req.session != null) {
            state.sessionExceptions.firstOrNull { it.date == req.date.toString() && it.sessionId == req.session.id }
        } else {
            null
        }
        val courseTodos = state.courseTodos.filter { it.courseId == course.id }
        val overlapping = remember(
            req, state.courses, state.sessions, state.settings, state.dayOverrides, state.sessionExceptions
        ) {
            if (req.date == null || req.session == null) emptyList() else {
                val occurrences = ScheduleLogic.planForDate(
                    req.date, state.courses, state.sessions, state.settings, state.dayOverrides, state.sessionExceptions
                ).occurrences
                val shown = occurrences.firstOrNull { it.session.id == req.session.id }
                if (shown == null) emptyList() else occurrences.filter {
                    it.session.id != shown.session.id && it.start < shown.end && shown.start < it.end
                }
            }
        }
        CourseDetailSheet(
            editors = editors,
            overlapping = overlapping,
            onSelectOverlap = { other ->
                editors.changeDetail(req, DetailRequest(other.course, other.session, req.date))
            },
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
                val result = viewModel.cancelSingleSession(requireNotNull(req.date), requireNotNull(req.session).id)
                result.onSuccess {
                    message("已设为 ${req.date.monthValue}月${req.date.dayOfMonth}日停课，可在「调休」中恢复")
                }
            },
            onChangeSingleLocation = { expected, newLoc ->
                viewModel.saveSessionLocationOverride(requireNotNull(req.date), requireNotNull(req.session).id, expected, newLoc)
            },
            onDismiss = { editors.changeDetail(req, null) },
            onEdit = {
                if (editors.changeDetail(req, null)) editCourse(course)
            }
        )
    }

    if (editors.showOverrides && !state.loading) {
        ScheduleOverridesDialog(
            state = state,
            editors = editors,
            onDismiss = { editors.showOverrides = false },
            onSaveOverride = viewModel::commitDayOverrides,
            onRestoreSession = viewModel::restoreSessionException
        )
    }

    if (activeEditor is ExamDraft) {
        ExamEditorDialog(
            draft = activeEditor,
            courses = state.courses,
            settings = state.settings,
            onDismiss = { editors.close(activeEditor) },
            onSave = { input ->
                val result = editors.save(activeEditor) { viewModel.saveExam(input) }
                if (result.isSuccess) {
                    val base = if (activeEditor.exam == null) "考试已添加" else "考试已保存"
                    if (state.reminderSettings.examReminderEnabled && !ReminderScheduler.canPostNotifications(context)) {
                        message("$base（如需考前弹窗，请在「我的 → 提醒」开启通知权限）")
                    } else {
                        message(base)
                    }
                }
                result
            },
            onDelete = {
                deleteEntry(activeEditor, "考试已删除") {
                    viewModel.deleteExam(checkNotNull(activeEditor.exam).id)
                }
            }
        )
    }

    if (activeEditor is CourseDraft) {
        CourseEditorDialog(
            draft = activeEditor,
            periodCount = state.settings.periods.size,
            totalWeeks = state.settings.totalWeeks,
            onDismiss = { editors.close(activeEditor) },
            onSave = { input ->
                val result = editors.save(activeEditor) { viewModel.saveCourse(input) }
                if (result.isSuccess) {
                    message(if (activeEditor.course == null) "课程已添加" else "课程已保存")
                }
                result
            },
            onDelete = {
                deleteEntry(activeEditor, "课程已删除") {
                    viewModel.deleteCourse(checkNotNull(activeEditor.course).id)
                }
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

    if (activeEditor is GradeDraft) {
        GradeEditorDialog(
            draft = activeEditor,
            gpaScale = state.campusProfile.gpaScale,
            onDismiss = { editors.close(activeEditor) },
            onSave = { input ->
                val result = editors.save(activeEditor) { viewModel.saveGrade(input) }
                if (result.isSuccess) {
                    message(if (activeEditor.grade == null) "成绩已添加" else "成绩已保存")
                }
                result
            },
            onDelete = {
                deleteEntry(activeEditor, "成绩已删除") {
                    viewModel.deleteGrade(checkNotNull(activeEditor.grade).id)
                }
            }
        )
    }

    if (activeEditor is SecondClassRecordDraft) {
        SecondClassRecordEditorDialog(
            initial = activeEditor.initial,
            rubric = state.secondClassConfig.rubric,
            draft = activeEditor,
            onDismiss = { editors.close(activeEditor) },
            onDelete = activeEditor.initial?.let { target ->
                {
                    deleteEntry(activeEditor, "已删除二课记录「${target.title}」") {
                        viewModel.deleteSecondClassRecord(target.id)
                    }
                }
            },
            onSave = { id, title, category, subCategory, creditsText, status, note ->
                editors.save(activeEditor) {
                    viewModel.saveSecondClassRecord(id, title, category, subCategory, creditsText, status, note = note)
                }.onSuccess { message("二课记录已保存") }
            }
        )
    }

    if (activeEditor is ActivityDraft) {
        val targetActivity = activeEditor.initial
        CampusActivityEditorDialog(
            initial = targetActivity,
            draft = activeEditor,
            state = state,
            onDismiss = { editors.close(activeEditor) },
            onDelete = targetActivity?.let { target ->
                {
                    deleteEntry(activeEditor, "已删除校园活动「${target.title}」") {
                        viewModel.deleteCampusActivity(target.id)
                    }
                }
            },
            onSave = { id, title, category, subCategory, dateText, startTimeText, endTimeText, location, expectedCreditsText, showInSchedule, reminderEnabled, remindEvaluate, schoolStatus, note ->
                editors.save(activeEditor) {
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
                    )
                }.also { res ->
                    if (res.isSuccess) message("校园活动已保存")
                }
            }
        )
    }
    }

    if (updatesEnabled && !state.loading && !payCodeDialogVisible && portalInitialUrl == null &&
        !editing && editors.detail == null && !editors.showOverrides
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
