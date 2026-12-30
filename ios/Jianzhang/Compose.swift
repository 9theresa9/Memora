import SwiftUI
import Foundation

extension Journal {
    func categoryGrid(_ selected:Binding<String>) -> some View {
        VStack(alignment:.leading,spacing:7) {
            ForEach(0..<3,id:\.self){i in
                HStack {
                    ForEach(0..<2,id:\.self){j in
                        let k=i*2+j
                        choice(labels[k],selected.wrappedValue==genres[k]) {
                            selected.wrappedValue=selected.wrappedValue==genres[k] && screen.name=="filters" ? "" : genres[k]
                        }
                    }
                }
            }
        }
    }
    var dateControls:some View {
        VStack(alignment:.leading,spacing:8) {
            caption("记得多具体")
            HStack {
                ForEach(0..<4,id:\.self){i in
                    choice(precisionLabels[i],form.record.precision==precisionKeys[i]){
                        form.record.precision=precisionKeys[i]
                        form.record.date=String(form.record.date.prefix([10,7,4,0][i]))
                    }
                }
            }
            if form.record.precision != "UNKNOWN" {
                input(form.record.precision=="YEAR" ? "YYYY" : (form.record.precision=="MONTH" ? "YYYY-MM":"YYYY-MM-DD"),$form.record.date)
            }
        }
    }
    var chapterChoice:some View {
        VStack(alignment:.leading,spacing:8) {
            caption("归入章节")
            if form.record.kind != "convert" {choice("暂不归章",form.record.stage.isEmpty){form.record.stage=""}}
            ForEach(db.stages,id:\.id){s in
                choice(s.title,form.record.stage==s.id){form.record.stage=s.id}
            }
            if db.stages.isEmpty {caption("请从首页先新建一章。")}
        }
    }
    var editTitle:String {
        let kind=form.record.kind
        if kind=="note" {return "补写感悟"}
        if kind=="convert" {return "整理为经历"}
        let label=["entry":"经历","stage":"章节","topic":"专题","fragment":"片段"][kind] ?? ""
        return (form.record.id.isEmpty ? "新建":"编辑")+label
    }
    @ViewBuilder func editor(_ w:CGFloat) -> some View {
        let r=form.record
        heading(editTitle)
        if needsCheck {reconciliation}
        Group {
            if r.kind=="stage" {
                input("章节名称（必填）",$form.record.title)
                input("开始年份",$form.record.start)
                choice("这一章还在继续",r.ongoing){form.record.ongoing.toggle()}
                if !r.ongoing {input("结束年份",$form.record.end)}
                paragraph("这一章的简介",$form.record.body)
            } else if r.kind=="topic" {
                input("专题名称",$form.record.title)
                paragraph("为什么把这些经历放在一起？",$form.record.body)
                arrange
            } else if r.kind=="note" {
                caption(item.label+"   ·   感悟只追加，不改写过去。")
                paragraph("后来写下的感悟",$form.record.body)
            } else {
                if r.kind != "fragment" {input("经历标题（可留空）",$form.record.title)}
                if r.kind=="convert" {prose(r.body);caption("保留原片段及照片，并关联新经历。")}
                else {paragraph(r.kind=="entry" ? "发生的事（必填）" : "片段正文（必填）",$form.record.body)}
                if r.kind != "fragment" {paragraph("当时的感受",$form.record.feelings)}
                if r.kind != "convert" {
                    dateControls
                    attachments(w)
                }
                if r.kind != "fragment" {chapterChoice}
                if r.kind=="entry" {
                    caption("经历类别")
                    categoryGrid($form.record.category)
                    input("地点",$form.record.place)
                    input("心情",$form.record.mood)
                    input("标签",$form.record.tags)
                    choice("珍藏这个时刻",r.star){form.record.star.toggle()}
                }
            }
        }.disabled(needsCheck)
        if !needsCheck {
            if !r.issue.isEmpty {caption(r.issue)}
            #if !os(iOS)
            primary(r.kind=="convert" ? "确认整理" : "保存"){submit()}
            #endif
            if ["entry","fragment","topic"].contains(r.kind) {
                action("暂存文字并返回"){commit("draft",r)}
                #if os(iOS)
                    .disabled(picking || storingDraft || writeLocked)
                #endif
                caption(sample ? "仅在当前体验中保留文字，照片不暂存。":"服务器文字草稿保留七天，不包含照片。")
            }
        }
        action("取消"){back()}
    }
    var reconciliation:some View {
        VStack(alignment:.leading,spacing:12) {
            Text("先核对服务器上的记录").foregroundColor(rust)
            caption("结果未确认。不会自动重复上传或覆盖新版本。")
            if form.hadFiles {caption("原提交带有照片，文字草稿没有这些文件，不能仅按文字重试。")}
            #if os(iOS)
            action("读取服务器版本"){refreshForCheck()}
            #endif
            if checked,let current=db.find(form.record.id) {
                section(current.label+" · 版本 \(current.version)")
                prose(current.body)
                caption("已有 \(current.photos.count) 张照片")
                if !current.deleted && current.converted.isEmpty && ["stage","topic","entry","fragment"].contains(form.record.kind) {
                    action("保留文字并采用新版号，清空待传照片"){
                        pending=[];form.record.version=current.version;form.record.photos=current.photos
                        form.id=uuid();form.revision=0;form.key=uuid();form.hadFiles=false;form.uncertain=false;needsCheck=false;resetFeedback()
                    }
                }
                action("已核对，采用服务器版本"){finishEdit()}
            } else if checked {
                caption("请先从列表核对是否已生成正式记录。")
            }
            if checked && !form.hadFiles && (form.record.id.isEmpty || ["note","convert"].contains(form.record.kind)) {
                action("按原提交键重试"){needsCheck=false;submit()}
            }
        }
    }
    var arrange:some View {
        VStack(alignment:.leading,spacing:10) {
            section("翻阅顺序")
            ForEach(form.record.links,id:\.self){key in
                let r=db.find(key)
                let i=form.record.links.firstIndex(of:key) ?? 0
                Text(r?.deleted == false ? (r?.label ?? ""):"原经历暂不可用")
                HStack {
                    if i>0 {action("上移"){form.record.links.swapAt(i,i-1)}}
                    if i+1<form.record.links.count {action("下移"){form.record.links.swapAt(i,i+1)}}
                    Spacer()
                    action("移除"){form.record.links.removeAll{$0==key}}
                }
                rule
            }
            input("查找要收录的经历",$query)
            ForEach(db.entries.filter{$0.matches(query) && !form.record.links.contains($0.id)},id:\.id){r in
                action("＋ "+r.label){form.record.links.append(r.id)}
            }
        }
    }
    func submit() {
        guard !needsCheck, !busy else {return}
        #if os(iOS)
        guard !picking,!storingDraft,!writeLocked else {return}
        #endif
        let r=form.record
        guard r.issue.isEmpty else {message=r.issue;return}
        guard pending.count+r.photos.count<=6 else {message="最多六张照片。";return}
        commit("save",r)
    }
    func finishEdit(_ destination:Place? = nil) {
        #if os(iOS)
        picking=false;uploads=[:]
        #endif
        if let destination {screen=destination}
        else {screen=stack.last ?? Place("home");if !stack.isEmpty {stack.removeLast()}}
        pending=[]; needsCheck=false;query="";resetFeedback()
        form=Draft(record:Record(kind:"entry"));original=form.record
    }
    func recover(_ draft:Draft) {
        var d=draft
        if let r=db.find(d.record.id) {
            guard !r.deleted && r.converted.isEmpty else {message="记录已回收或已转换。";return}
            d.record.notes=r.notes;d.record.photos=r.photos;d.record.removed=r.removed
        }
        edit(d.record)
        form=d
        needsCheck=d.uncertain || d.hadFiles || !["NEW","CURRENT"].contains(d.status) ||
            (!d.record.id.isEmpty && db.find(d.record.id)?.version != d.record.version)
    }
    var draftsPage:some View {
        VStack(alignment:.leading,spacing:12) {
            heading("文字草稿")
            caption(sample ? "仅保留本次体验的文字，不含照片。":"仅保存七天，请在过期前恢复。")
            if db.drafts.isEmpty {prose("没有待恢复的文字。")}
            ForEach(db.drafts,id:\.id){d in
                let r=d.record
                link(r.label,"版本 \(d.revision)   "+d.expires){showDraft=d.id}
                if showDraft==d.id {
                    prose(r.body)
                    if !r.feelings.isEmpty {caption(r.feelings)}
                    HStack {
                        action("查看并恢复"){
                            if sample {recover(d)}
                            #if os(iOS)
                            if online {recoverRemote(d)}
                            #endif
                        }
                        Spacer()
                        action("丢弃"){confirm="discard"}
                    }
                }
            }
        }
    }
}
