/** Same-origin production transport. No demo state or browser persistence belongs here. */
import {requestResponse} from './httpTransport.ts';

export type DatePrecision = 'DAY' | 'MONTH' | 'YEAR' | 'UNKNOWN';
export type Category = 'WORK' | 'GROWTH' | 'TRAVEL' | 'RELATIONSHIPS' | 'DAILY' | 'MILESTONE';

export interface RecallForm {
 text:string;answer:string;question:number;
 rows:{body:string;original:string;speaker:string;date:string;title:string;stageId:string|null;selected:boolean}[];
}
export interface RecallSummary {
 id:string;kind:'recall';submissionKey:string;revision:number;updatedAt:string;expiresAt:string;
}
export interface Stage {
  id: string;
  title: string;
  summary: string;
  startYear: number | null;
  endYear: number | null;
  ongoing: boolean;
  version: number;
  experienceCount: number;
  reflectionCount: number;
}
export interface Entry {
  id: string;
  stageId: string | null;
  stageTitle: string | null;
  title: string;
  body: string;
  feelings: string;
  occurredOn: string | null;
  precision: DatePrecision;
  category: Category;
  mood: string;
  place: string;
  tags: string;
  highlight: boolean;
  version: number;
  deleted: boolean;
  dateLabel: string;
  categoryLabel: string;
}
export interface Reflection { id: string; body: string; createdAt: string }
export interface ReflectionPreview { body: string; createdAt: string; targetTitle: string; targetPath: string }
export interface Photo { id: string; contentType?: string }
export interface Count { label: string; count: number }
export interface EntryDetail { entry: Entry; photos: Photo[]; removedPhotos: Photo[]; reflections: Reflection[] }
export interface Fragment {
  id: string; body: string; occurredOn: string | null; precision: DatePrecision;
  version: number; deleted: boolean; convertedEntryId: string | null;
  convertedEntryUnavailable: boolean; dateLabel: string; createdAt: string; updatedAt: string;
}
export interface FragmentDetail { fragment: Fragment; photos: Photo[]; removedPhotos: Photo[] }
export interface FragmentBatchItem {
  body:string; occurredOn:string|null; precision:DatePrecision; submissionKey:string; conversion?:FragmentConversionForm;
}
export interface FragmentForm {
  body: string; occurredOn: string | null; precision: DatePrecision; version: number; submissionKey: string;
}
export interface FragmentConversionForm {
  version: number; submissionKey: string; stageId: string; title: string; feelings: string;
}
export interface Topic {
  id: string; title: string; description: string; version: number; entryCount: number; createdAt: string; updatedAt: string;
}
export interface TopicReference { entryId: string; unavailable: boolean; entry?: Entry }
export interface TopicDetail { topic: Topic; entries: TopicReference[] }
export interface TopicForm { title: string; description: string; entryIds: string[]; version: number; submissionKey: string }
export interface StageDetail { stage: Stage; entries: Entry[]; reflections: Reflection[] }
export interface EntryPage { items: EntryDetail[]; page: number; hasNext: boolean }
export interface Shortcut {id:string;title:string;date:string|null}
export interface Home { anniversaries?:Shortcut[]; stages: Stage[]; recentEntries: Entry[]; latestReflection: ReflectionPreview | null }
export interface Review {
  details?:EntryDetail[];
  year: number;
  years: number[];
  total: number;
  highlights: number;
  stageCount: number;
  categoryCounts: Count[];
  entries: Entry[];
}
export interface Session { username: string }
export interface CsrfToken { token: string; headerName: string }
export interface EntryFilters {
  q?: string;
  year?: number;
  category?: Category | '';
  stageId?: string;
  highlight?: boolean;
  trash?: boolean;
  page?: number;
}
export interface StageForm {
  title: string;
  summary: string;
  startYear: number | null;
  endYear: number | null;
  ongoing: boolean;
  version: number;
  submissionKey: string;
}
export interface EntryForm {
  stageId: string;
  title: string;
  body: string;
  feelings: string;
  occurredOn: string | null;
  precision: DatePrecision;
  category: Category;
  mood: string;
  place: string;
  tags: string;
  highlight: boolean;
  version: number;
  submissionKey: string;
}

export interface SecuritySession {handle:string;current:boolean;createdAt:string;lastSeenAt:string}
export interface SecuritySessions {items:SecuritySession[];processLocal:true}
export interface SessionRevocation {revoked:number;loggedOut:boolean}
export interface SecurityEvent {type:'LOGIN'|'LOGIN_THROTTLED'|'LOGOUT'|'SESSION_REVOKED'|'OTHER_SESSIONS_REVOKED'|'EXPORT_GENERATED';result:'SUCCESS'|'FAILURE';occurredAt:string}
export interface SecurityEventsPage {items:SecurityEvent[];page:number;hasNext:boolean;retentionDays:90;maxEvents:1000}
export interface BackupStatus {photoBytes?:number;systemBackup:{status:'UNCONFIGURED';verification:'UNVERIFIED';scheduled:false;offsite:false};contentExport:{kind:'OWNER_CONTENT_EXPORT';includesCredentials:false;restorable:false}}
export interface ExportGeneration {id:string;kind:'OWNER_CONTENT_EXPORT';result:'GENERATED';generatedAt:string;bytes:number}
export interface BackupHistory {items:ExportGeneration[];page:number;hasNext:boolean}
export type ServerDraftKind='entry'|'fragment'|'topic';
export type ServerDraftForm=Record<string,string|boolean|null|string[]>;
export interface ServerDraftAttempt {submissionKey:string;targetId:string|null;targetVersion:number|null;form:ServerDraftForm;uncertain:boolean;hadFiles:boolean}
export interface ServerDraftWrite {kind:ServerDraftKind;revision:number;targetId:string|null;targetVersion:number|null;submissionKey:string;form:ServerDraftForm;attempt:ServerDraftAttempt|null}
export interface DraftTarget {status:'NEW'|'CURRENT'|'STALE'|'DELETED'|'CONVERTED'|'MISSING'|'SUBMITTED';currentVersion:number|null;currentId:string|null}
export interface ServerDraftSummary {id:string;kind:ServerDraftKind;revision:number;targetId:string|null;targetVersion:number|null;submissionKey:string;createdAt:string;updatedAt:string;expiresAt:string;target:DraftTarget}
export interface ServerDraft extends ServerDraftSummary {form:ServerDraftForm;attempt:ServerDraftAttempt|null}

export class ApiError extends Error {
  readonly status: number;
  readonly fields: Record<string, string>;
  readonly code?: string;

  constructor(status: number, message: string, fields: Record<string, string> = {}, code?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.fields = fields;
    this.code = code;
  }
}

const NETWORK_MESSAGE = '网络连接未完成。请保留当前内容，检查连接后重试。';
const RESPONSE_MESSAGE = '服务器返回了无法读取的响应，请稍后重试。';
const STATUS_MESSAGES: Record<number, string> = {
  400: '请检查填写的内容后重试。',
  401: '登录已过期，请重新登录。当前未保存的内容仍保留在此页面。',
  403: '安全验证已过期或无权执行此操作，请重试。',
  404: '找不到这条记录。',
  409: '这条记录已被更新，请先查看最新内容，避免覆盖其他修改。',
  413: '上传内容太大，请减少照片数量或大小后重试。',
  429: '请求过于频繁，请稍后重试。',
};
const pathId = (id: string) => encodeURIComponent(id);
const isRecord = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null && !Array.isArray(value);
const isJson = (response: Response) => /^application\/(?:[\w.-]+\+)?json(?:\s*;|$)/i.test(response.headers.get('Content-Type') ?? '');

export class ApiClient {
  private readonly fetcher: typeof fetch;
  private csrfValue: CsrfToken | undefined;
  private csrfPending: Promise<CsrfToken> | undefined;
  private confirmedUsername: string | undefined;
  private accountEpoch = 0;
  private csrfEpoch = 0;
  private accountNeedsConfirmation = false;

  constructor(fetcher: typeof fetch = globalThis.fetch.bind(globalThis)) {
    this.fetcher = fetcher;
  }

  /** Explicit refresh; simultaneous token requests share one read. */
  async csrf(): Promise<CsrfToken> {
    if (this.csrfPending) return this.csrfPending;
    this.csrfValue = undefined;
    const epoch = this.csrfEpoch;
    const pending = this.readJson<unknown>('/api/csrf').then(value => {
      if (epoch !== this.csrfEpoch) {
        const status = this.accountNeedsConfirmation ? 401 : 403;
        throw new ApiError(status, STATUS_MESSAGES[status], {}, this.accountNeedsConfirmation ? 'SESSION_CHANGED' : undefined);
      }
      if (!isRecord(value) || typeof value.token !== 'string' || !value.token ||
          typeof value.headerName !== 'string' || !/^[!#$%&'*+.^_`|~\da-z-]+$/i.test(value.headerName)) {
        throw new ApiError(502, RESPONSE_MESSAGE);
      }
      this.csrfValue = { token: value.token, headerName: value.headerName };
      return this.csrfValue;
    });
    this.csrfPending = pending;
    try { return await pending; }
    finally { if (this.csrfPending === pending) this.csrfPending = undefined; }
  }

  async session(): Promise<Session> {
    const epoch = this.accountEpoch;
    const session = await this.readJson<Session>('/api/session');
    if (epoch !== this.accountEpoch) throw new ApiError(401, STATUS_MESSAGES[401], {}, this.accountNeedsConfirmation ? 'SESSION_CHANGED' : undefined);
    this.confirmSession(session);
    return session;
  }

  private confirmSession(session: Session): void {
    if (!isRecord(session) || typeof session.username !== 'string' || !session.username) throw new ApiError(502, RESPONSE_MESSAGE);
    this.confirmedUsername = session.username;
    this.accountNeedsConfirmation = false;
  }

  private invalidateCsrf(): void {
    this.csrfEpoch++;
    this.csrfValue = undefined;
    this.csrfPending = undefined;
  }

  private invalidateAccount(changed = false): void {
    this.accountEpoch++;
    this.confirmedUsername = undefined;
    this.accountNeedsConfirmation ||= changed;
    this.invalidateCsrf();
  }

  async login(username: string, password: string): Promise<Session> {
    this.invalidateAccount();
    await this.csrf();
    const session = await this.readJson<Session>('/login', {
      method: 'POST',
      headers: await this.writeHeaders('application/x-www-form-urlencoded;charset=UTF-8', false),
      body: new URLSearchParams({ username, password }),
    });
    this.confirmSession(session);
    await this.refreshAfterAuthentication();
    return session;
  }

  async logout(): Promise<void> {
    await this.response('/logout', { method: 'POST', headers: await this.writeHeaders() });
    this.invalidateAccount();
    await this.refreshAfterAuthentication();
  }

  securitySessions():Promise<SecuritySessions> {return this.readJson('/api/security/sessions');}
  securityEvents(page=0):Promise<SecurityEventsPage> {return this.readJson(`/api/security/events?page=${page}`);}
  async revokeSession(handle:string):Promise<SessionRevocation> {
    const result=await this.postJson<SessionRevocation>(`/api/security/sessions/${pathId(handle)}/revoke`,{});
    if(result.loggedOut){this.invalidateAccount();await this.refreshAfterAuthentication();}
    return result;
  }
  revokeOtherSessions():Promise<SessionRevocation> {return this.postJson('/api/security/sessions/revoke-others',{});}
  backupStatus():Promise<BackupStatus> {return this.readJson('/api/backups/status');}
  backupHistory(page=0):Promise<BackupHistory> {return this.readJson(`/api/backups/history?page=${page}`);}
  serverDrafts():Promise<ServerDraftSummary[]> {return this.readJson('/api/drafts');}
  serverDraft(id:string):Promise<ServerDraft> {return this.readJson(`/api/drafts/${pathId(id)}`);}
  async saveServerDraft(id:string,draft:ServerDraftWrite,background=false):Promise<ServerDraft> {
    const body=JSON.stringify(draft);
    const keepalive=background&&body.length<=49152&&new TextEncoder().encode(body).length<=49152;
    return this.readJson(`/api/drafts/${pathId(id)}`,{
      method:'POST',headers:await this.writeHeaders('application/json'),body,keepalive,
    });
  }
  recoverServerDraft(id:string,revision:number):Promise<ServerDraft> {return this.postJson(`/api/drafts/${pathId(id)}/recover`,{revision});}
  discardServerDraft(id:string,revision:number):Promise<void> {return this.postEmpty(`/api/drafts/${pathId(id)}/discard`,{revision});}

  home(cards=false,signal?:AbortSignal): Promise<Home> { return this.readJson(cards?'/api/home?view=cards':'/api/home',{signal}); }
  stages(): Promise<Stage[]> { return this.readJson('/api/stages'); }
  stage(id: string): Promise<StageDetail> { return this.readJson(`/api/stages/${pathId(id)}`); }
  entries(filters: EntryFilters = {},cards=false,signal?:AbortSignal): Promise<EntryPage> {
    const query = new URLSearchParams();
    if(cards)query.set('view','cards');
    // List known fields only: never accept an owner, arbitrary path, or fetch option.
    for (const key of ['q', 'year', 'category', 'stageId', 'highlight', 'trash', 'page'] as const) {
      const value = filters[key];
      if (value !== undefined && value !== null) query.set(key, String(value));
    }
    return this.readJson(`/api/entries${query.size ? `?${query}` : ''}`,{signal});
  }
  async setHighlight(id:string,version:number,highlight:boolean) {
    const result=await this.postJson<Pick<Entry,'id'|'version'|'highlight'>>(
      '/api/entries/'+pathId(id)+'/highlight',{version,highlight});
    if(result?.id!==id||result.version!==version+1||result.highlight!==highlight)
      throw new ApiError(502,'无法确认珍藏结果，请重新读取这一页。');
    return result;
  }
  entry(id: string, trash = false, signal?:AbortSignal): Promise<EntryDetail> {
    return this.readJson(`/api/entries/${pathId(id)}?trash=${trash}`,{signal});
  }
  suggestions(q:string,day:string,signal:AbortSignal):Promise<Shortcut[]> {
    const query=new URLSearchParams({q});
    if(day)query.set('day',day);
    return this.readJson('/api/suggestions?'+query,{signal});
  }
  review(year?: number,folio=false,signal?:AbortSignal): Promise<Review> {
    const query=new URLSearchParams();
    if(year!==undefined)query.set('year',String(year));
    if(folio)query.set('include','folio');
    return this.readJson('/api/review'+(query.size?'?'+query:''),{signal});
  }
  async fragmentPage(trash=false,page=0,signal?:AbortSignal) {
    try {
      return await this.readJson<{items:FragmentDetail[];page:number;hasNext:boolean}>(`/api/fragments/page?trash=${trash}&page=${page}`,{signal});
    } catch(reason) {
      if(!(reason instanceof ApiError&&reason.status===404&&page===0))throw reason;
      return {items:await this.fragments(trash),page:0,hasNext:false};
    }
  }
  async fragmentChanges(since:string,signal:AbortSignal){
    const response=await this.response('/api/fragments/changes'+(since?'?since='+encodeURIComponent(since):''),{signal});
    if(response.status===204)return null;
    if(!isJson(response))throw new ApiError(502, RESPONSE_MESSAGE);
    return await response.json() as {cursor:string;reset:boolean;added:string[];removed:string[]};
  }
  async recallDrafts(signal:AbortSignal){
    const list=await this.readJson<RecallSummary[]>('/api/drafts?kind=recall',{signal});
    return list.filter(item=>item.kind==='recall');
  }
  saveRecall({id,revision,submissionKey}:Pick<RecallSummary,'id'|'revision'|'submissionKey'>,form:RecallForm){
    return this.postJson<RecallSummary>('/api/drafts/'+pathId(id),{revision,submissionKey,kind:'recall',form});
  }
  recoverRecall({id,revision}:RecallSummary){
    return this.postJson<RecallSummary&{form:RecallForm}>('/api/drafts/'+pathId(id)+'/recover',{revision});
  }
  discardRecall({id,revision}:RecallSummary){
    return this.postEmpty('/api/drafts/'+pathId(id)+'/discard',{revision});
  }
  fragmentIndex(after:string,signal:AbortSignal) {
    return this.readJson<{hashes:string[];next:string|null}>('/api/fragments/index'+(after?'?after='+encodeURIComponent(after):''),{signal});
  }
  collectFragments(items:FragmentBatchItem[]):Promise<FragmentDetail[]> {
    return this.postJson('/api/fragments/batch',{items});
  }
  fragments(trash = false): Promise<FragmentDetail[]> { return this.readJson(`/api/fragments?trash=${trash}`); }
  fragment(id: string, trash = false): Promise<FragmentDetail> { return this.readJson(`/api/fragments/${pathId(id)}?trash=${trash}`); }
  async saveFragment(form: FragmentForm, id?: string, files: readonly File[] = []): Promise<FragmentDetail> {
    const body = new FormData();
    for (const key of ['body', 'occurredOn', 'precision', 'version', 'submissionKey'] as const) body.append(key, form[key] === null ? '' : String(form[key]));
    for (const file of files) body.append('files', file, file.name);
    return this.readJson(`/api/fragments${id === undefined ? '' : `/${pathId(id)}`}`, {method:'POST', headers:await this.writeHeaders(), body});
  }
  convertFragment(id: string, form: FragmentConversionForm): Promise<FragmentDetail> { return this.postJson(`/api/fragments/${pathId(id)}/convert`, form); }
  trashFragment(id: string, version: number): Promise<void> { return this.postEmpty(`/api/fragments/${pathId(id)}/trash`, {version}); }
  restoreFragment(id: string, version: number): Promise<void> { return this.postEmpty(`/api/fragments/${pathId(id)}/restore`, {version}); }
  removeFragmentPhoto(fragmentId: string, photoId: string, version: number): Promise<void> {
    return this.postEmpty(`/api/fragments/${pathId(fragmentId)}/photos/${pathId(photoId)}/remove`, { version });
  }
  restoreFragmentPhoto(fragmentId: string, photoId: string, version: number): Promise<void> {
    return this.postEmpty(`/api/fragments/${pathId(fragmentId)}/photos/${pathId(photoId)}/restore`, { version });
  }
  topics(): Promise<Topic[]> { return this.readJson('/api/topics'); }
  topic(id: string): Promise<TopicDetail> { return this.readJson(`/api/topics/${pathId(id)}`); }
  saveTopic(form: TopicForm, id?: string): Promise<TopicDetail> { return this.postJson(`/api/topics${id === undefined ? '' : `/${pathId(id)}`}`, form); }

  saveStage(form: StageForm, id?: string): Promise<StageDetail> {
    return this.postJson(`/api/stages${id === undefined ? '' : `/${pathId(id)}`}`, form);
  }

  async saveEntry(form: EntryForm, id?: string, files: readonly File[] = []): Promise<EntryDetail> {
    const body = new FormData();
    // Preserve precision with its canonical date; UNKNOWN remains an empty nullable date.
    for (const key of ['stageId', 'title', 'body', 'feelings', 'occurredOn', 'precision', 'category', 'mood', 'place', 'tags', 'highlight', 'version', 'submissionKey'] as const) {
      body.append(key, form[key] === null ? '' : String(form[key]));
    }
    for (const file of files) body.append('files', file, file.name);
    return this.readJson(`/api/entries${id === undefined ? '' : `/${pathId(id)}`}`, {
      method: 'POST', headers: await this.writeHeaders(), body,
    });
  }

  reflectStage(id: string, body: string, submissionKey: string): Promise<StageDetail> {
    return this.postJson(`/api/stages/${pathId(id)}/reflections`, { body, submissionKey });
  }
  reflectEntry(id: string, body: string, submissionKey: string): Promise<EntryDetail> {
    return this.postJson(`/api/entries/${pathId(id)}/reflections`, { body, submissionKey });
  }
  trash(id: string, version: number): Promise<void> { return this.postEmpty(`/api/entries/${pathId(id)}/trash`, { version }); }
  restore(id: string, version: number): Promise<void> { return this.postEmpty(`/api/entries/${pathId(id)}/restore`, { version }); }
  removePhoto(entryId: string, photoId: string, version: number): Promise<void> {
    return this.postEmpty(`/api/entries/${pathId(entryId)}/photos/${pathId(photoId)}/remove`, { version });
  }

  restorePhoto(entryId: string, photoId: string, version: number): Promise<void> {
    return this.postEmpty(`/api/entries/${pathId(entryId)}/photos/${pathId(photoId)}/restore`, { version });
  }

  async export(): Promise<Blob> {
    const headers = await this.writeHeaders();
    headers.set('Accept', 'application/zip, application/json');
    const response = await this.response('/api/export', { method: 'POST', headers });
    if (!/^application\/(?:zip|x-zip-compressed)(?:\s*;|$)/i.test(response.headers.get('Content-Type') ?? '')) {
      throw new ApiError(502, RESPONSE_MESSAGE);
    }
    try { return await response.blob(); }
    catch { throw new ApiError(0, NETWORK_MESSAGE); }
  }

  private async refreshAfterAuthentication(): Promise<void> {
    this.csrfValue = undefined;
    // The authentication action has already succeeded. A token-read failure must
    // not leave logged-out private content visible or misreport successful login.
    try { await this.csrf(); }
    catch { this.csrfValue = undefined; }
  }

  private async writeHeaders(contentType?: string, accountRequired = true): Promise<Headers> {
    // Capture identity before any CSRF await; later session reads cannot retarget
    // a payload that was started for the previously confirmed account.
    let expectedAccount = this.confirmedUsername;
    if (accountRequired && !expectedAccount) {
      if (this.accountNeedsConfirmation) throw new ApiError(401, STATUS_MESSAGES[401], {}, 'SESSION_CHANGED');
      expectedAccount = (await this.session()).username;
    }
    const csrf = this.csrfValue ?? await this.csrf();
    const headers = new Headers({ [csrf.headerName]: csrf.token });
    if (accountRequired) headers.set('X-Archive-Account', expectedAccount!);
    if (contentType) headers.set('Content-Type', contentType);
    return headers;
  }

  private async postJson<T>(path: string, value: unknown): Promise<T> {
    return this.readJson<T>(path, {
      method: 'POST', headers: await this.writeHeaders('application/json'), body: JSON.stringify(value),
    });
  }
  private async postEmpty(path: string, value: unknown): Promise<void> {
    await this.response(path, {
      method: 'POST', headers: await this.writeHeaders('application/json'), body: JSON.stringify(value),
    });
  }
  private async readJson<T>(path: string, options: RequestInit = {}): Promise<T> {
    const response = await this.response(path, options);
    if (!isJson(response)) throw new ApiError(502, RESPONSE_MESSAGE);
    try { return await response.json() as T; }
    catch (error) { throw new ApiError(error instanceof SyntaxError ? 502 : 0, error instanceof SyntaxError ? RESPONSE_MESSAGE : NETWORK_MESSAGE); }
  }
  private async response(path: string, options: RequestInit): Promise<Response> {
    let response: Response;
    try {
      response = await requestResponse(this.fetcher, path, options);
    } catch { throw new ApiError(0, NETWORK_MESSAGE); }
    if (!response.ok) {
      if (response.status === 403) this.invalidateCsrf();
      let value: unknown;
      if (isJson(response)) {
        try { value = await response.json(); }
        catch { /* Keep the HTTP status without leaking an HTML/error body. */ }
      }
      const message = isRecord(value) && typeof value.message === 'string' && value.message.trim()
        ? value.message : STATUS_MESSAGES[response.status] ?? '请求暂时未能完成，请稍后重试。';
      const fields = isRecord(value) && isRecord(value.fields)
        ? Object.fromEntries(Object.entries(value.fields).filter((entry): entry is [string, string] => typeof entry[1] === 'string')) : {};
      const code = isRecord(value) && typeof value.code === 'string' ? value.code : undefined;
      if (response.status === 401 || code === 'SESSION_CHANGED') this.invalidateAccount(code === 'SESSION_CHANGED');
      throw new ApiError(response.status, message, fields, code);
    }
    return response;
  }
}

export const api = new ApiClient();
