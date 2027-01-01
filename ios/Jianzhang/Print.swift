import SwiftUI
import Foundation

let rust=pigment(0x9B3A27)
let muted=pigment(0x516A6E)

// Landscape plates in the book use synthetic colors only. Originals come from the native media service.
struct Plate:View {
    let code:Int
    let w:CGFloat
    let h:CGFloat
    var body:some View {
        let a=[0x347A9D,0xAB4F41,0x266854,0x6A7B89,0x497189,0x102842][code%6]
        let b=[0xFFEAC1,0xFFCE8B,0xFFF0C2,0xEAECE5,0xBFE5E9,0x91ACBB][code%6]
        let x=w*(code%2==0 ? 0.27:0.71)
        let horizon=h*(code==2 ? 0.80:0.63)
        return ZStack {
            LinearGradient(colors:[pigment(a),pigment(b)],startPoint:.top,endPoint:UnitPoint(x:0.5,y:0.7))
            Circle().fill(paper.opacity(0.91)).frame(width:h*0.23,height:h*0.23).position(x:x,y:h*0.37)
            Path { p in
                p.move(to:CGPoint(x:0,y:horizon))
                for i in 0...16 {
                    let t=CGFloat(i)/16
                    let y=CGFloat((i*17+code*5)%13)/160
                    p.addLine(to:CGPoint(x:t*w,y:horizon-h*(abs(t-0.4)*0.51+y)))
                }
                p.addLine(to:CGPoint(x:w,y:horizon))
                p.closeSubpath()
            }.fill(ink.opacity(0.42))
            Rectangle().fill(LinearGradient(colors:[pigment(a),ink],startPoint:.top,endPoint:.bottom))
                .frame(width:w,height:h-horizon).position(x:w/2,y:(h+horizon)/2)
            Path { p in
                for i in 0..<16 {
                    let y=horizon+CGFloat(i%18)/19*(h-horizon)
                    let k = i<30 ? x+CGFloat(i*29%43)-20 : w*CGFloat(i*51%101)/100
                    p.move(to:CGPoint(x:k,y:y))
                    p.addLine(to:CGPoint(x:k+CGFloat(i%14)+3,y:y))
                }
            }.stroke(paper.opacity(0.62),lineWidth:1)
            if code==0 || code==4 {
                Path { p in
                    p.move(to:CGPoint(x:w*0.71,y:h*0.31))
                    p.addLine(to:CGPoint(x:w*0.71,y:h*0.65))
                    p.addLine(to:CGPoint(x:w*0.71-h*0.16,y:h*0.65))
                    p.closeSubpath()
                    p.move(to:CGPoint(x:w*0.71+2,y:h*0.4))
                    p.addLine(to:CGPoint(x:w*0.71+h*0.13,y:h*0.65))
                    p.addLine(to:CGPoint(x:w*0.71+2,y:h*0.65))
                    p.closeSubpath()
                }.fill(paper)
                Rectangle().fill(ink).frame(width:h*0.33,height:3).position(x:w*0.71,y:h*0.68)
            }
        }.frame(width:w,height:h).clipShape(RoundedRectangle(cornerRadius:9)).allowsHitTesting(false)
    }
}

extension Journal {
    var rule:some View { Rectangle().fill(brass.opacity(0.25)).frame(height:1) }
    func caption(_ s:String) -> some View { Text(s).font(song(13)).foregroundColor(muted).lineSpacing(4) }
    func heading(_ s:String) -> some View {
        Text(s).font(song(26)).padding(.vertical,3)
        #if os(iOS)
            .accessibilityAddTraits(.isHeader)
        #endif
    }
    func prose(_ s:String) -> some View {
        Text(s).font(song(18)).lineSpacing(8).fixedSize(horizontal:false,vertical:true)
        #if os(iOS)
            .textSelection(.enabled)
        #endif
    }
    func action(_ s:String,_ fn:@escaping ()->Void) -> some View {
        Button(action:fn){Text(s).font(song(15)).frame(minWidth:44,minHeight:44).contentShape(Rectangle())}.buttonStyle(.plain)
    }
    func primary(_ s:String,_ fn:@escaping ()->Void) -> some View {
        Button(action:fn) {
            Text(s).font(song(17)).foregroundColor(paper).frame(maxWidth:.infinity,minHeight:48).background(ink).cornerRadius(12)
        }.buttonStyle(.plain)
    }
    func choice(_ s:String,_ selected:Bool,_ fn:@escaping ()->Void) -> some View {
        Button(action:fn) {
            Text(s).font(song(14)).foregroundColor(selected ? paper:ink)
                .padding(.horizontal,10).frame(minWidth:44,minHeight:44)
                .background(selected ? ink : paper).cornerRadius(10)
        }.buttonStyle(.plain)
        #if os(iOS)
            .accessibilityAddTraits(selected ? .isSelected : [])
        #endif
    }
    func link(_ s:String,_ sub:String="",_ fn:@escaping ()->Void) -> some View {
        Button(action:fn) {
            HStack(spacing:10) {
                VStack(alignment:.leading,spacing:6) {
                    Text(s).font(song(18)).lineLimit(2)
                    if !sub.isEmpty {caption(sub).lineLimit(2)}
                }
                Spacer(minLength:2)
                Text("›").font(song(23)).foregroundColor(brass)
            }.padding(14).frame(maxWidth:.infinity,alignment:.leading).background(paper).cornerRadius(12).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
    func section(_ s:String) -> some View {Text(s).font(song(19)).padding(.top,6)}
    func input(_ hint:String,_ binding:Binding<String>) -> some View {
        TextField(hint,text:binding).textFieldStyle(.plain).padding(12).frame(minHeight:46).background(paper).cornerRadius(10)
    }
    func paragraph(_ name:String,_ binding:Binding<String>) -> some View {
        VStack(alignment:.leading,spacing:6) {
            HStack {
                caption(name)
                Spacer()
                caption("\(binding.wrappedValue.count) 字")
            }
            #if os(iOS)
            TextEditor(text:binding)
                .font(song(18)).lineSpacing(8)
                .scrollContentBackground(.hidden)
                .frame(minHeight:name=="发生的事（必填）" ? 224:136)
                .padding(.horizontal,14).padding(.vertical,8)
                .background(paper)
                .overlay(alignment:.leading) {Rectangle().fill(rust.opacity(0.35)).frame(width:1).padding(.leading,10).allowsHitTesting(false)}
                .cornerRadius(8).accessibilityLabel(name)
            #else
            TextEditor(text:binding).frame(height:148).padding(7).background(paper).cornerRadius(10).accessibilityLabel(name)
            #endif
        }
    }
    func row(_ r:Record) -> some View {
        link((r.star ? "✧  ":"")+r.label, r.when+"   ·   "+r.genre){ show(r) }
    }
    func loginPage(_ w:CGFloat) -> some View {
        VStack(alignment:.leading,spacing:17) {
            action("‹  返回封面"){closeBook()}
            Plate(code:0,w:w,h:w*0.55)
            caption("简 章     /     我的人生书册")
            heading("翻开你的书册")
            prose("那些平凡的、闪光的日子，\n慢慢写下，好好记得。")
            #if os(iOS)
            if online {
                serverLogin
                action("切换到体验账号"){online=false;secret=""}
            } else {
                primary("以「海风」登录体验"){demo()}
                action("登录自己的简章服务器"){online=true; resetFeedback()}
            }
            #else
            primary("以「海风」登录体验"){demo()}
            #endif
            if !online {
                action("用空白账号「山岚」体验"){demo("山岚")}
                caption("仅用合成数据。修改只在本次运行保留，重载后重置。请勿填写真实隐私信息。")}
        }
    }
    @ViewBuilder func homePage(_ w:CGFloat) -> some View {
        HStack {
            heading("我的人生书册")
            Spacer()
            action("＋ 新章"){edit(Record(kind:"stage"))}
        }
        if let recent=db.entries.first(where:{!$0.photos.isEmpty}),let key=recent.photos.first {
            Button(action:{openPhoto(recent,0)}) {
                picture(key,recent.kind,w,w*0.34,false).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityLabel("查看近照 · "+recent.label)
        } else {rule}
        let memories=db.anniversaries.compactMap{db.find($0)}.filter{$0.kind=="entry" && !$0.deleted && $0.precision=="DAY"}
        if !memories.isEmpty {
            section("往年今日")
            ForEach(memories,id:\.id){r in row(r)}
        }
        HStack {section("目录");Spacer();action("全部时间轴"){timeline("")}}
        VStack(spacing:0) {
            ForEach(db.stages,id:\.id){ r in
                Button(action:{timeline(r.id)}) {
                    HStack(spacing:14) {
                        Text(String(format:"%02d",(db.stages.firstIndex(of:r) ?? 0)+1))
                            .font(song(21)).foregroundColor(brass)
                        VStack(alignment:.leading,spacing:5) {
                            Text(r.title).font(song(19))
                            caption(r.years+"   ·   "+String(db.entries.filter{$0.stage==r.id}.count)+" 段经历")
                        }
                        Spacer()
                        Text("›").foregroundColor(brass)
                    }.padding(.vertical,12).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityLabel(r.title+" · "+r.years)
                rule
            }
        }
        if db.stages.isEmpty {caption("还没有章节，可以先写下一段经历。")}
        primary("＋ 写一页"){edit(Record(kind:"entry"))}
        link("经历与相册","搜索、珍藏与所有书页"){go(Place("entries"))}
        link("年度回望","沿着时间，翻阅这一年"){review()}
        section("最近的书页")
        ForEach(Array(db.entries.prefix(3)),id:\.id){ r in row(r) }
        if let r=db.find(db.latest), !r.deleted, let note=r.notes.first {
            section("后来，再读这一页")
            link(note.text,r.label){show(r)}
        }
        section("书末")
        tools
    }
    var tools:some View {
        Group {
            link("片段箱","先接住一个念头"){go(Place("fragments"))}
            link("人生专题","跨章节编排经历"){go(Place("topics"))}
            link("当时与现在","对照感受与感悟"){query="";go(Place("compare"))}
            link("文字草稿","恢复或丢弃已暂存的文字"){go(Place("drafts"))}
            link("整理与备份","回收站、会话、导出与退出"){go(Place("settings"))}
        }
    }
}
