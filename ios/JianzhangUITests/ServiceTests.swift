import XCTest
import Foundation

// These tests compile the very same API, Pages, Wire and Mapping files as the app.
// Only the throwaway loopback service is eligible. No production configuration.
final class ServiceTests: XCTestCase {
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
        let png = [
            "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEUlEQVR4nGOojtDAihiGlgQAmfA+wdu0CXgAAAAASUVORK5CYII=",
            "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEElEQVR4nGNgUKzAjoaWBADUmiZBH0V78AAAAABJRU5ErkJggg=="
        ]
        let files = try png.map { Upload(data:try XCTUnwrap(Data(base64Encoded:$0)),mime:"image/png") }
        let original = Record(kind:"entry",title:"HTTPS",body:"Swift body",stage:stageID)
        var draft = Draft(record:original,hadFiles:true,uncertain:true)
        let receipt = try await a.post(Packet.draft(draft))
        draft = receipt.draftModel()
        XCTAssertTrue(draft.hadFiles && draft.uncertain)
        XCTAssertEqual(draft.revision,1)
        let saved = try await a.post(Packet.write("save",original,"",draft.key,files))
        let entry = saved.record("entry")
        XCTAssertEqual(entry.photos.count,2)
        _ = try await a.post(Packet.json("/api/drafts/"+draft.id+"/discard",["revision":.number(draft.revision)]))
        var bytes = Set<Data>()
        for id in entry.photos {
            let photo = try await a.photo("entry",id,full:true,download:true)
            bytes.insert(photo.data)
            let small = try await a.photo("entry",id,full:false)
            XCTAssertFalse(small.data.isEmpty)
        }
        XCTAssertEqual(bytes,Set(files.map { $0.data }))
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
        let source = Record(kind:"fragment",body:"Original fragment")
        let res = try await a.post(Packet.write("save",source,"",uuid(),files))
        let fragment = res.record("fragment")
        let conversion = Record(kind:"convert",id:fragment.id,title:"Converted",stage:stageID,version:fragment.version)
        let result = try await a.post(Packet.write("save",conversion,"",uuid(),[]))
        let converted = result.record("fragment")
        XCTAssertEqual(converted.photos.count,2)
        _ = try await a.post(Packet.write("trash",converted,"",uuid(),[]))
        let state = try await a.load()
        XCTAssertTrue(state.find(fragment.id)?.deleted == true)
        XCTAssertEqual(state.find(converted.converted)?.photos.count,2)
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
}
