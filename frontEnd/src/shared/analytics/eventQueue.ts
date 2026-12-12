/**
 * Batches product events in memory and hands them to a sender. Pure logic (no browser APIs, no imports) so
 * `node --test` can exercise it; tracker.ts wires it to consent, timers and the API.
 */

export type QueuedEvent = {
  name: string
  props?: Record<string, string | number | boolean>
  sessionId: string
  ts: string
}

export const MAX_BATCH = 50
export const FLUSH_AT = 20
export const MAX_QUEUED = 500

export class EventQueue {
  private events: QueuedEvent[] = []
  private readonly send: (batch: QueuedEvent[]) => Promise<unknown>

  constructor(send: (batch: QueuedEvent[]) => Promise<unknown>) {
    this.send = send
  }

  get size(): number {
    return this.events.length
  }

  /** Adds an event; returns true when the queue is big enough to flush now. Oldest events drop past MAX_QUEUED. */
  push(event: QueuedEvent): boolean {
    this.events.push(event)
    if (this.events.length > MAX_QUEUED) {
      this.events.splice(0, this.events.length - MAX_QUEUED)
    }
    return this.events.length >= FLUSH_AT
  }

  /** Sends everything queued, MAX_BATCH at a time. Failed batches are dropped: analytics never retries forever. */
  async flush(): Promise<void> {
    while (this.events.length > 0) {
      const batch = this.events.splice(0, MAX_BATCH)
      try {
        await this.send(batch)
      } catch {
        // Offline, signed out or server error: losing a few usage events is fine.
      }
    }
  }

  clear(): void {
    this.events = []
  }
}

/** `/kitchen/recipes/42/tool/editor` → `/kitchen/recipes/:id/tool/editor`, so pages group together. */
export function normalizePath(path: string): string {
  // A shared recipe link's token is a working link to someone's recipe: never record it.
  if (/^\/r\/[^/]+/.test(path)) return path.replace(/^\/r\/[^/]+/, '/r/:token')
  return path
    .split('/')
    .map((part) => (/^\d+$/.test(part) || /^[0-9a-f]{24}$/i.test(part) || /^[0-9a-f-]{36}$/i.test(part) ? ':id' : part))
    .join('/')
}

/** Campaign info from the landing URL, or null when the visit has none. Only the referrer's host is kept. */
export function attributionFrom(search: string, referrer: string, ownHost: string): Record<string, string> | null {
  const params = new URLSearchParams(search)
  const out: Record<string, string> = {}
  for (const key of ['utm_source', 'utm_medium', 'utm_campaign']) {
    const value = params.get(key)
    if (value) out[key] = value.slice(0, 80)
  }
  try {
    const host = referrer ? new URL(referrer).host : ''
    if (host && host !== ownHost) out.referrer_host = host
  } catch {
    // Not a URL: ignore.
  }
  return Object.keys(out).length > 0 ? out : null
}
