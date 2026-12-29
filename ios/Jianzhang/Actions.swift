import SwiftUI
import Foundation

extension Journal {
    func restore(_ r:Record){commit("restore",r)}
    func commit(_ op:String,_ r:Record,_ key:String="") {
        guard !busy, signedIn else {return}
        resetFeedback()
        if online {
            #if os(iOS)
            remote(op,r,key)
            #endif
            return
        }
        switch op {
        case "logout":clearPrivate()
        case "others","revoke":
            if op=="revoke" && db.sessions.contains(where:{$0.handle==key && $0.current}) {
                clearPrivate();return
            }
            db.sessions.removeAll{!$0.current && (op=="others" || $0.handle==key)}
            db.events.insert("撤销会话 · 成功",at:0)
        case "draft":
            var draft=form; draft.revision+=1
            draft.record.photos=[];draft.record.removed=[];draft.record.notes=[]
            draft.status=draft.record.id.isEmpty ? "NEW":"CURRENT"
            db.drafts.removeAll{$0.id==draft.id}
            db.drafts.insert(draft,at:0)
            finishEdit();message="文字已暂存，可在文字草稿中恢复。"
        case "discard":db.drafts.removeAll{$0.id==key}
        case "save":
            guard r.id.isEmpty || r.kind=="note" || db.find(r.id)?.version==r.version else {
                needsCheck=true;checked=true;message="原记录发生变化，需先核对。";return
            }
            var saved=r
            if r.kind=="note" {
                guard var parent=db.find(r.id) else {return}
                parent.notes.insert(Note(text:r.body,date:"本次体验"),at:0)
                db.store(parent);db.latest=r.id
            } else if r.kind=="convert" {
                guard var source=db.find(r.id),source.converted.isEmpty,!source.deleted else {message="片段已转换或已回收。";return}
                let new=Record(kind:"entry",id:form.key,title:r.title,body:source.body,feelings:r.feelings,stage:r.stage,date:source.date,precision:source.precision,photos:source.photos)
                source.converted=new.id;source.version+=1
                db.store(source);db.store(new)
            } else {
                if saved.id.isEmpty {saved.id=form.key} else {saved.version+=1}
                if saved.ongoing {saved.end=""}
                if saved.precision=="UNKNOWN" {saved.date=""}
                for value in pending {
                    saved.removed.removeAll{$0==value}
                    if !saved.photos.contains(value) {saved.photos.append(value)}
                }
                db.store(saved)
            }
            db.drafts.removeAll{$0.id==form.id}
            finishEdit(r.id.isEmpty ? Place(saved.kind,saved.id) : nil)
            if r.kind=="note" {screen.note=0}
            message=r.kind=="convert" ? "已关联新经历，原片段与照片已保留。":"已保存"
        case "star","trash","restore","remove","restorePhoto":
            var changed=r;changed.version+=1
            if op=="trash" || op=="restore" {changed.deleted=op=="trash"}
            if op=="remove" {changed.photos.removeAll{$0==key};changed.removed.append(key)}
            if op=="restorePhoto" {changed.removed.removeAll{$0==key};changed.photos.append(key)}
            db.store(changed)
            if op=="remove" {pop()}
            if op=="trash" || op=="restore" {removeFromStackIfMissing();message=op=="trash" ? "已移入回收站":"已恢复"}
        default:message="当前操作需要连接服务器。"
        }
    }
}
