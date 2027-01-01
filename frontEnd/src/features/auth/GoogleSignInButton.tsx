import { useEffect, useRef, useState } from 'react'
import { GOOGLE_CLIENT_ID } from '../../api/config'
import { isNativeApp } from '../../platform/nativeApp'

const SCRIPT_WAIT_MS = 10_000

/** Google doesn't allow its web sign-in inside an app's built-in browser; the phone app signs in by email. */
const GOOGLE_OFFERED = GOOGLE_CLIENT_ID !== '' && !isNativeApp()

type GoogleSignInButtonProps = {
  onCredential: (idToken: string) => void
  disabled?: boolean
}

/** Whether Google's script (index.html loads it beside the page) is ready to draw its button yet, or can't be had. */
function useGoogleScript() {
  const [state, setState] = useState<'loading' | 'ready' | 'unavailable'>(() => (window.google?.accounts?.id ? 'ready' : 'loading'))

  useEffect(() => {
    if (!GOOGLE_OFFERED || state !== 'loading') return undefined
    const check = () => setState(window.google?.accounts?.id ? 'ready' : 'unavailable')
    const script = document.querySelector('script[src^="https://accounts.google.com/gsi/client"]')
    script?.addEventListener('load', check)
    script?.addEventListener('error', check)
    // It may have failed (or be blocked) before this form opened, which no event will tell.
    const giveUp = window.setTimeout(check, SCRIPT_WAIT_MS)
    return () => {
      script?.removeEventListener('load', check)
      script?.removeEventListener('error', check)
      window.clearTimeout(giveUp)
    }
  }, [state])

  return state
}

/** "or" and Google's button, under the email form; nothing where Google sign-in isn't offered. */
export default function GoogleSignInButton({ onCredential, disabled }: GoogleSignInButtonProps) {
  const script = useGoogleScript()
  const buttonRef = useRef<HTMLDivElement>(null)
  // Google keeps the callback it was initialised with; the ref lets it always call the latest prop.
  const onCredentialRef = useRef(onCredential)
  useEffect(() => {
    onCredentialRef.current = onCredential
  }, [onCredential])

  useEffect(() => {
    if (!GOOGLE_OFFERED || disabled || script !== 'ready') {
      return
    }

    const google = window.google

    if (!google?.accounts?.id || !buttonRef.current) {
      return
    }

    google.accounts.id.initialize({
      client_id: GOOGLE_CLIENT_ID,
      callback: response => onCredentialRef.current(response.credential),
    })

    const container = buttonRef.current
    // Google draws a fixed-width button (200..400px). Match it to the card, which is narrower than 320px on
    // phones, and draw it again when the card's width changes (rotation, resize).
    let renderedWidth = 0
    const render = () => {
      const width = Math.max(200, Math.min(320, Math.floor(container.clientWidth)))
      if (width === renderedWidth) return
      renderedWidth = width
      container.innerHTML = ''
      google.accounts.id.renderButton(container, {
        theme: 'outline',
        size: 'large',
        width,
        text: 'continue_with',
      })
    }
    render()

    if (typeof ResizeObserver === 'undefined') return
    let frame = 0
    const observer = new ResizeObserver(() => {
      cancelAnimationFrame(frame)
      frame = requestAnimationFrame(render)
    })
    observer.observe(container)
    return () => {
      cancelAnimationFrame(frame)
      observer.disconnect()
    }
  }, [disabled, script])

  if (!GOOGLE_OFFERED) {
    return null
  }

  return (
    <>
      <div className="auth-divider"><span>or</span></div>
      {script === 'unavailable'
        ? <p className="auth-helper-text">Google sign-in can’t be reached right now. Please use your email.</p>
        : <div ref={buttonRef} className="auth-google-button" />}
    </>
  )
}
