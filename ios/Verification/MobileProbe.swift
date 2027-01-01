import Foundation

// Standalone, without URLSession, cookies, request headers or account storage.
@main struct MobileProbe {
    static func main() async throws {
        let base=URL(fileURLWithPath:CommandLine.arguments[1])
        let out=URL(fileURLWithPath:CommandLine.arguments[2])
        func fixture(_ file:String) throws ->Value {
            try Mobile.decode(Data(contentsOf:base.appendingPathComponent(file+".json")))
        }
        let cases=try fixture("mobile-sync")["cases"],recall=try fixture("recall-sync"),legacy=try fixture("recall")
        var name="",captures=[String:Value](),sync=[String:Value]()
        let client=Mobile { packet in
            let method=packet.body == nil ? "GET":"POST"
            let extra=name=="index" || name=="draft"
            let field=name=="draft" ? "responseFields":"response"
            let bytes=try JSONEncoder().encode((extra ? recall:cases)[name][field])
            let decoded=try Mobile.decode(bytes)
            var item:[String:Value]=extra ? ["request":.text(method+" "+packet.path)] :
                ["method":.text(method),"path":.text(packet.path),"status":.number(200)]
            item[field]=decoded
            if let body=packet.body {item["body"]=try Mobile.decode(body)}
            if extra {sync[name] = .map(item)} else {captures[name] = .map(item)}
            return decoded
        }
        let id="00000000-0000-4000-8000-000000000042"
        name="home"
        let home=try await client.home()
        precondition(home["anniversaries"].array.first?["id"] == .text(id))
        name="search"
        let f=Filters(day:"2024-03-01",q:" 海边 ")
        let ids=try await client.suggestions(f)
        precondition(ids==[id] && !Filters(day:"2025-02-29").validDay)
        name="folio"
        let folio=try await client.review(2024)
        var r=folio["details"].array[0].record("entry")
        var month=r;month.precision="MONTH"
        precondition(f.accepts(r) && !f.accepts(month) && !Filters(q:"山").accepts(r))
        name="capacity"
        let (_,bytes)=try await client.capacity()
        precondition(bytes==0)
        name="cards"
        let cards=try await client.cards()
        precondition(cards[id]?.1=="春天去看海。" && r.feelings=="安静")
        name="highlight";r.star=true
        let response=try await client.send(Mobile.highlight(r))
        try Mobile.verifyHighlight(response,r)
        name="index"
        let h=String(repeating:"a",count:64)
        let baseline=try await client.sync(DigestIndex(hashes:[h]))
        precondition(baseline.hashes.isEmpty && baseline.cursor != nil)
        name="draft"
        let draft=UUID(uuidString:"caec1183-fd4f-4527-a5a0-390c15cd6274")!
        let key=UUID(uuidString:"ce31857e-d952-4823-b391-cf86ae8ae21d")!
        let row=RecallRow(body:"2018年去了海边",original:"2018年去了海边",date:"2018",title:"海边")
        _=try await client.saveRecall(id:draft,key:key,revision:0,rows:[row],confirmed:true)
        let page=legacy["page"]["response"]
        let old=Mobile { p in
            switch p.path {
            case "/api/home","/api/backups/status":return .map([:])
            case "/api/fragments/changes":return .null
            case "/api/fragments/index":return legacy["index"]["response"]
            case "/api/fragments?trash=false":return page["items"]
            case "/api/review?year=2024&include=folio":return .map(["year":.number(2024),"total":.number(1)])
            case "/api/entries?year=2024&page=0":
                return .map(["page":.number(0),"hasNext":.flag(false),"items":folio["details"]])
            default:throw ClientIssue.rejected(404,"")
            }
        }
        let oldHome=try await old.home(),oldBytes=try await old.capacity().1,oldSearch=try await old.suggestions(f)
        precondition(oldHome["anniversaries"].array.isEmpty && oldBytes==nil && oldSearch==nil)
        let oldReview=try await old.review(2024),oldFragments=try await old.fragments("false")
        precondition(oldReview["details"]==folio["details"] && oldFragments[0].body.contains("看海"))
        let from204=try await old.sync(DigestIndex()),from404=try await old.sync(baseline)
        precondition(from204.hashes.count==1 && from404.hashes==from204.hashes)
        let delta=Mobile { p in
            precondition(p.path=="/api/fragments/changes?since="+baseline.cursor!)
            return .map(["reset":.flag(false),"cursor":.text(baseline.cursor!),
                         "added":.list([.text(h)]),"removed":.list([.text(h)])])
        }
        let next=try await delta.sync(DigestIndex(cursor:baseline.cursor,hashes:[h]))
        precondition(next.hashes==[h] && DigestIndex().hashes.isEmpty && DigestIndex().cursor==nil)
        let paged=Mobile {p in
            let n=p.path.hasSuffix("=0") ? 0:1
            precondition(p.path=="/api/fragments/page?trash=false&page="+String(n))
            return .map(["items":page["items"],"page":.number(n),"hasNext":.flag(n==0)])
        }
        let fragments=try await paged.fragments("false")
        precondition(fragments.count==1)
        for e in [ClientIssue.conflict,.network,.expired] {
            var count=0
            let fail=Mobile { _ in count+=1;throw e }
            do {_=try await fail.send(Mobile.highlight(r));fatalError()} catch {precondition(count==1)}
            do {_=try await fail.saveRecall(id:draft,key:key,revision:0,rows:[row],confirmed:false);fatalError()}
            catch ClientIssue.invalid {precondition(count==1)}
            let tooLong=try await fail.suggestions(Filters(q:String(repeating:"🌊",count:101)))
            precondition(tooLong==nil && count==1)
        }
        let variants=Mobile { packet in
            if packet.path=="/api/backups/status" {return .map(["photoBytes":.number(5_000_000_000)])}
            let row=folio["details"].array[0]
            return .map(["year":.number(2024),"total":.number(1),"details":.list([row,row])])
        }
        let large=try await variants.capacity().1, unique=try await variants.review(2024)
        precondition(large==5_000_000_000 && unique["details"].array.count==1)
        let full=String(repeating:"甲",count:350)+"末尾"
        var original=r;original.body=full
        var shelf=Shelf();shelf.store(original);shelf.previews[id]=String(full.prefix(320))
        precondition(shelf.entries[0].body==full && shelf.previews[id]?.count==320)
        let result=Value.map(["serverDay":.text("2026-03-01"),"cases":.map(captures)])
        try JSONEncoder().encode(result).write(to:out.appendingPathComponent("ios.json"))
        try JSONEncoder().encode(Value.map(sync)).write(to:out.appendingPathComponent("ios-recall.json"))
        print("Swift synthetic exchange and fallback assertions passed")
    }
}
