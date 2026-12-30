#if os(iOS)
import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import ImageIO
import Security

struct SharedFile: Identifiable {
    let id=UUID()
    let url:URL
    init(bytes:Data,ext:String) throws {
        let directory=FileManager.default.temporaryDirectory.appendingPathComponent("Jianzhang-Share")
        try FileManager.default.createDirectory(at:directory,withIntermediateDirectories:true)
        url=directory.appendingPathComponent("简章-"+id.uuidString+"."+ext)
        try bytes.write(to:url,options:[.atomic,.completeFileProtection])
    }
    static func cleanup() {
        let directory=FileManager.default.temporaryDirectory.appendingPathComponent("Jianzhang-Share")
        try? FileManager.default.removeItem(at:directory)
    }
}
struct ShareSheet:UIViewControllerRepresentable {
    let value:SharedFile
    func makeUIViewController(context:Context) -> UIActivityViewController {
        let vc=UIActivityViewController(activityItems:[value.url],applicationActivities:nil)
        vc.completionWithItemsHandler={_,_,_,_ in try? FileManager.default.removeItem(at:value.url)}
        return vc
    }
    func updateUIViewController(_ uiViewController:UIActivityViewController,context:Context){}
}

// Opt-in only. Keys are scoped to the exact origin and username, never a shared session.
enum Vault {
    static func query(_ url:URL,_ name:String) ->[String:Any] {
        [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:"Jianzhang:"+url.absoluteString,kSecAttrAccount as String:name]
    }
    static func remember(_ password:String?,_ url:URL,_ user:String) throws {
        var item=query(url,user)
        let deleted=SecItemDelete(item as CFDictionary)
        guard deleted==errSecSuccess || deleted==errSecItemNotFound else {throw ClientIssue.invalid}
        if let password {
            item[kSecValueData as String]=Data(password.utf8)
            item[kSecAttrAccessible as String]=kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            guard SecItemAdd(item as CFDictionary,nil)==errSecSuccess else {throw ClientIssue.invalid}
        }
    }
    static func fetch(_ url:URL,_ name:String) ->String? {
        var item=query(url,name)
        item[kSecReturnData as String]=true
        var result:CFTypeRef?
        guard SecItemCopyMatching(item as CFDictionary,&result)==errSecSuccess,let bytes=result as? Data else {return nil}
        return String(data:bytes,encoding:.utf8)
    }
}

struct PrivateImage:View {
    let client:JournalAPI
    let kind:String
    let key:String
    let original:Bool
    let w:CGFloat
    let h:CGFloat
    @State private var image:UIImage?
    @State private var failed=false
    @State private var fallback=false
    var body:some View {
        ZStack {
            if original { Color.black } else {paper}
            if let image {
                Image(uiImage:image).resizable().aspectRatio(contentMode:original ? .fit:.fill)
                    .frame(width:w,height:h).clipped()
            } else if failed {Text("照片暂不可用，请重新打开。").foregroundColor(original ? .white:ink)}
            else {ProgressView()}
            if fallback {Text("当前为缩略图").font(.caption).foregroundColor(ink).padding(4).background(paper).frame(maxHeight:.infinity,alignment:.bottom)}
        }.frame(width:w,height:h).cornerRadius(9)
        .task(id:key) {
            image=nil;failed=false;fallback=false
            do {
                let upload=try await client.photo(kind,key,full:original)
                try Task.checkCancellation()
                // Limit display memory. The separate share request always returns untouched bytes.
                let pixels=original ? 3072 : min(1600,Int(max(w,h)*3))
                let value=await Task.detached(priority:.userInitiated) { () -> UIImage? in
                    guard let source=CGImageSourceCreateWithData(upload.data as CFData,nil) else {return nil}
                    let options:[CFString:Any]=[kCGImageSourceCreateThumbnailFromImageAlways:true,
                        kCGImageSourceThumbnailMaxPixelSize:max(1,pixels),
                        kCGImageSourceCreateThumbnailWithTransform:true,
                        kCGImageSourceShouldCacheImmediately:true]
                    guard let cg=CGImageSourceCreateThumbnailAtIndex(source,0,options as CFDictionary) else {return nil}
                    return UIImage(cgImage:cg)
                }.value
                try Task.checkCancellation()
                guard let value else {throw ClientIssue.invalid}
                image=value
            } catch {
                guard !Task.isCancelled else {return}
                if original,let small=try? await client.photo(kind,key,full:false),let value=UIImage(data:small.data),!Task.isCancelled {
                    image=value;fallback=true
                } else if !Task.isCancelled {failed=true}
            }
        }
    }
}

struct ChoosePictures:View {
    let capacity:Int
    @Binding var reading:Bool
    let accept:([Upload],String)->Void
    @State private var choices:[PhotosPickerItem]=[]
    static func decode(_ bytes:Data) throws ->Upload {
        guard bytes.count<=8*1024*1024,let source=CGImageSourceCreateWithData(bytes as CFData,nil),
              CGImageSourceGetCount(source)==1,let type=CGImageSourceGetType(source) as String?,
              let mime=UTType(type)?.preferredMIMEType,["image/jpeg","image/png","image/heic","image/heif"].contains(mime),
              let properties=CGImageSourceCopyPropertiesAtIndex(source,0,nil) as? [CFString:Any],
              let x=properties[kCGImagePropertyPixelWidth] as? Int,let y=properties[kCGImagePropertyPixelHeight] as? Int,
              (1...10000).contains(x),(1...10000).contains(y),x*y<=20000000 else {throw ClientIssue.invalid}
        return Upload(data:bytes,mime:mime)
    }
    var body:some View {
        PhotosPicker(selection:$choices,maxSelectionCount:max(1,capacity),selectionBehavior:.ordered,
                     matching:.images,preferredItemEncoding:.current) {
            Text(reading ? "正在读取原片…":"从照片图库选择").padding(10)
        }.disabled(reading || capacity<1)
        .onChange(of:choices){selection in
            guard !selection.isEmpty else {return}
            reading=true
            Task {
                var files=[Upload](),warning=""
                for choice in selection {
                    do {
                        guard let bytes=try await choice.loadTransferable(type:Data.self) else {throw ClientIssue.invalid}
                        files.append(try Self.decode(bytes))
                    } catch {warning="部分原图无法读取或超过限制，请检查已选文件。"}
                }
                accept(files,warning);choices=[]
            }
        }
    }
}

extension Journal {
    @ViewBuilder func nativePicker(_ capacity:Int) -> some View {
        let identity=form.id
        caption("JPEG、PNG、静态 HEIC/HEIF。每张最多 8 MiB、2,000 万像素，原图可能含位置。")
        ChoosePictures(capacity:capacity-pending.count,reading:$picking){files,warning in
            guard identity==form.id,screen.name=="edit",online else {return}
            picking=false
            for file in files where pending.count<capacity {
                let key=uuid();uploads[key]=file;pending.append(key)
            }
            message=warning
        }
        ForEach(pending,id:\.self){key in
            if let file=uploads[key] {
                HStack {
                    if let image=UIImage(data:file.data) {Image(uiImage:image).resizable().scaledToFit().frame(width:70,height:70)}
                    caption(file.ext+" · \(file.data.count/1024) KB")
                    Spacer()
                    action("取消选择"){uploads[key]=nil;pending.removeAll{$0==key}}
                }
            }
        }
    }
}
#endif

#if os(iOS)
// A separate view for the image gesture keeps zoom state local to one page.
private struct ZoomPlate<Content:View>:View {
    let size:CGSize
    let selected:Bool
    @ViewBuilder let content:()->Content
    @State private var zoom:CGFloat=1
    @State private var translation=CGSize.zero
    @GestureState private var magnification:CGFloat=1
    @GestureState private var pan=CGSize.zero

    private func bounded(_ value:CGFloat)->CGFloat { min(4,max(1,value)) }
    private func offset(_ value:CGSize,_ scale:CGFloat)->CGSize {
        let dx=size.width*(scale-1)/2,dy=size.height*(scale-1)/2
        return CGSize(width:min(dx,max(-dx,value.width)),height:min(dy,max(-dy,value.height)))
    }
    private func toggle(){
        zoom=zoom>1 ? 1:2
        translation = .zero
    }
    var body:some View {
        let factor=bounded(zoom*magnification)
        let drag=DragGesture().updating($pan){ value,state,_ in state=value.translation }
            .onEnded { value in
                translation=offset(CGSize(width:translation.width+value.translation.width,
                                          height:translation.height+value.translation.height),zoom)
            }
        content().frame(width:size.width,height:size.height)
            .scaleEffect(factor)
            .offset(offset(CGSize(width:translation.width+pan.width,height:translation.height+pan.height),factor))
            .frame(width:size.width,height:size.height).clipped().contentShape(Rectangle())
            .gesture(drag,including:zoom>1 ? .all:.none)
            .simultaneousGesture(MagnificationGesture().updating($magnification){ value,state,_ in state=value }
                .onEnded { value in zoom=bounded(zoom*value);translation=offset(translation,zoom) })
            .onTapGesture(count:2,perform:toggle)
            .accessibilityElement(children:.combine)
            .accessibilityAction(named:Text(zoom>1 ? "还原大小":"放大照片"),toggle)
            .onChange(of:selected) { if !$0 {zoom=1;translation = .zero} }
            .onChange(of:size) { _ in zoom=1;translation = .zero }
    }
}

extension Journal {
    @ViewBuilder func lightbox(_ r:Record,_ size:CGSize) -> some View {
        ZStack {
            Color.black.ignoresSafeArea()
            VStack(spacing:0) {
                HStack {
                    action("‹  返回"){back()}
                    Spacer()
                    Text(r.label).font(song(15)).lineLimit(1)
                    Spacer()
                    if !r.deleted && r.photos.indices.contains(screen.index) {
                        Text("\(screen.index+1) / \(r.photos.count)").monospacedDigit()
                    }
                }.padding(.horizontal,16)
                if !message.isEmpty {action(message){message=""}}
                if !r.deleted && r.photos.indices.contains(screen.index) {
                    let key=r.photos[screen.index]
                    GeometryReader { area in
                        TabView(selection:Binding(get:{screen.index},set:{ i in
                            guard screen.name=="photo",screen.id==r.id,r.photos.indices.contains(i) else {return}
                            screen.index=i
                        })) {
                            ForEach(r.photos.indices,id:\.self){ i in
                                ZoomPlate(size:area.size,selected:screen.index==i) {
                                    picture(r.photos[i],r.kind,area.size.width,area.size.height,true)
                                }.accessibilityLabel("照片 \(i+1)，共 \(r.photos.count) 张").tag(i)
                            }
                        }.tabViewStyle(.page(indexDisplayMode:.never))
                    }
                    if size.height>440 && r.photos.count>1 {
                        HStack(spacing:6) {
                            ForEach(r.photos.indices,id:\.self){ i in
                                Button {
                                    screen.index=i
                                } label: {
                                    // The synthetic plate is non-interactive. Give its button a solid hit area.
                                    ZStack {
                                        Color.black
                                        picture(r.photos[i],r.kind,44,44,false).allowsHitTesting(false)
                                    }.frame(width:44,height:44).contentShape(Rectangle())
                                        .overlay(RoundedRectangle(cornerRadius:9).stroke(i==screen.index ? gilt:Color.clear,lineWidth:2).allowsHitTesting(false))
                                        .opacity(i==screen.index ? 1:0.65)
                                }.buttonStyle(.plain)
                                    .accessibilityLabel("跳到第 \(i+1) 张")
                                    .accessibilityAddTraits(screen.index==i ? .isSelected:[])
                            }
                        }.padding(.vertical,8)
                    }
                    HStack {
                        if screen.index>0 {action("‹ 上一张"){screen.index-=1}}
                        Spacer()
                        if sample {Text("合成风景 · "+photoNames[Int(key) ?? 0]).font(song(13))}
                        else {action("保存或分享原图"){confirm="original"}}
                        Spacer()
                        if screen.index+1<r.photos.count {action("下一张 ›"){screen.index+=1}}
                    }.padding(.horizontal,14)
                    if r.converted.isEmpty {action("移除照片"){confirm="remove"}.foregroundColor(.orange)}
                } else {Text("这张照片暂不可用。")}
            }.foregroundColor(.white).dynamicTypeSize(...DynamicTypeSize.xxLarge)
        }.frame(width:size.width,height:size.height)
    }
}
#endif
