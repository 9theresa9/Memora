/** Shared private-request policy; account, CSRF and response interpretation stay in ApiClient. */
export function requestResponse(fetcher: typeof fetch, path: string, options: RequestInit): Promise<Response> {
  const headers = new Headers(options.headers);
  if (!headers.has('Accept')) headers.set('Accept', 'application/json');
  return fetcher(path, {...options, headers, credentials:'same-origin', cache:'no-store', redirect:'error'});
}
