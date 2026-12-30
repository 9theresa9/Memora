// Leave screen edges to Safari history gestures and multi-touch to native zoom.
export function horizontalSwipe(step:(delta:1|-1,speed:number)=>void,drag?:(distance:number)=>void){
 let origin:Touch|undefined;
 let started=0,lastX=0,lastTime=0,velocity=0;
 function cancel(){if(origin)drag?.(0);origin=undefined;}
 return {
  touchstart(event:TouchEvent){
   cancel();started=event.timeStamp;
   const first=event.touches[0];
   if(!first)return;
   lastX=first.clientX;lastTime=started;velocity=0;
   origin=event.touches.length===1&&first.clientX>28&&first.clientX<window.innerWidth-28&&
    !window.getSelection()?.toString()&&!((event.target as Element).closest('a,button,input,textarea,select'))?first:undefined;
  },
  touchmove(event:TouchEvent){
   if(!origin)return;
   const point=event.touches[0];
   if(event.touches.length!==1||point.identifier!==origin.identifier)return cancel();
   const x=point.clientX-origin.clientX,y=point.clientY-origin.clientY;
   if(Math.abs(y)>12&&Math.abs(y)*1.5>Math.abs(x))return cancel();
   const elapsed=event.timeStamp-lastTime;
   if(elapsed>=8){
    velocity=(point.clientX-lastX)/elapsed;
    lastTime=event.timeStamp;lastX=point.clientX;
   }
   drag?.(Math.abs(x)>8?x:0);
  },
  touchcancel:cancel,
  touchend(event:TouchEvent){
   const start=origin;
   const end=event.changedTouches[0];
   if(!start||!end||event.touches.length||start.identifier!==end.identifier)return cancel();
   origin=undefined;
   const x=end.clientX-start.clientX,y=end.clientY-start.clientY;
   const elapsed=event.timeStamp-started;
   const recent=event.timeStamp-lastTime;
   const release=lastTime===started?(elapsed>0?x/elapsed:0):
    recent>100?0:recent>=8&&end.clientX!==lastX?(end.clientX-lastX)/recent:velocity;
   const speed=Math.sign(x)*release;
   // A fast reversal should close a partly lifted page, even after a long drag.
   const threshold=drag?Math.min(120,Math.max(52,window.innerWidth*.18)):52;
   if(speed>-.5&&Math.abs(x)>Math.max(speed>.6?28:threshold,Math.abs(y)*2))step(x<0?1:-1,Math.max(0,speed));
   else drag?.(0);
  }
 };
}
