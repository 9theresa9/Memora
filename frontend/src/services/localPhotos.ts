const sources=new Map<string,string>();
export function addLocalPhoto(file:File):string{if(!['image/jpeg','image/png'].includes(file.type)||file.size>8*1024*1024)throw new Error('请选择不超过 8 MiB 的 JPEG 或 PNG 图片。');const id='local-photo-'+crypto.randomUUID();sources.set(id,URL.createObjectURL(file));return id;}
export function localPhotoUrl(id:string):string{return id==='demo-sky'?'./sky-cover.jpg':sources.get(id)||'';}
export function clearLocalPhotos(){for(const url of sources.values())URL.revokeObjectURL(url);sources.clear();}
