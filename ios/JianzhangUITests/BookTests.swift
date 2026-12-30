import XCTest

final class BookTests: XCTestCase {
    let app = XCUIApplication()

    override func setUpWithError() throws {
        continueAfterFailure = false
        if name.contains("LargeText") {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName","UICTContentSizeCategoryAccessibilityM"]
        }
        app.launch()
        print("Simulator viewport in points",app.frame.size)
        press("翻开简章")
        press("以「海风」登录体验")
        see("我的人生书册")
    }

    // Only this offline suite records screenshots, never the service-login tests.
    private func capture(_ label:String) {
        let image=XCTAttachment(data:XCUIScreen.main.screenshot().pngRepresentation,uniformTypeIdentifier:"public.png")
        image.name="Jianzhang-"+label+".png"
        image.lifetime = .keepAlways
        add(image)
    }

    private func see(_ label: String, file: StaticString = #filePath, line: UInt = #line) {
        let match = app.staticTexts.matching(NSPredicate(format:"label CONTAINS %@", label)).firstMatch
        XCTAssertTrue(match.waitForExistence(timeout: 8), "Missing \(label)", file: file, line: line)
    }

    private func press(_ label: String, file: StaticString = #filePath, line: UInt = #line) {
        let item = app.buttons.matching(NSPredicate(format:"label BEGINSWITH %@", label)).firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 8), "Missing button \(label)", file: file, line: line)
        // Scroll explicitly for content below the fold. Keep horizontal page gestures separate.
        for _ in 0..<9 where !item.isHittable {
            if item.frame.midY < app.frame.midY { app.swipeDown() } else { app.swipeUp() }
        }
        if !item.isHittable { print(app.debugDescription) }
        XCTAssertTrue(item.isHittable, "Covered button \(label)", file:file, line:line)
        item.tap()
    }

    func testBookReturnsToPage() {
        capture("contents")
        press("沿海的日子")
        see("1  /  6")
        capture("leaf")
        press("下一页")
        see("2  /  6")
        press("读完整这一页")
        see("晚风里的旧唱片")
        press("‹  返回")
        see("2  /  6")
        press("‹ 上一页")
        see("1  /  6")
        press("‹  返回")
        see("我的人生书册")
    }

    func testWriteAndCompare() {
        press("＋ 写一页")
        let editor = app.textViews.firstMatch
        XCTAssertTrue(editor.waitForExistence(timeout: 5))
        capture("letter")
        editor.tap()
        editor.typeText("JournalBody")
        press("保存")
        see("JournalBody")
        press("＋ 补写一则感悟")
        let note = app.textViews["后来写下的感悟"]
        XCTAssertTrue(note.waitForExistence(timeout: 5))
        note.tap()
        note.typeText("JournalNote")
        press("保存")
        see("JournalNote")
        press("当时与现在")
        see("JournalNote")
        press("翻开原经历")
        see("JournalBody")
    }

    func testFragmentAndTopic() {
        press("片段箱")
        press("在旧书里捡到")
        press("整理为经历")
        press("沿海的日子")
        press("确认整理")
        press("已整理 · ")
        see("在旧书里捡到")
        press("查看照片")
        see("1 / 1")
        see("合成风景")
        press("‹  返回")
        press("‹  返回")
        press("‹  返回")
        press("‹  返回")
        press("人生专题")
        press("写给夏天")
        press("✧  等一艘白帆")
        see("爸爸说")
    }

    func testLogoutAndSwitch() {
        press("整理")
        press("退出登录")
        press("确认")
        press("用空白账号")
        see("还没有章节")
        XCTAssertFalse(app.buttons.matching(NSPredicate(format:"label CONTAINS %@", "沿海的日子")).firstMatch.exists)
    }

    func testGalleryPagingAndRestore() {
        press("经历与相册")
        press("浏览照片 · 等一艘白帆")
        see("1 / 3")
        capture("lightbox")
        app.swipeLeft()
        see("2 / 3")
        press("跳到第 3 张")
        see("3 / 3")
        press("‹ 上一张")
        see("2 / 3")
        press("移除照片")
        press("确认")
        press("✧  等一艘白帆")
        press("恢复照片 1")
        press("查看照片 3 / 3")
        see("3 / 3")
        press("‹  返回")
        see("爸爸说")
    }

    func testAnnualSelectionAndReturn() {
        press("年度回望")
        see("想让这一天再长一些。")
        capture("year")
        press("‹ 上一年")
        see("2025")
        press("重读 · 搬家的那天")
        see("空屋的信箱")
        press("‹  返回")
        see("2025")
        press("下一年")
        press("下一年")
        see("这一年还没有写下经历")
    }

    func testBackRestoresScrolledIndex() {
        app.swipeUp()
        app.swipeUp()
        let topics=app.buttons.matching(NSPredicate(format:"label BEGINSWITH %@","人生专题")).firstMatch
        XCTAssertTrue(topics.isHittable)
        let before=topics.frame.midY
        topics.tap()
        see("把不同章节里的经历")
        press("‹  返回")
        see("我的人生书册")
        XCTAssertTrue(topics.isHittable)
        XCTAssertEqual(topics.frame.midY,before,accuracy:32)
    }

    func testLargeTextAndLandscape() {
        press("沿海的日子")
        XCUIDevice.shared.orientation = .landscapeLeft
        defer {XCUIDevice.shared.orientation = .portrait}
        press("下一页")
        see("2  /  6")
        press("读完整这一页")
        see("听完这一面")
        press("‹  返回")
        see("2  /  6")
        capture("landscape")
        XCTAssertGreaterThan(app.frame.width,app.frame.height)
        print("Landscape viewport in points",app.frame.size)
    }
}
