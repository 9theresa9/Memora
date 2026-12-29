import SwiftUI

struct Hardcover: View {
    let w: CGFloat
    let h: CGFloat

    var typeWidth: CGFloat { min(w,h*0.70) }

    var body: some View {
        ZStack {
            Seascape(w:w,h:h)
            Rectangle().stroke(gilt,lineWidth:1.1).padding(12).padding(.leading,10)
            Rectangle().stroke(gilt.opacity(0.66),lineWidth:0.6).padding(16).padding(.leading,10)
            VStack(spacing:h*0.024) {
                Text("简")
                Text("章")
                Text("日记").font(song(max(9,typeWidth*0.036))).foregroundColor(paper)
                    .padding(4).background(pigment(0xAA4031))
                    .overlay(Rectangle().stroke(paper.opacity(0.8),lineWidth:0.6).padding(1.5))
            }.font(song(typeWidth*0.156)).foregroundColor(pigment(0xFFF1C8))
                .shadow(color:ink.opacity(0.5),radius:1,x:0,y:1.5)
                .position(x:w*0.52,y:h*0.29)
            Text("把日子，慢慢收成一本书。")
                .font(song(max(10,typeWidth*0.039))).foregroundColor(paper).position(x:w*0.53,y:h*0.902)
            LinearGradient(colors:[ink.opacity(0.92),Color.white.opacity(0.22),ink.opacity(0.38),ink.opacity(0.8),Color.white.opacity(0.3),Color.clear],startPoint:.leading,endPoint:.trailing)
                .frame(width:21,height:h).position(x:10.5,y:h/2)
            Path { p in
                for i in 1...4 {
                    let y = h * (i < 3 ? 0.091 : 0.887) + CGFloat(i%2)*4
                    p.move(to:CGPoint(x:0,y:y))
                    p.addLine(to:CGPoint(x:12,y:y))
                }
            }.stroke(gilt,lineWidth:1.3)
        }.frame(width:w,height:h).clipShape(RoundedRectangle(cornerRadius:6))
    }
}

struct BindingBoard: View {
    let w: CGFloat
    let h: CGFloat

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius:7).fill(pigment(0x11334A))
                .frame(width:w+4,height:h+5).offset(x:3,y:10)
                .shadow(color:ink.opacity(0.25),radius:19,x:9,y:18)
                .shadow(color:ink.opacity(0.25),radius:5,x:3,y:5)
            ForEach(0..<5, id: \.self) { i in
                RoundedRectangle(cornerRadius:5)
                    .fill(i % 2 == 0 ? pigment(0xE4CE9F) : pigment(0xFDF2D9))
                    .frame(width:w-1,height:h-1)
                    .offset(x:CGFloat(5-i),y:CGFloat(10-2*i))
            }
            Path { p in
                let x: CGFloat = 0
                p.move(to:CGPoint(x:x,y:0))
                p.addLine(to:CGPoint(x:x+17,y:0))
                p.addLine(to:CGPoint(x:x+17,y:30))
                p.addLine(to:CGPoint(x:x+8.5,y:23))
                p.addLine(to:CGPoint(x:x,y:30))
                p.closeSubpath()
            }.fill(pigment(0x9E392A)).frame(width:17,height:30).offset(x:w*0.29,y:h/2+(h < 275 ? 0 : 20))
        }.frame(width:w,height:h).allowsHitTesting(false)
    }
}
