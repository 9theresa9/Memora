/** One ordered primary navigation model for both form factors and page motion. */
export const primaryTabs=[
 {label:'书册',href:'#/',icon:'book'},
 {label:'时间轴',href:'#/timeline',icon:'time'},
 {label:'经历与相册',href:'#/entries',icon:'photo'},
 {label:'年度回望',href:'#/review',icon:'calendar'}
] as const;
export function primarySectionIndex(kind:string):number{
 if(kind==='home'||kind==='chapter'||kind==='chapterEditor')return 0;
 if(kind==='timeline')return 1;
 if(kind==='entries'||kind==='entry'||kind==='entryEditor')return 2;
 if(kind==='review')return 3;
 return -1;
}
export function primarySectionMotion(from:string,to:string):''|'forward'|'backward'{
 const previous=primarySectionIndex(from),next=primarySectionIndex(to);
 return previous<0||next<0||next===previous?'':next>previous?'forward':'backward';
}

/** Each main destination has its own visual vocabulary, not a generic fade. */
export function primaryRouteTheme(kind:string):'book'|'time'|'gallery'|'review'|'none'{
 return kind==='home'?'book':kind==='timeline'?'time':kind==='entries'?'gallery':kind==='review'?'review':'none';
}
