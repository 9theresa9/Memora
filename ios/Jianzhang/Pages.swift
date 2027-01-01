import Foundation

let genres = ["DAILY","WORK","GROWTH","TRAVEL","RELATIONSHIPS","MILESTONE"]
let labels = ["日常生活","工作与事业","学习与成长","旅行与远方","人与关系","重要转折"]
let precisionKeys = ["DAY","MONTH","YEAR","UNKNOWN"]
let precisionLabels = ["日","月","年","不详"]
let photoNames = ["白帆","暮色","青山","薄雾","晴昼","月夜"]
func uuid() -> String { UUID().uuidString.lowercased() }
func trim(_ string:String) -> String { string.trimmingCharacters(in:.whitespacesAndNewlines) }

struct Note: Equatable {
    var text: String
    var date: String
    var id = uuid()
}

struct Record: Equatable {
    var kind: String
    var id = ""
    var title = ""
    var body = ""
    var feelings = ""
    var stage = ""
    var date = ""
    var precision = "UNKNOWN"
    var category = "DAILY"
    var mood = ""
    var place = ""
    var tags = ""
    var star = false
    var start = ""
    var end = ""
    var ongoing = false
    var version = 0
    var deleted = false
    var converted = ""
    var photos: [String] = []
    var removed: [String] = []
    var links: [String] = []
    var notes: [Note] = []

    var label:String {
        if kind == "fragment" { return String(body.prefix(20)) }
        return trim(title).isEmpty ? "未命名的经历" : title
    }
    var year:String { String(date.prefix(4)) }
    var when:String { date.isEmpty || precision == "UNKNOWN" ? "时间不详" : date }
    var years:String {
        (start.isEmpty ? "起点未记" : start) + (ongoing ? " — 至今" : (end.isEmpty ? "" : " — "+end))
    }
    var genre:String { labels[genres.firstIndex(of:category) ?? 0] }
    var canonical: String {
        switch precision {
        case "YEAR":return year+"-01-01"
        case "MONTH":return String(date.prefix(7))+"-01"
        case "DAY":return date
        default:return ""
        }
    }
    var validDate:Bool {
        if precision == "UNKNOWN" { return true }
        let n = precision == "DAY" ? 10 : (precision == "MONTH" ? 7 : 4)
        let parts = canonical.split(separator:"-", omittingEmptySubsequences:false)
        guard date.count == n, parts.count == 3, parts[0].count == 4, parts[1].count == 2,
              parts[2].count == 2, parts.allSatisfy({ $0.allSatisfy { $0.isNumber } }),
              let y=Int(parts[0]), let m=Int(parts[1]), let d=Int(parts[2]),
              y>0, (1...12).contains(m) else { return false }
        let leap = y%400 == 0 || (y%4 == 0 && y%100 != 0)
        return d>0 && d <= [31,leap ? 29:28,31,30,31,30,31,31,30,31,30,31][m-1]
    }
    var issue:String {
        if ["entry","fragment","note"].contains(kind) && trim(body).isEmpty {return "请先写下正文。"}
        if ["stage","topic"].contains(kind) && trim(title).isEmpty {return "请先填写名称。"}
        if kind == "convert" && stage.isEmpty {return "请先选择一个人生章节。"}
        if ["entry","fragment"].contains(kind) && !validDate {return "请按所选精度填写有效日期，或选不详。"}
        if kind == "stage" {
            for value in [start,ongoing ? "" : end] where !value.isEmpty {
                if !(1...9999).contains(Int(value) ?? 0) {return "年份应在 1 到 9999 之间。"}
            }
            if !ongoing && (Int(end) ?? 9999) < (Int(start) ?? 1) {return "结束年份不能早于开始年份。"}
        }
        if photos.count > 6 {return "最多可保留六张照片。"}
        let limit = kind == "entry" ? 100000 : (kind == "note" ? 50000 : 10000)
        if title.utf16.count > (kind == "stage" ? 80 : 120) || body.utf16.count > limit ||
            feelings.utf16.count > 30000 || mood.utf16.count > 60 || place.utf16.count > 160 ||
            tags.utf16.count > 300 || links.count > 200 {return "内容超过长度或数量限制，请精简后重试。"}
        return ""
    }
    func matches(_ q:String) -> Bool {
        if trim(q).isEmpty {return true}
        let haystack = [title,body,feelings,tags,place,mood].joined(separator:" ").lowercased()
        return haystack.contains(trim(q).lowercased())
    }
}

struct Draft {
    var record: Record
    var id = uuid()
    var key = uuid()
    var revision = 0
    var status = "CURRENT"
    var expires = ""
    var hadFiles = false
    var uncertain = false
}

struct Filters: Hashable {
    var day = ""
    var validDay:Bool {day.isEmpty || Record(kind:"entry",date:day,precision:"DAY").validDate}
    var q = ""
    var year = ""
    var category = ""
    var stage = ""
    var onlyStars = false
    func accepts(_ r:Record) -> Bool {
        (day.isEmpty || (r.precision=="DAY" && r.date==day)) && r.matches(q) && (year.isEmpty || r.year == year) && (category.isEmpty || r.category == category)
        && (stage.isEmpty || r.stage == stage) && (!onlyStars || r.star)
    }
}

#if os(iOS)
// Reference lives only as long as this route. Scrolling never invalidates the entire shelf.
final class ReadingMarks {
    var positions: [String: CGFloat] = [:]
}
#endif

struct Place {
    #if os(iOS)
    let marks = ReadingMarks()
    #endif
    var name:String
    var id = ""
    var index = 0
    var filters = Filters()
    var album = true
    var year = ""
    var note = 0
    var trash = false
    init(_ page:String,_ key:String = "") {name=page; id=key}
}

struct LoginSession {
    var handle:String
    var current:Bool
    var detail:String
}

struct Shelf {
    var records:[Record] = []
    var drafts:[Draft] = []
    var sessions:[LoginSession] = []
    var events:[String] = []
    var exports:[String] = []
    var anniversaries=[String]()
    var previews=[String:String]()
    var photoBytes:Int?
    var backup = "未读取"
    var latest = ""
    var years:[String] { Array(Set(entries.map{$0.year}.filter{!$0.isEmpty})).sorted(by:>) }
    var entries:[Record] { rows("entry").sorted{$0.canonical > $1.canonical} }
    var stages:[Record] { rows("stage") }
    func rows(_ kind:String,trash:Bool=false) -> [Record] {
        records.filter{$0.kind == kind && $0.deleted == trash}
    }
    func find(_ id:String) -> Record? {records.first{$0.id == id}}
    mutating func store(_ r:Record) {
        if let i=records.firstIndex(where:{$0.id == r.id}) { records[i]=r }
        else { records.insert(r,at:0) }
    }
    static func sample() -> Shelf {
        var s = Shelf()
        s.sessions = [LoginSession(handle:"this",current:true,detail:"本次体验"),LoginSession(handle:"other",current:false,detail:"模拟会话 · 昨天")]
        s.backup = "自动与异地备份未配置，恢复未验证。"
        s.records = [
            Record(kind:"stage",id:"sea",title:"沿海的日子",body:"把窗子留给海，把清晨留给自己。",start:"2026",ongoing:true,notes:[Note(text:"原以为只住一个夏天。",date:"2026-06-18")]),
            Record(kind:"stage",id:"city",title:"在异乡安家",body:"一把钥匙，一盏很晚才熄的灯。",start:"2024",end:"2025"),
            Record(kind:"fragment",id:"seed",body:"在旧书里捡到一张去海边的车票。",photos:["4"]),
            Record(kind:"topic",id:"book",title:"写给夏天",body:"沿着风走的几页。",links:["sail","rain"])
        ]
        let titles = ["等一艘白帆","晚风里的旧唱片","把夏至寄回家","开往海边的慢车","借来的黄雨伞","窗台上的薄荷","搬家的那天","夜班后的第一班车","学着烤面包","山上的月亮","最后一封信","初来这座城"]
        let stories = ["爸爸说，小时候我总把白帆认成天上的云。我们坐在防波堤上又等到了一艘。\n\n他把望远镜递给我。我说，那朵云今天走得真慢啊。","修车铺打烊了，门口那台唱机还在转。我推着车，想听完这一面。","赶在邮局关门前，给妈妈寄了一张印着灯塔的明信片。","火车穿过隧道。对面的小男孩忽然站起来，指着我身后的窗。","阿姨把伞塞给我，说等明早再来还。伞柄上用红线缠着一朵花。","薄荷蔫了两天。今天浇水，最底下冒出了一对小叶子。","把钥匙放进空屋的信箱。楼下的橘猫照例跟了一段路。","六点的公交车上，面包房的师傅分了我一只还热着的餐包。","第一次揉的面团没发起来，索性摊成了两张薄饼。","爬到山顶，才看到另一侧的湖里也有一轮月亮。","拆开信封，一枚银杏叶落在膝头。","从车站一直走到桥头。新家的窗里还没有灯。"]
        let dates = ["2026-06-21","2026-06-12","2026-06-07","2026-05-19","2026-05-06","2026-04","2025-12-20","2025-10-08","2025-05","2024-09","2024",""]
        for i in titles.indices {
            var r=Record(kind:"entry",id:i==0 ? "sail" : (i==4 ? "rain":"e\(i)"),title:titles[i],body:stories[i],stage:i<6 ? "sea":"city",date:dates[i])
            r.precision = [10:"DAY",7:"MONTH",4:"YEAR",0:"UNKNOWN"][r.date.count] ?? "UNKNOWN"
            r.category=genres[[3,0,4,3,0,0,5,1,2,3,4,5][i]]
            r.star=i%4 == 0
            if i%3 != 2 {r.photos=["\(i%6)"]}
            if i==0 {
                r.photos=["0","1","2"]; r.place="南岸"; r.mood="平静"; r.tags="夏日，家人"
                r.feelings="想让这一天再长一些。"
                r.notes=[Note(text:"记得最清楚的，还是他把望远镜递给我的样子。",date:"2026-08-01"),Note(text:"下次带上那台旧相机。",date:"2026-07-11")]
            }
            s.records.append(r)
        }
        s.latest="sail"
        return s
    }
}
