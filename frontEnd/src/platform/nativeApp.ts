type CapacitorGlobal = { isNativePlatform?: () => boolean }

/**
 * Whether this page runs inside the phone app rather than a browser. The app shell (Capacitor) puts `Capacitor` on the
 * page before any of our code runs; a browser has none. See docs/mobile/ANDROID_APP_SETUP.md.
 */
export function isNativeApp(): boolean {
  const { Capacitor } = globalThis as typeof globalThis & { Capacitor?: CapacitorGlobal }
  return Capacitor?.isNativePlatform?.() === true
}
