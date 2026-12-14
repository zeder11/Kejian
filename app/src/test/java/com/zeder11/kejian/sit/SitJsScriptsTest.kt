package com.zeder11.kejian.sit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitJsScriptsTest {
    @Test
    fun secondClassIframeRequiresNewDocumentOnTheExpectedOriginAndRoute() {
        val script = SitJsScripts.fetchSecondClassAllAsync
        val pathCheck = script.substringAfter("function isDocumentOnRoute(")
            .substringBefore("async function openInFrame(")
        assertTrue(pathCheck.contains("doc.location.origin !== 'https://xg.sit.edu.cn'"))
        assertTrue(pathCheck.contains("""doc.location.pathname || '').replace(/\/+${'$'}/, '')"""))
        assertTrue(pathCheck.contains("path === targetPath || path.indexOf(targetPath + '/') === 0"))

        val open = script.substringAfter("async function openInFrame(").substringBefore("(async function()")
        val readPrevious = open.indexOf("var prevDoc = frame.contentDocument;")
        assertTrue(readPrevious in 0 until open.indexOf("frame.src = url;"))
        assertTrue(open.contains("doc !== prevDoc && isDocumentOnRoute(doc, targetPath)"))
        assertTrue(open.contains("frame.contentDocument === doc && isDocumentOnRoute(doc, targetPath)"))
    }

    @Test
    fun secondClassPayloadsReportDocumentPathsAndParserRejectsCrossedRoutes() {
        val script = SitJsScripts.fetchSecondClassAllAsync
        for (function in listOf("parseSummaryDoc", "parseRecordsDoc", "collectAllRecords", "parseActivitiesListDoc")) {
            val payloadBuilder = script.substringAfter("function $function(").substringBefore("\n    }")
            assertTrue(function, payloadBuilder.contains("routePath: doc.location.pathname"))
        }
        assertFalse(Regex("""routePath:\s*['"]""").containsMatchIn(script))

        val crossedRoutes = """
            {
              "summary": { "routePath": "/dektxf/xfqktj/mobile/", "fields": { "学分": "1.25" } },
              "records": { "routePath": "/apply-manage/group/xshd", "status": "COMPLETE", "items": [] },
              "activities": { "routePath": "/apply-manage/xsrd", "status": "COMPLETE", "items": [] }
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseSecondClassAllJson(crossedRoutes).getOrThrow()
        assertEquals(125, parsed.summary.data?.effectiveCreditsScaled)
        assertEquals(SecondClassSyncStatus.FAILED, parsed.records.status)
        assertEquals(SecondClassSyncStatus.FAILED, parsed.activities.status)
    }

    @Test
    fun allSecondClassScriptsShareTheStudentIdExtractor() {
        val scripts = listOf(
            SitJsScripts.fetchSecondClassSummaryAsync,
            SitJsScripts.fetchSecondClassRecordsAsync,
            SitJsScripts.fetchAppliedActivitiesAsync,
            SitJsScripts.fetchSecondClassAllAsync
        )
        val matchExpression = Regex("""line\.match\(/([^/\n]*学号[^/\n]*)/\)""")
        val sharedExtractor = scripts.first().substringAfter("function extractStudentId(lines) {")
            .substringBefore("return '';")
        for ((index, script) in scripts.withIndex()) {
            assertTrue(script.contains("function extractStudentId(lines) {" + sharedExtractor))
            assertEquals(if (index == scripts.lastIndex) 5 else 2, Regex("""extractStudentId\(""").findAll(script).count())
            val pattern = Regex(matchExpression.findAll(script).single().groupValues[1])
            assertEquals("00000001", pattern.find("学号：00000001")?.groupValues?.get(1))
            assertEquals("000000000002", pattern.find("姓名：测试 学号 : 000000000002")?.groupValues?.get(1))
            assertEquals("2500000109", pattern.find("姓名：测试 学号：2500000109 班级：25000001 年级：2025")?.groupValues?.get(1))
            assertNull(pattern.find("班级：25000001"))
            assertNull(pattern.find("活动名称：QQ 群 000000001"))
            assertNull(pattern.find("活动介绍：00000000001；活动编号 202612030001"))
            assertNull(pattern.find("创建时间：20261203"))
            assertNull(pattern.find("学号：0000000000001"))
            assertFalse(script.contains("line.indexOf('班级') < 0 && line.indexOf('年级') < 0"))
        }
        assertTrue(sharedExtractor.contains("Math.min(cleaned.length - 1, i + 12)"))
        assertTrue(sharedExtractor.contains("fields.size >= 2"))
        assertTrue(sharedExtractor.contains("""replace(/[\u200B-\u200D\uFEFF]/g, '')"""))
        val headerPattern = Regex(
            Regex("""cleaned\[i\]\.match\(/([^/\n]+)/\)""").find(sharedExtractor)!!.groupValues[1]
        )
        assertEquals("2500000109", headerPattern.matchEntire("测试同学2500000109")?.groupValues?.get(2))
        assertEquals("2500000109", headerPattern.matchEntire("测试同学 2500000109")?.groupValues?.get(2))
        assertEquals("2500000109", headerPattern.matchEntire("测试同学(2500000109)")?.groupValues?.get(2))
        assertNull(headerPattern.matchEntire("测试同学0000000000001"))
        assertNull(headerPattern.matchEntire("班级：25000001"))
        assertTrue(scripts.last().contains("(activities && activities.studentId) || extractStudentId(readLines(document).lines) || '';"))
    }

    @Test
    fun silentEcardErrorsStillReplyUnderTheActiveRequestId() {
        val script = SitJsScripts.fetchEcardDataAsync(silent = true)
        assertTrue(script.contains("KeJianBridge.onError('ecard_auto', 'ECARD_AUTH_EXPIRED:"))
        assertTrue(script.contains("KeJianBridge.onError('ecard_auto', '同步电子校园卡失败："))
        assertTrue(script.contains("KeJianBridge.onResult('ecard_auto'"))
        val wrapped = SitJsScripts.withOriginCheckedMessage(script, "test-request")
        assertTrue(wrapped.contains("requestId: 'test-request', kind: kind, payload: payload, isError: isError"))
        assertTrue(wrapped.contains("syncReply.onError('ecard_auto'"))
    }

    @Test
    fun secondClassRecordsConsumeWrappedLineBeforeContinuationCheck() {
        val singleBody = SitJsScripts.fetchSecondClassRecordsAsync
            .substringAfter("if (!v && i + 1 < rawLines.length)")
            .substringBefore("if (k === '创建时间')")
        assertTrue(Regex("""v = nxt;\s+i\+\+;""").containsMatchIn(singleBody))
        assertTrue(Regex("""v = v \+ cont;\s+i\+\+;""").containsMatchIn(singleBody))

        val batchBody = SitJsScripts.fetchSecondClassAllAsync
            .substringAfter("function parseRecordsDoc(")
            .substringBefore("\n    }")
        assertTrue(Regex("""v = r\.lines\[i \+ 1\];\s+i\+\+;""").containsMatchIn(batchBody))
        assertTrue(Regex("""v = v \+ cont;\s+i\+\+;""").containsMatchIn(batchBody))
    }

    @Test
    fun secondClassAllActivitiesSlicePopupAndUseEnabledNextControl() {
        val script = SitJsScripts.fetchSecondClassAllAsync
        val listFn = script.substringAfter("function parseActivitiesListDoc(").substringBefore("\n    }")
        assertTrue(listFn.contains("var detailIdx = r.lines.indexOf('活动信息');"))
        assertTrue(listFn.contains("extractStudentId(headerLines)"))
        assertTrue(listFn.contains("findEnabledNextControl(doc) ? 'PARTIAL' : 'COMPLETE'"))
        assertFalse(listFn.contains("r.text.indexOf('下一页')"))

        val enrichFn = script.substringAfter("async function enrichActivitiesWithDetails(")
            .substringBefore("var viewBtns = [];")
        assertTrue(enrichFn.contains("readLines(doc).lines.indexOf('活动信息') >= 0"))
        assertTrue(enrichFn.contains("closeDetailPopup(doc);"))
    }

    @Test
    fun jwxtExamAndGradeScriptsShareAutoPaginationHelper() {
        val scripts = listOf(
            SitJsScripts.fetchExamsAsync,
            SitJsScripts.fetchGradesAsync,
            SitJsScripts.fetchJwxtAllAsync
        )
        val helper = scripts.first()
            .substringAfter("async function fetchPagedJwxt(")
            .substringBefore("return { kind: 'ok', raw: JSON.stringify(merged) };")
        assertTrue(helper.contains("queryModel.currentPage="))
        assertTrue(helper.contains("function postWithBudget("))
        assertTrue(helper.contains("if (totalPage > 0 && page > totalPage) break;"))
        assertTrue(helper.contains("if (totalResult > 0 && allItems.length >= totalResult) break;"))
        assertTrue(helper.contains("if (returnedPage > 0 && returnedPage !== page)"))
        assertTrue(helper.contains("if (seenPageSigs.has(pageSig))"))
        assertTrue(helper.contains("merged.kejianPartial = true;"))
        assertTrue(helper.contains("Array.isArray(firstObj.data)"))
        assertTrue(helper.contains("currentPage: lastCompletedPage"))
        for ((index, script) in scripts.withIndex()) {
            assertTrue(script.contains("async function fetchPagedJwxt(" + helper))
            val expectedCalls = if (index == scripts.lastIndex) 3 else 2
            assertEquals(expectedCalls, Regex("""fetchPagedJwxt\(""").findAll(script).count())
        }

        for (standalone in listOf(SitJsScripts.fetchExamsAsync, SitJsScripts.fetchGradesAsync)) {
            assertTrue(standalone.contains("headerMatchesKind"))
            val authBlock = standalone.substringAfter("if (outcome.kind === 'auth') {")
                .substringBefore("if (outcome.kind === 'http_error')")
            assertFalse(authBlock.contains("readDomGrid"))
        }
    }
}
