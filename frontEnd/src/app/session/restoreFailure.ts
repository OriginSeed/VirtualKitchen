/**
 * Whether opening the stored session failed only because the server couldn't answer right now: no connection, a
 * restart, an outage, too many requests. The login itself may be fine then, so it is kept and tried again instead of
 * signing the user out.
 */
export const isTemporaryFailure = (error: unknown): boolean => {
  const { name, status } = (error ?? {}) as { name?: unknown; status?: unknown }
  return name === 'NetworkError' || (typeof status === 'number' && (status >= 500 || status === 429))
}
