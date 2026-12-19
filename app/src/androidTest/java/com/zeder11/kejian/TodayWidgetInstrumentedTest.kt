package com.zeder11.kejian

import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.widget.TodayListViewsFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class TodayWidgetInstrumentedTest {
    @Test
    fun remoteViewsPutOngoingThenUpcomingBeforeFinishedEvenWhenExamWasEarlier() {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        val now = LocalDateTime.parse("2030-05-16T10:00")
        val day = now.toLocalDate().toString()
        val finished = ExamEntity(title = "合成早考", date = day, startTime = "08:00", endTime = "10:00")
        val ongoing = CampusActivityEntity(title = "合成在场活动", date = day, startTime = "09:50", endTime = "11:00")
        val later = ExamEntity(title = "合成午考", date = day, startTime = "11:30", endTime = "12:30")
        val factory = TodayListViewsFactory(app) { now }
        try {
            runBlocking {
                repo.saveExam(finished)
                repo.saveCampusActivity(ongoing)
                repo.saveExam(later)
            }
            factory.onDataSetChanged()
            val visible = mutableListOf<Pair<String, String>>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val parent = FrameLayout(app)
                for (index in 0 until factory.getCount()) {
                    val view = factory.getViewAt(index).apply(app, parent)
                    val title = view.findViewById<TextView>(R.id.widget_item_title).text.toString()
                    val status = view.findViewById<TextView>(R.id.widget_item_status).text.toString()
                    if ("合成" in title) visible += title to status
                }
            }
            assertEquals(listOf(
                "活动 · 合成在场活动" to "进行中",
                "考试 · 合成午考" to "今日考试",
                "考试 · 合成早考" to "已考"
            ), visible)
            assertTrue(!factory.hasStableIds())
        } finally {
            factory.onDestroy()
            runBlocking {
                repo.deleteExam(finished.id)
                repo.deleteCampusActivity(ongoing.id)
                repo.deleteExam(later.id)
            }
        }
    }
}
