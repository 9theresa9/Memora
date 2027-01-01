package cn.jianzhang

import org.junit.Assert.*
import org.junit.Test

class ShelfTest {
    @Test fun validateDatesAndFilters(){
        val r=Record("entry",body="归程",date="2026-02-29",precision="DAY")
        assertFalse(r.validDate)
        assertTrue(r.copy(date="2024-02-29").validDate)
        assertFalse(r.copy(date="2026-13",precision="MONTH").validDate)
        val db=sampleShelf("海风")
        assertEquals("sail",db.entries.filter(Filters("白帆","2026","TRAVEL","sea",true)::accepts).single().id)
        assertEquals(listOf("2026","2025","2024"),db.years)
        assertTrue(sampleShelf("山岚").entries.isEmpty())
    }
    @Test fun exactDayRequiresPrecisionAndKeyword() {
        val db=sampleShelf("海风")
        val f=Filters(q="白帆",day="2026-06-21")
        assertEquals("sail",db.entries.single(f::accepts).id)
        assertFalse(f.copy(day="2026-06-12").accepts(db.find("sail")!!))
        assertFalse(Filters(day="2026-04-01").accepts(db.find("e5")!!))
        assertFalse(Filters(day="2025-02-29").validDay)
        assertEquals(null,db.photoBytes)
        assertTrue(db.anniversaries.isEmpty())
    }
    @Test fun independentFragmentAndEntry(){
        val db=sampleShelf("海风")
        val draft=Draft(Record("convert",id="seed",stage="sea",title="车票"))
        val (converted,_)=db.saveLocal(draft,emptyList())
        val fragment=converted.find("seed")!!
        assertEquals(draft.key,fragment.converted)
        val trashed=converted.store(fragment.copy(deleted=true))
        assertEquals(fragment.photos,trashed.find(draft.key)!!.photos)
        assertEquals(fragment.body,trashed.find(draft.key)!!.body)
        assertFalse(trashed.find(draft.key)!!.deleted)
        assertTrue(runCatching{trashed.saveLocal(draft,emptyList())}.isFailure)
    }
    @Test fun referencesAndReflections(){
        val db=sampleShelf("海风")
        val source=db.find("sail")!!
        val edited=db.saveLocal(Draft(source.copy(title="新标题")),emptyList()).first
        val current=edited.saveLocal(Draft(Record("note","sail",body="长大后")),emptyList()).first
        val linked=current.find(current.find("book")!!.links.first())!!
        assertEquals("新标题",linked.title)
        assertEquals(source.body,linked.body)
        assertEquals("长大后",linked.notes.first().text)
        assertEquals(source.notes,linked.notes.drop(1))
        assertTrue(runCatching{current.saveLocal(Draft(source),emptyList())}.isFailure)
    }
}
