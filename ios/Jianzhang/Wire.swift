import Foundation

// Wire values keep numbers, nulls, booleans and ordered UUID arrays distinct.
enum Value: Codable, Equatable {
    case null, text(String), number(Int), flag(Bool), list([Value]), map([String:Value])
    init(from decoder:Decoder) throws {
        let c=try decoder.singleValueContainer()
        if c.decodeNil() {self = .null}
        else if let b=try? c.decode(Bool.self) {self = .flag(b)}
        else if let i=try? c.decode(Int.self) {self = .number(i)}
        else if let s=try? c.decode(String.self) {self = .text(s)}
        else if let a=try? c.decode([Value].self) {self = .list(a)}
        else {self = .map(try c.decode([String:Value].self))}
    }
    func encode(to encoder:Encoder) throws {
        var c=encoder.singleValueContainer()
        switch self {
        case .null:try c.encodeNil()
        case .number(let i):try c.encode(i)
        case .text(let s):try c.encode(s)
        case .flag(let b):try c.encode(b)
        case .list(let a):try c.encode(a)
        case .map(let d):try c.encode(d)
        }
    }
    subscript(_ key:String)->Value { if case .map(let m)=self {return m[key] ?? .null};return .null }
    var string:String {
        switch self {case .text(let s):return s;case .number(let n):return String(n);case .flag(let b):return String(b);default:return ""}
    }
    var array:[Value] {if case .list(let a)=self {return a};return []}
    var int:Int {Int(string) ?? 0}
    var bool:Bool {self == .flag(true)}
}

enum ClientIssue:Error { case invalid, expired, conflict, network, rejected(Int,String) }

struct Upload {
    var data:Data
    var mime:String
    var ext:String {mime == "image/jpeg" ? "jpg":String(mime.dropFirst(6))}
}

struct Packet {
    var path:String
    var body:Data? = nil
    var type=""
    var accept="application/json"

    static func json(_ path:String,_ fields:[String:Value]) throws -> Packet {
        Packet(path:path,body:try JSONEncoder().encode(Value.map(fields)),type:"application/json")
    }
    func headers(account:String,csrf:Value) throws -> [String:String] {
        var h=["Accept":accept,"Cache-Control":"no-store"]
        if body != nil {
            let key=csrf["headerName"].string,token=csrf["token"].string
            guard key.lowercased().hasPrefix("x-"),!key.contains("\n"),!key.contains("\r"),
                  !token.isEmpty,key.lowercased() != "x-archive-account" else {throw ClientIssue.invalid}
            h[key]=token
            if path != "/login" {
                guard !account.isEmpty else {throw ClientIssue.expired}
                h["X-Archive-Account"]=account
            }
            if !type.isEmpty {h["Content-Type"]=type}
        }
        return h
    }
    static func login(_ user:String,_ password:String) -> Packet {
        func encoded(_ value:String)->String {
            value.utf8.map { b in
                if (65...90).contains(b) || (97...122).contains(b) || (48...57).contains(b) || [45,46,95,126].contains(b) {
                    return String(UnicodeScalar(b))
                }
                let digits=String(b,radix:16,uppercase:true)
                return (digits.count==1 ? "%0":"%")+digits
            }.joined()
        }
        return Packet(path:"/login",body:Data(("username="+encoded(user)+"&password="+encoded(password)).utf8),type:"application/x-www-form-urlencoded;charset=UTF-8")
    }
    static func media(_ kind:String,_ key:String,full:Bool,download:Bool=false) -> Packet {
        let root=kind=="fragment" ? "/api/fragments/photos/" : "/media/"
        return Packet(path:root+key+"?thumbnail="+String(!full)+"&download="+String(download),accept:"image/*")
    }
    static func multipart(_ path:String,_ fields:[String:Value],_ uploads:[Upload]) throws -> Packet {
        let boundary="JZ-"+uuid()
        var data=Data()
        func add(_ s:String){data.append(contentsOf:s.utf8)}
        for k in fields.keys.sorted() {
            add("--\(boundary)\r\nContent-Disposition: form-data; name=\"\(k)\"\r\n\r\n\(fields[k]?.string ?? "")\r\n")
        }
        guard uploads.count<=6 else {throw ClientIssue.invalid}
        for (i,file) in uploads.enumerated() {
            guard file.data.count<=8388608,["image/jpeg","image/png","image/heic","image/heif"].contains(file.mime) else {throw ClientIssue.invalid}
            add("--\(boundary)\r\nContent-Disposition: form-data; name=\"files\"; filename=\"photo\(i).\(file.ext)\"\r\nContent-Type: \(file.mime)\r\n\r\n")
            data.append(file.data);add("\r\n")
        }
        add("--\(boundary)--\r\n")
        guard data.count<=50*1024*1024 else {throw ClientIssue.invalid}
        return Packet(path:path,body:data,type:"multipart/form-data; boundary="+boundary)
    }
    static func fields(_ r:Record) -> [String:Value] {
        let date:Value = r.canonical.isEmpty ? .null : .text(r.canonical)
        switch r.kind {
        case "entry":
            return ["title":.text(r.title),"body":.text(r.body),"feelings":.text(r.feelings),"stageId":.text(r.stage),
                    "occurredOn":date,"precision":.text(r.precision),"category":.text(r.category),"mood":.text(r.mood),
                    "tags":.text(r.tags),"place":.text(r.place),"highlight":.flag(r.star)]
        case "fragment":return ["body":.text(r.body),"occurredOn":date,"precision":.text(r.precision)]
        case "stage":return ["title":.text(r.title),"summary":.text(r.body),"ongoing":.flag(r.ongoing),
                             "startYear":Int(r.start).map(Value.number) ?? .null,"endYear":r.ongoing ? .null : (Int(r.end).map(Value.number) ?? .null)]
        case "topic":return ["title":.text(r.title),"description":.text(r.body),"entryIds":.list(r.links.map(Value.text))]
        case "convert":return ["title":.text(r.title),"feelings":.text(r.feelings),"stageId":.text(r.stage)]
        default:return ["body":.text(r.body)]
        }
    }
    static func draft(_ d:Draft) throws -> Packet {
        let r=d.record
        var params=fields(r)
        if r.kind=="entry" || r.kind=="fragment" {params["date"] = .text(r.date)}
        let target:Value=r.id.isEmpty ? .null:.text(r.id)
        let version:Value=r.id.isEmpty ? .null:.number(r.version)
        var envelope:[String:Value]=["submissionKey":.text(d.key),"targetId":target,"targetVersion":version,"form":.map(params)]
        var attempt:Value = .null
        if d.uncertain || d.hadFiles {
            var frozen=envelope
            frozen["hadFiles"] = .flag(d.hadFiles); frozen["uncertain"] = .flag(d.uncertain)
            attempt = .map(frozen)
        }
        envelope["attempt"]=attempt
        envelope["kind"] = .text(r.kind);envelope["revision"] = .number(d.revision)
        return try json("/api/drafts/"+d.id,envelope)
    }
    static func write(_ op:String,_ r:Record,_ key:String,_ submit:String,_ files:[Upload],parent:String="entry") throws -> Packet {
        let group=["fragment":"fragments","stage":"stages","topic":"topics","convert":"fragments"][r.kind] ?? "entries"
        let path="/api/"+group+(r.id.isEmpty ? "":"/"+r.id)
        let version:[String:Value]=["version":.number(r.version)]
        switch op {
        case "logout":return Packet(path:"/logout",body:Data())
        case "others":return try json("/api/security/sessions/revoke-others",[:])
        case "revoke":return try json("/api/security/sessions/"+key+"/revoke",[:])
        case "export":return Packet(path:"/api/export",body:Data(),accept:"application/zip, application/json")
        case "trash","restore":return try json(path+"/"+op,version)
        case "remove","restorePhoto":return try json(path+"/photos/"+key+(op=="remove" ? "/remove":"/restore"),version)
        case "save","star":
            var f=fields(r);f["submissionKey"] = .text(submit)
            if r.kind=="note" {
                return try json("/api/"+(parent=="stage" ? "stages":"entries")+"/"+r.id+"/reflections",f)
            }
            f["version"] = .number(r.version)
            if r.kind=="entry" || r.kind=="fragment" {return try multipart(path,f,files)}
            return try json(path+(r.kind=="convert" ? "/convert":""),f)
        default:throw ClientIssue.invalid
        }
    }
}

#if os(iOS) || os(Linux)
struct DigestIndex {
    var cursor:String?
    var hashes=Set<String>()
}
struct RecallRow {
    var body:String,original:String,date:String,title:String
    var speaker="",stage:UUID?=nil,selected=true
    func encoded() throws ->Value {
        guard body.utf16.count<=10000,original.utf16.count<=20000,date.utf16.count<=10,
              speaker.utf16.count<=48,title.utf16.count<=120 else {throw ClientIssue.invalid}
        return .map(["body":.text(body),"original":.text(original),"date":.text(date),"title":.text(title),
                     "speaker":.text(speaker),"stageId":stage.map{.text($0.uuidString.lowercased())} ?? .null,"selected":.flag(selected)])
    }
}

// The same packets and JSON codec are used by the synthetic transport and the HTTPS client.
struct Mobile {
    var send:(Packet) async throws ->Value
    static func decode(_ bytes:Data) throws ->Value {try JSONDecoder().decode(Value.self,from:bytes)}
    func get(_ path:String) async throws ->Value {try await send(Packet(path:path))}
    func home() async throws ->Value {try await get("/api/home")}
    func capacity() async throws ->(Value,Int?) {
        let value=try await get("/api/backups/status")
        if case .number(let n)=value["photoBytes"],n>=0 {return (value,n)}
        return (value,nil)
    }
    func suggestions(_ f:Filters) async throws ->[String]? {
        let q=trim(f.q)
        guard f.validDay,q.utf16.count<=200,!q.isEmpty || !f.day.isEmpty else {return nil}
        var parts=[String]()
        if !q.isEmpty {
            let plain=CharacterSet(charactersIn:"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~")
            guard let encoded=q.addingPercentEncoding(withAllowedCharacters:plain) else {throw ClientIssue.invalid}
            parts.append("q="+encoded)
        }
        if !f.day.isEmpty {parts.append("day="+f.day)}
        do {
            let rows=try await get("/api/suggestions?"+parts.joined(separator:"&"))
            guard case .list=rows else {throw ClientIssue.invalid}
            return rows.array.prefix(5).map{$0["id"].string}
        } catch ClientIssue.rejected(404,_) {return nil}
    }
    func cards() async throws ->[String:(Int,String)] {
        var previews=[String:(Int,String)]()
        do {
            let page=try await get("/api/entries?view=cards")
            for value in page["items"].array {
                let entry=value["entry"]
                if case .number(let version)=entry["version"],case .text(let body)=entry["body"] {
                    previews[entry["id"].string]=(version,body)
                }
            }
        } catch ClientIssue.rejected(let status,_) where status==400 || status==404 {return [:]}
        return previews
    }
    func pages(_ path:String) async throws ->[Value] {
        var index=0,all=[Value]()
        let sep=path.contains("?") ? "&":"?"
        while true {
            try Task.checkCancellation()
            let result=try await get(path+sep+"page=\(index)")
            guard case .list(let rows)=result["items"],result["page"] == .number(index),
                  case .flag(let more)=result["hasNext"] else {throw ClientIssue.invalid}
            all+=rows
            if !more {return all}
            guard !rows.isEmpty else {throw ClientIssue.invalid}
            index+=1
        }
    }
    func fragments(_ trash:String) async throws ->[Record] {
        let values:[Value]
        do {values=try await pages("/api/fragments/page?trash="+trash)}
        catch ClientIssue.rejected(404,_) {
            guard case .list(let list)=try await get("/api/fragments?trash="+trash) else {throw ClientIssue.invalid}
            values=list
        }
        var seen=Set<String>()
        return values.map{$0.record("fragment")}.filter{seen.insert($0.id).inserted}
    }
    func review(_ year:Int) async throws ->Value {
        guard (1...9999).contains(year) else {throw ClientIssue.invalid}
        let path="/api/review?year=\(year)"
        let summary:Value
        do {summary=try await get(path+"&include=folio")}
        catch ClientIssue.rejected(400,_) {summary=try await get(path)}
        guard summary["year"] == .number(year),case .map(var fields)=summary else {throw ClientIssue.invalid}
        var details=summary["details"].array
        if summary["details"] == .null {details=try await pages("/api/entries?year=\(year)")}
        var seen=Set<String>()
        fields["details"] = .list(details.filter{seen.insert($0.record("entry").id).inserted})
        return .map(fields)
    }
    static func highlight(_ r:Record) throws ->Packet {
        guard UUID(uuidString:r.id) != nil,r.version>=0 else {throw ClientIssue.invalid}
        return try .json("/api/entries/"+r.id+"/highlight",["version":.number(r.version),"highlight":.flag(r.star)])
    }
    static func verifyHighlight(_ result:Value,_ r:Record) throws {
        guard result["id"] == .text(r.id),r.version<Int.max,result["version"] == .number(r.version+1),
              result["highlight"] == .flag(r.star) else {throw ClientIssue.invalid}
    }
    func sync(_ old:DigestIndex) async throws ->DigestIndex {
        func hashes(_ data:Value) throws ->Set<String> {
            guard case .list(let values)=data else {throw ClientIssue.invalid}
            return try Set(values.map { v in
                guard case .text(let h)=v,h.utf8.count==64,h.allSatisfy({"0123456789abcdef".contains($0)})
                else {throw ClientIssue.invalid}
                return h
            })
        }
        func cursor(_ value:String) throws ->String {
            guard UUID(uuidString:value) != nil else {throw ClientIssue.invalid}
            return value
        }
        do {
            let path="/api/fragments/changes"+(try old.cursor.map{"?since="+(try cursor($0))} ?? "")
            let change=try await get(path)
            if change != .null {
                guard case .flag(let reset)=change["reset"] else {throw ClientIssue.invalid}
                var next=reset ? Set<String>():old.hashes
                next.subtract(try hashes(change["removed"]))
                next.formUnion(try hashes(change["added"]))
                return DigestIndex(cursor:try cursor(change["cursor"].string),hashes:next)
            }
        } catch ClientIssue.rejected(404,_) {}
        var index=DigestIndex(),seen=Set<String>(),suffix=""
        repeat {
            let page:Value
            do {page=try await get("/api/fragments/index"+suffix)}
            catch ClientIssue.rejected(404,_) where suffix.isEmpty {return DigestIndex()}
            index.hashes.formUnion(try hashes(page["hashes"]))
            if page["next"] == .null {return index}
            suffix="?after="+(try cursor(page["next"].string))
            guard seen.insert(suffix).inserted else {throw ClientIssue.invalid}
        } while true
    }
    // This request is deliberately separate from background editor autosave.
    func saveRecall(id:UUID,key:UUID,revision:Int,rows:[RecallRow],confirmed:Bool) async throws ->Value {
        guard confirmed,revision>=0,revision<Int.max,rows.count<=2000 else {throw ClientIssue.invalid}
        let form:Value = .map(["text":.text(""),"answer":.text(""),"question":.number(0),
                               "rows":.list(try rows.map{try $0.encoded()})])
        let packet=try Packet.json("/api/drafts/"+id.uuidString.lowercased(),["kind":.text("recall"),
            "revision":.number(revision),"submissionKey":.text(key.uuidString.lowercased()),"form":form])
        let reply=try await send(packet)
        guard reply["kind"] == .text("recall"),reply["revision"] == .number(revision+1),
              reply["attempt"] == .null,reply["target"]["status"] == .text("NEW") else {throw ClientIssue.invalid}
        return reply
    }
}
#endif
