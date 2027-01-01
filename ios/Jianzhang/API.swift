#if os(iOS)
import Foundation

private final class RedirectBlocker: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session:URLSession, task:URLSessionTask,
                    willPerformHTTPRedirection response:HTTPURLResponse,
                    newRequest request:URLRequest,completionHandler:@escaping (URLRequest?)->Void) {
        completionHandler(nil)
    }
}

// One ephemeral cookie jar per login. No cookies or CSRF tokens in UserDefaults or the preview.
actor JournalAPI {
    nonisolated let base:URL
    private let session:URLSession
    private var account=""
    private var csrf:Value = .null
    private var closed=false

    init(_ address:String) throws {
        guard let c=URLComponents(string:trim(address)), c.scheme=="https",let host=c.host,!host.isEmpty,
              c.user==nil,c.password==nil,c.query==nil,c.fragment==nil,
              c.path=="/" || c.path.isEmpty,let url=c.url else {throw ClientIssue.invalid}
        base=url
        let config=URLSessionConfiguration.ephemeral
        config.urlCache=nil;config.urlCredentialStorage=nil
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.httpShouldSetCookies=true;config.httpCookieAcceptPolicy = .onlyFromMainDocumentDomain
        config.timeoutIntervalForRequest=45
        session=URLSession(configuration:config,delegate:RedirectBlocker(),delegateQueue:nil)
    }
    func end() {
        account="";csrf = .null;closed=true;index=DigestIndex();indexTicket+=1
        session.invalidateAndCancel()
    }
    private func send(_ p:Packet) async throws -> (Data,String) {
        guard !closed,p.path.hasPrefix("/"),!p.path.contains(".."),
              let url=URL(string:p.path,relativeTo:base)?.absoluteURL,
              url.scheme=="https",url.host==base.host,url.port==base.port,url.user==nil,url.password==nil
        else {throw ClientIssue.invalid}
        var req=URLRequest(url:url)
        req.mainDocumentURL=base
        req.httpMethod=p.body==nil ? "GET":"POST"
        req.httpBody=p.body;req.allHTTPHeaderFields=try p.headers(account:account,csrf:csrf)
        let result:(Data,URLResponse)
        do {result=try await session.data(for:req)}
        catch {throw ClientIssue.network}
        guard !closed,let http=result.1 as? HTTPURLResponse,http.url==url else {throw ClientIssue.expired}
        switch http.statusCode {
        case 200...299: return (result.0,http.mimeType ?? "")
        case 401: throw ClientIssue.expired
        case 409: throw ClientIssue.conflict
        default:
            if http.statusCode==403 {csrf = .null}
            let problem=try? JSONDecoder().decode(Value.self,from:result.0)
            if problem?["code"].string=="SESSION_CHANGED" {throw ClientIssue.expired}
            throw ClientIssue.rejected(http.statusCode,problem?["message"].string ?? "")
        }
    }
    private func read(_ p:Packet) async throws -> Value {
        let (data,type)=try await send(p)
        if data.isEmpty {return .null}
        guard type=="application/json",let response=try? Mobile.decode(data) else {throw ClientIssue.invalid}
        return response
    }
    private func get(_ path:String) async throws -> Value {try await read(Packet(path:path))}
    func verify() async throws {
        let s=try await get("/api/session")
        guard !account.isEmpty,s["username"].string==account else {throw ClientIssue.expired}
    }
    func login(_ user:String,_ password:String) async throws ->String {
        guard !closed,account.isEmpty else {throw ClientIssue.invalid}
        csrf=try await get("/api/csrf")
        let response=try await read(.login(user,password))
        account=response["username"].string
        guard !account.isEmpty,account==trim(user) else {throw ClientIssue.expired}
        csrf=try await get("/api/csrf")
        try await verify()
        return account
    }
    func post(_ p:Packet) async throws -> Value {
        try await verify()
        if csrf == .null {csrf=try await get("/api/csrf")}
        let result=try await read(p)
        if p.path=="/logout" || result["loggedOut"].bool {
            account="";csrf = .null
            _=try? await get("/api/csrf")
            end()
        }
        return result
    }
    func export() async throws ->Data {
        try await verify()
        if csrf == .null {csrf=try await get("/api/csrf")}
        let (bytes,type)=try await send(Packet(path:"/api/export",body:Data(),accept:"application/zip, application/json"))
        guard ["application/zip","application/x-zip-compressed"].contains(type),bytes.starts(with:[80,75]) else {throw ClientIssue.invalid}
        return bytes
    }
    func photo(_ kind:String,_ id:String,full:Bool,download:Bool=false) async throws ->Upload {
        let (bytes,type)=try await send(.media(kind,id,full:full,download:download))
        guard ["image/jpeg","image/png","image/heif","image/heic"].contains(type) else {throw ClientIssue.invalid}
        return Upload(data:bytes,mime:type)
    }
    private var mobile:Mobile {
        Mobile { p in
            if p.body != nil {return try await self.post(p)}
            return try await self.read(p)
        }
    }
    private var index=DigestIndex()
    private var indexTicket=0
    func updateIndex() async throws ->DigestIndex {
        indexTicket+=1
        let ticket=indexTicket
        try await verify()
        let next=try await mobile.sync(index)
        try await verify()
        guard ticket==indexTicket,!closed else {throw ClientIssue.expired}
        index=next
        return next
    }
    func saveRecall(id:UUID,key:UUID,revision:Int,rows:[RecallRow],confirmed:Bool) async throws ->Value {
        try await mobile.saveRecall(id:id,key:key,revision:revision,rows:rows,confirmed:confirmed)
    }
    func suggestions(_ f:Filters) async throws ->[String]? {try await mobile.suggestions(f)}
    func review(_ year:String) async throws ->Value {
        guard let y=Int(year) else {throw ClientIssue.invalid}
        return try await mobile.review(y)
    }
    private func paged(_ path:String) async throws ->[Value] {try await mobile.pages(path)}
    // Pull a consistent account-scoped snapshot, including every list page. Image bytes are lazy.
    func load() async throws ->Shelf {
        try await verify()
        var s=Shelf()
        let home=try await mobile.home()
        var seen=Set<String>()
        s.anniversaries=Array(home["anniversaries"].array.map{$0["id"].string}.filter{seen.insert($0).inserted}.prefix(3))
        let cards=try await mobile.cards()
        guard case .list(let stages)=home["stages"] else {throw ClientIssue.invalid}
        for stage in stages {
            let detail=try await get("/api/stages/"+stage["id"].string)
            s.records.append(detail.record("stage"))
        }
        for trash in ["false","true"] {
            let entries=try await paged("/api/entries?trash="+trash)
            s.records+=entries.map{$0.record("entry")}
            s.records+=try await mobile.fragments(trash)
        }
        for entry in s.entries {
            if let (version,body)=cards[entry.id],entry.version==version {s.previews[entry.id]=body}
        }
        let topics=try await get("/api/topics")
        for t in topics.array {
            let value=try await get("/api/topics/"+t["id"].string)
            s.records.append(value.record("topic"))
        }
        let target=home["latestReflection"]["targetPath"].string
        s.latest=s.records.first{target.contains($0.id)}?.id ?? ""
        let drafts=try await get("/api/drafts")
        for d in drafts.array where ["entry","fragment","topic"].contains(d["kind"].string) {
            let value=try await get("/api/drafts/"+d["id"].string)
            if value["kind"]==d["kind"] {s.drafts.append(value.draftModel())}
        }
        let sessions=try await get("/api/security/sessions")
        s.sessions=sessions["items"].array.map{LoginSession(handle:$0["handle"].string,current:$0["current"].bool,
            detail:"建立 "+$0["createdAt"].string+"\n最近 "+$0["lastSeenAt"].string)}
        let events=try await paged("/api/security/events")
        let names=["LOGIN":"登录","LOGIN_THROTTLED":"登录限流","LOGOUT":"退出","SESSION_REVOKED":"撤销会话","OTHER_SESSIONS_REVOKED":"撤销其他会话","EXPORT_GENERATED":"生成个人导出"]
        s.events=events.map{(names[$0["type"].string] ?? $0["type"].string)+" · "+($0["result"].string=="SUCCESS" ? "成功":"失败")+"\n"+$0["occurredAt"].string}
        let (backup,bytes)=try await mobile.capacity()
        s.photoBytes=bytes
        if backup["systemBackup"]["status"].string=="UNCONFIGURED" {s.backup="自动与异地备份未配置，恢复未验证。"}
        let history=try await paged("/api/backups/history")
        s.exports=history.map{"已生成 · "+$0["bytes"].string+" 字节\n"+$0["generatedAt"].string}
        try await verify()
        return s
    }
}
#endif
