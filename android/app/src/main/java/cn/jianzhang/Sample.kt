package cn.jianzhang

// Entirely local synthetic identities. No demo action can send data to a server.
fun sampleShelf(name:String):Shelf {
    val current=LoginSession("this", true, "本次体验")
    if (name!="海风") return Shelf(sessions=listOf(current))
    val records=mutableListOf(
        Record("stage","sea","沿海的日子","把窗子留给海，把清晨留给自己。",start="2026",ongoing=true,
            notes=listOf(Note("原以为只住一个夏天。","2026-06-18"))),
        Record("stage","city","在异乡安家","一把钥匙，一盏很晚才熄的灯。",start="2024",end="2025"),
        Record("fragment","seed",body="在旧书里捡到一张去海边的车票。",photos=listOf("4")),
        Record("topic","book","写给夏天","沿着风走的几页。",links=listOf("sail","rain"))
    )
    val titles=listOf(
        "等一艘白帆",
        "晚风里的旧唱片",
        "把夏至寄回家",
        "开往海边的慢车",
        "借来的黄雨伞",
        "窗台上的薄荷",
        "搬家的那天",
        "夜班后的第一班车",
        "学着烤面包",
        "山上的月亮",
        "最后一封信",
        "初来这座城"
    )
    val stories=listOf(
        "爸爸说，小时候我总把白帆认成天上的云。我们坐在防波堤上又等到了一艘。\n\n他把望远镜递给我。我说，那朵云今天走得真慢啊。",
        "修车铺打烊了，门口那台唱机还在转。我推着车，想听完这一面。",
        "赶在邮局关门前，给妈妈寄了一张印着灯塔的明信片。",
        "火车穿过隧道。对面的小男孩忽然站起来，指着我身后的窗。",
        "阿姨把伞塞给我，说等明早再来还。伞柄上用红线缠着一朵花。",
        "薄荷蔫了两天。今天浇水，最底下冒出了一对小叶子。",
        "把钥匙放进空屋的信箱。楼下的橘猫照例跟了一段路。",
        "六点的公交车上，面包房的师傅分了我一只还热着的餐包。",
        "第一次揉的面团没发起来，索性摊成了两张薄饼。",
        "爬到山顶，才看到另一侧的湖里也有一轮月亮。",
        "拆开信封，一枚银杏叶落在膝头。",
        "从车站一直走到桥头。新家的窗里还没有灯。"
    )
    val dates=listOf(
        "2026-06-21",
        "2026-06-12",
        "2026-06-07",
        "2026-05-19",
        "2026-05-06",
        "2026-04",
        "2025-12-20",
        "2025-10-08",
        "2025-05",
        "2024-09",
        "2024",
        ""
    )
    val kinds=listOf(3,0,4,3,0,0,5,1,2,3,4,5)
    for (i in titles.indices) {
        val base=Record("entry",when(i){0->"sail";4->"rain";else->"e$i"},titles[i],stories[i],
            stage=if(i<6)"sea" else "city",date=dates[i],
            precision=when(dates[i].length){10->"DAY";7->"MONTH";4->"YEAR";else->"UNKNOWN"},
            category=genres[kinds[i]],star=i%4==0,photos=if(i%3==2)emptyList() else listOf((i%6).toString()))
        records += if(i!=0) base else base.copy(
            photos=listOf("0","1","2"),place="南岸",mood="平静",tags="夏日，家人",
            feelings="想让这一天再长一些。",
            notes=listOf(Note("记得最清楚的，还是他把望远镜递给我的样子。","2026-08-01"), Note("下次带上那台旧相机。","2026-07-11")))
    }
    return Shelf(records, sessions=listOf(current,LoginSession("other",false,"模拟会话 · 昨天")),
        backup="自动与异地备份未配置，恢复未验证。",latest="sail")
}

fun Shelf.saveLocal(d:Draft,selected:List<String>):Pair<Shelf,String> {
    val r=d.record
    val parent=find(r.id)
    require(r.id.isEmpty() || (parent!=null && !parent.deleted && (r.kind=="note" || parent.version==r.version)))
    val id=r.id.ifEmpty {d.key}
    val result=when(r.kind) {
        "note" -> store(parent!!.copy(notes=listOf(Note(r.body,"本次体验"))+parent.notes)).copy(latest=id)
        "convert" -> {
            require(parent!=null && parent.converted.isEmpty() && parent.kind=="fragment")
            val entry=Record("entry",d.key,r.title,parent.body,r.feelings,r.stage,parent.date,parent.precision,photos=parent.photos)
            store(entry).store(parent.copy(converted=entry.id,version=parent.version+1))
        }
        else -> store(r.copy(id=id,version=if(r.id.isEmpty())0 else r.version+1,
            date=if(r.precision=="UNKNOWN")"" else r.date,end=if(r.ongoing)"" else r.end,
            photos=(r.photos+selected).distinct(),removed=r.removed-selected.toSet()))
    }
    return result.copy(drafts=drafts.filterNot{it.id==d.id}) to id
}
