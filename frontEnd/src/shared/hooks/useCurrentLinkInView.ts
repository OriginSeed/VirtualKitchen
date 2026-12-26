import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router-dom'

/**
 * For a row of page links that scrolls sideways on narrow screens: keeps the current page's link in view.
 *
 * @param ready changes once links that load later are there
 */
export function useCurrentLinkInView<T extends HTMLElement>(ready?: boolean) {
  const rowRef = useRef<T>(null)
  const { pathname } = useLocation()

  useEffect(() => {
    const row = rowRef.current
    const link = row?.querySelector('[aria-current="page"]')?.getBoundingClientRect()
    if (row && link) row.scrollLeft += link.left - row.getBoundingClientRect().left - (row.clientWidth - link.width) / 2
  }, [pathname, ready])

  return rowRef
}
