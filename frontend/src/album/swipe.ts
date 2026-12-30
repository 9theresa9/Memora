// Leave screen edges to Safari history gestures and multi-touch to native zoom.
export function horizontalSwipe(step:(delta:1|-1)=>void){
 let origin:Touch|undefined;
 function cancel(){origin=undefined;}
 return {
  touchstart(event:TouchEvent){
   const first=event.touches[0];
   origin=event.touches.length===1&&first.clientX>28&&first.clientX<window.innerWidth-28&&
    !window.getSelection()?.toString()&&!((event.target as Element).closest('a,button,input,textarea,select'))?first:undefined;
  },
  touchmove(event:TouchEvent){
   if(!origin)return;
   const point=event.touches[0];
   if(event.touches.length!==1||Math.abs(point.clientY-origin.clientY)>40)cancel();
  },
  touchcancel:cancel,
  touchend(event:TouchEvent){
   const start=origin;
   cancel();
   const end=event.changedTouches[0];
   if(!start||event.touches.length||start.identifier!==end.identifier)return;
   const x=end.clientX-start.clientX,y=end.clientY-start.clientY;
   if(Math.abs(x)>Math.max(52,Math.abs(y)*2))step(x<0?1:-1);
  }
 };
}
