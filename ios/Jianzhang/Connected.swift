#if os(iOS)
import SwiftUI
import Foundation

extension Journal {
    var serverLogin:some View {
        VStack(alignment:.leading,spacing:12) {
            caption("只连接你信任的简章 HTTPS 站点。请先使用测试环境。")
            input("https://服务器地址",$origin).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                .onChange(of:origin){_ in secret=""}
            input("账号",$username).textInputAutocapitalization(.never).autocorrectionDisabled()
                .onChange(of:username){_ in secret=""}
            SecureField("密码",text:$secret).textContentType(.password).padding(12).background(paper).cornerRadius(10)
            Toggle("在本机钥匙串记住此登录",isOn:$remember)
            action("使用钥匙串登录"){authenticate(true)}
            primary("登录简章"){authenticate(false)}
            action("删除该站点此账号的钥匙串记录"){
                do {
                    let client=try JournalAPI(origin)
                    try Vault.remember(nil,client.base,trim(username))
                    message="该登录记录已清除。"
                } catch {message="请检查服务器地址和钥匙串权限。"}
            }
        }
    }

    @MainActor func autoDraft() async {
        guard !busy,!storingDraft,!protectedView,!needsCheck,let client=api,screen.name=="edit" else {return}
        let captured=form
        storingDraft=true
        defer {if client===api {storingDraft=false}}
        do {
            let value=try await client.post(Packet.draft(captured))
            guard client===api else {return}
            let draft=value.draftModel()
            guard draft.id==captured.id else {throw ClientIssue.invalid}
            db.drafts.removeAll{$0.id==draft.id}
            db.drafts.insert(draft,at:0)
            if form.id==captured.id {form.revision=draft.revision}
        } catch {
            if client===api && form.id==captured.id {failed(error)}
        }
    }
    func authenticate(_ useSaved:Bool) {
        guard !busy,!username.isEmpty else {message="请输入账号。";return}
        let name=trim(username)
        let localSecret=secret
        busy=true;message="";secret=""
        Task { @MainActor in
            defer {busy=false}
            do {
                let client=try JournalAPI(origin)
                let credentials:String? = useSaved ? Vault.fetch(client.base,name) : localSecret
                guard let pass=credentials, !pass.isEmpty else {
                    message="没有可用的登录信息。";return
                }
                let account=try await client.login(name,pass)
                let snapshot=try await client.load()
                if remember && !useSaved {
                    do {try Vault.remember(pass,client.base,name)} catch {message="已登录，但未能写入钥匙串。"}
                }
                api=client;owner=account;db=snapshot;stack=[];online=true;signedIn=true
                protectedView=false;screen=Place("home");SharedFile.cleanup()
            } catch {message=explain(error,login:true)}
        }
    }
    func explain(_ error:Error,login:Bool=false) -> String {
        guard let issue=error as? ClientIssue else {return "请求未完成，请检查连接。"}
        switch issue {
        case .invalid:return "请检查 HTTPS 地址、文件或服务器返回格式。"
        case .network:return "网络中断，请先核对服务器状态。"
        case .conflict:return "记录或草稿已更新，请先核对版本。"
        case .expired:return login ? "账号或密码错误，或登录已过期。":"登录已过期，请重新验证原账号。"
        case .rejected(let code,let reason):return "请求未完成（\(code)）"+String(reason.prefix(160))
        }
    }
    func verifySession() {
        guard let client=api else {return}
        Task { @MainActor in
            do {
                try await client.verify()
                if client===api {protectedView=false}
            } catch {if client===api {failed(error)}}
        }
    }
    func failed(_ error:Error) {
        message=explain(error)
        if let e=error as? ClientIssue,case .expired=e {protectedView=true}
    }
    func renew() {
        guard let client=api,!busy else {return}
        let name=owner, password=secret
        busy=true;secret=""
        Task { @MainActor in
            defer {busy=false}
            do {
                let fresh=try JournalAPI(client.base.absoluteString)
                let nameAgain=try await fresh.login(name,password)
                guard nameAgain==name,api===client else {await fresh.end();return}
                let snapshot=try await fresh.load()
                guard api===client else {return}
                api=fresh;db=snapshot;protectedView=false;message="";await client.end()
            } catch {if client===api {message=explain(error,login:true)}}
        }
    }
    func reloadShelf(_ checking:Bool=false) {
        guard let client=api,!busy else {return}
        busy=true
        Task { @MainActor in
            defer {busy=false}
            do {
                let snapshot=try await client.load()
                guard api===client else {return}
                db=snapshot;checked=checking;writeLocked=false;message="已读取服务器当前版本。"
            } catch {if api===client {failed(error)}}
        }
    }
    func refreshForCheck(){reloadShelf(true)}
    func checkFragments() {
        guard let client=api,!busy else {return}
        busy=true
        Task { @MainActor in
            defer {if client===api {busy=false}}
            do {
                let result=try await client.updateIndex()
                guard client===api,screen.name=="fragments" else {return}
                message=result.cursor==nil && result.hashes.isEmpty ? "未取得片段索引，仍可浏览和整理。" :
                    "当前账号有 "+String(result.hashes.count)+" 种不同的片段正文，含已整理片段。"
            } catch {if client===api {failed(error)}}
        }
    }
    @MainActor func suggest(_ f:Filters) async {
        suggested=[]
        guard let client=api,screen.name=="filters",stack.last?.trash != true,
              f.validDay,!trim(f.q).isEmpty || !f.day.isEmpty else {return}
        do {
            try await Task.sleep(nanoseconds:250_000_000)
            let ids=try await client.suggestions(f)
            guard !Task.isCancelled,api===client,screen.name=="filters",filter==f else {return}
            let matches=db.entries.filter{f.accepts($0)}
            let allowed=Set(matches.map{$0.id})
            suggested=ids?.filter{allowed.contains($0)} ?? matches.prefix(5).map{$0.id}
        } catch ClientIssue.expired {
            if client===api {failed(ClientIssue.expired)}
        } catch {} // The full local filter remains available offline.
    }
    func readReview() {
        guard let client=api else {return}
        let year=screen.year,ticket=uuid()
        reviewTicket=ticket
        Task { @MainActor in
            do {
                let result=try await client.review(year)
                guard client===api,screen.name=="review",screen.year==year,ticket==reviewTicket else {return}
                let rows=db.entries.filter{$0.year==year}
                let details=result["details"].array.map{$0.record("entry")}
                guard result["total"].int==rows.count,
                      details.allSatisfy({r in rows.contains{$0.id==r.id && $0.version==r.version}})
                else {reloadShelf();return}
                for r in details {db.store(r)}
            } catch {if api===client {failed(error)}}
        }
    }
    func recoverRemote(_ draft:Draft) {
        guard let client=api,!busy else {return}
        busy=true
        Task { @MainActor in
            defer {busy=false}
            do {
                let packet=try Packet.json("/api/drafts/"+draft.id+"/recover",["revision":.number(draft.revision)])
                let value=try await client.post(packet)
                guard client===api else {return}
                let d=value.draftModel()
                guard d.id==draft.id else {throw ClientIssue.invalid}
                recover(d)
            } catch {if client===api {failed(error)}}
        }
    }
    func remote(_ op:String,_ r:Record,_ key:String) {
        guard let client=api,!busy else {return}
        guard !writeLocked || op=="logout" else {message="请先重新读取服务器，核对上次操作。";return}
        guard !storingDraft else {message="正在暂存，请稍后再点保存。";return}
        let captured=form
        let selected=pending.compactMap{uploads[$0]}
        guard op != "save" || (pending.count==selected.count && !captured.hadFiles) else {
            message="原提交包含照片。请重新核对，不可仅按文字重试。";needsCheck=true;return
        }
        busy=true
        Task { @MainActor in
            defer {busy=false}
            var sent=false,accepted=false
            var revision=captured.revision
            var checkpointed=false
            do {
                if op=="original" {
                    let blob=try await client.photo(r.kind,key,full:true,download:true)
                    guard client===api else {return}
                    file=try SharedFile(bytes:blob.data,ext:blob.ext)
                    return
                }
                if op=="export" {
                    let bytes=try await client.export()
                    guard client===api else {return}
                    file=try SharedFile(bytes:bytes,ext:"zip")
                    let snapshot=try await client.load()
                    if client===api {db=snapshot;message="服务器已生成，请在系统分享页选择保存位置。"}
                    return
                }
                let packet:Packet
                let dedicated=op=="star" && dedicatedStar
                if dedicated {packet=try Mobile.highlight(r)}
                else if op=="draft" {packet=try Packet.draft(captured)}
                else if op=="discard",let d=db.drafts.first(where:{$0.id==key}) {
                    packet=try Packet.json("/api/drafts/"+d.id+"/discard",["revision":.number(d.revision)])
                } else {
                    packet=try Packet.write(op,r,key,op=="star" ? uuid():captured.key,selected,parent:db.find(r.id)?.kind ?? "entry")
                }
                // Persist the photo marker before the first byte of multipart is sent.
                // A lost response or app termination cannot leave a plain-text retry behind.
                if op=="save" && !selected.isEmpty {
                    var frozen=captured
                    frozen.hadFiles=true;frozen.uncertain=true
                    let receipt=try await client.post(Packet.draft(frozen))
                    guard client===api,form.id==captured.id else {return}
                    let saved=receipt.draftModel()
                    guard saved.id==frozen.id,saved.key==frozen.key,
                          saved.record.id==r.id,saved.revision==revision+1,
                          saved.hadFiles,saved.uncertain else {throw ClientIssue.invalid}
                    revision=saved.revision
                    form.revision=revision
                    db.drafts.removeAll{$0.id==saved.id}
                    db.drafts.insert(saved,at:0)
                    checkpointed=true
                }
                sent=true
                let response=try await client.post(packet)
                guard client===api else {return}
                if dedicated {try Mobile.verifyHighlight(response,r)}
                accepted=true
                if op=="logout" || response["loggedOut"].bool {clearPrivate();return}
                var clean=true
                if op=="save",revision>0 {
                    do {
                        let request=try Packet.json("/api/drafts/"+captured.id+"/discard",["revision":.number(revision)])
                        _=try await client.post(request)
                    } catch {clean=false}
                }
                let loaded=try await client.load()
                guard client===api else {return}
                db=loaded
                if op=="save" {
                    let id=response[r.kind]["id"].string
                    finishEdit(r.id.isEmpty && !id.isEmpty ? Place(r.kind,id):nil)
                    if r.kind=="note" {screen.note=0}
                }
                if op=="draft" {finishEdit()}
                if op=="trash" || op=="restore" {removeFromStackIfMissing()}
                if op=="remove" {pop()}
                message=clean ? "服务器已更新。":"已保存正式记录，请核对残留草稿。"
            } catch {
                guard client===api else {return}
                if op=="star",case ClientIssue.conflict=error {
                    writeLocked=true
                    do {
                        let current=try await client.load()
                        guard client===api else {return}
                        db=current;writeLocked=false;message="珍藏版本有变化，已重读，请核对后再决定。"
                    } catch {if client===api {failed(error)}}
                    return
                }
                failed(error)
                var unknown=sent
                if let e=error as? ClientIssue {
                    switch e {
                    case .rejected(let code,_):unknown=code>=500
                    case .expired:unknown=false
                    default:break
                    }
                }
                if accepted {message="操作已确认，重新读取失败。请先核对，勿重复提交。"}
                if op=="save" && (unknown || accepted || checkpointed) {
                    needsCheck=true;checked=false
                    if checkpointed {
                        form.hadFiles=true;form.uncertain=true
                    } else if !accepted && ["entry","fragment","topic"].contains(r.kind) {
                        var frozen=captured;frozen.uncertain=true;frozen.hadFiles = !selected.isEmpty
                        if let p=try? Packet.draft(frozen),let value=try? await client.post(p),client===api {
                            form.revision=value["revision"].int
                        }
                    }
                } else if (unknown || accepted) && !["original","export"].contains(op) {writeLocked=true}
            }
        }
    }
}
#endif
