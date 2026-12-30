/** CSS pixels relative to the centre of an object-fit:contain stage. */
export type Frame={width:number;height:number;imageRatio:number};
export type Pose={scale:number;x:number;y:number};
type Point={x:number;y:number};
export function movePhoto(frame:Frame,base:Pose,from:Point,to:Point,scale:number):Pose {
 const {width,height,imageRatio}=frame;
 const next=Math.min(4,Math.max(1,scale));
 const bound=(offset:number,size:number,box:number)=>{
  const limit=Math.max(0,(size*next-box)/2);
  return limit===0?0:Math.min(limit,Math.max(-limit,offset));
 };
 const relative=next/base.scale;
 // Keep the point between the fingers under their moving midpoint.
 return {
  scale:next,
  x:bound(to.x+(base.x-from.x)*relative,Math.min(width,height*imageRatio),width),
  y:bound(to.y+(base.y-from.y)*relative,Math.min(height,width/imageRatio),height)
 };
}
