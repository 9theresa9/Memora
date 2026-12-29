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
