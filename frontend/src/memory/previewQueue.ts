// Decode at most one original at a time, even across preview page changes.
let tail=Promise.resolve();
export function schedulePreview(render:()=>Promise<void>){
 tail=tail.then(render).catch(()=>{/* Original stays available on unsupported formats. */});
 return tail;
}
