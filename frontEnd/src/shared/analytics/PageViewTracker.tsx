import { useEffect } from 'react'
import { useLocation } from 'react-router-dom'
import { normalizePath } from './eventQueue'
import { replayRouteChanged } from './posthog'
import { track } from './tracker'

/** The same page again within this window is one view (React StrictMode runs effects twice in development). */
const REPEAT_WINDOW_MS = 1_000
let last: { path: string; at: number } | null = null

/** Records a `page.viewed` event per route change (ids replaced by `:id`). Render once inside the router. */
export default function PageViewTracker() {
  const { pathname } = useLocation()
  useEffect(() => {
    replayRouteChanged(pathname)
    const path = normalizePath(pathname)
    const now = Date.now()
    if (last && last.path === path && now - last.at < REPEAT_WINDOW_MS) return
    last = { path, at: now }
    track('page.viewed', { path })
  }, [pathname])
  return null
}
