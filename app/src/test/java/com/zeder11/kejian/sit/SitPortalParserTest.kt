package com.zeder11.kejian.sit

import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitPortalParserTest {
    private val settings = SemesterSettings(firstWeekMonday = "2026-09-07", totalWeeks = 20)

    @Test
    fun legitimateZeroAmountBillsAreIgnoredWithoutDowngradingAnOtherwiseCompleteList() {
        fun parseWithBills(items: String) = SitPortalParser.parseEcardSyncJson(
            """
            {
              "account": {"balance": 555},
              "billsCurrent": {"list": [$items]},
              "sections": {"currentBills": "COMPLETE"}
            }
            """.trimIndent()
        ).getOrThrow()

        val zero = """{"amount": "0.00", "paytime": "20261118113000"}"""
        val paid = """{"amount": -2.5, "paytime": "20261118113200"}"""
        val recognized = parseWithBills("$zero,$paid")
        assertEquals(EcardFetchStatus.COMPLETE, recognized.sections.currentBills)
        assertEquals(2.50, recognized.records.single().amount, 0.001)
        assertEquals(EcardFetchStatus.COMPLETE, parseWithBills(zero).sections.currentBills)
        assertTrue(parseWithBills(zero).records.isEmpty())

        val invalid = """{"amount": "NaN", "paytime": "20261118113100"}"""
        val incomplete = parseWithBills("$zero,$paid,$invalid")
        assertEquals(EcardFetchStatus.PARTIAL, incomplete.sections.currentBills)
        assertEquals(1, incomplete.records.size)
    }

    @Test
    fun negativeEcardNumbersStayNegativeFromTheApiAndDom() {
        val api = SitPortalParser.parseEcardSyncJson(
            """{"account":{"balance":-150},"elecRoom":{"retcode":"0","data":{"restElecDegree":"-15.0 度"}}}"""
        ).getOrThrow()
        assertEquals(-1.50, api.balanceYuan!!, 0.001)
        assertEquals(-15.0, api.electricityRemainingKwh!!, 0.001)
        val dom = SitPortalParser.parseEcardSyncJson(
            """{"dom":{"domBalanceText":"￥ -2.5","domElecDegree":"-15.0 度"}}"""
        ).getOrThrow()
        assertEquals(-2.50, dom.balanceYuan!!, 0.001)
        assertEquals(-15.0, dom.electricityRemainingKwh!!, 0.001)
    }

    @Test
    fun parseZhengfangWeeksAndPeriods_handleStandardOddEvenAndMixedRanges() {
        val standard = SitPortalParser.parseZhengfangWeeks("1-16周", 20)!!
        assertEquals(WeekType.ALL, standard.first)
        assertEquals((1..16).toList(), standard.second)

        val odd = SitPortalParser.parseZhengfangWeeks("1-15周(单)", 20)!!
        assertEquals(WeekType.ODD, odd.first)
        assertEquals((1..15).toList(), odd.second)

        val even = SitPortalParser.parseZhengfangWeeks("2-8周(双)", 20)!!
        assertEquals(WeekType.EVEN, even.first)

        val evenVariant1 = SitPortalParser.parseZhengfangWeeks("2-16（双周）", 20)!!
        assertEquals(WeekType.EVEN, evenVariant1.first)
        assertEquals((2..16).toList(), evenVariant1.second)

        val evenVariant2 = SitPortalParser.parseZhengfangWeeks("第2-16周(双)", 20)!!
        assertEquals(WeekType.EVEN, evenVariant2.first)

        val sharedSuffix = SitPortalParser.parseZhengfangWeeks("2-4,6-16周(双)", 20)!!
        assertEquals(WeekType.EVEN, sharedSuffix.first)
        assertEquals((2..4).toList() + (6..16).toList(), sharedSuffix.second)

        val overTwenty = SitPortalParser.parseZhengfangWeeks("1-21周", 20)!!
        assertEquals((1..21).toList(), overTwenty.second)

        val mixed = SitPortalParser.parseZhengfangWeeks("1-4周(单),6-8周(双)", 20)!!
        assertEquals(WeekType.ALL, mixed.first)
        assertEquals(listOf(1, 3, 6, 8), mixed.second)

        assertNull(SitPortalParser.parseZhengfangWeeks("", 20))
        assertEquals(1 to 2, SitPortalParser.parsePeriods("1-2", 12))
        assertEquals(5 to 7, SitPortalParser.parsePeriods("第5-7节", 12))
        assertEquals(10 to 10, SitPortalParser.parsePeriods("10", 12))
    }

    @Test
    fun parseZhengfangScheduleJson_keepsConcurrentCoursesSupportsXqjmcSjkListAndLongWeeks() {
        val json = """
            {
              "kbList": [
                {"kcmc": "高等数学", "xm": "张老师", "cdmc": "一教201", "xqj": "1", "jcs": "1-2", "zcd": "1-16周"},
                {"kcmc": "高等数学", "xm": "张老师", "cdmc": "一教201", "xqj": "3", "jcs": "3-4", "zcd": "1-16周"},
                {"kcmc": "大学物理实验", "xm": "陈老师", "jxdd": "物理实验楼302", "xqjmc": "星期三", "jcs": "3-4", "zcd": "第2-16周（双周）"},
                {"kcmc": "大学物理", "xm": "王老师", "cdmc": "实验楼302", "xqj": "2", "jcs": "5-6", "zcd": "1-15周(单)"},
                {"kcmc": "认识实习", "xm": "周老师", "cdmc": "校外", "xqj": "5", "jcs": "5-6", "zcd": "21周"},
                {"kcmc": "", "xm": "缺课名", "xqj": "4", "jcs": "1-2", "zcd": "1-10周"}
              ],
              "sjkList": [
                {"kcmc": "金工实习", "jsxm": "赵老师", "qsjsz": "17-18周"}
              ]
            }
        """.trimIndent()

        val parsed = SitPortalParser.parseZhengfangScheduleJson(json, settings).getOrThrow()
        assertEquals(4, parsed.courses.size)
        assertEquals(5, parsed.sessions.size)
        assertEquals(1, parsed.skippedCount)
        assertEquals(21, parsed.requiredTotalWeeks)
        assertEquals(1, parsed.practiceNotes.size)
        assertTrue(parsed.practiceNotes.first().contains("金工实习"))

        val math = parsed.courses.first { it.name == "高等数学" }
        assertEquals(2, parsed.sessions.count { it.courseId == math.id })
        val physicsLab = parsed.courses.first { it.name == "大学物理实验" }
        assertEquals("物理实验楼302", physicsLab.location)
        val labSession = parsed.sessions.first { it.courseId == physicsLab.id }
        assertEquals(3, labSession.weekday)
        assertEquals(WeekType.EVEN, labSession.weekType)
    }

    @Test
    fun zhengfangCourseMetadataUsesPreferredFieldsAndAliasesInBothLists() {
        val rows = """
            {"kcmc":"优先字段", "xqj":"1", "jcs":"1-2", "zcd":"1-16周",
             "kch":" 0001 ", "kch_id":"unused", "kcbh":"unused", "jxbmc":" 教学一班 ", "jxb":"unused", "jxb_id":" sec-1 "},
            {"kcmc":"第一兜底", "xqj":"2", "jcs":"1-2", "zcd":"1-16周",
             "kch":" ", "kch_id":" M002 ", "kcbh":"unused", "jxbmc":" ", "jxb":" 教学二班 ", "jxb_id":"sec-2"},
            {"kcmc":"末级兜底", "xqj":"3", "jcs":"1-2", "zcd":"1-16周",
             "kch":null, "kcbh":" M003 ", "jxbmc":" 教学三班 "},
            {"kcmc":"仅有内部标识", "xqj":"4", "jcs":"1-2", "zcd":"1-16周", "jxb_id":"sec-4"}
        """.trimIndent()
        for (listName in listOf("kbList", "sjkList")) {
            val parsed = SitPortalParser.parseZhengfangScheduleJson("""{"$listName": [$rows]}""", settings).getOrThrow()
            val courses = (parsed.courses + parsed.onlineCandidates).associateBy { it.name }
            assertEquals(4, courses.size)
            assertEquals("0001", courses.getValue("优先字段").courseCode)
            assertEquals("教学一班", courses.getValue("优先字段").teachingClass)
            assertEquals("sec-1", courses.getValue("优先字段").portalSectionId)
            assertEquals("M002", courses.getValue("第一兜底").courseCode)
            assertEquals("教学二班", courses.getValue("第一兜底").teachingClass)
            assertEquals("sec-2", courses.getValue("第一兜底").portalSectionId)
            assertEquals("M003", courses.getValue("末级兜底").courseCode)
            assertEquals("教学三班", courses.getValue("末级兜底").teachingClass)
            assertNull(courses.getValue("末级兜底").portalSectionId)
            assertEquals("", courses.getValue("仅有内部标识").courseCode)
            assertEquals("", courses.getValue("仅有内部标识").teachingClass)
            assertEquals("sec-4", courses.getValue("仅有内部标识").portalSectionId)
            val expectedKind = if (listName == "kbList") CourseKind.SCHEDULED else CourseKind.ONLINE
            assertTrue(courses.values.all { it.kind == expectedKind })
        }
    }

    @Test
    fun zhengfangDuplicateRowsFillMissingMetadataWithoutMergingDifferentSectionIds() {
        val rawJson = """
            {
              "kbList": [
                {"kcmc":"固定课程", "jxb_id":"regular", "xqj":"1", "jcs":"1-2", "zcd":"1-16周"},
                {"kcmc":"固定课程", "jxb_id":"regular", "xqj":"2", "jcs":"1-2", "zcd":"1-16周", "kch":"S001"},
                {"kcmc":"示例尔雅", "jxb_id":"online", "zcd":"1-16周", "kch":"O001"},
                {"kcmc":"示例尔雅", "jxb_id":"online", "zcd":"1-16周", "jxb":"合班"}
              ],
              "sjkList": [
                {"kcmc":"固定课程", "jxb_id":"regular", "jxbmc":"固定课程班"},
                {"kcmc":"固定课程", "jxb_id":"practice", "jxbmc":"实践课程班"}
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseZhengfangScheduleJson(rawJson, settings).getOrThrow()
        val regular = parsed.courses.single()
        assertEquals("S001", regular.courseCode)
        assertEquals("固定课程班", regular.teachingClass)
        assertEquals(listOf(regular.id, regular.id), parsed.sessions.map { it.courseId })
        val online = parsed.onlineCandidates.associateBy { it.portalSectionId }
        assertEquals(setOf("online", "practice"), online.keys)
        assertEquals("O001", online.getValue("online").courseCode)
        assertEquals("合班", online.getValue("online").teachingClass)
        assertEquals("实践课程班", online.getValue("practice").teachingClass)
    }

    @Test
    fun replacingPortalScheduleUpdatesNonblankCourseMetadataAndKeepsLocalFields() {
        val regular = CourseEntity(
            id = "local-course", name = "固定课程", teacher = "教师", location = "A101", colorIndex = 4,
            note = "本地备注", portalSectionId = "regular", teachingClass = "原班"
        )
        val online = CourseEntity(
            id = "local-online", name = "网课", kind = CourseKind.ONLINE, portalSectionId = "online",
            courseCode = "O001", teachingClass = "网课原班", lastCheckedWeek = 6, completedTasks = 5
        )
        val localSession = SessionEntity("local-slot", regular.id, 1, 1, 2, weeks = listOf(1))
        val incomingRegular = regular.copy(
            id = "server-course", teacher = "", location = "", colorIndex = 0, note = "",
            courseCode = "S001", teachingClass = " "
        )
        val incomingOnline = online.copy(
            id = "server-online", courseCode = "", teachingClass = "网课新班", lastCheckedWeek = 0, completedTasks = 0
        )
        val parsed = ParsedPortalSchedule(
            courses = listOf(incomingRegular),
            sessions = listOf(localSession.copy(id = "server-slot", courseId = incomingRegular.id)),
            onlineCandidates = listOf(incomingOnline)
        )

        val diff = SitPortalParser.diffPortalSchedule(parsed, listOf(regular, online), listOf(localSession))
        assertEquals(listOf(incomingRegular.id, incomingOnline.id), diff.updatedCourses.map { it.id })
        val merged = SitPortalParser.mergePortalScheduleForReplace(
            parsed, listOf(regular, online), listOf(localSession), includeOnlineCandidates = true
        )
        assertEquals(regular.copy(courseCode = "S001"), merged.scheduledCourses.single())
        assertEquals(online.copy(teachingClass = "网课新班"), merged.onlineCourses.single())
        assertEquals(listOf(localSession), merged.sessions)
    }

    @Test
    fun appendingPortalScheduleCanSaveOnlyCourseMetadata() {
        val local = CourseEntity(
            id = "local-course", name = "固定课程", colorIndex = 4, note = "本地课前准备",
            portalSectionId = "section", courseCode = "OLD", teachingClass = "本地班"
        )
        val session = SessionEntity("s1", local.id, 1, 1, 2, weeks = listOf(1))
        val incoming = local.copy(id = "incoming", courseCode = "C001", teachingClass = "", note = "")
        val parsed = ParsedPortalSchedule(
            courses = listOf(incoming),
            sessions = listOf(session.copy(id = "incoming-s1", courseId = incoming.id))
        )

        val plan = SitPortalParser.mergePortalScheduleForAppend(parsed, listOf(local), listOf(session), includeOnline = false)
        assertEquals(listOf(local.copy(courseCode = "C001")), plan.courses)
        assertTrue(plan.sessions.isEmpty())
        assertEquals(1, plan.itemCount)
        val retry = SitPortalParser.mergePortalScheduleForAppend(parsed, plan.courses, listOf(session), includeOnline = false)
        assertTrue(retry.courses.isEmpty())
        assertEquals(0, retry.itemCount)

        val localOnline = local.copy(id = "local-online", portalSectionId = "online", kind = CourseKind.ONLINE, completedTasks = 7)
        val incomingOnline = localOnline.copy(id = "server-online", courseCode = "", teachingClass = "线上新班", completedTasks = 0)
        val updatedOnline = SitPortalParser.mergeOnlineCourseCandidates(listOf(incomingOnline), listOf(localOnline)).single()
        assertEquals(localOnline.copy(teachingClass = "线上新班"), updatedOnline)
    }

    @Test
    fun parseZhengfangExamsJson_linksCourseFormatsSeatAndRejectsBadTimes() {
        assertEquals(
            Triple("2026-12-28", "09:00", "11:00"),
            SitPortalParser.parseExamDateTime("2026-12-28(09:00-11:00)")
        )
        assertEquals(
            Triple("2026-12-29", "13:30", "15:30"),
            SitPortalParser.parseExamDateTime("2026年12月29日 13:30~15:30")
        )
        assertNull(SitPortalParser.parseExamDateTime("2026-12-29(15:00-14:00)"))

        val mathCourse = CourseEntity(id = "course-math", name = "高等数学", colorIndex = 3)
        val rawJson = """
            {
              "items": [
                {"kcmc": "高等数学", "kssj": "2026-12-28(09:00-11:00)", "cdmc": "一教101", "zwh": "18", "ksmc": "期末考试", "ksfs": "闭卷"},
                {"课程名称": "线性代数", "考试时间": "2026-12-30(14:00-16:00)", "考试地点": "二教305", "座位号": "05"}
              ]
            }
        """.trimIndent()
        val exams = SitPortalParser.parseZhengfangExamsJson(rawJson, listOf(mathCourse)).getOrThrow()
        assertEquals(2, exams.size)
        assertEquals("course-math", exams[0].courseId)
        assertEquals(3, exams[0].colorIndex)
        assertEquals("高等数学考试", exams[0].title)
        assertEquals("一教101 · 18座", exams[0].location)
        assertEquals("期末考试 · 闭卷", exams[0].note)
        assertNull(exams[1].courseId)
        assertEquals("二教305 · 05座", exams[1].location)
    }

    @Test
    fun parseZhengfangGradesJson_handlesScoresBinaryPassAndTermMapping() {
        val rawJson = """
            {
              "items": [
                {"kcmc": "程序设计", "xf": "3.0", "cj": "93", "jd": "4.0", "xnm": "2026", "xqm": "3", "kcxzmc": "必修"},
                {"kcmc": "体育", "xf": "1.0", "cj": "合格", "xnm": "2026", "xqmmc": "2", "kcxzmc": "必修"},
                {"kcmc": "无效课程", "xf": "bad", "cj": "80"}
              ]
            }
        """.trimIndent()

        val grades = SitPortalParser.parseZhengfangGradesJson(rawJson).getOrThrow()
        assertEquals(2, grades.size)
        assertEquals("2026-2027-1", grades[0].semester)
        assertTrue(grades[0].includedInGpa)
        assertEquals(4.0, grades[0].gradePoint, 0.001)

        assertEquals("2026-2027-2", grades[1].semester)
        assertFalse(grades[1].includedInGpa)
        assertEquals("jwxt", grades[1].source)
    }

    @Test
    fun parseEcardSyncJson_extractsBalanceDeduplicatesBillsAndMapsTypes() {
        val rawJson = """
            {
              "account": {
                "retcode": "0",
                "data": {
                  "balance": 12560,
                  "stuempno": "2210400001",
                  "username": "张三"
                }
              },
              "billsCurrent": {
                "retcode": "0",
                "data": {
                  "data": {
                    "list": [
                      {"tradetype": "2", "amount": -14.5, "shopname": "二食堂一楼", "billname": "一卡通消费", "paytime": "20261118113522"},
                      {"tradetype": "1", "amount": 100.0, "billname": "支付宝充值", "routeinfo": "微信/支付宝", "paytime": "20261117090000"},
                      {"tradetype": "2", "amount": -30.0, "shopname": "奉贤宿舍控电购电", "billname": "电费缴费", "paytime": "20261116180000"}
                    ]
                  }
                }
              },
              "billsPrev": {
                "retcode": "0",
                "data": {
                  "list": [
                    {"tradetype": "2", "amount": -14.5, "shopname": "二食堂一楼", "billname": "一卡通消费", "paytime": "20261118113522"}
                  ]
                }
              },
              "elecRoom": {
                "retcode": "0",
                "data": {
                  "restElecDegree": "42.5",
                  "buiName": "3号楼",
                  "roomName": "402"
                }
              },
              "authToken": "tok-abc",
              "boundRoomParams": {"elcsysid":"1","areaid":"2","buildid":"3","roomid":"402"}
            }
        """.trimIndent()

        val parsed = SitPortalParser.parseEcardSyncJson(rawJson).getOrThrow()
        assertEquals(125.60, parsed.balanceYuan!!, 0.001)
        assertEquals("2210400001", parsed.studentId)
        assertEquals(3, parsed.records.size)
        assertEquals(42.5, parsed.electricityRemainingKwh!!, 0.001)
        assertEquals("3号楼402", parsed.electricityRoomLabel)
        assertEquals("tok-abc", parsed.authToken)
        assertTrue(parsed.boundRoomParamsJson?.contains("elcsysid") == true)
        assertEquals(CardRecordType.EXPENSE, parsed.records[0].type)
        assertEquals(14.50, parsed.records[0].amount, 0.001)
        assertEquals("2026-11-18T11:35:22", parsed.records[0].occurredAt)
        assertEquals(CardRecordType.TOPUP, parsed.records[1].type)
        assertEquals(CardRecordType.ELECTRICITY, parsed.records[2].type)

        // DOM fallback still succeeds even when account API returns 403 error
        val domFallbackJson = """
            {
              "account": {"retcode": "403", "retmsg": "expired"},
              "dom": {"domBalanceText": "￥72.50", "domRoomName": "103402", "domElecDegree": "18.2"}
            }
        """.trimIndent()
        val domParsed = SitPortalParser.parseEcardSyncJson(domFallbackJson).getOrThrow()
        assertEquals(72.50, domParsed.balanceYuan!!, 0.001)
        assertEquals(18.2, domParsed.electricityRemainingKwh!!, 0.001)
    }

    @Test
    fun ecardDirectClient_buildAggregatedJson_parsesEndToEnd() {
        val accountJson = """{"retcode":"0","data":{"balance":8850,"stuempno":"2210400099","username":"李同学"}}"""
        val billsCurrentJson = """{"retcode":"0","data":{"list":[{"tradetype":"2","amount":-9.5,"shopname":"一食堂","billname":"校园卡消费","paytime":"20261119073000"}]}}"""
        val billsPrevJson = """{"retcode":"0","data":{"list":[{"tradetype":"2","amount":-9.5,"shopname":"一食堂","billname":"校园卡消费","paytime":"20261119073000"}]}}"""
        val elecRoomJson = """{"retcode":"0","data":{"restElecDegree":"61.8","buiName":"5号楼","roomName":"301"}}"""
        val aggregated = SitEcardDirectClient.buildAggregatedEcardJson(
            accountJson = accountJson,
            billsCurrentJson = billsCurrentJson,
            billsPrevJson = billsPrevJson,
            elecRoomJson = elecRoomJson,
            boundRoomName = "105301",
            authToken = "tok-xyz",
            boundRoomParamsJson = """{"elcsysid":"1","areaid":"2","buildid":"5","roomid":"301"}"""
        )
        val parsed = SitPortalParser.parseEcardSyncJson(aggregated).getOrThrow()
        assertEquals(88.50, parsed.balanceYuan!!, 0.001)
        assertEquals("2210400099", parsed.studentId)
        assertEquals(1, parsed.records.size)
        assertEquals(61.8, parsed.electricityRemainingKwh!!, 0.001)
        assertEquals("105301", parsed.electricityRoomLabel)
        assertEquals("tok-xyz", parsed.authToken)
        assertTrue(parsed.boundRoomParamsJson?.contains("\"buildid\":\"5\"") == true)
    }

    @Test
    fun parseZhengfangScheduleJson_collectsOnlineCoursesAsCandidates() {
        val rawJson = """
            {
              "kbList": [
                {"kcmc": "高等数学", "xm": "张老师", "cdmc": "一教201", "xqj": "1", "jcs": "1-2", "zcd": "1-16周"},
                {"kcmc": "现代礼仪（尔雅线上）", "xm": "李老师", "cdmc": "超星网络平台", "xqj": "", "jcs": "", "zcd": "1-12周"}
              ],
              "sjkList": [
                {"kcmc": "智慧树创新创业", "jsxm": "王老师", "qsjsz": "2-15周"},
                {"kcmc": "中华传统思想", "jsxm": "陈老师", "qsjsz": "5-14周"}
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseZhengfangScheduleJson(rawJson, settings).getOrThrow()
        assertEquals(1, parsed.courses.size)
        assertEquals(3, parsed.onlineCandidates.size)
        assertTrue(parsed.onlineCandidates.all { it.kind == CourseKind.ONLINE })
        assertEquals("超星学习通", parsed.onlineCandidates[0].platform)
        assertEquals("智慧树", parsed.onlineCandidates[1].platform)
        assertEquals(5, parsed.onlineCandidates[2].startWeek)
        assertEquals(14, parsed.onlineCandidates[2].endWeek)
    }

    @Test
    fun diffPortalSchedule_detectsAddedUpdatedUnchangedAndRemoved() {
        val existingMath = CourseEntity("c-math", "高等数学", teacher = "张老师", location = "一教201", colorIndex = 1)
        val existingPhy = CourseEntity("c-phy", "大学物理", teacher = "李老师", location = "二教101", colorIndex = 2)
        val existingDraw = CourseEntity("c-draw", "工程制图", teacher = "王老师", location = "三教301", colorIndex = 3)
        val existingSessions = listOf(
            SessionEntity("s-math", "c-math", 1, 1, 2, WeekType.ALL, (1..16).toList()),
            SessionEntity("s-phy", "c-phy", 2, 3, 4, WeekType.ALL, (1..16).toList()),
            SessionEntity("s-draw", "c-draw", 5, 1, 2, WeekType.ALL, (1..8).toList())
        )
        val rawJson = """
            {
              "kbList": [
                {"kcmc": "高等数学", "xm": "张老师", "cdmc": "一教201", "xqj": "1", "jcs": "1-2", "zcd": "1-16周"},
                {"kcmc": "大学物理", "xm": "李老师", "cdmc": "二教205", "xqj": "2", "jcs": "3-4", "zcd": "1-16周"},
                {"kcmc": "计算机网络", "xm": "赵老师", "cdmc": "图文401", "xqj": "4", "jcs": "5-6", "zcd": "1-16周"}
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseZhengfangScheduleJson(rawJson, settings).getOrThrow()
        val diff = SitPortalParser.diffPortalSchedule(
            parsed = parsed,
            existingCourses = listOf(existingMath, existingPhy, existingDraw),
            existingSessions = existingSessions,
            includeOnlineCandidates = false
        )
        assertEquals(listOf("计算机网络"), diff.addedCourses.map { it.name })
        assertEquals(listOf("大学物理"), diff.updatedCourses.map { it.name })
        assertEquals(listOf("高等数学"), diff.unchangedCourses.map { it.name })
        assertEquals(listOf("工程制图"), diff.removedScheduledCourses.map { it.name })
    }

    @Test
    fun mergePortalScheduleForReplace_preservesIdsColorsNotesAndDeadlines() {
        val existingPhy = CourseEntity(
            id = "keep-phy-id",
            name = "大学物理",
            teacher = "李老师",
            location = "二教101",
            colorIndex = 4,
            note = "重点复习热力学"
        )
        val existingSession = SessionEntity(
            id = "keep-phy-session-id",
            courseId = "keep-phy-id",
            weekday = 2,
            startPeriod = 3,
            endPeriod = 4,
            weekType = WeekType.ALL,
            weeks = (1..16).toList()
        )
        val existingOnline = CourseEntity(
            id = "keep-online-id",
            name = "中华传统思想",
            teacher = "陈老师",
            colorIndex = 5,
            note = "已看三章",
            kind = CourseKind.ONLINE,
            platform = "智慧树",
            startWeek = 5,
            endWeek = 14,
            deadlineDate = "2026-12-20"
        )
        val rawJson = """
            {
              "kbList": [
                {"kcmc": "大学物理", "xm": "李老师", "cdmc": "二教205", "xqj": "2", "jcs": "3-4", "zcd": "1-16周"}
              ],
              "sjkList": [
                {"kcmc": "中华传统思想", "jsxm": "陈老师", "qsjsz": "5-14周"}
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseZhengfangScheduleJson(rawJson, settings).getOrThrow()
        val merged = SitPortalParser.mergePortalScheduleForReplace(
            parsed = parsed,
            existingCourses = listOf(existingPhy, existingOnline),
            existingSessions = listOf(existingSession),
            includeOnlineCandidates = true
        )
        val phy = merged.scheduledCourses.single()
        assertEquals("keep-phy-id", phy.id)
        assertEquals(4, phy.colorIndex)
        assertEquals("重点复习热力学", phy.note)
        assertEquals("二教205", phy.location)
        assertEquals("keep-phy-id", merged.sessions.single().courseId)
        assertEquals("keep-phy-session-id", merged.sessions.single().id)

        val online = merged.onlineCourses.single()
        assertEquals("keep-online-id", online.id)
        assertEquals(5, online.colorIndex)
        assertEquals("已看三章", online.note)
        assertEquals("2026-12-20", online.deadlineDate)
    }

    @Test
    fun mergePortalScheduleForReplace_preservesActivityCoursesAndSessions() {
        val existingClub = CourseEntity(
            id = "keep-club-id",
            name = "摄影社例会",
            teacher = "社团联",
            location = "学生活动中心203",
            colorIndex = 3,
            kind = CourseKind.ACTIVITY
        )
        val clubSession = SessionEntity(
            id = "keep-club-session",
            courseId = "keep-club-id",
            weekday = 3,
            startPeriod = 9,
            endPeriod = 11,
            weekType = WeekType.ALL,
            weeks = (1..16).toList()
        )
        val rawJson = """
            {
              "kbList": [
                {"kcmc": "高等数学", "xm": "张老师", "cdmc": "一教201", "xqj": "1", "jcs": "1-2", "zcd": "1-16周"}
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseZhengfangScheduleJson(rawJson, settings).getOrThrow()
        val diff = SitPortalParser.diffPortalSchedule(parsed, listOf(existingClub), listOf(clubSession), false)
        assertTrue(diff.removedScheduledCourses.isEmpty())

        val merged = SitPortalParser.mergePortalScheduleForReplace(
            parsed = parsed,
            existingCourses = listOf(existingClub),
            existingSessions = listOf(clubSession),
            includeOnlineCandidates = false
        )
        assertEquals(listOf("keep-club-id"), merged.activityCourses.map { it.id })
        assertTrue(merged.sessions.any { it.id == "keep-club-session" && it.courseId == "keep-club-id" })
    }

    @Test
    fun parseEcardSyncJson_preservesSameMinuteBillsWithTxIdOrSecondLevelTimestamps() {
        val rawJson = """
            {
              "account": {"retcode": "0", "data": {"stuempno": "2510724109", "balance": "50.00"}},
              "billsCurrent": {
                "retcode": "0",
                "data": {
                  "list": [
                    {"billno": "TX-1", "amount": "5.00", "shopname": "一食堂", "billname": "午餐", "paytime": "20261123120015", "tradetype": "2"},
                    {"billno": "TX-2", "amount": "5.00", "shopname": "一食堂", "billname": "午餐", "paytime": "20261123120015", "tradetype": "2"},
                    {"amount": "6.00", "shopname": "超市", "billname": "饮品", "paytime": "20261123120110", "tradetype": "2"},
                    {"amount": "6.00", "shopname": "超市", "billname": "饮品", "paytime": "20261123120145", "tradetype": "2"}
                  ]
                }
              }
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseEcardSyncJson(rawJson).getOrThrow()
        assertEquals(4, parsed.records.size)
        assertEquals(4, parsed.records.map { it.id }.distinct().size)
        val txRecords = parsed.records.filter { it.id.startsWith("ecard-tx-") }
        assertEquals(2, txRecords.size)
        assertEquals("2026-11-23T12:01:45", parsed.records[0].occurredAt)
        assertEquals("2026-11-23T12:01:10", parsed.records[1].occurredAt)
    }
}
