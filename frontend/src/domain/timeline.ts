import type { Archive, Chapter, Entry, Reflection } from '../services/archive.ts';
export type DatePrecision='day'|'month'|'year'|'unknown'|'invalid';
export interface EntryDate { precision:DatePrecision;year:number|null;month:number|null;day:number|null }
export interface TimelineItem {entry:Entry;date:EntryDate;chapter:Chapter|undefined;chapterIndex:number;reflections:Reflection[]}
export interface TimelineYear {year:number|null;items:TimelineItem[]}
export function parseEntryDate(value:string):EntryDate {
 const empty={year:null,month:null,day:null};if(!value)return {precision:'unknown',...empty};
 const match=/^(\d{4})(?:-(\d{2})(?:-(\d{2}))?)?$/.exec(value);
 if(!match)return {precision:'invalid',...empty};
 const year=Number(match[1]);const month=match[2]?Number(match[2]):null;const day=match[3]?Number(match[3]):null;
 const leap=year%4===0&&(year%100!==0||year%400===0);const days=[31,leap?29:28,31,30,31,30,31,31,30,31,30,31];
 if(year<1||year>9999||(month!==null&&(month<1||month>12))||(day!==null&&(month===null||day<1||day>days[month-1])))return {precision:'invalid',...empty};
 return {precision:day!==null?'day':month!==null?'month':'year',year,month,day};
}
export function formatEntryDate(value:string):string {
 const d=parseEntryDate(value);if(d.precision==='unknown')return '时间待补充';if(d.precision==='invalid')return '日期待核对';
 if(d.precision==='year')return `${d.year} 年 · 月份未详`;
 if(d.precision==='month')return `${d.year} 年 ${d.month} 月 · 日期未详`;
 return `${d.year} 年 ${d.month} 月 ${d.day} 日`;
}
export function buildTimeline(data:Archive):TimelineYear[] {
 const items=data.entries.map((entry,index)=>({entry,date:parseEntryDate(entry.date),chapter:data.chapters.find(c=>c.id===entry.chapterId),chapterIndex:data.chapters.findIndex(c=>c.id===entry.chapterId),reflections:data.reflections.filter(r=>r.targetType==='entry'&&r.targetId===entry.id).slice().sort((a,b)=>a.createdAt.localeCompare(b.createdAt)),index}));
 // Incomplete dates are placed in explicitly labelled buckets after known days/months.
 // Never invent January 1, a day of the month, or order events by reflection time.
 items.sort((a,b)=>(a.date.year??Infinity)-(b.date.year??Infinity)||(a.date.month??13)-(b.date.month??13)||(a.date.day??32)-(b.date.day??32)||a.index-b.index);
 const groups:TimelineYear[]=[];for(const {index,...item} of items){let group=groups[groups.length-1];if(!group||group.year!==item.date.year){group={year:item.date.year,items:[]};groups.push(group);}group.items.push(item);}return groups;
}
