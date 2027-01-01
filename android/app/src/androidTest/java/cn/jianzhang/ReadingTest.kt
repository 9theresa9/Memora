package cn.jianzhang

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import java.io.File

// Tests run only against the built-in synthetic account. Never capture server-login screens.
class ReadingTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun shot(name:String) {
        ui.waitForIdle()
        val cache=InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        // Capture the actual frame through the system compositor, including system insets.
        val bitmap=checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        File(cache,"offline-$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    }

    private fun tap(label:String) {
        ui.onNodeWithText(label).assertIsDisplayed().performClick()
        ui.waitForIdle()
    }

    private fun listItem(label:String) {
        ui.onNodeWithTag("archiveList").performScrollToNode(hasText(label))
        ui.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        ui.waitForIdle()
    }

    private fun open(capture:Boolean=false) {
        if (capture) shot("cover")
        ui.onNodeWithContentDescription("翻开简章").assertIsDisplayed().performClick()
        listItem("以「海风」登录体验")
        ui.onNodeWithText("我的人生书册").assertIsDisplayed()
        if (capture) shot("contents")
    }

    @Test fun turnReadAndReturn() {
        open(true)
        listItem("沿海的日子")
        ui.onNodeWithText("1 / 6").assertIsDisplayed()
        shot("timeline")
        tap("下一页")
        ui.onNodeWithText("2 / 6").assertIsDisplayed()
        tap("读完整这一页")
        ui.onNodeWithText("晚风里的旧唱片").assertIsDisplayed()
        tap("返回")
        ui.onNodeWithText("2 / 6").assertIsDisplayed()
        tap("上一页")
        ui.onNodeWithText("1 / 6").assertIsDisplayed()
        tap("时间目录")
        listItem("借来的黄雨伞")
        ui.onNodeWithText("5 / 6").assertIsDisplayed()
    }

    @Test fun filteredAlbumAndOriginals() {
        open()
        listItem("经历与相册")
        tap("列表")
        tap("查找与筛选")
        ui.onNodeWithTag("searchTerm").performTextInput("白帆")
        ui.onNodeWithTag("searchDay").performScrollTo().performTextInput("2026-06-21")
        ui.activityRule.scenario.onActivity { activity ->
            val ime=activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            ime.hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
        }
        listItem("只看珍藏")
        listItem("查找")
        ui.onNodeWithText("共 1 段",substring=true).assertIsDisplayed()
        tap("相册")
        shot("album")
        ui.onNodeWithContentDescription("浏览照片 · 等一艘白帆").performScrollTo().performClick()
        ui.onNodeWithText("1 / 3").assertIsDisplayed()
        ui.onNodeWithTag("photoPager").performTouchInput {swipeLeft()}
        ui.onNodeWithText("2 / 3").assertIsDisplayed()
        shot("lightbox")
        tap("下一张")
        ui.onNodeWithText("3 / 3").assertIsDisplayed()
        tap("上一张")
        ui.onNodeWithText("2 / 3").assertIsDisplayed()
        tap("返回")
        ui.onNodeWithText("共 1 段",substring=true).assertIsDisplayed()
    }

    @Test fun yearbookUsesEntries() {
        open()
        listItem("年度回望")
        ui.onNodeWithText("2026").assertIsDisplayed()
        shot("year")
        tap("上一年")
        ui.onNodeWithText("2025").assertIsDisplayed()
        listItem("重读 · 搬家的那天")
        ui.onNodeWithText("搬家的那天").assertIsDisplayed()
        tap("返回")
        listItem("下一年")
        tap("下一年")
        ui.onNodeWithText("这一年还没有写下经历。").assertIsDisplayed()
    }

    @Test fun switchingOwnersClearsContents() {
        open()
        tap("整理")
        listItem("退出登录")
        tap("确认")
        listItem("用空白账号「山岚」体验")
        ui.onNodeWithText("还没有章节",substring=true).assertIsDisplayed()
        ui.onNodeWithText("沿海的日子").assertDoesNotExist()
        listItem("经历与相册")
        ui.onNodeWithText("共 0 段",substring=true).assertIsDisplayed()
    }
}
