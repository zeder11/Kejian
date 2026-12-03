package com.zeder11.kejian.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

class RoomSchemaMigrationTest {

    private fun resolveAppFile(relativeFromApp: String): File {
        val candidates = listOf(
            File(relativeFromApp),
            File("app", relativeFromApp)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("找不到文件: $relativeFromApp (cwd=${File(".").absolutePath})")
    }

    private fun normalizeSql(sql: String): String =
        sql.trim()
            .replace("\r\n", " ")
            .replace("\n", " ")
            .replace(Regex("""\s+"""), " ")
            .replace("( ", "(")
            .replace(" )", ")")

    @Test
    fun schemaV10_andMigration9To10_matchCourseMetadataColumns() {
        fun schema(version: Int) = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/$version.json").readText()
        ).jsonObject.getValue("database").jsonObject

        val db9 = schema(9)
        val db10 = schema(10)
        assertEquals(9, db9.getValue("version").jsonPrimitive.int)
        assertEquals(10, db10.getValue("version").jsonPrimitive.int)
        val tables9 = db9.getValue("entities").jsonArray.map { it.jsonObject }
            .associateBy { it.getValue("tableName").jsonPrimitive.content }
        val tables10 = db10.getValue("entities").jsonArray.map { it.jsonObject }
            .associateBy { it.getValue("tableName").jsonPrimitive.content }
        assertEquals(tables9 - "courses", tables10 - "courses")

        val courses9 = tables9.getValue("courses")
        val courses10 = tables10.getValue("courses")
        assertEquals(courses9.getValue("primaryKey"), courses10.getValue("primaryKey"))
        val fields9 = courses9.getValue("fields").jsonArray
        val fields10 = courses10.getValue("fields").jsonArray
        assertEquals(fields9.toList(), fields10.take(fields9.size))
        val newFields = fields10.drop(fields9.size).map { it.jsonObject }
        assertEquals(listOf("courseCode", "teachingClass"), newFields.map { it.getValue("columnName").jsonPrimitive.content })

        val createSql = normalizeSql(courses10.getValue("createSql").jsonPrimitive.content)
        val expectedMigrationSql = newFields.map { field ->
            val name = field.getValue("columnName").jsonPrimitive.content
            assertEquals("TEXT", field.getValue("affinity").jsonPrimitive.content)
            assertTrue(field.getValue("notNull").jsonPrimitive.boolean)
            assertEquals("''", field.getValue("defaultValue").jsonPrimitive.content)
            val column = "`$name` TEXT NOT NULL DEFAULT ''"
            assertTrue(createSql.contains(column))
            "ALTER TABLE `courses` ADD COLUMN $column"
        }
        val dbSource = resolveAppFile("src/main/java/com/zeder11/kejian/data/Database.kt").readText()
        val migrationBody = Regex(
            """val\s+MIGRATION_9_10\s*=\s*object\s*:\s*Migration\(9,\s*10\)\s*\{(.*?)^\s*\}""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
        ).find(dbSource)?.groupValues?.get(1) ?: error("缺少 MIGRATION_9_10")
        val migrationSql = Regex("""db\.execSQL\("([^"]+)"\)""").findAll(migrationBody)
            .map { normalizeSql(it.groupValues[1]) }.toList()
        assertEquals(expectedMigrationSql, migrationSql)

        val registration = Regex("""\.addMigrations\(([^)]*)\)""")
            .find(dbSource.substringAfter("fun create(context: Context)"))?.groupValues?.get(1)
            ?: error("KeJianDatabase.create 缺少迁移注册")
        assertEquals(
            (1..9).map { "MIGRATION_${it}_${it + 1}" },
            Regex("""MIGRATION_\d+_\d+""").findAll(registration).map { it.value }.toList()
        )
    }

    @Test
    fun schemaV7_andMigration6To7_matchArchivedSemestersDdlExactly() {
        val v6Json = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/6.json").readText()
        ).jsonObject
        val v7Json = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/7.json").readText()
        ).jsonObject

        val db6 = v6Json.getValue("database").jsonObject
        val db7 = v7Json.getValue("database").jsonObject
        assertEquals(6, db6.getValue("version").jsonPrimitive.int)
        assertEquals(7, db7.getValue("version").jsonPrimitive.int)

        val tables6 = db6.getValue("entities").jsonArray.map { it.jsonObject.getValue("tableName").jsonPrimitive.content }
        val entities7 = db7.getValue("entities").jsonArray.map { it.jsonObject }
        val tables7 = entities7.map { it.getValue("tableName").jsonPrimitive.content }
        assertTrue(tables7.containsAll(tables6))
        assertTrue(tables7.contains("archived_semesters"))

        val archivedEntity = entities7.first { it.getValue("tableName").jsonPrimitive.content == "archived_semesters" }
        val schemaCreateSql = archivedEntity.getValue("createSql").jsonPrimitive.content
            .replace("\${TABLE_NAME}", "archived_semesters")
        val primaryKeyCols = archivedEntity.getValue("primaryKey").jsonObject
            .getValue("columnNames").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("id"), primaryKeyCols)

        val fieldCols = archivedEntity.getValue("fields").jsonArray
            .map { it.jsonObject.getValue("columnName").jsonPrimitive.content }
        assertEquals(
            listOf("id", "name", "firstWeekMonday", "totalWeeks", "courseCount", "archivedAt", "snapshotJson"),
            fieldCols
        )

        val schemaIndex = archivedEntity.getValue("indices").jsonArray.first().jsonObject
        assertEquals("index_archived_semesters_archivedAt", schemaIndex.getValue("name").jsonPrimitive.content)
        val schemaIndexSql = schemaIndex.getValue("createSql").jsonPrimitive.content
            .replace("\${TABLE_NAME}", "archived_semesters")

        val dbSource = resolveAppFile("src/main/java/com/zeder11/kejian/data/Database.kt").readText()
        val migrationMatch = Regex(
            """val\s+MIGRATION_6_7\s*=\s*object\s*:\s*Migration\(6,\s*7\)\s*\{(.*?)^\s*\}""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
        ).find(dbSource)
        assertNotNull("Database.kt 必须定义 MIGRATION_6_7", migrationMatch)
        val migrationBody = migrationMatch!!.groupValues[1]

        val createTableInMigration = Regex("""CREATE TABLE IF NOT EXISTS `archived_semesters` \(.*?PRIMARY KEY\(`id`\)\s*\)""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(migrationBody)?.value
        assertNotNull("MIGRATION_6_7 必须包含 archived_semesters 建表 SQL", createTableInMigration)
        assertEquals(normalizeSql(schemaCreateSql), normalizeSql(createTableInMigration!!))

        val createIndexInMigration = Regex("""CREATE INDEX IF NOT EXISTS `index_archived_semesters_archivedAt` ON `archived_semesters` \(`archivedAt`\)""")
            .find(migrationBody)?.value
        assertNotNull("MIGRATION_6_7 必须包含 archivedAt 索引 SQL", createIndexInMigration)
        assertEquals(normalizeSql(schemaIndexSql), normalizeSql(createIndexInMigration!!))

        assertTrue(
            "KeJianDatabase.create 必须注册 MIGRATION_6_7",
            dbSource.contains("MIGRATION_6_7")
        )
    }

    @Test
    fun schemaV8_andMigration7To8_matchAppConfigDdlAndEncodeDecodeRoundTrips() {
        val v7Json = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/7.json").readText()
        ).jsonObject
        val v8Json = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/8.json").readText()
        ).jsonObject

        val db7 = v7Json.getValue("database").jsonObject
        val db8 = v8Json.getValue("database").jsonObject
        assertEquals(7, db7.getValue("version").jsonPrimitive.int)
        assertEquals(8, db8.getValue("version").jsonPrimitive.int)

        val tables7 = db7.getValue("entities").jsonArray.map { it.jsonObject.getValue("tableName").jsonPrimitive.content }
        val entities8 = db8.getValue("entities").jsonArray.map { it.jsonObject }
        val tables8 = entities8.map { it.getValue("tableName").jsonPrimitive.content }
        assertTrue(tables8.containsAll(tables7))
        assertTrue(tables8.contains("app_config"))

        val appConfigEntity = entities8.first { it.getValue("tableName").jsonPrimitive.content == "app_config" }
        val schemaCreateSql = appConfigEntity.getValue("createSql").jsonPrimitive.content
            .replace("\${TABLE_NAME}", "app_config")
        val primaryKeyCols = appConfigEntity.getValue("primaryKey").jsonObject
            .getValue("columnNames").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("id"), primaryKeyCols)
        val fieldCols = appConfigEntity.getValue("fields").jsonArray
            .map { it.jsonObject.getValue("columnName").jsonPrimitive.content }
        assertEquals(listOf("id", "semesterSettingsJson", "campusProfileJson"), fieldCols)

        val dbSource = resolveAppFile("src/main/java/com/zeder11/kejian/data/Database.kt").readText()
        val migrationMatch = Regex(
            """val\s+MIGRATION_7_8\s*=\s*object\s*:\s*Migration\(7,\s*8\)\s*\{(.*?)^\s*\}""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
        ).find(dbSource)
        assertNotNull("Database.kt 必须定义 MIGRATION_7_8", migrationMatch)
        val createTableInMigration = Regex(
            """CREATE TABLE IF NOT EXISTS `app_config` \(.*?PRIMARY KEY\(`id`\)\s*\)""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        ).find(migrationMatch!!.groupValues[1])?.value
        assertNotNull("MIGRATION_7_8 必须包含 app_config 建表 SQL", createTableInMigration)
        assertEquals(normalizeSql(schemaCreateSql), normalizeSql(createTableInMigration!!))
        assertTrue("KeJianDatabase.create 必须注册 MIGRATION_7_8", dbSource.contains("MIGRATION_7_8"))

        val settings = SemesterSettings(firstWeekMonday = "2027-02-22", totalWeeks = 18, periods = xuhuiPeriodTimes())
        val profile = CampusProfile(studentId = "2510724109", cardBalance = 57.5, dormRoomLabel = "奉贤1-101")
        val row = BackupCodec.encodeAppConfig(settings, profile)
        assertEquals(AppConfigEntity.ACTIVE_ID, row.id)
        assertEquals(settings, BackupCodec.decodeSemesterSettings(row.semesterSettingsJson))
        assertEquals(profile, BackupCodec.decodeCampusProfile(row.campusProfileJson))
    }

    @Test
    fun multiSemesterBackup_staysWellBelowImportCharacterLimit() {
        val baseSettings = SemesterSettings(
            firstWeekMonday = "2026-09-14",
            totalWeeks = 20,
            periods = fengxianPeriodTimes()
        )
        val archives = (1..4).map { semIdx ->
            val courses = (1..12).map { cIdx ->
                CourseEntity(
                    id = "arch-$semIdx-c-$cIdx",
                    name = "第${semIdx}学期专业课$cIdx",
                    teacher = "教师$cIdx",
                    location = "奉贤校区 A${100 + cIdx}",
                    colorIndex = cIdx % 6,
                    note = "第${semIdx}学期课程备注"
                )
            }
            val sessions = courses.flatMapIndexed { idx, course ->
                listOf(
                    SessionEntity(
                        id = "arch-$semIdx-s-${idx}-1",
                        courseId = course.id,
                        weekday = (idx % 5) + 1,
                        startPeriod = 1,
                        endPeriod = 2,
                        weekType = WeekType.ALL,
                        weeks = (1..16).toList()
                    ),
                    SessionEntity(
                        id = "arch-$semIdx-s-${idx}-2",
                        courseId = course.id,
                        weekday = ((idx + 2) % 5) + 1,
                        startPeriod = 3,
                        endPeriod = 4,
                        weekType = WeekType.ALL,
                        weeks = (1..16).toList()
                    )
                )
            }
            val monday = LocalDate.of(2022 + semIdx, 9, 1)
                .with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
                .toString()
            val payload = ArchivedSemesterPayload(
                settings = baseSettings.copy(firstWeekMonday = monday),
                courses = courses,
                sessions = sessions,
                exams = listOf(
                    ExamEntity(
                        id = "arch-$semIdx-ex-1",
                        title = "第${semIdx}学期期末考试",
                        courseId = courses.first().id,
                        date = "202${3 + semIdx}-01-12",
                        startTime = "09:00",
                        endTime = "11:00",
                        location = "B201"
                    )
                )
            )
            ArchivedSemesterEntity(
                id = "archive-$semIdx",
                name = "202${2 + semIdx}-202${3 + semIdx}-1 秋",
                firstWeekMonday = payload.settings.firstWeekMonday,
                totalWeeks = payload.settings.totalWeeks,
                courseCount = courses.size,
                archivedAt = "2026-11-23T04:00:00Z",
                snapshotJson = BackupCodec.encodeArchivePayload(payload)
            )
        }
        val backup = BackupData(
            schemaVersion = 6,
            exportedAt = "2026-11-23T04:00:00Z",
            settings = baseSettings,
            courses = listOf(CourseEntity(id = "cur-1", name = "当前学期课程")),
            sessions = listOf(SessionEntity(id = "cur-s1", courseId = "cur-1", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = (1..16).toList())),
            archivedSemesters = archives
        )
        val encoded = BackupCodec.encode(backup)
        assertTrue("4 学期整表备份长度应远小于 4,000,000 字符，当前=${encoded.length}", encoded.length < 4_000_000)

        val decoded = BackupCodec.decodeAndValidate(encoded)
        assertEquals(6, decoded.schemaVersion)
        assertEquals(4, decoded.archivedSemesters.size)
        decoded.archivedSemesters.forEach { entity ->
            val decodedPayload = BackupCodec.decodeArchivePayload(entity.snapshotJson)
            assertEquals(12, decodedPayload.courses.size)
            assertEquals(24, decodedPayload.sessions.size)
        }
    }

    @Test
    fun schemaV9_andMigration8To9_matchSecondClassTablesDdl() {
        val v8Json = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/8.json").readText()
        ).jsonObject
        val v9Json = Json.parseToJsonElement(
            resolveAppFile("schemas/com.zeder11.kejian.data.KeJianDatabase/9.json").readText()
        ).jsonObject

        val db8 = v8Json.getValue("database").jsonObject
        val db9 = v9Json.getValue("database").jsonObject
        assertEquals(8, db8.getValue("version").jsonPrimitive.int)
        assertEquals(9, db9.getValue("version").jsonPrimitive.int)

        val tables8 = db8.getValue("entities").jsonArray.map { it.jsonObject.getValue("tableName").jsonPrimitive.content }
        val entities9 = db9.getValue("entities").jsonArray.map { it.jsonObject }
        val tables9 = entities9.map { it.getValue("tableName").jsonPrimitive.content }
        assertTrue(tables9.containsAll(tables8))
        val newTables = listOf("second_class_config", "second_class_records", "campus_activities")
        assertTrue(tables9.containsAll(newTables))

        val dbSource = resolveAppFile("src/main/java/com/zeder11/kejian/data/Database.kt").readText()
        val migrationMatch = Regex(
            """val\s+MIGRATION_8_9\s*=\s*object\s*:\s*Migration\(8,\s*9\)\s*\{(.*?)^\s*\}""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE)
        ).find(dbSource)
        assertNotNull("Database.kt 必须定义 MIGRATION_8_9", migrationMatch)
        val migrationBody = migrationMatch!!.groupValues[1]

        newTables.forEach { tableName ->
            val entityObj = entities9.first { it.getValue("tableName").jsonPrimitive.content == tableName }
            val schemaCreateSql = entityObj.getValue("createSql").jsonPrimitive.content
                .replace("\${TABLE_NAME}", tableName)
            val createTableInMigration = Regex(
                """CREATE TABLE IF NOT EXISTS `$tableName` \(.*?PRIMARY KEY\(`id`\)\s*\)""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            ).find(migrationBody)?.value
            assertNotNull("MIGRATION_8_9 必须包含 $tableName 建表 SQL", createTableInMigration)
            assertEquals(normalizeSql(schemaCreateSql), normalizeSql(createTableInMigration!!))

            entityObj.getValue("indices").jsonArray.forEach { idxEl ->
                val idxObj = idxEl.jsonObject
                val idxName = idxObj.getValue("name").jsonPrimitive.content
                val schemaIdxSql = idxObj.getValue("createSql").jsonPrimitive.content
                    .replace("\${TABLE_NAME}", tableName)
                val idxInMigration = Regex(
                    """CREATE INDEX IF NOT EXISTS `$idxName` ON `$tableName` \([^)]+\)"""
                ).find(migrationBody)?.value
                assertNotNull("MIGRATION_8_9 必须包含 $idxName 索引 SQL", idxInMigration)
                assertEquals(normalizeSql(schemaIdxSql), normalizeSql(idxInMigration!!))
            }
        }
        assertTrue("KeJianDatabase.create 必须注册 MIGRATION_8_9", dbSource.contains("MIGRATION_8_9"))
    }
}
