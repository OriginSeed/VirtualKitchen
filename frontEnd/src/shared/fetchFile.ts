/**
 * Fetches a picture or recording the app stores. The browser may have kept a copy from showing it on a page, without
 * asking for cross-origin use, which it then refuses to hand over here; asking the server again settles that.
 */
export async function fetchFile(url: string, signal: AbortSignal): Promise<Response> {
  const response = await fetch(url, { signal }).catch(() => {
    signal.throwIfAborted()
    return fetch(url, { signal, cache: 'reload' })
  })
  if (!response.ok) throw new Error(`Unable to load the file (${response.status})`)
  return response
}
