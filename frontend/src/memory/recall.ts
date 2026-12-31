import {canonicalDate} from '../production/state.ts';
import type {DatePrecision, FragmentDetail, ApiClient,Stage} from '../services/api.ts';

export function dateFields(date:string) {
 const precision:DatePrecision=!date?'UNKNOWN':date.length===4?'YEAR':date.length===7?'MONTH':'DAY';
 return {precision,occurredOn:canonicalDate(date,precision)};
}
const pad=(s:string)=>s.padStart(2,'0');
export function suggestDate(body:string) {
 const dates=new Set<string>();
 // Do not infer dates from transcript metadata, relative times or partial ranges.
 const text=body.replace(/^\s*(?:通话(?:日期|时间)|录音时间|会议时间|导出时间|Call date|Recorded on|Date)\s*[:：].*$/gim,'')
  .replace(/^\s*\[\d{4}[-/]\d{1,2}[-/]\d{1,2}[^\]]*\]/gm,'');
 // A missing right-hand year or month must not turn a span into a single date.
 if(/\d\s*(?:年|月|日|号)\s*(?:到|至|[-~～—–])\s*(?:\d|今|现在)|(?:年|月|日|号)\s*[，,和或、]\s*\d{1,4}\s*[年月日号]|\d{4}\s*(?:到|至|~|～|—|–|-)\s*\d{4}|\d{4}[-/.]\d{1,2}(?:[-/.]\d{1,2})?\s*(?:到|至|~|～|—|–)\s*\d/.test(text))return '';
 for(const match of text.matchAll(/(?:^|[^\d])(\d{4})(?:\s*年(?:\s*(\d{1,2})\s*月(?:\s*(\d{1,2})\s*[日号])?)?|[-/.](\d{1,2})(?:[-/.](\d{1,2}))?)(?!\d)/g)){
  const [,year,cm,cd,m=cm,d=cd]=match;
  const date=year+(m?'-'+pad(m):'')+(d?'-'+pad(d):'');
  try{dateFields(date);}catch{return '';}
  dates.add(date);
 }
 return dates.size===1?[...dates][0]:'';
}
export interface Passage {body:string;speaker:string}
export function passages(input:string,max=2000):Passage[]{
 const out:Passage[]=[];
 let lines:string[]=[],speaker='';
 function flush(){
  let body=lines.join('\n').trim();lines=[];
  if(!body)return;
  if(out.length>=max)throw new Error('每批最多 2000 段，请将原文分批整理。');
  while(body.length>10000){
   let end=Math.max(...['\n','。','！','？','. '].map(p=>body.lastIndexOf(p,9999)))+1;
   if(end<5000)end=/[\uD800-\uDBFF]/.test(body[9999])?9999:10000;
   out.push({body:body.slice(0,end),speaker});body=body.slice(end);
  }
  if(body.trim())out.push({body,speaker});
  if(out.length>max)throw new Error('每批最多 2000 段，请将原文分批整理。');
 }
 const text=input.replace(/\r\n?/g,'\n');
 const captions=/^\s*WEBVTT|^\s*[\d:.,]+\s*-->\s*[\d:.,]+/m.test(text);
 const clean=captions?text.replace(/^WEBVTT.*$/gm,'').replace(/^(?:\d+[ \t]*\n)?[\d:.,]+[ \t]*-->.*$/gm,''):text;
 for(const line of clean.split('\n')){
  if(!line.trim()||/^\s*(?:-{3,}|\*{3,})\s*$/.test(line)){flush();speaker='';continue;}
  if(/^\s*(?:通话日期|通话时间|录音时间|导出时间|会议时间|call date|recorded on|date)\s*[:：]/i.test(line)){
   flush();speaker='通话时间';lines.push(line);flush();speaker='';continue;
  }
  const match=line.match(/^\s*(?:\[[^\]]{1,35}\]\s*|\d{1,2}:\d{2}(?::\d{2})?(?:[.,]\d+)?\s*)?(?:\*\*)?([\p{L}][\p{L}\d_· -]{0,23}?)(?:\*\*)?\s*[:：](?!\/\/)/u);
  const name=match?.[1].trim();
  if(name&&!/^(?:日期|时间|地点|人物|同行人|和谁|地址|拍摄地|标题|备注|感受|经历|正文|http|https)$/i.test(name)){
   flush();speaker=name;
  }else if(/^#{1,6}\s/.test(line)){flush();speaker='';}
  else if(!speaker&&/^\s*\d{4}(?:年|[-/.]\d)/.test(line)&&lines.some(l=>/^\s*\d{4}(?:年|[-/.]\d)/.test(l)))flush();
  lines.push(line);
 }
 flush();return out;
}

export interface Candidate extends Passage {
 key:string; convertKey:string; source:string; files:File[]; original:string;
 date:string; stage:string; title:string; selected:boolean; duplicate:boolean;
 manualTitle?:boolean;manualDate?:boolean;attachVersion?:number;batched?:boolean; attached?:string; saved?:FragmentDetail; frozen:boolean; done:boolean; error:string;
}
export function suggested(speaker:string){
 return !/^(?:dot|助手|assistant|通话时间)$/i.test(speaker);
}
export function normalText(body:string){
 return body.normalize('NFC').replace(/\p{White_Space}+/gu,' ').replace(/^ | $/g,'')
  .replace(/^(?:\[\d{1,2}:\d{2}(?::\d{2})?(?:[.,]\d+)?\]|\d{1,2}:\d{2}(?::\d{2})?(?:[.,]\d+)?(?= |$)) */,'');
}
export async function digest(text:string){
 const hash=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(text));
 return Array.from(new Uint8Array(hash),n=>n.toString(16).padStart(2,'0')).join('');
}
export function hints(body:string,date:string,stages:Stage[]){
 const year=Number(date.slice(0,4));
 const matches=year?stages.filter(s=>s.startYear!=null&&s.startYear<=year&&
   (s.ongoing?year<=new Date().getFullYear():s.endYear!=null&&s.endYear>=year)):[];
 const people=body.match(/(?:人物|同行人|和谁|朋友)[：:]\s*([^，。；、\n]{1,20})/u)?.[1]
  ||body.match(/(?:我和|我跟|我与)([\p{Script=Han}]{1,5}?)(?=一起|去了|来到|在|去)/u)?.[1];
 const place=body.match(/(?:地点|地址|拍摄地)[：:]\s*([^，。；\n]{1,30})/u)?.[1]
  ||body.match(/(?:去了|来到|抵达)([\p{Script=Han}]{2,10}?)(?=[，。、！\s]|旅行|旅游|看海|上学|$)/u)?.[1];
 return {people,place,stage:matches.length===1?matches[0]:undefined};
}
function firstLine(body:string,speaker:string){
 const line=normalText(body.split('\n')[0]);
 const narrative=speaker?line.replace(/^(?:\*\*)?[^：:]{1,28}[：:](?:\*\*)?\s*/,''):line;
 return Array.from(narrative||line).slice(0,30).join('');
}
export function parseNotes(text:string,source:string,limit:number){
 return passages(text,limit).map(part=>candidate(part,source));
}
export function editBody(row:Candidate,body:string){
 if(!row.manualDate&&row.date===suggestDate(row.body))row.date=suggestDate(body);
 if(!row.manualTitle&&row.title===firstLine(row.body,row.speaker))row.title=firstLine(body,row.speaker);
 row.body=body;
}
export function ageHint(date:string,birth:string){
 if(!/^\d{4}$/.test(birth)||!date)return '';
 const age=Number(date.slice(0,4))-Number(birth);
 return age>=0&&age<=130&&Number(date.slice(0,4))<=new Date().getFullYear()?'约 '+age+' 岁':'';
}
export function splitCandidate(row:Candidate,at:number){
 const parts=[row.body.slice(0,at),row.body.slice(at)];
 if(row.files.length||row.frozen||row.done||parts.some(p=>!p.trim()))return [];
 const manual=row.manualDate||row.date!==suggestDate(row.body);
 return parts.map((body,i)=>{
  const part=candidate({body,speaker:row.speaker},row.source);
  part.selected=row.selected;part.stage=row.stage;
  if(manual){part.date=row.date;part.manualDate=true;}
  if(!i){
   if(row.body!==row.original)part.original=row.original;
   if(row.manualTitle||row.title!==firstLine(row.body,row.speaker)){part.title=row.title;part.manualTitle=true;}
  }
  return part;
 });
}
export function candidate(part:Passage,source:string,files:File[]=[],date=suggestDate(part.body)):Candidate {
 return {...part,key:crypto.randomUUID(),convertKey:crypto.randomUUID(),source,files,
  original:part.body,date,stage:'',title:firstLine(part.body,part.speaker),
  selected:suggested(part.speaker),
  duplicate:false,frozen:false,done:false,error:''};
}
export function combine(parts:Candidate[]){
 if(parts.length<2||parts.some(p=>p.frozen||p.done))return;
 const files=parts.flatMap(p=>p.files);
 if(files.length>6)return;
 const body=parts.map(p=>p.body).join('\n\n');
 if(body.length>10000)return;
 const dates=new Set(parts.map(p=>p.date).filter(Boolean));
 const merged=candidate({body,speaker:''},'合并的片段',files,dates.size===1?[...dates][0]:'');
 merged.original=parts.map(p=>p.original).join('\n\n');
 if(parts.every(p=>p.stage===parts[0].stage))merged.stage=parts[0].stage;
 return merged;
}
export function duplicates(rows:Candidate[],existing:FragmentDetail[],matched:ReadonlySet<string>=new Set()){
 const known=new Set(existing.map(item=>normalText(item.fragment.body)));
 for(const row of rows){
  if(row.files.length)continue;
  const text=normalText(row.body);
  const duplicate=known.has(text)||matched.has(text);
  if(duplicate&&!row.duplicate&&!row.frozen)row.selected=false;
  row.duplicate=duplicate;
  known.add(text);
 }
}
export async function collectBatch(rows:Candidate[],client:Pick<ApiClient,'collectFragments'>){
 const items=rows.map(row=>({
  submissionKey:row.key,body:row.body,...dateFields(row.date),
  conversion:row.stage?{version:0,submissionKey:row.convertKey,stageId:row.stage,title:row.title,feelings:''}:undefined
 }));
 for(const row of rows){row.frozen=true;row.batched=true;row.error='';}
 const saved=await client.collectFragments(items);
 if(!Array.isArray(saved)||saved.length!==items.length||items.some(({body,conversion},i)=>{
  const f=saved[i]?.fragment;
  return !f?.id||f.deleted||f.body!==body||!!f.convertedEntryId!==!!conversion;
 }))throw new Error('无法核对整批结果，请用原内容重试。');
 rows.forEach((row,i)=>{row.saved=saved[i];row.done=true;});
}
export function nextBatch(rows:Candidate[],offset:number){
 const group:Candidate[]=[];
 for(const row of rows.slice(offset,offset+20)){
  if(row.files.length||row.saved||(row.frozen&&!row.batched))break;
  group.push(row);
 }
 return group;
}
export function summarize(rows:Candidate[]){
 const years=new Map<string,number>();
 const savedYears=new Map<string,number>();
 let count=0,photos=0,done=0,repeated=0,unknown=0,chapters=0,savedPhotos=0,savedEntries=0,attached=0;
 for(const row of rows){
  if(row.done){
   if(row.attached){attached+=row.files.length;continue;}
   done++;savedPhotos+=row.files.length;
   if(row.saved?.fragment.convertedEntryId)savedEntries++;
   const year=row.date?row.date.slice(0,4)+' 年':'时间待补';
   savedYears.set(year,(savedYears.get(year)||0)+1);
   continue;
  }
  if(row.duplicate)repeated++;
  if(!row.selected)continue;
  count++;photos+=row.files.length;
  if(row.stage)chapters++;
  if(!row.date){unknown++;continue;}
  const year=row.date.slice(0,4);
  years.set(year,(years.get(year)||0)+1);
 }
 return {count,photos,done,attached,repeated,unknown,chapters,years:[...years].sort(),savedYears:[...savedYears].sort(),savedPhotos,savedEntries};
}
export function problem(row:Candidate){
 if(!row.body.trim()||row.body.length>10000)return '请填写 1 到 10000 字的正文。';
 if(row.stage&&row.title.length>120)return '标题最多 120 字。';
 try{dateFields(row.date);}catch{return '日期请填 YYYY、YYYY-MM 或 YYYY-MM-DD，也可以留空。';}
 return '';
}

// Persist the two steps independently. Never replace a request after an ambiguous response.
export async function collect(row:Candidate,client:Pick<ApiClient,'saveFragment'|'convertFragment'>,active:()=>boolean){
 if(row.done||!active())return;
 const issue=problem(row);
 if(issue)throw new Error(issue);
 row.frozen=true;
 if(!row.saved){
  const saved=await client.saveFragment({body:row.body,...dateFields(row.date),version:0,submissionKey:row.key},undefined,row.files);
  if(!saved?.fragment?.id||!Number.isInteger(saved.fragment.version))throw new Error('暂时无法确认收录结果，请重试。');
  row.saved=saved;
 }
 const f=row.saved.fragment;
 if(f.deleted)throw new Error('片段已在回收站，请到片段箱核对。');
 if(row.stage&&!f.convertedEntryId){
  if(!active())return;
  const result=await client.convertFragment(f.id,{version:f.version,submissionKey:row.convertKey,stageId:row.stage,title:row.title,feelings:''});
  if(!result.fragment.convertedEntryId)throw new Error('请在片段箱核对转换结果。');
  row.saved=result;
 }
 row.done=true;
}

export interface RecallWork {
 snapshot?:{cursor:string;hashes:Set<string>};
 checkpoint?:{id:string;revision:number;submissionKey:string};
 owner:string; text:string; answer:string; question:number; rows:Candidate[]; hashes:Set<string>; page:number; tab:number;
}
