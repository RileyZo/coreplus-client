package com.github.riley.coreplus.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.riley.coreplus.domain.model.GradeCourse
import com.github.riley.coreplus.domain.model.GradeTerm
import com.github.riley.coreplus.domain.model.Grades
import com.github.riley.coreplus.domain.model.GradesSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * [GradesCacheDataSource] 的单元测试，镜像 `ScheduleCacheDataSourceTest`：
 * - 写后读往返相等
 * - 写入后不残留 .tmp 文件
 * - 损坏降级：非法 JSON → read() 返回 null 且出现 .corrupt 备份
 * - clear() 后回到无缓存
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class GradesCacheDataSourceTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    private lateinit var dataSource: GradesCacheDataSource
    private lateinit var filesDir: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        dataSource = GradesCacheDataSource(context, json, Dispatchers.IO)
        filesDir = context.filesDir
        cleanFiles()
    }

    @After
    fun tearDown() = cleanFiles()

    private fun cleanFiles() {
        File(filesDir, "grades_cache.json").delete()
        File(filesDir, "grades_cache.json.tmp").delete()
        File(filesDir, "grades_cache.json.corrupt").delete()
    }

    private fun sampleGrades() = Grades(
        totalCourses = 2,
        summary = GradesSummary(
            courseCount = 2,
            totalCredits = 4.0,
            averageGradePoint = 3.5,
            averageScore = 82.5,
        ),
        terms = listOf(
            GradeTerm(
                term = "2024-2025-1",
                courses = listOf(
                    GradeCourse(
                        id = "g2024-2025-1-0401234-a1b2c3d4",
                        term = "2024-2025-1",
                        courseCode = "0401234",
                        courseName = "高等数学",
                        score = "85",
                        credits = 3.0,
                        totalHours = 48,
                        gradePoint = 3.5,
                        assessment = "考试",
                        examNature = "正常考试",
                        courseAttribute = "必修",
                    ),
                    GradeCourse(
                        id = "g2024-2025-1-0501111-11112222",
                        term = "2024-2025-1",
                        courseName = "体育",
                        score = "优",
                        credits = 1.0,
                        retakeTerm = "2024-2025-2",
                        failed = false,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `write then read returns equal grades`() = runTest {
        val original = sampleGrades()

        assertNull("写入不应有错误", dataSource.write(original))

        assertEquals(original, dataSource.read())
    }

    @Test
    fun `write does not leave tmp files behind`() = runTest {
        dataSource.write(sampleGrades())

        assertFalse(File(filesDir, "grades_cache.json.tmp").exists())
    }

    @Test
    fun `read returns null when cache file does not exist`() = runTest {
        assertNull(dataSource.read())
    }

    @Test
    fun `read returns null and quarantines invalid json`() = runTest {
        File(filesDir, "grades_cache.json").writeText("{ not valid json !!! }", Charsets.UTF_8)

        assertNull(dataSource.read())
        assertTrue(File(filesDir, "grades_cache.json.corrupt").exists())
    }

    @Test
    fun `read returns null when file is empty`() = runTest {
        File(filesDir, "grades_cache.json").writeText("", Charsets.UTF_8)

        assertNull(dataSource.read())
    }

    @Test
    fun `clear makes read return null`() = runTest {
        dataSource.write(sampleGrades())
        assertNotNull(dataSource.read())

        dataSource.clear()

        assertNull(dataSource.read())
    }

    @Test
    fun `multiple writes overwrite - last one wins`() = runTest {
        val first = sampleGrades()
        val second = Grades(
            totalCourses = 1,
            terms = listOf(
                GradeTerm("2025-2026-1", listOf(GradeCourse(id = "g-new", courseName = "新课程", score = "90"))),
            ),
        )

        dataSource.write(first)
        dataSource.write(second)

        assertEquals("整体覆盖：最后一次写入生效", second, dataSource.read())
    }
}