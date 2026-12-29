import Foundation

extension Value {
    func record(_ kind:String) -> Record {
        let base=self[kind] == .null ? self:self[kind]
        var r=Record(kind:kind,id:base["id"].string,title:base["title"].string)
        r.body=base[kind=="stage" ? "summary" : (kind=="topic" ? "description":"body")].string
        r.feelings=base["feelings"].string;r.stage=base["stageId"].string
        r.precision=base["precision"].string
        let date=base["occurredOn"].string
        let length=["YEAR":4,"MONTH":7,"DAY":10][r.precision] ?? 0
        r.date=base["date"].string.isEmpty ? String(date.prefix(length)):base["date"].string
        r.category=base["category"].string.isEmpty ? "DAILY":base["category"].string
        r.mood=base["mood"].string;r.place=base["place"].string;r.tags=base["tags"].string
        r.star=base["highlight"].bool;r.start=base["startYear"].string;r.end=base["endYear"].string
        r.ongoing=base["ongoing"].bool;r.version=base["version"].int;r.deleted=base["deleted"].bool
        r.converted=base["convertedEntryId"].string
        r.photos=self["photos"].array.map{$0["id"].string}
        r.removed=self["removedPhotos"].array.map{$0["id"].string}
        r.links=self["entries"].array.map{$0["entryId"].string}
        if kind=="topic" && !base["entryIds"].array.isEmpty {r.links=base["entryIds"].array.map{$0.string}}
        r.notes=self["reflections"].array.map{Note(text:$0["body"].string,date:$0["createdAt"].string,id:$0["id"].string)}
        return r
    }
    func draftModel() -> Draft {
        let value=self["form"]
        var r=value.record(self["kind"].string)
        r.id=self["targetId"].string;r.version=self["targetVersion"].int
        return Draft(record:r,id:self["id"].string,key:self["submissionKey"].string,
                     revision:self["revision"].int,status:self["target"]["status"].string,
                     expires:String(self["expiresAt"].string.prefix(10)),
                     hadFiles:self["attempt"]["hadFiles"].bool,uncertain:self["attempt"]["uncertain"].bool)
    }
}
