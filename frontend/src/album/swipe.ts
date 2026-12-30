// Leave screen edges to Safari history gestures and multi-touch to native zoom.
export function horizontalSwipe(step:(delta:1|-1)=>void,drag?:(distance:number)=>void){
 let origin:Touch|undefined;
 let started=0;
 function cancel(){if(origin)drag?.(0);origin=undefined;}
 return {
  touchstart(event:TouchEvent){
   cancel();started=event.timeStamp;
   const first=event.touches[0];
   origin=event.touches.length===1&&first.clientX>28&&first.clientX<window.innerWidth-28&&
    !window.getSelection()?.toString()&&!((event.target as Element).closest('a,button,input,textarea,select'))?first:undefined;
  },
  touchmove(event:TouchEvent){
   if(!origin)return;
   const point=event.touches[0];
   if(event.touches.length!==1)return cancel();
   const x=point.clientX-origin.clientX,y=point.clientY-origin.clientY;
   if(Math.abs(y)>12&&Math.abs(y)*1.5>Math.abs(x))return cancel();
   drag?.(Math.abs(x)>8?x:0);
  },
  touchcancel:cancel,
  touchend(event:TouchEvent){
   const start=origin;
   const end=event.changedTouches[0];
   if(!start||event.touches.length||start.identifier!==end.identifier)return cancel();
   origin=undefined;
   const x=end.clientX-start.clientX,y=end.clientY-start.clientY;
   const elapsed=event.timeStamp-started;
   const flick=elapsed>0&&Math.abs(x)/elapsed>.6;
   if(Math.abs(x)>Math.max(flick?28:52,Math.abs(y)*2))step(x<0?1:-1);
   else drag?.(0);
  }
 };
}
