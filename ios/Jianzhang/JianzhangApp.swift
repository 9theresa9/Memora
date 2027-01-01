import SwiftUI
import Foundation

@main struct JianzhangApp: App {
    var body: some Scene { WindowGroup { Journal() } }
}

struct Journal: View {
    @State var db = Shelf()
    @State var accounts:[String:Shelf] = [:]
    @State var screen = Place("login")
    @State var stack:[Place] = []
    @State var closed = true
    @State var signedIn = false
    @State var busy = false
    @State var message = ""
    @State var confirm = ""
    @State var form = Draft(record:Record(kind:"entry"))
    @State var original = Record(kind:"entry")
    @State var pending:[String] = []
    @State var filter = Filters()
    @State var query = ""
    @State var showDraft = ""
    @State var token = uuid()
    @State var report = ""
    @State var online = false
    @State var owner = "海风"
    @State var needsCheck = false

    @State var checked = false

    #if os(iOS)
    @Environment(\.accessibilityReduceMotion) var reduceMotion
    @State var picking = false
    @State var dedicatedStar=false
    @State var suggested=[String]()
    @State var reviewTicket=uuid()
    @State var api: JournalAPI?
    @State var remember=false
    @State var writeLocked=false
    @State var storingDraft=false
    @State var origin = ""
    @State var username = ""
    @State var secret = ""
    @State var uploads:[String:Upload] = [:]
    @State var file: SharedFile?
    @State var protectedView = false
    @Environment(\.scenePhase) var phase
    #endif

    var still:Bool {
        #if os(iOS)
        return reduceMotion
        #else
        return false
        #endif
    }
    var item:Record { db.find(screen.id) ?? Record(kind:"missing") }
    var rows:[Record] {
        let list = screen.trash ? db.rows("entry",trash:true).sorted{$0.canonical > $1.canonical} : db.entries
        return list.filter{screen.filters.accepts($0)}
    }
    var sample:Bool { !online }
    func resetFeedback() { message=""; confirm=""; showDraft="" }
    func go(_ p:Place) {
        resetFeedback()
        if p.name=="export" {report=""}
        stack.append(screen)
        #if os(iOS)
        withAnimation(.easeInOut(duration:0.27)) {screen=p}
        #else
        // Avoid simultaneously rendering two long forms/lists on the WebAssembly main thread.
        screen=p
        #endif
    }
    func pop() {
        resetFeedback()
        let dest=stack.last ?? Place("home")
        if !stack.isEmpty {stack.removeLast()}
        #if os(iOS)
        withAnimation(.easeInOut(duration:0.24)) {screen=dest}
        #else
        screen=dest
        #endif
    }
    func back() {
        #if os(iOS)
        if screen.name=="edit" && picking {message="请等待照片读取完成。";return}
        #endif
        if screen.name=="edit" && (form.record != original || !pending.isEmpty || needsCheck) {
            confirm="leave"; return
        }
        if screen.name=="home" || screen.name=="login" { closeBook() }
        else { pop() }
    }
    func closeBook() {withAnimation(.easeInOut(duration:0.55)) { closed=true }}
    func openBook() {withAnimation(.easeInOut(duration:0.55)) { closed=false }}
    func demo(_ name:String="海风") {
        var data=accounts[name] ?? (name=="海风" ? Shelf.sample():Shelf())
        if data.sessions.isEmpty {data.sessions=[LoginSession(handle:"local",current:true,detail:"本次体验")]}
        data.events.insert("登录成功 · 本次体验",at:0)
        db=data;online=false; owner=name;signedIn=true
        resetFeedback()
        #if os(iOS)
        withAnimation(.easeInOut(duration:0.32)) {screen=Place("home")}
        #else
        screen=Place("home")
        #endif
    }
    func clearPrivate() {
        if !online {
            db.events.insert("退出登录 · 本次体验",at:0)
            accounts[owner]=db
        }
        db=Shelf();token=uuid()
        #if os(iOS)
        dedicatedStar=false;suggested=[];reviewTicket=uuid()
        if let previous=api { Task {await previous.end()} }
        picking=false;uploads=[:];api=nil;secret="";username="";origin="";remember=false
        file=nil;protectedView=false;writeLocked=false;storingDraft=false
        SharedFile.cleanup()
        #endif
        needsCheck=false; checked=false; owner="海风"
        original=Record(kind:"entry"); form=Draft(record:original); query=""; filter=Filters()
        signedIn=false; online=false; stack=[]; pending=[]; report=""
        resetFeedback(); screen=Place("login")
    }
    func edit(_ record:Record) {
        original=record; form=Draft(record:record)
        #if os(iOS)
        picking=false;uploads=[:]
        #endif
        pending=[]; query=""; needsCheck=false; checked=false
        go(Place("edit",record.id))
    }
    func timeline(_ id:String) {
        var p=Place("timeline",id);p.filters.stage=id;go(p)
    }
    func show(_ r:Record) { go(Place(r.kind,r.id)) }
    func removeFromStackIfMissing() {
        if ["entry","fragment"].contains(screen.name) {pop()}
    }

    var motion:AnyTransition {
        switch screen.name {
        #if os(iOS)
        case _ where still: return .opacity
        case "photo": return .scale(scale:0.92).combined(with:.opacity)
        case "review": return .offset(y:24).combined(with:.opacity)
        case "entries": return .scale(scale:0.96,anchor:.top).combined(with:.opacity)
        case "timeline": return .asymmetric(insertion:.move(edge:.trailing),removal:.opacity)
        #else
        case "photo","review":return .scale.combined(with:.opacity)
        #endif
        #if os(iOS)
        case "edit","filters","dates","drafts":
            return .asymmetric(insertion:.move(edge:.bottom).combined(with:.opacity),removal:.opacity)
        default: return .asymmetric(insertion:.offset(x:48).combined(with:.opacity),removal:.opacity)
        #else
        default:return .opacity
        #endif
        }
    }
    var body:some View {
        #if os(iOS)
        surface
            .preferredColorScheme(.light)
            .transaction { if reduceMotion { $0.animation = nil; $0.disablesAnimations = true } }
            .accessibilityAction(.escape) {
                if !protectedView && !busy && !closed {
                    if !confirm.isEmpty {confirm=""} else {back()}
                }
            }
            .sheet(item:$file,onDismiss:{SharedFile.cleanup()}) { value in ShareSheet(value:value) }
            .task(id:form.record) {
                guard online,screen.name=="edit",!needsCheck,form.record != original,
                      ["entry","fragment","topic"].contains(form.record.kind) else {return}
                do {try await Task.sleep(nanoseconds:1_800_000_000)} catch {return}
                if !Task.isCancelled { await autoDraft() }
            }
            .onChange(of:phase) { value in
                if online && signedIn {
                    if value != .active {protectedView=true}
                    else { verifySession() }
                }
            }
        #else
        surface
        #endif
    }
    var surface:some View {
        ZStack {
            LinearGradient(colors:[pigment(0xFAF6EC),pigment(0xEDE4D3)],startPoint:.topLeading,endPoint:.bottomTrailing).ignoresSafeArea()
            GeometryReader { geo in
                let width = min(geo.size.width-30,450)
                ZStack {
                    surfacePage(width,geo.size)
                        .id(screen.name + screen.id)
                        .transition(motion)
                        .allowsHitTesting(!closed && !busy && confirm.isEmpty)
                        .accessibilityHidden(closed || busy || !confirm.isEmpty || isProtected)
                    if screen.name=="login" || (screen.name=="home" && closed) {
                        cover(geo.size.width,geo.size.height)
                            #if os(iOS)
                            .dynamicTypeSize(...DynamicTypeSize.large)
                            #endif
                            .allowsHitTesting(closed).accessibilityHidden(!closed)
                            .transition(.move(edge:.leading).combined(with:.opacity))
                    }
                    if !confirm.isEmpty && !isProtected { prompt(width) }
                    if busy { Text("正在同步…").padding(22).background(paper).cornerRadius(16).shadow(radius:6) }
                    #if os(iOS)
                    if protectedView {
                        paper.ignoresSafeArea()
                        ScrollView {
                          VStack { Text("简章 · 档案已锁定"); Text(message)
                            primary("重新验证会话"){verifySession()}
                            SecureField("原账号密码",text:$secret).textFieldStyle(.roundedBorder)
                            action("重新登录原账号"){renew()}
                            action("清除此处的档案"){clearPrivate()}
                          }.frame(width:width).padding(.vertical,16)
                        }
                    }
                    #endif
                }.frame(width:geo.size.width,height:geo.size.height)
            }
        }.foregroundColor(ink).font(song(16))
    }

    func cover(_ size:CGFloat,_ height:CGFloat) -> some View {
        let w=min(size*0.84,380,max(255,height*0.72))
        let margin:CGFloat = height<320 ? 24 : (height<500 ? 52:112)
        let h=max(150,min(w*1.55,height-margin))
        return ZStack {
            if closed {
                LinearGradient(colors:[pigment(0xFBF7ED),pigment(0xEBE1CE)],startPoint:.topLeading,endPoint:.bottomTrailing).ignoresSafeArea()
                BindingBoard(w:w,h:h).offset(x:-2,y:height<320 ? -9:-18)
                if height>=500 { Text("—   轻 触 翻 开   —").font(song(14)).foregroundColor(brass).offset(y:h/2+42) }
            }
            Button(action:openBook) {
                Hardcover(w:w,h:h).allowsHitTesting(false).frame(width:w,height:h).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityLabel("翻开简章")
                .hinged(!closed).offset(x:-2,y:height<320 ? -9:-18)
        }.frame(width:size,height:height)
    }

    var isProtected: Bool {
        #if os(iOS)
        return protectedView
        #else
        return false
        #endif
    }
    @ViewBuilder func surfacePage(_ width:CGFloat,_ size:CGSize) -> some View {
        #if os(iOS)
        if screen.name=="photo" {lightbox(item,size)}
        else {page(width,size.height)}
        #else
        page(width,size.height)
        #endif
    }

    func page(_ w:CGFloat,_ h:CGFloat) -> some View {
        VStack(spacing:0) {
            if screen.name != "login" && !(screen.name=="timeline" && h<400) {
                HStack {
                    action(screen.name=="home" ? "‹  合上书" : "‹  返回"){back()}
                    Spacer()
                    if screen.name=="home" {
                        Text((sample ? "体验账号 · ":"已连接 · ")+owner).font(song(13)).foregroundColor(muted).lineLimit(1)
                    }
                    #if os(iOS)
                    if screen.name=="edit" && !needsCheck {
                        if storingDraft {caption("暂存中")}
                        else if form.revision>0 && db.drafts.first(where:{$0.id==form.id})?.record.body==form.record.body {
                            caption("已有文字草稿")
                        }
                        Spacer()
                        action(form.record.kind=="convert" ? "确认整理":"保存"){submit()}
                            .disabled(picking || storingDraft || writeLocked)
                    }
                    #endif
                    if screen.name=="home" {
                        Spacer()
                        action("整理"){go(Place("settings"))}
                    }
                }.frame(minHeight:44)
                #if os(iOS)
                .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                #endif
                rule
            }
            #if os(iOS)
            if writeLocked {action("核对上次操作，重新读取服务器"){reloadShelf()}}
            #endif
            if !message.isEmpty {
                Button(action:{message=""}) {Text(message).font(song(14)).foregroundColor(rust).padding(8)}.buttonStyle(.plain)
            }
            if screen.name=="timeline" {
                timelinePage(w,h-(message.isEmpty ? 0:44),compact:h<400)
            } else {
                #if os(iOS)
                ReadingScroll(marks:screen.marks,key:screen.name+screen.id+screen.year+String(screen.index)) {
                    pageContents(w)
                }
                #else
                ScrollView {pageContents(w)}
                #endif
            }
        }.frame(width:w,height:h)
    }
    func pageContents(_ w:CGFloat) -> some View {
        VStack(alignment:.leading,spacing:16) {
            content(w)
            Color.clear.frame(height:22)
        }.frame(width:w,alignment:.leading).padding(.top,12)
    }

    func content(_ w:CGFloat) -> AnyView {
        switch screen.name {
        case "login": return AnyView(loginPage(w))
        case "home": return AnyView(homePage(w))
        case "stage": return AnyView(stagePage(item))
        case "dates": return AnyView(datePage)
        case "entries": return AnyView(collection(w))
        case "filters": return AnyView(filtersPage)
        case "entry","fragment": return AnyView(detail(item,w))
        case "edit": return AnyView(editor(w))
        case "photo": return AnyView(viewer(item,w))
        case "review": return AnyView(annual(w))
        case "fragments": return AnyView(inbox)
        case "topics": return AnyView(topicsPage)
        case "topic": return AnyView(topicPage(item))
        case "compare": return AnyView(comparison)
        case "settings": return AnyView(settings)
        case "drafts": return AnyView(draftsPage)
        case "session": return AnyView(sessionPage)
        case "history","events": return AnyView(historyPage)
        case "export": return AnyView(exportPage)
        default: return AnyView(Text("这一页不在这里。"))
        }
    }
}

extension View {
    func hinged(_ folded:Bool) -> some View {
        self.overlay(ink.opacity(folded ? 0.22:0).allowsHitTesting(false))
            .rotation3DEffect(.degrees(folded ? -90:0),axis:(x:0,y:1,z:0),anchor:.leading,perspective:0.27)
    }
}

#if os(iOS)
struct ReadingScroll<Content:View>:View {
    let marks:ReadingMarks
    let key:String
    @ViewBuilder let content:()->Content

    var body:some View {
        GeometryReader { viewport in
            ScrollViewReader { proxy in
                ScrollView {
                    content()
                        .frame(maxWidth:.infinity,alignment:.center)
                        .background {
                            GeometryReader { page in
                                let travel=page.size.height-viewport.size.height
                                let top=page.frame(in:.named(key)).minY
                                Color.clear.onChange(of:top) { y in
                                    if travel>1 {marks.positions[key]=min(1,max(0,-y/travel))}
                                }
                            }
                        }
                        .id(key)
                }
                .frame(width:viewport.size.width,height:viewport.size.height)
                .coordinateSpace(name:key)
                .scrollDismissesKeyboard(.interactively)
                .onAppear {
                    if let fraction=marks.positions[key] {
                        proxy.scrollTo(key,anchor:UnitPoint(x:0.5,y:fraction))
                    }
                }
            }
        }.id(key)
    }
}
#endif
