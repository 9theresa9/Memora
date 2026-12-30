package cn.jianzhang

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class ServerLoginTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun find(label:String):SemanticsNodeInteraction{
        ui.onNodeWithTag("archiveList").performScrollToNode(hasText(label))
        return ui.onNodeWithText(label).performScrollTo()
    }
    private fun await(label:String){
        ui.waitUntil(30000){ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()}
    }
    @Test fun signInAndOut(){
        ui.onNodeWithContentDescription("翻开简章").performClick()
        find("登录自己的简章服务器").performClick()
        find("HTTPS 服务地址").performTextReplacement("https://localhost:18443")
        find("账号").performTextReplacement("ios-sample-b")
        find("密码").performTextReplacement("synthetic-only-ios-sample-b")
        find("登录简章").performClick()
        await("已连接 · ios-sample-b")
        find("写一页").performClick()
        for ((tag, text) in listOf("title" to "回环写作", "body" to "海面亮起了灯。")) {
            ui.onNodeWithTag("archiveList").performScrollToNode(hasTestTag(tag))
            ui.onNodeWithTag(tag).performScrollTo().performTextReplacement(text)
        }
        ui.waitUntil(30000) {
            ui.onAllNodes(hasText("保存") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("保存").performClick()
        await("编辑经历")
        find("海面亮起了灯。").assertIsDisplayed()
        ui.onNodeWithText("返回").performClick()
        ui.onNodeWithText("整理").performClick()
        find("退出登录").performClick()
        ui.onNodeWithText("确认").performClick()
        await("翻开你的书册")
        ui.onNodeWithText("已连接 · ios-sample-b").assertDoesNotExist()
    }
}
