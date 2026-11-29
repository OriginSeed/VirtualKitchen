import { useEffect, useRef, useState } from 'react'
import { track } from '../../analytics/tracker'
import { copyText } from '../../clipboard'
import { useNotifications } from '../notifications/notificationContext'
import '../confirm/ConfirmDialog.css'
import './ShareDialog.css'
import type { ShareLinkInput } from './shareContext'
import { shareTargets, type ShareChannel } from './shareTargets'

/**
 * The share options for one link: copy it, hand it to the device's own share sheet (phones), or open a network's
 * share screen in a new tab.
 */
export default function ShareDialog({ share, onClose }: { share: ShareLinkInput; onClose: () => void }) {
  const { notifySuccess, notifyError } = useNotifications()
  const [copied, setCopied] = useState(false)
  const closeRef = useRef<HTMLButtonElement>(null)
  const canShareNatively = typeof navigator !== 'undefined' && typeof navigator.share === 'function'
  const targets = shareTargets(share)

  useEffect(() => {
    closeRef.current?.focus()
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.stopPropagation()
        onClose()
      }
    }
    window.addEventListener('keydown', onKeyDown, true)
    return () => window.removeEventListener('keydown', onKeyDown, true)
  }, [onClose])

  const shared = (channel: ShareChannel) => {
    track('recipe.shared', {
      channel,
      source: share.source,
      ...(share.recipeId != null ? { recipeId: share.recipeId } : {}),
    })
  }

  const copy = async () => {
    if (await copyText(share.url)) {
      setCopied(true)
      shared('copy')
      notifySuccess('Link copied. Anyone with it can view this recipe, no account needed.')
    } else {
      notifyError('Couldn’t copy the link. Select it and copy it yourself.')
    }
  }

  const shareNatively = async () => {
    try {
      await navigator.share({ title: share.title, text: share.text, url: share.url })
      shared('native')
      onClose()
    } catch (error) {
      // Closing the device's share sheet rejects with AbortError: not a failure.
      if (!(error instanceof DOMException && error.name === 'AbortError')) {
        notifyError('Your device couldn’t open its share options. Pick one below instead.')
      }
    }
  }

  return (
    <div
      className="confirm-dialog-backdrop"
      onMouseDown={event => {
        if (event.target === event.currentTarget) onClose()
      }}
    >
      <div className="confirm-dialog share-dialog" role="dialog" aria-modal="true" aria-labelledby="share-dialog-title">
        <div className="confirm-dialog-header">
          <div>
            <div className="confirm-dialog-eyebrow">Share recipe</div>
            <h2 id="share-dialog-title" className="confirm-dialog-title">{share.title}</h2>
          </div>
          <button ref={closeRef} type="button" className="confirm-dialog-close" aria-label="Close" onClick={onClose}>
            ✕
          </button>
        </div>

        <div className="share-dialog-body">
          {share.intro && <p className="share-dialog-intro">{share.intro}</p>}

          <div className="share-dialog-link">
            <input
              className="share-dialog-link-input"
              value={share.url}
              readOnly
              aria-label="Share link"
              onFocus={event => event.currentTarget.select()}
            />
            <button type="button" className="confirm-dialog-button primary" onClick={() => void copy()}>
              {copied ? '✓ Copied' : 'Copy link'}
            </button>
          </div>

          {canShareNatively && (
            <button type="button" className="share-dialog-native" onClick={() => void shareNatively()}>
              <span aria-hidden>📤</span> Share via your device…
            </button>
          )}

          <ul className="share-dialog-targets" aria-label="Share to">
            {targets.map(target => (
              <li key={target.channel}>
                <a
                  className="share-dialog-target"
                  href={target.href}
                  target="_blank"
                  rel="noopener noreferrer"
                  onClick={() => shared(target.channel)}
                >
                  <span className="share-dialog-target-icon" aria-hidden>{target.icon}</span>
                  <span>{target.label}</span>
                </a>
              </li>
            ))}
          </ul>

          <p className="share-dialog-note">
            Anyone with the link can view this recipe. Making it private turns the link off.
          </p>
        </div>
      </div>
    </div>
  )
}
