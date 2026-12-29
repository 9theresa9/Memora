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
            paper
            if let image {
                Image(uiImage:image).resizable().aspectRatio(contentMode:original ? .fit:.fill)
                    .frame(width:w,height:h).clipped()
            } else if failed {Text("照片暂不可用，请重新打开。")}
            else {ProgressView()}
            if fallback {Text("当前为缩略图").font(.caption).padding(4).background(paper)}
        }.frame(width:w,height:h).cornerRadius(9)
        .task(id:key) {
            image=nil;failed=false;fallback=false
            do {
                let upload=try await client.photo(kind,key,full:original)
                guard let value=UIImage(data:upload.data) else {throw ClientIssue.invalid}
                try Task.checkCancellation();image=value
            } catch {
                if original,let small=try? await client.photo(kind,key,full:false),let value=UIImage(data:small.data),!Task.isCancelled {
                    image=value;fallback=true
                } else if !Task.isCancelled {failed=true}
            }
        }
    }
}

struct ChoosePictures:View {
    let capacity:Int
    let accept:([Upload],String)->Void
    @State private var choices:[PhotosPickerItem]=[]
    @State private var reading=false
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
                accept(files,warning);choices=[];reading=false
            }
        }
    }
}

extension Journal {
    @ViewBuilder func nativePicker(_ capacity:Int) -> some View {
        let identity=form.id
        caption("JPEG、PNG、静态 HEIC/HEIF。每张最多 8 MiB、2,000 万像素，原图可能含位置。")
        ChoosePictures(capacity:capacity-pending.count){files,warning in
            guard identity==form.id,screen.name=="edit",online else {return}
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
