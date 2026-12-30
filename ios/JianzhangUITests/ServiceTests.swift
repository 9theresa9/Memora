import XCTest
import Foundation

// These tests compile the very same API, Pages, Wire and Mapping files as the app.
// Only the throwaway loopback service is eligible. No production configuration.
final class ServiceTests: XCTestCase {
    private struct PhotoSample: Decodable {
        let caseID, multipartField, mime, fragmentBody: String
        let originalsBase64: [String]
        let expectedCount: Int
    }

    private func checkOriginals(_ api: JournalAPI, _ record: Record, _ sample: PhotoSample) async throws {
        XCTAssertEqual(record.photos.count, sample.expectedCount)
        var downloaded = [String]()
        for id in record.photos {
            let full = try await api.photo(record.kind,id,full:true,download:true)
            XCTAssertEqual(full.mime,sample.mime)
            downloaded.append(full.data.base64EncodedString())
        }
        XCTAssertEqual(downloaded.sorted(), sample.originalsBase64.sorted())
    }

    private func login(_ name: String) async throws -> JournalAPI {
        let api = try JournalAPI("https://127.0.0.1:18443")
        let user = try await api.login(name, "synthetic-only-" + name)
        XCTAssertEqual(user, name)
        return api
    }

    func testHTTPSRoundTrip() async throws {
        let a = try await login("ios-sample-a")
        let b = try await login("ios-sample-b")
        let stage = Record(kind:"stage",title:"Swift stage",ongoing:true)
        let stageResponse = try await a.post(Packet.write("save", stage, "", uuid(), []))
        let stageID = stageResponse.record("stage").id
        XCTAssertFalse(stageID.isEmpty)
        let url = try XCTUnwrap(Bundle(for: ServiceTests.self).url(forResource:"photo-roundtrip",withExtension:"json"))
        let sample = try JSONDecoder().decode(PhotoSample.self,from:Data(contentsOf:url))
        print("Shared contract: \(sample.caseID)")
        XCTAssertGreaterThanOrEqual(sample.expectedCount,2)
        XCTAssertEqual(sample.multipartField,"files")
        let files = try sample.originalsBase64.map { Upload(data:try XCTUnwrap(Data(base64Encoded:$0)),mime:sample.mime) }
        let original = Record(kind:"entry",title:"HTTPS",body:"Swift body",stage:stageID)
        var draft = Draft(record:original,hadFiles:true,uncertain:true)
        let receipt = try await a.post(Packet.draft(draft))
        draft = receipt.draftModel()
        XCTAssertTrue(draft.hadFiles && draft.uncertain)
        XCTAssertEqual(draft.revision,1)
        let saved = try await a.post(Packet.write("save",original,"",draft.key,files))
        let entry = saved.record("entry")
        try await checkOriginals(a,entry,sample)
        _ = try await a.post(Packet.json("/api/drafts/"+draft.id+"/discard",["revision":.number(draft.revision)]))
        for id in entry.photos {
            let small = try await a.photo("entry",id,full:false)
            XCTAssertFalse(small.data.isEmpty)
        }
        let photoID = try XCTUnwrap(entry.photos.first)
        do {
            _ = try await b.photo("entry",photoID,full:true)
            XCTFail("Foreign media was readable")
        } catch ClientIssue.rejected(404,_) {}
        var invalid = entry
        invalid.version += 1
        do {
            _ = try await a.post(Packet.write("trash",invalid,"",uuid(),[]))
            XCTFail("Stale write succeeded")
        } catch ClientIssue.conflict {}
        let note = Record(kind:"note",id:entry.id,body:"Later")
        _ = try await a.post(Packet.write("save",note,"",uuid(),[]))
        let topic = Record(kind:"topic",title:"By reference",links:[entry.id])
        let topicValue = try await a.post(Packet.write("save",topic,"",uuid(),[]))
        XCTAssertEqual(topicValue.record("topic").links,[entry.id])
        let source = Record(kind:"fragment",body:sample.fragmentBody)
        let res = try await a.post(Packet.write("save",source,"",uuid(),files))
        let fragment = res.record("fragment")
        let conversion = Record(kind:"convert",id:fragment.id,title:"Converted",stage:stageID,version:fragment.version)
        let result = try await a.post(Packet.write("save",conversion,"",uuid(),[]))
        let converted = result.record("fragment")
        try await checkOriginals(a,converted,sample)
        _ = try await a.post(Packet.write("trash",converted,"",uuid(),[]))
        let state = try await a.load()
        let trashed = try XCTUnwrap(state.find(fragment.id))
        XCTAssertTrue(trashed.deleted)
        let linked = try XCTUnwrap(state.find(converted.converted))
        XCTAssertEqual(linked.body,sample.fragmentBody)
        try await checkOriginals(a,linked,sample)
        _ = try await a.post(Packet.write("restore",trashed,"",uuid(),[]))
        let restored = try await a.load()
        let retained = try XCTUnwrap(restored.find(fragment.id))
        XCTAssertFalse(retained.deleted)
        XCTAssertEqual(retained.converted,linked.id)
        try await checkOriginals(a,retained,sample)
        try await checkOriginals(a,try XCTUnwrap(restored.find(linked.id)),sample)
        XCTAssertEqual(state.find(entry.id)?.body,"Swift body")
        XCTAssertEqual(state.find(entry.id)?.notes.first?.text,"Later")
        let other = try await b.load()
        XCTAssertNil(other.find(entry.id))
        let archive = try await a.export()
        XCTAssertTrue(archive.starts(with:[80,75,3,4]))
        let afterExport = try await a.load()
        XCTAssertEqual(afterExport.exports.count,state.exports.count+1)
        for api in [a,b] {
            _ = try await api.post(Packet(path:"/logout",body:Data()))
            do {
                try await api.verify()
                XCTFail("Logged out client still active")
            } catch { }
        }
    }

    func testMediaContract() throws {
        for (kind,root) in [("fragment","/api/fragments/photos/"),("entry","/media/")] {
            let preview=Packet.media(kind,"sample",full:false)
            XCTAssertEqual(preview.path,root+"sample?thumbnail=true&download=false")
            XCTAssertEqual(preview.accept,"image/*")
            XCTAssertEqual(Packet.media(kind,"sample",full:true,download:true).path,
                           root+"sample?thumbnail=false&download=true")
        }
        for ext in ["heic","heif"] {
            let file=Upload(data:Data([1,2,3]),mime:"image/"+ext)
            let packet=try Packet.multipart("/api/entries",[:],[file])
            let body=String(decoding:try XCTUnwrap(packet.body),as:UTF8.self)
            XCTAssertTrue(body.contains("Content-Type: image/"+ext))
            XCTAssertTrue(body.contains("."+ext+"\""))
        }
    }

    // The server is bound to loopback for this suite only. Use an empty synthetic account.
    func testServerLoginFromCover() {
        continueAfterFailure=false
        let app=XCUIApplication()
        app.launch()
        func tap(_ text:String) {
            let button=app.buttons.matching(NSPredicate(format:"label BEGINSWITH %@",text)).firstMatch
            XCTAssertTrue(button.waitForExistence(timeout:12),text)
            for _ in 0..<6 where !button.isHittable {
                if button.frame.midY<app.frame.midY {app.swipeDown()} else {app.swipeUp()}
            }
            button.tap()
        }
        func enter(_ field:XCUIElement,_ value:String) {
            XCTAssertTrue(field.waitForExistence(timeout:8))
            if !field.isHittable {app.swipeUp()}
            field.tap()
            field.typeText(value+"\n")
        }
        tap("翻开简章")
        tap("登录自己的简章服务器")
        enter(app.textFields.element(boundBy:0),"https://127.0.0.1:18443")
        enter(app.textFields.element(boundBy:1),"ios-sample-b")
        enter(app.secureTextFields.firstMatch,"synthetic-only-ios-sample-b")
        tap("登录简章")
        XCTAssertTrue(app.staticTexts["已连接 · ios-sample-b"].waitForExistence(timeout:20))
        tap("整理")
        tap("退出登录")
        tap("确认")
        XCTAssertTrue(app.buttons["以「海风」登录体验"].waitForExistence(timeout:10))
        XCTAssertFalse(app.staticTexts["已连接 · ios-sample-b"].exists)
    }
}
