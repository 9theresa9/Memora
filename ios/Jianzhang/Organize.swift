import SwiftUI

extension Journal {
    var inbox:some View {
        VStack(alignment:.leading,spacing:13) {
            heading(screen.trash ? "已回收片段":"片段箱")
            HStack {
                if !screen.trash {action("＋ 记一个片段"){edit(Record(kind:"fragment"))}}
                Spacer()
                action(screen.trash ? "回到片段箱":"片段回收站"){screen.trash.toggle()}
            }
            #if os(iOS)
            if online && !screen.trash {
                link("核对片段正文","按内容去重计数，保留所有原文与照片"){checkFragments()}
            }
            #endif
            if db.rows("fragment",trash:screen.trash).isEmpty {caption("这里还没有片段。")}
            ForEach(db.rows("fragment",trash:screen.trash),id:\.id){r in
                link(r.label,r.when+(r.converted.isEmpty ? " · 待整理":" · 已整理")){show(r)}
            }
        }
    }
    var topicsPage:some View {
        VStack(alignment:.leading,spacing:14) {
            heading("人生专题")
            caption("把不同章节里的经历，收在同一个主题里。")
            primary("新建专题"){edit(Record(kind:"topic"))}
            ForEach(db.rows("topic"),id:\.id){r in link(r.label,"收录 \(r.links.count) 段经历"){show(r)}}
        }
    }
    @ViewBuilder func topicPage(_ r:Record) -> some View {
        heading(r.label)
        if !r.body.isEmpty {prose(r.body)}
        action("整理专题"){edit(r)}
        if r.links.isEmpty {caption("还没有收录经历。")}
        ForEach(r.links,id:\.self){id in
            if let e=db.find(id),!e.deleted {row(e)}
            else {caption("原经历暂不可用，仍保留这个位置。")}
        }
    }
    var comparison:some View {
        VStack(alignment:.leading,spacing:14) {
            heading("当时与现在")
            if screen.id.isEmpty || item.deleted || item.kind != "entry" {
                input("查找一段经历",$query)
                ForEach(db.entries.filter{$0.matches(query)},id:\.id){r in
                    link(r.label,"\(r.notes.count) 则感悟"){screen.id=r.id;screen.note=0}
                }
            } else {
                action("换一段经历"){screen.id="";query=""}
                section(item.label)
                caption("当时   /   "+item.when)
                prose(item.feelings.isEmpty ? "当时没有留下感受。":item.feelings)
                rule
                if !item.notes.isEmpty {
                    ForEach(item.notes,id:\.id){n in
                        let index=item.notes.firstIndex(of:n) ?? 0
                        choice("感悟 \(index+1)  ·  "+n.date,screen.note==index){screen.note=index}
                    }
                    if item.notes.indices.contains(screen.note) {prose(item.notes[screen.note].text)}
                } else {caption("还没有后来写下的感悟。")}
                action("补写感悟"){edit(Record(kind:"note",id:item.id))}
                link("翻开原经历"){show(item)}
            }
        }
    }
    var settings:some View {
        VStack(alignment:.leading,spacing:14) {
            heading("整理与备份")
            caption("当前账号 · "+owner+(sample ? "（独立模拟）":"（已连接 HTTPS）"))
            link("回收站","移走的经历、文字与照片"){var p=Place("entries");p.trash=true;go(p)}
            link("文字草稿","经历、片段和专题"){go(Place("drafts"))}
            link("登录会话","管理当前服务进程中的会话"){go(Place("session"))}
            link("安全记录","仅显示事件、结果和时间"){go(Place("events"))}
            section("个人导出与系统备份")
            caption(db.backup)
            caption("照片关联容量 · "+(db.photoBytes.map{String($0)+" 字节"} ?? "未知"))
            #if os(iOS)
            if online {
                choice("独立珍藏",dedicatedStar){dedicatedStar.toggle()}
                caption("仅在确认服务支持后开启，本次登录有效。")
            }
            #endif
            link("个人内容导出",sample ? "仅查看模拟清单，不下载文件":"下载文字和照片 ZIP，不含凭据"){go(Place("export"))}
            link("导出生成记录","生成成功不代表下载或恢复成功"){go(Place("history"))}
            #if os(iOS)
            if online {action("重新读取服务器"){reloadShelf()}}
            #endif
            action("退出登录"){confirm="logout"}
        }
    }
    var sessionPage:some View {
        VStack(alignment:.leading,spacing:15) {
            heading("登录会话")
            caption("仅显示当前服务进程管理的会话。时间不能准确识别设备。")
            ForEach(db.sessions,id:\.handle){s in
                section(s.current ? "当前会话":"其他会话")
                caption(s.detail)
                action(s.current ? "结束当前会话":"结束此会话"){token=s.handle;confirm="revoke"}
                rule
            }
            if db.sessions.contains(where:{!$0.current}) {action("结束其他会话"){confirm="others"}}
        }
    }
    var historyPage:some View {
        let isEvent=screen.name=="events"
        let list=isEvent ? db.events:db.exports
        let offset=screen.index*8
        let lines=Array(list.dropFirst(offset).prefix(8))
        return VStack(alignment:.leading,spacing:14) {
            heading(isEvent ? "安全记录":"导出生成记录")
            caption(isEvent ? "服务器保留最近 90 天，最多 1,000 条。":"生成记录不能用于整站恢复。")
            if list.isEmpty {prose("还没有记录。")}
            ForEach(Array(lines.indices),id:\.self){i in
                if lines.indices.contains(i) {prose(lines[i]);rule}
            }
            HStack {
                if offset>0 {action("上一页"){screen.index-=1}}
                Spacer()
                if offset+8<list.count {action("下一页"){screen.index+=1}}
            }
        }
    }
    var exportPage:some View {
        VStack(alignment:.leading,spacing:12) {
            heading("个人内容导出")
            if sample {
                caption("体验账号只生成当前数据的文字清单，不会向服务器发送内容，无法在此下载系统文件。")
                primary("生成模拟清单"){
                    report=db.records.map{$0.label+" · \($0.photos.count) 张照片"}.joined(separator:"\n")
                    db.exports.insert("模拟清单 · \(db.records.count) 条",at:0)
                    db.events.insert("生成模拟清单 · 成功",at:0)
                }
                if !report.isEmpty {prose(report)}
            } else {
                caption("ZIP 含私人文字和原片，可能含位置。请保存到可信位置。个人导出不含凭据，不能用于整站恢复。")
                primary("导出个人 ZIP"){confirm="export"}
            }
            link("查看生成记录"){go(Place("history"))}
        }
    }
    func prompt(_ w:CGFloat) -> some View {
        let title=["leave":"放弃本页未保存的修改？","trash":"移入回收站？文字和照片可以恢复。","logout":"退出并清空当前会话？","discard":"丢弃这份文字草稿？","remove":"移除这张照片？可以稍后恢复。","others":"结束所有其他会话？","revoke":"结束选中的会话？","export":"导出包含隐私的个人档案？","original":"原图可能含位置。继续分享？"][confirm] ?? ""
        return ZStack {
            ink.opacity(0.36).ignoresSafeArea()
            VStack(alignment:.leading,spacing:18) {
                section(title)
                HStack {action("取消"){confirm=""};Spacer();action("确认"){accept()}}
            }.padding(20).frame(width:w-24).background(paper).cornerRadius(18)
        }
    }
    func accept(){
        let choice=confirm;confirm=""
        switch choice {
        case "leave": finishEdit()
        case "discard": commit(choice,item,showDraft)
        case "remove","original":
            if item.photos.indices.contains(screen.index) {commit(choice,item,item.photos[screen.index])}
        case "revoke":commit(choice,item,token)
        default:commit(choice,item)
        }
    }
}
