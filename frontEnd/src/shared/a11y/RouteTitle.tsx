import { useEffect } from 'react'
import { useLocation } from 'react-router-dom'
import { pageTitleFor } from './pageTitle'

/** Sets the browser-tab title for each route (pages that know a recipe's name set their own). Render once inside the router. */
export default function RouteTitle() {
  const { pathname } = useLocation()
  useEffect(() => {
    const title = pageTitleFor(pathname)
    if (title) document.title = title
  }, [pathname])
  return null
}
