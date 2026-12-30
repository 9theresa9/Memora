package cn.jianzhang

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Only uses the built-in synthetic account. No system photo, key or file access. */
class WritingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun enterFromCover() {
        compose.onNodeWithContentDescription("翻开简章").performClick()
        tap("以「海风」登录体验")
        see("我的人生书册")
    }

    private fun scrollTo(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.waitForIdle()
        // LazyColumn omits off-screen children from the semantics tree.
        compose.onNodeWithTag("archiveList").performScrollToNode(matcher)
        return compose.onNode(matcher).performScrollTo().assertIsDisplayed()
    }

    private fun tap(label: String) { scrollTo(hasText(label)).performClick() }
    private fun see(label: String) { scrollTo(hasText(label)) }
    private fun enter(tag: String, value: String) {
        scrollTo(hasTestTag(tag)).performTextReplacement(value)
    }
    private fun control(label: String) {
        // Fixed toolbar actions and confirmation dialogs have no scrollable ancestor.
        compose.onNodeWithText(label).assertIsEnabled().performClick()
    }

    @Test fun twoPhotosAndReflection() {
        tap("写一页")
        enter("title", "双图日记")
        enter("body", "海面风平浪静")
        enter("feelings", "当时的想法")
        tap("白帆")
        tap("暮色")
        see("照片  2 / 6")
        control("保存")
        see("查看照片 2 / 2")
        tap("补写感悟")
        enter("body", "后来有了新的理解")
        control("保存")
        tap("当时与现在")
        see("当时的想法")
        see("后来有了新的理解")
        tap("翻开原经历")
        see("海面风平浪静")
    }

    @Test fun fragmentConversionRetainsSourcePhotos() {
        val original = "在旧书里捡到一张去海边的车票。"
        tap("片段箱")
        tap(original)
        tap("整理为经历")
        enter("title", "车票往事")
        tap("沿海的日子")
        control("确认整理")
        see("已整理 · 车票往事")
        see("查看照片 1 / 1")
        tap("移入回收站")
        control("确认")
        tap("片段回收站")
        tap(original)
        tap("恢复片段")
        tap("回到片段箱")
        tap(original)
        see("查看照片 1 / 1")
        tap("已整理 · 车票往事")
        see(original)
        see("查看照片 1 / 1")
    }

    @Test fun topicReferencesTrackEdits() {
        tap("人生专题")
        tap("新建专题")
        enter("title", "两场天气")
        tap("＋ 等一艘白帆")
        tap("＋ 借来的黄雨伞")
        tap("上移")
        see("1   借来的黄雨伞")
        control("保存")
        tap("借来的黄雨伞")
        tap("编辑经历")
        enter("title", "改名的黄雨伞")
        control("保存")
        control("返回")
        see("改名的黄雨伞")
        see("等一艘白帆")
    }

    @Test fun textDraftRequiresAcknowledgingExcludedPhotos() {
        tap("写一页")
        enter("title", "文字底稿")
        enter("body", "这里是未完成的草稿")
        tap("月夜")
        tap("暂存文字并返回")
        control("只暂存文字")
        tap("文字草稿")
        tap("文字底稿")
        tap("查看并恢复")
        scrollTo(hasTestTag("body")).assertTextContains("这里是未完成的草稿")
        see("照片  0 / 6")
        control("保存")
        see("这里是未完成的草稿")
        control("返回")
        see("没有待恢复的文字。")

        // An interrupted upload is a different state from a deliberate text-only draft.
        // Supply the same marker the HTTPS test recovers, then exercise the normal UI.
        compose.activityRule.scenario.onActivity {
            ViewModelProvider(it)[Journal::class.java].recover(Draft(
                Record("entry", body = "不确定的提交"), status = "NEW", hadFiles = true, uncertain = true
            ))
        }
        see("原提交带有照片，草稿只保留了文字。请核对原记录和照片，不能仅按文字重试。")
        tap("读取服务器版本")
        see("请先返回列表，核对是否已经生成正式记录。")
        see("取消")
        compose.onNodeWithText("按原提交键重试").assertDoesNotExist()
        compose.onNodeWithText("保存").assertDoesNotExist()
    }

    @Test fun revokeAndReviewExportHistory() {
        control("整理")
        tap("登录会话")
        see("其他会话")
        tap("结束其他会话")
        control("确认")
        see("当前会话")
        compose.onNodeWithText("其他会话").assertDoesNotExist()
        control("返回")
        tap("安全记录")
        see("撤销会话 · 成功")
        control("返回")
        tap("个人内容导出")
        tap("生成模拟清单")
        see("等一艘白帆 · 3 张照片")
        tap("查看生成记录")
        see("模拟清单 · 16 条")
        compose.onNodeWithText("已写入所选文件。").assertDoesNotExist()
    }
}
