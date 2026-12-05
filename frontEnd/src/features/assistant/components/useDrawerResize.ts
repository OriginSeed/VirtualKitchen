import { useEffect, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react'
import {
  DRAWER_KEY_STEP, DRAWER_MIN_WIDTH, DRAWER_PHONE_BREAKPOINT, clampDrawerWidth, readDrawerWidth, saveDrawerWidth,
  widthForPointer,
} from '../model/drawerWidth'

const viewport = () => (typeof window === 'undefined' ? 1280 : window.innerWidth)

/**
 * Drag (or arrow-key) resizing for the assistant panel's left edge. Returns the width to apply (null on phones, where
 * the panel is full screen), the handle's props, and whether a drag is in progress.
 */
export function useDrawerResize() {
  const [width, setWidth] = useState(() => clampDrawerWidth(readDrawerWidth(), viewport()))
  const [viewportWidth, setViewportWidth] = useState(viewport)
  const [dragging, setDragging] = useState(false)
  const latest = useRef(width)

  useEffect(() => {
    const onResize = () => setViewportWidth(window.innerWidth)
    window.addEventListener('resize', onResize)
    return () => window.removeEventListener('resize', onResize)
  }, [])

  const resizable = viewportWidth > DRAWER_PHONE_BREAKPOINT
  // A smaller window narrows the panel to fit, without forgetting the saved width.
  const effective = clampDrawerWidth(width, viewportWidth)

  const commit = (next: number) => {
    latest.current = next
    setWidth(next)
    saveDrawerWidth(next)
  }

  const onPointerDown = (event: PointerEvent<HTMLDivElement>) => {
    if (event.button !== 0) return
    event.preventDefault()
    event.currentTarget.setPointerCapture(event.pointerId)
    setDragging(true)
  }
  const onPointerMove = (event: PointerEvent<HTMLDivElement>) => {
    if (!dragging) return
    const next = widthForPointer(event.clientX, window.innerWidth)
    latest.current = next
    setWidth(next)
  }
  const onPointerUp = (event: PointerEvent<HTMLDivElement>) => {
    if (!dragging) return
    if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId)
    setDragging(false)
    saveDrawerWidth(latest.current)
  }
  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    const steps: Record<string, number> = { ArrowLeft: DRAWER_KEY_STEP, ArrowRight: -DRAWER_KEY_STEP }
    if (event.key in steps) {
      event.preventDefault()
      commit(clampDrawerWidth(effective + steps[event.key], viewportWidth))
    } else if (event.key === 'Home') {
      event.preventDefault()
      commit(DRAWER_MIN_WIDTH)
    } else if (event.key === 'End') {
      event.preventDefault()
      commit(clampDrawerWidth(Number.MAX_SAFE_INTEGER, viewportWidth))
    }
  }

  return {
    width: resizable ? effective : null,
    dragging,
    handleProps: resizable ? {
      role: 'separator',
      'aria-orientation': 'vertical' as const,
      'aria-label': 'Resize the assistant panel',
      'aria-valuemin': DRAWER_MIN_WIDTH,
      'aria-valuemax': clampDrawerWidth(Number.MAX_SAFE_INTEGER, viewportWidth),
      'aria-valuenow': effective,
      tabIndex: 0,
      title: 'Drag to resize · double-click for the default width',
      onPointerDown,
      onPointerMove,
      onPointerUp,
      onPointerCancel: onPointerUp,
      onKeyDown,
      onDoubleClick: () => commit(DRAWER_MIN_WIDTH),
    } : null,
  }
}
