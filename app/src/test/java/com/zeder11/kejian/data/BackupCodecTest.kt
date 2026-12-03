package com.zeder11.kejian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {
    @Test
    fun courseCodeAndTeachingClassRoundTripInV7BackupAndArchivedSemester() {
        val settings = SemesterSettings("2026-09-07")
        val course = CourseEntity(
            id = "c-metadata",
            name = "合成课程",
            portalSectionId = "section-id",
            courseCode = "001234",
            teachingClass = "合成教学班（跨专业合班）"
        )
        val sessions = listOf(SessionEntity("s-metadata", course.id, 1, 1, 2, weeks = listOf(1)))
        val archivePayload = ArchivedSemesterPayload(settings = settings, courses = listOf(course), sessions = sessions)
        val backup = BackupData(
            exportedAt = "2026-12-03T00:00:00Z",
            settings = settings,
            courses = listOf(course),
            sessions = sessions,
            archivedSemesters = listOf(
                ArchivedSemesterEntity(
                    id = "metadata-archive",
                    name = "测试归档",
                    firstWeekMonday = settings.firstWeekMonday,
                    totalWeeks = settings.totalWeeks,
                    courseCount = 1,
                    archivedAt = "2026-12-03T00:00:00Z",
                    snapshotJson = BackupCodec.encodeArchivePayload(archivePayload)
                )
            )
        )

        val restored = BackupCodec.decodeAndValidate(BackupCodec.encode(backup))
        assertEquals(7, restored.schemaVersion)
        assertEquals(backup, restored)
        assertEquals(archivePayload, BackupCodec.decodeArchivePayload(restored.archivedSemesters.single().snapshotJson))
    }

    @Test
    fun legacyBackupsAndArchivesDefaultMissingCourseMetadataToEmptyStrings() {
        val scheduleJson = """
            "settings": {"firstWeekMonday": "2026-09-07", "totalWeeks": 16},
            "courses": [{"id": "c1", "name": "旧课程", "portalSectionId": "old-section"}],
            "sessions": [{"id": "s1", "courseId": "c1", "weekday": 1, "startPeriod": 1, "endPeriod": 2, "weeks": [1]}]
        """.trimIndent()
        for (version in 1..7) {
            val oldBackup = """{"schemaVersion": $version, "exportedAt": "2026-12-03T00:00:00Z", $scheduleJson}"""
            val restored = BackupCodec.decodeAndValidate(oldBackup)
            assertEquals(version, restored.schemaVersion)
            val course = restored.courses.single()
            assertEquals("old-section", course.portalSectionId)
            assertEquals("v$version courseCode", "", course.courseCode)
            assertEquals("v$version teachingClass", "", course.teachingClass)
        }
        val oldArchive = BackupCodec.decodeArchivePayload("""{"formatVersion": 1, $scheduleJson}""")
        assertEquals("", oldArchive.courses.single().courseCode)
        assertEquals("", oldArchive.courses.single().teachingClass)
        assertEquals("c1", oldArchive.sessions.single().courseId)
    }

    @Test
    fun sampleData_roundTripsAndValidates() {
        val sample = SampleData.create()
        val backup = BackupData(
            exportedAt = "2026-11-17T12:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions
        )
        val encoded = BackupCodec.encode(backup)
        val decoded = BackupCodec.decodeAndValidate(encoded)
        assertEquals(backup.courses, decoded.courses)
        assertEquals(backup.sessions, decoded.sessions)
        assertEquals(backup.settings, decoded.settings)
    }

    @Test
    fun decodeAndValidate_rejectsCorruptAndInvalidBackups() {
        val sample = SampleData.create()
        val valid = BackupData(
            exportedAt = "2026-11-17T12:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions
        )
        assertTrue(runCatching { BackupCodec.decodeAndValidate("{not valid json") }.isFailure)
        assertTrue(runCatching { BackupCodec.validate(valid.copy(schemaVersion = 99)) }.isFailure)
        assertTrue(
            runCatching {
                BackupCodec.validate(valid.copy(courses = valid.courses.map { it.copy(name = "  ") }))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(valid.copy(settings = valid.settings.copy(firstWeekMonday = "2026-09-08")))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(
                    valid.copy(
                        sessions = listOf(
                            SessionEntity("bad", sample.courses.first().id, 1, 1, 2, WeekType.ODD, listOf(2, 4))
                        )
                    )
                )
            }.isFailure
        )
    }

    @Test
    fun decodeAndValidate_rejectsTwoAdjustmentsForSameDateAndSession() {
        val sample = SampleData.create()
        val adjustment = SessionExceptionEntity(date = "2026-09-15", sessionId = sample.sessions.first().id, cancelled = true)
        val backup = BackupData(
            exportedAt = "2026-11-17T12:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions,
            sessionExceptions = listOf(adjustment, adjustment.copy(date = "2026-09-22"))
        )
        assertEquals(backup.sessionExceptions, BackupCodec.decodeAndValidate(BackupCodec.encode(backup)).sessionExceptions)

        val duplicate = backup.copy(sessionExceptions = listOf(adjustment, adjustment.copy(cancelled = false)))
        val result = runCatching { BackupCodec.decodeAndValidate(BackupCodec.encode(duplicate)) }
        assertEquals("备份中有重复的单次调整记录", result.exceptionOrNull()?.message)
    }

    @Test
    fun validate_allowsConcurrentCoursesAndDisjointWeeks() {
        val sample = SampleData.create()
        val c1 = CourseEntity("c1", "高数")
        val c2 = CourseEntity("c2", "线代")
        val base = BackupData(
            exportedAt = "2026-11-17T12:00:00Z",
            settings = sample.settings,
            courses = listOf(c1, c2),
            sessions = listOf(
                SessionEntity("s1", "c1", 1, 1, 2, WeekType.ODD, (1..16).toList()),
                SessionEntity("s2", "c2", 1, 1, 2, WeekType.EVEN, (1..16).toList())
            )
        )
        BackupCodec.validate(base)

        val concurrent = base.copy(
            sessions = listOf(
                SessionEntity("s1", "c1", 1, 1, 2, WeekType.ALL, (1..8).toList()),
                SessionEntity("s2", "c2", 1, 2, 3, WeekType.ALL, (8..16).toList())
            )
        )
        BackupCodec.validate(concurrent)
    }

    @Test
    fun legacyV1Json_importsCleanlyAndV2FieldsRoundTripAndValidate() {
        val sample = SampleData.create()
        // Simulate 0.1.0 / 0.2.0 schemaVersion = 1 backup lacking dayOverrides/sessionExceptions/exams fields
        val v1MinimalJson = """
            {
              "schemaVersion": 1,
              "exportedAt": "2026-10-01T08:00:00Z",
              "settings": {
                "firstWeekMonday": "2026-09-07",
                "totalWeeks": 20,
                "periods": [
                  {"period": 1, "start": "08:00", "end": "08:45"},
                  {"period": 2, "start": "08:55", "end": "09:40"}
                ]
              },
              "courses": [
                {"id": "c1", "name": "高数"}
              ],
              "sessions": [
                {"id": "s1", "courseId": "c1", "weekday": 1, "startPeriod": 1, "endPeriod": 2, "weekType": "ALL", "weeks": [1, 2]}
              ]
            }
        """.trimIndent()
        val legacyDecoded = BackupCodec.decodeAndValidate(v1MinimalJson)
        assertEquals(1, legacyDecoded.schemaVersion)
        assertEquals(1, legacyDecoded.courses.size)
        assertTrue(legacyDecoded.dayOverrides.isEmpty())
        assertTrue(legacyDecoded.sessionExceptions.isEmpty())
        assertTrue(legacyDecoded.exams.isEmpty())

        // Full v2 round-trip
        val c1 = sample.courses.first()
        val s1 = sample.sessions.first { it.courseId == c1.id }
        val v2 = BackupData(
            exportedAt = "2026-11-17T12:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions,
            dayOverrides = listOf(
                DayOverrideEntity("2026-10-01", DayOverrideType.SKIP, note = "国庆"),
                DayOverrideEntity("2026-10-10", DayOverrideType.MAKEUP, targetWeek = 4, targetWeekday = 4, targetDate = "2026-10-01")
            ),
            sessionExceptions = listOf(
                SessionExceptionEntity("2026-09-15", s1.id, cancelled = false, overrideLocation = "D101")
            ),
            exams = listOf(
                ExamEntity("ex1", "${c1.name}期末", courseId = c1.id, date = "2026-12-28", startTime = "09:00", endTime = "11:00", location = "A301")
            )
        )
        val roundTripped = BackupCodec.decodeAndValidate(BackupCodec.encode(v2))
        assertEquals(v2.dayOverrides, roundTripped.dayOverrides)
        assertEquals(v2.sessionExceptions, roundTripped.sessionExceptions)
        assertEquals(v2.exams, roundTripped.exams)

        // Invalid references or times are rejected
        assertTrue(
            runCatching {
                BackupCodec.validate(v2.copy(sessionExceptions = listOf(SessionExceptionEntity("2026-09-15", "missing-session"))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v2.copy(exams = listOf(ExamEntity("ex-bad", "Test", courseId = "missing-course", date = "2026-12-28", startTime = "09:00", endTime = "11:00"))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v2.copy(exams = listOf(ExamEntity("ex-bad-time", "Test", date = "2026-12-28", startTime = "11:00", endTime = "09:00"))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v2.copy(dayOverrides = listOf(DayOverrideEntity("2026-10-10", DayOverrideType.MAKEUP, targetWeek = 99, targetWeekday = 4))))
            }.isFailure
        )
    }

    @Test
    fun v3Backup_roundTripsCampusEntitiesAndRejectsInvalidValues() {
        val sample = SampleData.create()
        val v3 = BackupData(
            schemaVersion = 3,
            exportedAt = "2026-11-18T12:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions,
            grades = listOf(
                GradeEntity("g1", "数据结构", 3.5, "88", 88.0, 3.0, "2026-2027-1", "必修"),
                GradeEntity("g2", "劳育", 1.0, "合格", 75.0, 2.0, "2026-2027-1", includedInGpa = false)
            ),
            cardRecords = listOf(
                CardRecordEntity("r1", CardRecordType.TOPUP, "支付宝充卡", 100.0, 145.5, "2026-11-18T08:00")
            ),
            electricityReadings = listOf(
                ElectricityReadingEntity("e1", "奉贤2-405", 38.5, 23.1, "2026-11-18T09:00", "手动记录")
            ),
            campusProfile = CampusProfile(
                studentId = "2210400001",
                cardNumber = "900123",
                cardBalance = 145.5,
                dormRoomLabel = "奉贤2-405",
                pricePerKwh = 0.62,
                lowElectricityKwh = 15.0,
                gpaScale = GpaScale.FINE_4_0
            )
        )

        val encoded = BackupCodec.encode(v3)
        val decoded = BackupCodec.decodeAndValidate(encoded)
        assertEquals(3, decoded.schemaVersion)
        assertEquals(v3.grades, decoded.grades)
        assertEquals(v3.cardRecords, decoded.cardRecords)
        assertEquals(v3.electricityReadings, decoded.electricityReadings)
        assertEquals(v3.campusProfile, decoded.campusProfile)

        assertTrue(
            runCatching {
                BackupCodec.validate(v3.copy(grades = listOf(GradeEntity("bad", " ", 2.0, "80", gradePoint = 3.0))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v3.copy(grades = listOf(GradeEntity("bad", "高数", -1.0, "80", gradePoint = 3.0))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v3.copy(electricityReadings = listOf(ElectricityReadingEntity("bad", "302", -5.0, 0.0, "2026-11-18T09:00"))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v3.copy(campusProfile = CampusProfile(cardBalance = -10.0)))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v3.copy(campusProfile = CampusProfile(pricePerKwh = 0.0)))
            }.isFailure
        )
    }

    @Test
    fun v4BackupWithOnlineCourses_roundTripsAndValidates() {
        val sample = SampleData.create()
        val online = CourseEntity(
            id = "online-1",
            name = "智慧树通识选修",
            kind = CourseKind.ONLINE,
            platform = "智慧树",
            startWeek = 1,
            endWeek = 16,
            deadlineDate = "2026-12-20",
            completedTasks = 4,
            totalTasks = 12,
            lastCheckedWeek = 9
        )
        val v4 = BackupData(
            schemaVersion = 4,
            exportedAt = "2026-11-18T12:00:00Z",
            settings = sample.settings,
            courses = sample.courses + online,
            sessions = sample.sessions
        )
        val encoded = BackupCodec.encode(v4)
        val decoded = BackupCodec.decodeAndValidate(encoded)
        assertEquals(4, decoded.schemaVersion)
        val restoredOnline = decoded.courses.first { it.id == "online-1" }
        assertEquals(CourseKind.ONLINE, restoredOnline.kind)
        assertEquals("智慧树", restoredOnline.platform)
        assertEquals(4, restoredOnline.completedTasks)

        assertTrue(
            runCatching {
                BackupCodec.validate(v4.copy(courses = listOf(online.copy(startWeek = 10, endWeek = 5))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v4.copy(courses = listOf(online.copy(deadlineDate = "bad-date"))))
            }.isFailure
        )
    }

    @Test
    fun v5CourseTodos_roundTripAndValidate() {
        val sample = SampleData.create()
        val targetCourseId = sample.courses.first().id
        val todo = CourseTodoEntity(
            id = "todo-1",
            courseId = targetCourseId,
            title = "实验报告 1",
            dueDate = "2026-11-25",
            completed = false,
            createdAt = "2026-11-19T09:00"
        )
        val v5 = BackupData(
            schemaVersion = 5,
            exportedAt = "2026-11-19T09:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions,
            courseTodos = listOf(todo)
        )
        val encoded = BackupCodec.encode(v5)
        val decoded = BackupCodec.decodeAndValidate(encoded)
        assertEquals(5, decoded.schemaVersion)
        assertEquals(1, decoded.courseTodos.size)
        assertEquals("实验报告 1", decoded.courseTodos[0].title)
        assertEquals(targetCourseId, decoded.courseTodos[0].courseId)

        assertTrue(
            runCatching {
                BackupCodec.validate(v5.copy(courseTodos = listOf(todo.copy(courseId = "missing"))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v5.copy(courseTodos = listOf(todo.copy(title = "   "))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v5.copy(courseTodos = listOf(todo, todo)))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v5.copy(courseTodos = listOf(todo.copy(dueDate = "not-a-date"))))
            }.isFailure
        )
    }

    @Test
    fun v5BackupWithActivityCourse_roundTripsAndValidates() {
        val sample = SampleData.create()
        val club = CourseEntity(
            id = "act-1",
            name = "吉他社排练",
            teacher = "音乐协会",
            location = "大学生活动中心",
            colorIndex = 4,
            kind = CourseKind.ACTIVITY
        )
        val clubSession = SessionEntity(
            id = "act-s1",
            courseId = "act-1",
            weekday = 4,
            startPeriod = 9,
            endPeriod = 11,
            weekType = WeekType.ALL,
            weeks = (1..16).toList()
        )
        val v5 = BackupData(
            schemaVersion = 5,
            exportedAt = "2026-11-19T09:30:00Z",
            settings = sample.settings,
            courses = sample.courses + club,
            sessions = sample.sessions + clubSession
        )
        val decoded = BackupCodec.decodeAndValidate(BackupCodec.encode(v5))
        val restored = decoded.courses.first { it.id == "act-1" }
        assertEquals(CourseKind.ACTIVITY, restored.kind)
        assertEquals("大学生活动中心", restored.location)
        assertTrue(decoded.archivedSemesters.isEmpty())
    }

    @Test
    fun v6BackupWithArchivedSemesters_roundTripsValidatesAndPreservesLegacyCompatibility() {
        val sample = SampleData.create()
        val firstCourse = sample.courses.first()
        val oldPayload = ArchivedSemesterPayload(
            settings = sample.settings.copy(firstWeekMonday = "2026-02-23", totalWeeks = 18),
            courses = listOf(firstCourse),
            sessions = listOf(
                SessionEntity("old-s1", firstCourse.id, 2, 3, 4, WeekType.ALL, (1..16).toList())
            ),
            dayOverrides = listOf(DayOverrideEntity("2026-05-01", DayOverrideType.SKIP, note = "五一")),
            exams = listOf(
                ExamEntity("old-ex1", "${firstCourse.name}期中", firstCourse.id, "2026-04-20", "14:00", "16:00")
            ),
            courseTodos = listOf(
                CourseTodoEntity("old-todo1", firstCourse.id, "期中作业", dueDate = "2026-04-15", completed = true)
            )
        )
        val archive1 = ArchivedSemesterEntity(
            id = "arch-spring-2026",
            name = "2025-2026-2 春",
            firstWeekMonday = "2026-02-23",
            totalWeeks = 18,
            courseCount = 1,
            archivedAt = "2026-09-01T10:00:00Z",
            snapshotJson = BackupCodec.encodeArchivePayload(oldPayload)
        )
        val archive2 = archive1.copy(
            id = "arch-fall-2026",
            name = "2026-2027-1 秋",
            firstWeekMonday = "2026-09-14",
            totalWeeks = 20,
            archivedAt = "2027-01-20T10:00:00Z",
            snapshotJson = BackupCodec.encodeArchivePayload(
                oldPayload.copy(settings = sample.settings.copy(firstWeekMonday = "2026-09-14", totalWeeks = 20))
            )
        )
        val v6 = BackupData(
            schemaVersion = 6,
            exportedAt = "2027-02-01T08:00:00Z",
            settings = sample.settings,
            courses = sample.courses,
            sessions = sample.sessions,
            archivedSemesters = listOf(archive1, archive2)
        )

        val encoded = BackupCodec.encode(v6)
        val decoded = BackupCodec.decodeAndValidate(encoded)
        assertEquals(6, decoded.schemaVersion)
        assertEquals(2, decoded.archivedSemesters.size)
        val decodedSpring = BackupCodec.decodeArchivePayload(decoded.archivedSemesters[0].snapshotJson)
        assertEquals("2026-02-23", decodedSpring.settings.firstWeekMonday)
        assertEquals(1, decodedSpring.exams.size)
        assertEquals(1, decodedSpring.courseTodos.size)

        // Corrupt archive metadata or internal snapshot references must be rejected
        assertTrue(
            runCatching {
                BackupCodec.validate(v6.copy(archivedSemesters = listOf(archive1.copy(name = "  "))))
            }.isFailure
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v6.copy(archivedSemesters = listOf(archive1, archive1)))
            }.isFailure
        )
        val brokenSnapshot = BackupCodec.encodeArchivePayload(
            oldPayload.copy(courseTodos = listOf(CourseTodoEntity("t-bad", "missing-course", "孤儿待办")))
        )
        assertTrue(
            runCatching {
                BackupCodec.validate(v6.copy(archivedSemesters = listOf(archive1.copy(snapshotJson = brokenSnapshot))))
            }.isFailure
        )
    }
}
