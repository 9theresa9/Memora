import SwiftUI

func pigment(_ rgb: Int) -> Color {
    Color(red: Double(rgb >> 16) / 255, green: Double(rgb >> 8 & 255) / 255,
          blue: Double(rgb & 255) / 255)
}

let ink = pigment(0x183E50)
let gilt = pigment(0xFFDF97)
let brass = pigment(0x936229)
let paper = pigment(0xFFF9EA)

func song(_ size: CGFloat) -> Font {
    #if os(iOS)
    return .custom("Songti SC", size: size, relativeTo: .body)
    #else
    return .custom("Noto Serif CJK SC", fixedSize: size)
    #endif
}

// All the artwork shares a 320 x 500 print grid. The horizon is at y = 332.
struct Seascape: View {
    let w: CGFloat
    let h: CGFloat

    func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
        CGPoint(x: x * w / 320, y: y * h / 500)
    }

    func land(_ vertices: [CGPoint]) -> Path {
        Path { p in
            p.move(to: vertices[0])
            for v in vertices.dropFirst() { p.addLine(to: v) }
            p.closeSubpath()
        }
    }

    func cloudBank(_ side: CGFloat, _ y: CGFloat, _ s: CGFloat) -> Path {
        func q(_ x: CGFloat, _ dy: CGFloat) -> CGPoint {
            point(side == 0 ? x*s : 320-x*s, y+dy*s)
        }
        return Path { p in
            p.move(to:q(0,0))
            p.addCurve(to:q(39,10), control1:q(15,-6), control2:q(31,-2))
            p.addCurve(to:q(70,24), control1:q(55,5), control2:q(67,13))
            p.addCurve(to:q(105,42), control1:q(92,22), control2:q(93,38))
            p.addQuadCurve(to:q(138,50), control:q(125,40))
            p.addLine(to:q(52,51))
            p.addLine(to:q(103,56))
            p.addLine(to:q(0,61))
            p.closeSubpath()
        }
    }

    var sky: some View {
        ZStack {
            LinearGradient(colors:[pigment(0x103E62),pigment(0x337DA4),pigment(0x93C7D2),pigment(0xFFE5AE)],
                           startPoint:.top, endPoint:UnitPoint(x:0.5,y:0.67))
            Circle().fill(pigment(0xFFF1BC)).frame(width:min(w,h)*0.14,height:min(w,h)*0.14)
                .position(point(88,294))
            cloudBank(1,206,1.12).fill(paper.opacity(0.76))
            cloudBank(1,214,1.1).fill(pigment(0xACCED2).opacity(0.73))
            cloudBank(0,238,0.88).fill(paper.opacity(0.89))
            cloudBank(0,245,0.82).fill(pigment(0xCCDBD2))
            cloudBank(1,272,0.66).fill(paper.opacity(0.6))
            Path { p in
                for i in 0..<5 {
                    let x: CGFloat = [205,224,250,239,266][i]
                    let y: CGFloat = [192,181,157,174,161][i]
                    let s: CGFloat = [7,5,8,4,3][i]
                    p.move(to:point(x-s,y-s*0.45))
                    p.addQuadCurve(to:point(x,y), control:point(x-s*0.25,y-s*0.5))
                    p.addQuadCurve(to:point(x+s,y-s*0.75), control:point(x+s*0.3,y-s*0.8))
                }
            }.stroke(paper,lineWidth:1.25)
            land([point(150,334),point(197,326),point(232,313),point(245,315),point(284,296),point(320,288),point(320,335)]).fill(pigment(0x7CA4AC))
            land([point(211,334),point(255,323),point(264,316),point(278,318),point(320,301),point(320,336)]).fill(pigment(0x4B7D8E))
        }
    }

    func waves(seed: Int, sun: Bool) -> Path {
        Path { p in
            for i in 0..<74 {
                let j = i + seed
                let depth = CGFloat((j*127 + j*j*11)%997) / 997
                let y = 334 + depth * (sun ? 96 : 165)
                let f = CGFloat((j*j*47 + j*353)%991) / 991
                let x = sun ? 88 + (f-0.5)*(22 + depth*97) : f*320
                let d = CGFloat(2 + (i*31)%19) * (0.33 + depth)
                p.move(to:point(x,y))
                p.addLine(to:point(x+d*0.46,y-1.25*depth))
                p.addLine(to:point(x+d,y))
                p.addLine(to:point(x+d*0.61,y+1.2*depth+0.55))
                p.closeSubpath()
            }
        }
    }

    var water: some View {
        ZStack {
            Rectangle().fill(LinearGradient(colors:[pigment(0x4B98A9),pigment(0x17667F),pigment(0x092F4D)],startPoint:.top,endPoint:.bottom))
                .frame(width:w,height:h*0.336).position(point(160,416))
            waves(seed:23,sun:false).fill(pigment(0x82D4D5).opacity(0.55))
            waves(seed:506,sun:false).fill(pigment(0x0A3E59).opacity(0.54))
            waves(seed:56,sun:true).fill(pigment(0xFFF3C7).opacity(0.84))
            Path { p in
                p.move(to:point(214,285))
                p.addLine(to:point(214,350))
            }.stroke(ink,lineWidth:1)
            land([point(214,284),point(202,287),point(214,289)]).fill(pigment(0xB84429))
            land([point(212,291),point(187,343),point(212,340)]).fill(pigment(0xFFE6AD))
            land([point(212,291),point(197,341),point(212,340)]).fill(paper)
            Path { p in
                p.move(to:point(216,296))
                p.addQuadCurve(to:point(236,344),control:point(233,318))
                p.addLine(to:point(216,340))
                p.closeSubpath()
            }.fill(pigment(0xFFF1C8))
            land([point(183,346),point(242,346),point(233,353),point(193,353)]).fill(ink)
            Path { p in
                p.move(to:point(176,354))
                p.addLine(to:point(249,354))
                p.move(to:point(197,358))
                p.addLine(to:point(226,358))
            }.stroke(paper.opacity(0.8),lineWidth:1)
        }
    }

    var body: some View {
        ZStack {
            sky
            water
        }.frame(width:w,height:h).clipped().allowsHitTesting(false).accessibilityHidden(true)
    }
}
