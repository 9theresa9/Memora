/** In-memory server boundary for existing production component regression tests. */
export function withRecoveryApi(api:Record<string,unknown>){const records=new Map<string,any>();return {
 serverDrafts:async()=>[...records.values()],
 serverDraft:async(id:string)=>records.get(id),
 saveServerDraft:async(id:string,write:any)=>{const value={...write,id,revision:write.revision+1,createdAt:'2026-10-08T00:00:00Z',updatedAt:'2026-10-08T00:00:00Z',expiresAt:'2026-10-15T00:00:00Z',target:{status:write.targetId?'CURRENT':'NEW',currentId:write.targetId,currentVersion:write.targetVersion}};records.set(id,value);return value;},
 discardServerDraft:async(id:string)=>{records.delete(id);},...api};}
