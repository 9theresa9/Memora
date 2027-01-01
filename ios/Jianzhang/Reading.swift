import SwiftUI
import Foundation

extension Journal {
    @ViewBuilder func stagePage(_ r:Record) -> some View {
        caption(r.years)
        heading(r.label)
        if !r.body.isEmpty {prose(r.body)}
        HStack {action("整理这一章"){edit(r)};Spacer();action("＋ 写一页"){edit(Record(kind:"entry",stage:r.id))}}
        rule
        reflections(r)
        section("本章经历")
        ForEach(db.entries.filter{$0.stage==r.id},id:\.id){e in row(e)}
    }
    func movePage(_ i:Int) {
        guard i>=0 && i<rows.count else {return}
        withAnimation(.easeInOut(duration:0.48)) {screen.index=i}
    }
    func timelinePage(_ w:CGFloat,_ h:CGFloat,compact:Bool) -> some View {
        let list=rows
        let n=min(screen.index,max(0,list.count-1))
        let height=max(90,h-(compact ? 104:150))
        let range=Array((max(0,n-1)..<min(n+2,list.count)).reversed())
        return VStack(spacing:4) {
            HStack {
                if compact {action("‹  返回"){back()};Spacer()}
                action("时间目录"){go(Place("dates"))}
                Spacer()
                if !screen.id.isEmpty {action(compact ? "本章简介":"本章简介与感悟"){show(item)}}
                Spacer()
                action("筛选"){beginFilter()}
            }.frame(height:44)
            #if os(iOS)
            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
            #endif
            if list.isEmpty {
                ScrollView {
                    caption("这里还没有符合条件的经历。")
                    primary("写入本章"){edit(Record(kind:"entry",stage:screen.id))}
                    action("清空筛选"){screen.filters=Filters(stage:screen.id);screen.index=0}
                }
            } else {
                ZStack {
                    ForEach(range,id:\.self){i in
                        if i<list.count {
                            leaf(list[i],w-10,height)
                                .hinged(i<n).allowsHitTesting(i==n).accessibilityHidden(i != n)
                        }
                    }
                }.frame(width:w,height:height)
                 #if os(iOS)
                 .accessibilityAdjustableAction { direction in
                     switch direction {
                     case .increment:movePage(n+1)
                     case .decrement:movePage(n-1)
                     @unknown default: break
                     }
                 }
                 #endif
                 .simultaneousGesture(DragGesture(minimumDistance:32).onEnded {v in
                    if abs(v.translation.width)>60 && abs(v.translation.width)>abs(v.translation.height) {
                        movePage(n + (v.translation.width<0 ? 1 : -1))
                    }
                 })
                #if os(iOS)
                // Keep a single accessible footer above the animated sheets. On iOS,
                // hidden neighbouring pages can intercept the translated control's hit test.
                .overlay(alignment:.bottom) {
                    if list.indices.contains(n) {
                        let visible = list[n]
                        HStack {
                            starButton(visible)
                            Spacer()
                            action("读完整这一页  ›"){show(visible)}
                        }.frame(width:w-50,height:44).dynamicTypeSize(...DynamicTypeSize.xxLarge)
                    }
                }
                #endif
                HStack {
                    if n>0 {action("‹ 上一页"){movePage(n-1)}} else {action("‹ 目录"){pop()}}
                    Spacer()
                    caption("\(n+1)  /  \(list.count)")
                    Spacer()
                    if n+1<list.count {action("下一页 ›"){movePage(n+1)}} else {action("写一页 ＋"){edit(Record(kind:"entry",stage:screen.id))}}
                }.frame(height:48)
                #if os(iOS)
                .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                #endif
            }
        }.frame(width:w,height:max(112,h-(compact ? 2:48)))
    }
    func leaf(_ r:Record,_ w:CGFloat,_ h:CGFloat) -> some View {
        VStack(spacing:0) {
            #if os(iOS)
            ReadingScroll(marks:screen.marks,key:"leaf-"+r.id) {leafContents(r,w)}
            #else
            ScrollView {leafContents(r,w)}
            #endif
            rule
            #if os(iOS)
            Color.clear.frame(height:44)
            #else
            HStack {starButton(r);Spacer();action("读完整这一页  ›"){show(r)}}.padding(.horizontal,20)
            #endif
        }.frame(width:w,height:h).background(paper)
            .overlay(Rectangle().stroke(brass.opacity(0.4),lineWidth:0.8).padding(6).allowsHitTesting(false))
            .cornerRadius(6).shadow(color:ink.opacity(0.15),radius:4,x:2,y:4)
    }
    func leafContents(_ r:Record,_ w:CGFloat) -> some View {
        VStack(alignment:.leading,spacing:13) {
            caption((db.find(r.stage)?.title ?? "未归章")+"   /   "+r.when)
            heading(r.label)
            if let key=r.photos.first {picture(key,r.kind,w-42,min(154,w*0.4),false)}
            prose(r.body)
            if !r.feelings.isEmpty {section("那时的感受");prose(r.feelings)}
            if let latest=r.notes.first {section("后来，重新读懂");prose(latest.text)}
        }.frame(width:w-42,alignment:.leading).padding(.vertical,17)
    }
    var datePage:some View {
        let target=stack.last ?? Place("timeline")
        let list=db.entries.filter{target.filters.accepts($0)}
        return VStack(alignment:.leading,spacing:10) {
            heading("时间目录")
            ForEach(list,id:\.id){r in
                link(r.label,r.when) {
                    let i=list.firstIndex(where:{$0.id==r.id}) ?? 0
                    pop();screen.index=i
                }
            }
        }
    }
    func beginFilter(){ filter=screen.filters;go(Place("filters")) }
    func applyFilter(_ f:Filters) {
        pop();screen.filters=f;screen.index=0
        if screen.name=="timeline" {screen.id=f.stage}
    }
    var filtersPage:some View {
        Group {
            heading("找一段记忆")
            input("标题、正文、感受、标签或地点",$filter.q)
            input("精确日期 YYYY-MM-DD",$filter.day)
            if !filter.validDay {caption("请填写有效的年月日，例如 2024-03-01。")}
            #if os(iOS)
            VStack(alignment:.leading,spacing:6){
                ForEach(suggested,id:\.self){id in
                    if let r=db.find(id),filter.accepts(r),!r.deleted {row(r)}
                }
            }.task(id:filter){await suggest(filter)}
            #endif
            input("全部年份",$filter.year)
            caption("经历类别")
            categoryGrid($filter.category)
            caption("人生章节")
            choice("全部章节",filter.stage.isEmpty){filter.stage=""}
            ForEach(db.stages,id:\.id){s in choice(s.title,filter.stage==s.id){filter.stage=s.id}}
            choice("只看珍藏",filter.onlyStars){filter.onlyStars.toggle()}
            primary("查找"){if filter.validDay {applyFilter(filter)}}
            action("清除筛选"){applyFilter(Filters())}
        }
    }
    func collection(_ w:CGFloat) -> some View {
        let list=rows
        let pageSize=5
        let offset=min(screen.index,max(0,(list.count-1)/pageSize))
        let subset=Array(list.dropFirst(offset*pageSize).prefix(pageSize))
        return VStack(alignment:.leading,spacing:12) {
            heading(screen.trash ? "回收站":"经历与相册")
            HStack {
                if !screen.trash {
                    choice("相册",screen.album){withAnimation(.easeInOut(duration:0.22)){screen.album=true}}
                    choice("列表",!screen.album){withAnimation(.easeInOut(duration:0.22)){screen.album=false}}
                }
                Spacer()
                action("查找与筛选"){beginFilter()}
            }
            if screen.filters != Filters() {action("清除筛选"){screen.filters=Filters();screen.index=0}}
            caption("共 \(list.count) 段    ·    第 \(offset+1) 页")
            if list.isEmpty {prose(screen.trash ? "回收站是空的。":"没有找到符合条件的经历。")}
            ForEach(subset,id:\.id){r in
                VStack(alignment:.leading,spacing:5) {
                    if screen.album && !screen.trash, let key=r.photos.first {
                        Button(action:{openPhoto(r,0)}) {
                            picture(key,r.kind,w,w*0.51,false).contentShape(Rectangle())
                        }.buttonStyle(.plain).accessibilityLabel("浏览照片 · "+r.label+" · \(r.photos.count) 张")
                    }
                    row(r)
                    if !screen.album,let preview=db.previews[r.id] {caption(preview).lineLimit(3)}
                    HStack {
                        if screen.trash {action("恢复经历"){restore(r)}}
                        else {starButton(r);Spacer();caption("\(r.photos.count) 张照片")}
                    }
                }
            }
            HStack {
                if offset>0 {action("‹ 上一页"){screen.index=offset-1}}
                Spacer()
                if (offset+1)*pageSize<list.count {action("下一页 ›"){screen.index=offset+1}}
            }
            if !screen.trash {primary("写一段经历"){edit(Record(kind:"entry"))}}
        }.id("list\(offset)")
    }
    func starButton(_ r:Record) -> some View {
        action(r.star ? "★ 取消珍藏" : "☆ 珍藏"){var next=r;next.star.toggle();commit("star",next)}
    }
    @ViewBuilder func detail(_ r:Record,_ w:CGFloat) -> some View {
        caption(r.kind=="entry" ? r.when+"   ·   "+r.genre : "片段   /   "+r.when)
        if r.kind=="entry" {
            heading(r.label)
            if let s=db.find(r.stage) {link(s.label){show(s)}}
        }
        prose(r.body)
        if !r.feelings.isEmpty {section("当时的感受");prose(r.feelings)}
        if !r.place.isEmpty || !r.mood.isEmpty || !r.tags.isEmpty {
            caption([r.place,r.mood,r.tags].filter{!$0.isEmpty}.joined(separator:"   ·   "))
        }
        if r.deleted {
            caption("已在回收站，恢复后可查看照片。")
            primary(r.kind=="entry" ? "恢复经历":"恢复片段"){restore(r)}
        } else {
            if r.converted.isEmpty {
                HStack {
                    action(r.kind=="entry" ? "编辑经历":"编辑片段"){edit(r)}
                    Spacer()
                    if r.kind=="entry" {starButton(r)}
                    else {action("整理为经历"){edit(Record(kind:"convert",id:r.id,body:r.body,version:r.version))}}
                }
            } else if let e=db.find(r.converted), !e.deleted {
                link("已整理 · "+e.label){show(e)}
            } else {caption("已整理，关联经历暂不可用。")}
            gallery(r,w)
            if r.kind=="entry" {
                reflections(r)
                link("当时与现在","对照感受与后来写下的感悟"){query="";go(Place("compare",r.id))}
            }
            if r.kind=="fragment" || r.kind=="entry" {

                action("移入回收站"){confirm="trash"}.foregroundColor(rust)
            }
        }
    }
    @ViewBuilder func reflections(_ r:Record) -> some View {
        section("后来，再读这一页")
        ForEach(r.notes,id:\.id){n in caption(n.date);prose(n.text)}
        action("＋ 补写一则感悟"){edit(Record(kind:"note",id:r.id))}
    }
    func yearOpening(_ r:Record,_ w:CGFloat) -> some View {
        VStack(alignment:.leading,spacing:12) {
            if let key=r.photos.first {
                Button(action:{openPhoto(r,0)}) {
                    picture(key,r.kind,w,w*0.54,false).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityLabel("回望照片 · "+r.label)
            }
            caption([r.when,r.place,db.find(r.stage)?.label ?? ""].filter{!$0.isEmpty}.joined(separator:"   ·   "))
            let excerpt=r.feelings.isEmpty ? r.body:r.feelings
            Text("「"+String(excerpt.prefix(96))+(excerpt.count>96 ? "…":"")+"」")
                .font(song(21)).lineSpacing(8).fixedSize(horizontal:false,vertical:true)
            action("重读 · "+r.label){show(r)}
        }
    }
    func yearMemory(_ r:Record,_ w:CGFloat) -> some View {
        VStack(alignment:.leading,spacing:10) {
            row(r)
            if let key=r.photos.first {
                Button(action:{openPhoto(r,0)}) {
                    picture(key,r.kind,w,132,false).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityLabel("打开照片 · "+r.label)
            }
            prose(r.body)
            if !r.feelings.isEmpty {caption("当时的感受  ·  "+r.feelings)}
            if let n=r.notes.first {caption("后来写下  ·  "+n.text)}
            starButton(r)
            rule
        }
    }
    func review(){
        var p=Place("review")
        #if os(iOS)
        p.year=db.years.first ?? String(Calendar.current.component(.year,from:Date()))
        #else
        p.year=db.years.first ?? "2026"
        #endif
        go(p)
        #if os(iOS)
        if online { readReview() }
        #endif
    }
    func annual(_ w:CGFloat) -> some View {
        let list=db.entries.filter{$0.year==screen.year}
        let y=Int(screen.year) ?? 2026
        let stages=Set(list.map{$0.stage}.filter{!$0.isEmpty})
        return VStack(alignment:.leading,spacing:14) {
            caption("简章    /    年度回望")
            HStack {
                action("‹ 上一年"){changeYear(y-1)}
                Spacer();heading(screen.year);Spacer()
                action("下一年 ›"){changeYear(y+1)}
            }
            ScrollView(.horizontal,showsIndicators:false) {
                HStack {ForEach(db.years,id:\.self){year in choice(year,screen.year==year){changeYear(Int(year) ?? y)}}}
            }
            if list.isEmpty {
                prose("这一年还没有写下经历。")
                primary("写下第一段经历"){edit(Record(kind:"entry",date:screen.year,precision:"YEAR"))}
            } else {
                if let moment=list.first(where:{$0.star && !$0.photos.isEmpty}) ?? list.first(where:{!$0.photos.isEmpty}) ?? list.first(where:{$0.star}) ?? list.first {
                    yearOpening(moment,w)
                }
                section("\(list.count) 段经历    \(list.filter{$0.star}.count) 次珍藏    \(stages.count) 章")
                ForEach(genres,id:\.self){key in
                    let batch=list.filter{$0.category==key}
                    if let r=batch.first {caption(r.genre+"     "+String(batch.count))}
                }
                action("查看全部经历"){var p=Place("entries");p.filters.year=screen.year;go(p)}
                rule
                section("记忆手札")
                #if os(iOS)
                LazyVStack(alignment:.leading,spacing:16) {
                    ForEach(list,id:\.id){r in yearMemory(r,w)}
                }
                #else
                ForEach(list,id:\.id){r in yearMemory(r,w)}
                #endif
                section("收录索引")
                ForEach(list,id:\.id){r in row(r)}
            }
        }.transition(.opacity).id(screen.year)
    }
    func changeYear(_ y:Int) {
        guard (1...9999).contains(y) else {return}
        #if os(iOS)
        withAnimation(.easeInOut(duration:0.32)) {screen.year=String(format:"%04d",y)}
        if online {readReview()}
        #else
        screen.year=String(format:"%04d",y)
        #endif
    }
}
