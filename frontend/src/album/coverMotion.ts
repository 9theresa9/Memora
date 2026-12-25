/** Critically damped pointer-following motion. No animation loop is kept alive
 * once the book settles, and no user information is read or stored. */
export interface CoverPoint {x:number;y:number}
interface Rect {left:number;top:number;width:number;height:number}
interface MotionDriver { request:(callback:(time:number)=>void)=>number;cancel:(id:number)=>void;emit:(point:CoverPoint)=>void }
interface Axis {position:number;velocity:number}
const clamp=(n:number)=>Math.max(-1,Math.min(1,n));
export function normalizeCoverPoint(rect:Rect,x:number,y:number):CoverPoint{
 if(rect.width<=0||rect.height<=0||![rect.left,rect.top,rect.width,rect.height,x,y].every(Number.isFinite))return{x:0,y:0};
 return {x:clamp(2*(x-rect.left)/rect.width-1),y:clamp(2*(y-rect.top)/rect.height-1)};
}
function stepAxis(axis:Axis,target:number,elapsed:number):Axis{
 const dt=Math.max(0,Math.min(elapsed,64))/1000,w=19,offset=axis.position-target,c=axis.velocity+w*offset,decay=Math.exp(-w*dt);
 const position=target+(offset+c*dt)*decay,velocity=(axis.velocity-w*c*dt)*decay;
 if(position>1||position< -1)return {position:clamp(position),velocity:0};
 if(Math.abs(position-target)<.001&&Math.abs(velocity)<.03)return {position:target,velocity:0};
 return {position,velocity};
}
export function createCoverMotion(driver:MotionDriver){
 let x:Axis={position:0,velocity:0},y:Axis={position:0,velocity:0},target:CoverPoint={x:0,y:0};
 let frame:number|null=null,last:number|null=null,disposed=false;
 function settled(){return x.position===target.x&&y.position===target.y&&x.velocity===0&&y.velocity===0;}
 function schedule(){if(frame===null&&!settled()&&!disposed)frame=driver.request(tick);}
 function tick(time:number){
  frame=null;if(disposed)return;
  const elapsed=last===null?16:time-last;last=time;
  x=stepAxis(x,target.x,elapsed);y=stepAxis(y,target.y,elapsed);
  driver.emit({x:x.position,y:y.position});if(settled())last=null;else schedule();
 }
 function move(point:CoverPoint){if(disposed)return;target={x:Number.isFinite(point.x)?clamp(point.x):0,y:Number.isFinite(point.y)?clamp(point.y):0};schedule();}
 function dispose(){if(disposed)return;disposed=true;if(frame!==null)driver.cancel(frame);frame=null;last=null;driver.emit({x:0,y:0});}
 return {move,rest:()=>move({x:0,y:0}),dispose};
}
