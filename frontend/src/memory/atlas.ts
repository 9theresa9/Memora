import type {EntryDetail} from '../services/api.ts';
import {hints} from './recall.ts';

export type Point=[number,number];
export function memoryCard({entry,photos,reflections}:EntryDetail){
 const text=entry.body||'';
 const guess=hints(text,'',[]);
 const people=new Set<string>();
 for(const match of text.matchAll(/(?:人物|同行人|和谁|朋友)[：:]\s*([^。；\n]{1,100})/gu)){
  for(const name of match[1].split(/[，,、]/)){
   if(name.trim()&&name.trim().length<=20)people.add(name.trim());
  }
 }
 if(!people.size&&guess.people)people.add(guess.people);
 const pair=text.match(/^坐标[：:]\s*(-?\d{1,2}(?:\.\d+)?)[,，]\s*(-?\d{1,3}(?:\.\d+)?)\s*$/m);
 const point:Point|undefined=pair&&Math.abs(+pair[1])<=90&&Math.abs(+pair[2])<=180?[+pair[2],+pair[1]]:undefined;
 const place=entry.place?.trim()||guess.place||(point?point[1]+', '+point[0]:'');
 return {id:entry.id,people:[...people],place,point,title:entry.title||'无标题经历',date:entry.dateLabel,
  photo:photos?.[0]?.id,photoCount:photos?.length||0,notes:reflections?.length||0};
}
export type MemoryCard=ReturnType<typeof memoryCard>;
export interface AtlasState {
 mode:'people'|'places'|'';selected:string;cards:MemoryCard[];page:number;more:boolean;limit:number;filter:string;
}
export function groupCards(cards:MemoryCard[],mode:AtlasState['mode']){
 const groups=new Map<string,MemoryCard[]>();
 for(const card of cards){
  for(const name of mode==='people'?card.people:[card.place]){
   if(!name)continue;
   if(!groups.has(name))groups.set(name,[]);
   groups.get(name)!.push(card);
  }
 }
 return groups;
}
