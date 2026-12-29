import SwiftUI

extension Journal {
    @ViewBuilder func picture(_ key:String,_ kind:String,_ w:CGFloat,_ h:CGFloat,_ full:Bool) -> some View {
        #if os(iOS)
        if let api,online {
            PrivateImage(client:api,kind:kind,key:key,original:full,w:w,h:h)
        } else {
            Plate(code:Int(key) ?? 0,w:w,h:h)
        }
        #else
        Plate(code:Int(key) ?? 0,w:w,h:h)
        #endif
    }
    @ViewBuilder func attachments(_ w:CGFloat) -> some View {
        let available=max(0,6-form.record.photos.count)
        section("照片   \(pending.count+form.record.photos.count) / 6")
        if sample {
            caption("点击合成风景选择多张，重按可取消。")
            ForEach(0..<2,id:\.self){i in
                HStack(spacing:6) {
                    ForEach(0..<3,id:\.self){j in
                        let n=i*3+j
                        let key=String(n)
                        let picked=pending.contains(key)
                        let saved=form.record.photos.contains(key)
                        Button(action:{
                            if picked {pending.removeAll{$0==key}}
                            else if !saved && pending.count<available {pending.append(key)}
                        }) {
                            VStack(spacing:5) {
                                Plate(code:n,w:(w-16)/3,h:66)
                                Text((picked ? "✓ " : (saved ? "已有 ":""))+photoNames[n]).font(song(13))
                            }.contentShape(Rectangle())
                        }.buttonStyle(.plain).disabled(saved)
                    }
                }
            }
        }
        #if os(iOS)
        if online {nativePicker(available)}
        #endif
        if !pending.isEmpty {
            action("取消全部选择"){pending=[]
                #if os(iOS)
                uploads=[:]
                #endif
            }
        }
    }
    func openPhoto(_ r:Record,_ n:Int) {
        var p=Place("photo",r.id);p.index=n;go(p)
    }
    @ViewBuilder func gallery(_ r:Record,_ w:CGFloat) -> some View {
        if !r.photos.isEmpty {
            section("记忆里的画面")
            ForEach(r.photos,id:\.self){key in
                let i=r.photos.firstIndex(of:key) ?? 0
                Button(action:{openPhoto(r,i)}) {
                    VStack(spacing:6) {
                        picture(key,r.kind,w,154,false)
                        caption("查看照片 \(i+1) / \(r.photos.count)")
                    }.contentShape(Rectangle())
                }.buttonStyle(.plain)
            }
        }
        if !r.removed.isEmpty && r.converted.isEmpty {
            section("已移除的照片")
            ForEach(r.removed,id:\.self){key in
                let i=r.removed.firstIndex(of:key) ?? 0
                action("恢复照片 \(i+1)"){
                    if r.photos.count>=6 {message="请先移除一张照片。"}
                    else {commit("restorePhoto",r,key)}
                }
            }
        }
    }
    @ViewBuilder func viewer(_ r:Record,_ w:CGFloat) -> some View {
        if r.photos.indices.contains(screen.index) && !r.deleted {
            let key=r.photos[screen.index]
            caption(r.label)
            picture(key,r.kind,w,w*0.95,true).id(key)
            HStack {
                if screen.index>0 {action("‹ 上一张"){withAnimation{screen.index-=1}}}
                Spacer()
                caption("\(screen.index+1) / \(r.photos.count)")
                Spacer()
                if screen.index+1<r.photos.count {action("下一张 ›"){withAnimation{screen.index+=1}}}
            }
            if sample {caption("合成风景 · "+photoNames[Int(key) ?? 0])}
            #if os(iOS)
            if online {action("保存或分享原图"){confirm="original"}}
            #endif
            if r.converted.isEmpty {action("移除照片"){confirm="remove"}}
        } else {caption("这张照片暂不可用。")}
    }
}
