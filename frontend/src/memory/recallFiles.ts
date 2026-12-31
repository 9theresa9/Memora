import {choosePhotoFiles} from '../production/state.ts';
import {dateFields} from './recall.ts';

export async function readNotes(file:File){
 if(file.size>8*1024*1024)throw new Error('文件超过 8 MiB，请分开导入。');
 const decode=(input:Uint8Array)=>new TextDecoder('utf-8',{fatal:true}).decode(input);
 const bytes=new Uint8Array(await file.arrayBuffer());
 if(/\.(txt|md|markdown|srt|vtt)$/i.test(file.name))return decode(bytes);
 if(!/\.docx$/i.test(file.name))throw new Error('请另存为 DOCX 或 UTF-8 文本。');
 const {Unzip,UnzipInflate}=await import('fflate');
 // Stream only the main document. Do not resolve links or render supplied markup.
 let size=0,complete=false;
 const chunks:Uint8Array[]=[];
 const zip=new Unzip(entry=>{
  if(entry.name!=='word/document.xml')return;
  entry.ondata=(error,data,final)=>{
   if(error)throw error;
   size+=data.length;
   if(size>8*1024*1024)throw new Error('Word 正文过长，请分开导入。');
   chunks.push(data);complete=final;
  };
  entry.start();
 });
 zip.register(UnzipInflate);
 for(let i=0;i<bytes.length;i+=4096)zip.push(bytes.subarray(i,i+4096),i+4096>=bytes.length);
 if(!complete)throw new Error('未找到 Word 正文。');
 const xml=decode(new Uint8Array(await new Blob(chunks as BlobPart[]).arrayBuffer()));
 if(/<!DOCTYPE|<!ENTITY/i.test(xml))throw new Error('请另存为纯文本。');
 const doc=new DOMParser().parseFromString(xml,'application/xml');
 if(doc.querySelector('parsererror'))throw new Error('无法读取 Word 正文。');
 return Array.from(doc.getElementsByTagNameNS('*','p'),p=>
  Array.from(p.getElementsByTagNameNS('*','t'),t=>t.textContent).join('')).join('\n\n');
}

interface Shot {file:File;date:string;area:string;hash:string}
export function photoInfo(tags?:Record<string,unknown>){
 const match=String(tags?.DateTimeOriginal||'').match(/^(\d{4}):(\d\d):(\d\d)\b/);
 let date=match?match.slice(1).join('-'):'';
 try{dateFields(date);}catch{date='';}
 const lat=tags?.latitude,lon=tags?.longitude;
 const area=typeof lat==='number'&&Math.abs(lat)<=90&&typeof lon==='number'&&Math.abs(lon)<=180?
  lat.toFixed(2)+', '+lon.toFixed(2):'';
 return {date,area};
}
export async function inspectShot(file:File):Promise<Shot>{
 const {error}=choosePhotoFiles([],[file],0);
 if(error||!file.size)throw new Error(error.split('。')[0]||'照片为空');
 const bytes=await file.arrayBuffer();
 const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),n=>n.toString(16).padStart(2,'0')).join('');
 const {default:exifr}=await import('exifr');
 let tags;
 try{tags=await exifr.parse(bytes,{reviveValues:false,gps:true});}catch{/* Some originals have no readable EXIF. */}
 return {file,hash,...photoInfo(tags)};
}
export function photoGroups(shots:Shot[]){
 const groups=new Map<string,Shot[][]>();
 for(const shot of shots){
  const key=shot.date?shot.date+'|'+shot.area:'unknown|'+groups.size;
  const list=groups.get(key)||[];
  if(!list.length||list[list.length-1].length===6)list.push([]);
  list[list.length-1].push(shot);
  groups.set(key,list);
 }
 return [...groups.values()].flat().sort((a,b)=>(a[0].date||'z').localeCompare(b[0].date||'z'));
}
