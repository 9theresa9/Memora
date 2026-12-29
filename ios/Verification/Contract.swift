import SwiftUI
import Foundation

func inspectMock() throws -> String {
    let id=uuid(), account="demo", key=uuid()
    let csrf=Value.map(["headerName":.text("X-CSRF-TOKEN"),"token":.text("fake")])
    var checks=[Bool]()
    let login=Packet.login("a+例","a&=b")
    let loginHeaders=try login.headers(account:"",csrf:csrf)
    checks += [login.path=="/login",String(decoding:login.body!,as:UTF8.self).contains("password=a%26%3Db"),
               loginHeaders["X-Archive-Account"]==nil,loginHeaders["X-CSRF-TOKEN"]=="fake"]
    let files=["image/jpeg","image/heic"].map{Upload(data:Data([0,1,2]),mime:$0)}
    let r=Record(kind:"entry",id:id,title:"蓝天",body:"海",date:"2026-06",precision:"MONTH",version:3)
    let saved=try Packet.write("save",r,"",key,files)
    let data=String(decoding:saved.body!,as:UTF8.self)
    let h=try saved.headers(account:account,csrf:csrf)
    checks += [h["X-Archive-Account"]==account,h["X-CSRF-TOKEN"]=="fake",
               saved.path=="/api/entries/"+id,data.contains("2026-06-01"),data.contains("photo1.heic"),
               data.contains("photo0.jpg"),data.contains("name=\"files\""),data.contains("name=\"highlight\""),
               data.contains("name=\"version\""),data.contains(key),!data.contains("name=\"owner\""),
               (try? saved.headers(account:"",csrf:csrf))==nil,(try? saved.headers(account:"me",csrf:.null))==nil]
    let d=try Packet.draft(Draft(record:r,hadFiles:true,uncertain:true))
    let json=try JSONDecoder().decode(Value.self,from:d.body!)
    let restored=json.draftModel()
    checks += [json["attempt"]["hadFiles"].bool,json["form"]["body"].string=="海",
               json["form"]["photos"] == .null,json["targetVersion"].int==3,restored.hadFiles,
               restored.uncertain,restored.record.date=="2026-06",restored.record.version==3]
    let fixture=Data(#"{"entry":{"id":"1","title":"样例","version":6,"highlight":true,"precision":"YEAR","occurredOn":"2025-01-01"},"photos":[{"id":"p"}],"removedPhotos":[{"id":"q"}],"reflections":[{"id":"n","body":"后记","createdAt":"2026-03-01"}]}"#.utf8)
    let detail=try JSONDecoder().decode(Value.self,from:fixture).record("entry")
    checks += [detail.id=="1",detail.date=="2025",detail.star,detail.photos==["p"],detail.removed==["q"],detail.notes.first?.text=="后记"]
    for (kind,path) in [("stage","stages"),("entry","entries"),("topic","topics"),("fragment","fragments")] {
        let base=Record(kind:kind,title:"标题",body:"正文")
        let create=try Packet.write("save",base,"",key,[])
        checks.append(create.path=="/api/"+path)
        var update=base; update.id=id
        let changed=try Packet.write("save",update,"",key,[])
        checks.append(changed.path=="/api/"+path+"/"+id)
        if kind=="entry" || kind=="fragment" {
            for (op,suffix) in [("trash","trash"),("restore","restore"),("remove","photos/p/remove"),("restorePhoto","photos/p/restore")] {
                let packet=try Packet.write(op,update,"p",key,[])
                checks.append(packet.path==changed.path+"/"+suffix)
            }
        }
    }
    let convert=try Packet.write("save",Record(kind:"convert",id:id,stage:key),"",key,[])
    let c=try JSONDecoder().decode(Value.self,from:convert.body!)
    let note=try Packet.write("save",Record(kind:"note",id:id,body:"补记"),"",key,[],parent:"stage")
    checks += [convert.path=="/api/fragments/"+id+"/convert",c["stageId"].string==key,c["body"] == .null,note.path=="/api/stages/"+id+"/reflections",
               Packet.media("fragment",id,full:true).path.hasPrefix("/api/fragments/photos/"),
               Packet.media("entry",id,full:false).path.hasPrefix("/media/"+id+"?thumbnail=true")]
    for (op,expected) in [("others","/api/security/sessions/revoke-others"),("revoke","/api/security/sessions/t/revoke"),("export","/api/export"),("logout","/logout")] {
        let p=try Packet.write(op,r,"t",key,[])
        checks.append(p.path==expected && p.body != nil)
    }
    checks += [!Record(kind:"entry",date:"2025-02-29",precision:"DAY").validDate,
               Record(kind:"entry",date:"2024-02-29",precision:"DAY").validDate,
               Record(kind:"entry").canonical.isEmpty]
    let bad=checks.indices.filter{!checks[$0]}
    return "Mock Swift \(checks.count) checks; failures \(bad)"
}

@main struct Contract:App {
    var body:some Scene {WindowGroup {Text((try? inspectMock()) ?? "fixture error")}}
}
