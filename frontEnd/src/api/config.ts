// The shared API configuration lives in packages/core (set from the Vite env in platform/webPlatform.ts).
export * from '../../../packages/core/src/api/config.ts'

/** Google Sign-In's web client id (the mobile app uses its own platform client ids). */
export const GOOGLE_CLIENT_ID = import.meta.env.VITE_GOOGLE_CLIENT_ID || ''
