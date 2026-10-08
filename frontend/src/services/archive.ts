import { parseEntryDate } from '../domain/timeline.ts';
export interface Chapter { id:string; title:string; startYear:number; endYear:number|null; ongoing:boolean; summary:string }
export interface Entry { id:string; chapterId:string; title:string; date:string; category:string; body:string; feelings:string; place:string; mood:string; tags:string; highlight:boolean }
export interface Reflection { id:string; targetType:'chapter'|'entry'; targetId:string; body:string; createdAt:string }
export interface Archive { chapters:Chapter[]; entries:Entry[]; reflections:Reflection[] }
export interface ArchiveService {
 read():Promise<Archive>;
 saveEntry(input:Omit<Entry,'id'> & {id?:string}):Promise<Entry>;
 saveChapter(input:Omit<Chapter,'id'> & {id?:string}):Promise<Chapter>;
 addReflection(type:Reflection['targetType'],id:string,body:string):Promise<Reflection>;
}
const seed:Archive = {
 chapters:[
 {id:'chapter-1',title:'一个新的开始（示例）',startYear:2026,endYear:null,ongoing:true,summary:'这是一段用于界面展示的虚构示例。给平常的日子留一点位置，慢慢记录经历、感受与新的理解。'},
 {id:'chapter-2',title:'慢慢找到自己的节奏（示例）',startYear:2024,endYear:2025,ongoing:false,summary:'一些不赶时间的下午，一些微小却确定的改变。回头看，它们也组成了很重要的一章。'}
 ],
 entries:[
 {id:'entry-1',chapterId:'chapter-1',title:'在海边走了很久（示例）',date:'2026-09-21',category:'旅行',body:'示例记录：沿着海边走了一段没有计划的路。风把云推向很远的地方，浪潮一遍遍漫过岸边。\n\n坐下来时，什么也没急着做，只看了一会儿天空。回去的路上，想把这个平常的下午留下来。',feelings:'示例感受：很轻，也很安静。原来不需要安排得满满当当，一个下午也可以很完整。',place:'海边 · 示例地点',mood:'平静',tags:'散步，慢下来',highlight:true},
 {id:'entry-2',chapterId:'chapter-1',title:'为日常留下一小页（示例）',date:'2026-08-16',category:'日常',body:'示例记录：整理桌面时，发现几张夹在书里的便签。上面记着很小的事情：一顿好吃的饭，一次散步，读完的一本书。\n\n决定从今天开始，把这些片段慢慢写下来。',feelings:'示例感受：不是每件事都要很特别，值得记住就很好。',place:'',mood:'愉快',tags:'日常，记录',highlight:false},
 {id:'entry-3',chapterId:'chapter-2',title:'把周末还给自己（示例）',date:'2025-11-08',category:'成长',body:'示例记录：这个周末没有排满日程。午后读了一会儿书，傍晚出门买菜，走了平时很少经过的小路。\n\n慢一点之后，反而留意到了更多。',feelings:'示例感受：松弛，也有一点新鲜。',place:'',mood:'轻松',tags:'周末，自我',highlight:true},
 {id:'entry-4',chapterId:'chapter-2',title:'第一次慢下来（示例）',date:'2024',category:'成长',body:'示例记录：只记得那是这一年里的某一天。决定给自己的日程留一点空白，先做一件真正想做的小事。',feelings:'示例感受：不必急着找到答案。',place:'',mood:'释然',tags:'慢下来',highlight:false},
 {id:'entry-5',chapterId:'chapter-2',title:'春天的一次散步（示例）',date:'2025-04',category:'日常',body:'示例记录：记得是在四月，路边的树刚长出新叶。具体是哪一天，已经不太确定，但当时的轻松还记得。',feelings:'示例感受：平常的日子也有让人停下来的片刻。',place:'',mood:'轻松',tags:'春天，散步',highlight:false},
 {id:'entry-6',chapterId:'chapter-1',title:'想起一段没有日期的对话（示例）',date:'',category:'关系',body:'示例记录：想起一句曾让人宽心的话，暂时记不起它发生在哪一年。先把这段记忆留下，等以后再慢慢补充。',feelings:'示例感受：被理解的温暖。',place:'',mood:'温暖',tags:'记忆',highlight:false}
 ],
 reflections:[
 {id:'reflection-1',targetType:'chapter',targetId:'chapter-1',body:'示例感悟：回头看，新的开始也可以很平常。不必等到想清楚所有事情，先留下一个小小的记录就好。',createdAt:'2026-10-01'},
 {id:'reflection-2',targetType:'entry',targetId:'entry-1',body:'示例感悟：那天记住的并不是去了多远，而是终于允许自己慢下来。',createdAt:'2026-09-28'}
 ]
};
const clone = <T>(value:T):T => structuredClone(value);
export class DemoArchiveService implements ArchiveService {
 private state = clone(seed);
 async read():Promise<Archive> { return clone(this.state); }
 async saveEntry(input:Omit<Entry,'id'> & {id?:string}):Promise<Entry> {
  if(!input.title.trim()) throw new Error('请写下标题。');
  if(!input.body.trim()) throw new Error('请写下一段经历。');
  if(parseEntryDate(input.date).precision==='invalid')throw new Error('请填写有效的日期、年月或年份。');
  if(input.chapterId && !this.state.chapters.some(c=>c.id===input.chapterId)) throw new Error('章节不存在。');
  if(input.id && !this.state.entries.some(e=>e.id===input.id)) throw new Error('经历不存在。');
  const item = {...input,title:input.title.trim(),body:input.body.trim(),id:input.id || 'demo-entry-'+crypto.randomUUID()};
  const index=this.state.entries.findIndex(e=>e.id===item.id);
  if(index<0) this.state.entries.unshift(item); else this.state.entries[index]=item;
  return clone(item);
 }
 async saveChapter(input:Omit<Chapter,'id'> & {id?:string}):Promise<Chapter> {
  if(!input.title.trim()) throw new Error('请为这一章起个名字。');
  if(!Number.isInteger(input.startYear)||input.startYear<1||input.startYear>9999) throw new Error('请填写有效的开始年份。');
  if(!input.ongoing && input.endYear!==null && input.endYear<input.startYear) throw new Error('结束年份不能早于开始年份。');
  if(input.id && !this.state.chapters.some(c=>c.id===input.id)) throw new Error('章节不存在。');
  const item={...input,title:input.title.trim(),endYear:input.ongoing?null:input.endYear,id:input.id||'demo-chapter-'+crypto.randomUUID()};
  const index=this.state.chapters.findIndex(c=>c.id===item.id);
  if(index<0)this.state.chapters.unshift(item);else this.state.chapters[index]=item;
  return clone(item);
 }
 async addReflection(type:Reflection['targetType'],id:string,body:string):Promise<Reflection> {
  if(!body.trim())throw new Error('请写下这一刻的感悟。');
  if(!(type==='chapter'?this.state.chapters:this.state.entries).some(i=>i.id===id))throw new Error('记录不存在。');
  const item:Reflection={id:'demo-reflection-'+crypto.randomUUID(),targetType:type,targetId:id,body:body.trim(),createdAt:new Date().toISOString().slice(0,10)};
  this.state.reflections.unshift(item);return clone(item);
 }
 async resetDemo():Promise<void> { this.state=clone(seed); }
}
export const archiveService = new DemoArchiveService();
