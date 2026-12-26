/**
 * The visitor's privacy choice (cookie banner / Account → Privacy), kept in this browser and, once signed in, on
 * the server (see consentSync.ts) so it follows the user across devices and we can prove it.
 *
 * Opt-in everywhere: until a choice exists for the current policy version, nothing is tracked. A browser sending
 * Global Privacy Control counts as "essential only" until the user opts in themself.
 *
 * No imports, so `node --test` can load it directly.
 */

export type ConsentSource = 'banner' | 'settings' | 'gpc'

export type ConsentChoice = {
  /** Product usage events (what features are used, where people drop off). */
  analytics: boolean
  /** Session replay and heatmaps. Only offered once a replay tool is configured. */
  replay: boolean
  policyVersion: string
  source: ConsentSource
  decidedAt: string
  /** The account it was made with or saved to; undefined for a choice made while signed out. */
  accountId?: number
}

/** Must match the backend's default `vk.privacy.policy-version`; the server's value wins once signed in. */
export const DEFAULT_POLICY_VERSION = '2026-11-29'

const STORAGE_KEY = 'virtual-kitchen.consent'

type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

/** The browser's localStorage, or null when there is none or site data is blocked (reading it then throws). */
function browserStorage(): StorageLike | null {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage
  } catch {
    return null
  }
}

let storage: StorageLike | null = browserStorage()
let policyVersion = DEFAULT_POLICY_VERSION
let accountId: number | null = null
const listeners = new Set<(choice: ConsentChoice | null) => void>()

/** Tests swap in an in-memory storage. */
export function setConsentStorage(next: StorageLike | null): void {
  storage = next
}

export function currentPolicyVersion(): string {
  return policyVersion
}

/** The server announces the policy in force; a stored choice for an older one no longer counts. */
export function setCurrentPolicyVersion(version: string): void {
  if (version && version !== policyVersion) {
    policyVersion = version
    notify()
  }
}

function readRaw(): ConsentChoice | null {
  try {
    const raw = storage?.getItem(STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<ConsentChoice>
    if (typeof parsed.analytics !== 'boolean' || typeof parsed.policyVersion !== 'string') return null
    return {
      analytics: parsed.analytics,
      replay: parsed.analytics && parsed.replay === true,
      policyVersion: parsed.policyVersion,
      source: parsed.source === 'banner' || parsed.source === 'gpc' ? parsed.source : 'settings',
      decidedAt: typeof parsed.decidedAt === 'string' ? parsed.decidedAt : '',
      ...(typeof parsed.accountId === 'number' ? { accountId: parsed.accountId } : {}),
    }
  } catch {
    return null
  }
}

/** The choice for the current policy version, or null when the visitor still has to choose. */
export function getConsent(): ConsentChoice | null {
  const choice = readRaw()
  return choice && choice.policyVersion === policyVersion ? choice : null
}

export function analyticsAllowed(): boolean {
  return getConsent()?.analytics === true
}

export function replayAllowed(): boolean {
  return getConsent()?.replay === true
}

/** Saves the visitor's choice in this browser and tells listeners (the tracker, the server sync, the banner). */
export function setConsent(analytics: boolean, replay: boolean, source: ConsentSource, decidedAt = new Date().toISOString()): ConsentChoice {
  const choice: ConsentChoice = {
    analytics, replay: analytics && replay, policyVersion, source, decidedAt,
    ...(accountId === null ? {} : { accountId }),
  }
  try {
    storage?.setItem(STORAGE_KEY, JSON.stringify(choice))
  } catch {
    // Storage full or blocked: the choice still applies for this page load.
  }
  notify(choice)
  return choice
}

/** Whose choices are made from now on; null while signed out. */
export function setConsentAccount(next: number | null): void {
  accountId = next
}

/** Forgets the choice (it was someone else's), so the visitor is asked. */
export function clearConsent(): void {
  try {
    storage?.removeItem(STORAGE_KEY)
  } catch {
    // Storage is blocked: nothing was kept.
  }
  notify(null)
}

/**
 * What to do on sign-in with the choice in this browser and the one the account holds:
 * - `use-account`: the account's applies here too;
 * - `save-local`: the user made theirs here, and later than the account's (or the account has none);
 * - `ask`: there is none of theirs. A choice another account left in this browser never counts.
 */
export function reconcileConsent(
  local: ConsentChoice | null,
  account: { decided: boolean; updatedAt: string | null },
  userId: number,
): 'use-account' | 'save-local' | 'ask' {
  const own = local && (local.accountId === undefined || local.accountId === userId) ? local : null
  if (!account.decided) return own ? 'save-local' : 'ask'
  // The browser's privacy signal is applied by itself; it doesn't undo what the user chose.
  if (!own || own.source === 'gpc') return 'use-account'
  return Date.parse(own.decidedAt) > Date.parse(account.updatedAt ?? '') ? 'save-local' : 'use-account'
}

/** Whether the browser sends the Global Privacy Control signal (treated as "do not sell / track"). */
export function gpcEnabled(nav: unknown = typeof navigator === 'undefined' ? undefined : navigator): boolean {
  return (nav as { globalPrivacyControl?: unknown } | undefined)?.globalPrivacyControl === true
}

/**
 * Applies GPC on first visit: records "essential only" so no banner nags and nothing is tracked. Returns true when
 * it did so. A user who later opts in from Account overrides it.
 */
export function applyGpcDefault(nav?: unknown): boolean {
  if (getConsent() || !gpcEnabled(nav)) return false
  setConsent(false, false, 'gpc')
  return true
}

export function subscribeConsent(listener: (choice: ConsentChoice | null) => void): () => void {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

function notify(choice: ConsentChoice | null = getConsent()): void {
  listeners.forEach((listener) => listener(choice))
}
