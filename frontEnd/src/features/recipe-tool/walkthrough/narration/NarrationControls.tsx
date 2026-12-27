import { useSyncExternalStore } from 'react'
import type { CookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import { PLAYBACK_RATES, type NarrationPlayer, type NarrationPlayerState } from './narrationPlayer'
import './NarrationControls.css'
import { friendlyJobError } from '../../../../shared/errors'

const formatTime = (seconds: number) => {
  const whole = Math.max(0, Math.floor(seconds))
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, '0')}`
}

/**
 * Position and seek bar for the current step's narration. Reads the progress stream directly, so
 * only this bar re-renders while audio plays (at most ten times a second, by its rounding).
 */
function NarrationSeekBar({ player, seekable, label }: { player: NarrationPlayer; seekable: boolean; label: string }) {
  const snapshot = useSyncExternalStore(player.subscribeProgress, () => {
    const { currentTime, duration } = player.getProgress()
    return `${Math.round(currentTime * 10)}|${Number.isFinite(duration) && duration > 0 ? Math.round(duration * 10) : 0}`
  })
  const [position, length] = snapshot.split('|').map((part) => Number(part) / 10)
  const enabled = seekable && length > 0

  return (
    <div className="narration-seek-row">
      <input
        type="range"
        className="narration-seek"
        min={0}
        max={length || 1}
        step={0.1}
        value={Math.min(position, length || 1)}
        onChange={(event) => player.seek(Number(event.target.value))}
        disabled={!enabled}
        aria-label={label}
      />
      <span className="narration-seek-time">
        {formatTime(position)} / {length > 0 ? formatTime(length) : '–:––'}
      </span>
    </div>
  )
}

type NarrationControlsProps = {
  player: NarrationPlayer
  state: NarrationPlayerState
  stepId: string | undefined
  unavailable: boolean
  syncWarning: boolean
  words: CookWords['voice']
}

/** Status text for the current step's narration; empty when there is nothing worth saying. */
const describe = (state: NarrationPlayerState, stepId: string | undefined, unavailable: boolean, words: CookWords['voice']) => {
  if (unavailable) return { tone: 'muted', text: 'Save the recipe to enable narration' }
  if (!state.narrationEnabled) return { tone: 'muted', text: words.off }
  const known = stepId ? state.narrations[stepId] : undefined
  switch (state.phase) {
    case 'loading':
      return { tone: 'info', text: words.loading }
    case 'generating':
      return { tone: 'info', text: words.making }
    case 'playing':
      return { tone: 'active', text: state.muted ? words.playingMuted : words.playing }
    case 'paused':
      return { tone: 'muted', text: words.paused }
    case 'ended':
      return { tone: 'muted', text: words.ended }
    case 'blocked':
      return { tone: 'warn', text: words.blocked }
    case 'unavailable':
      return { tone: 'muted', text: words.none }
    case 'failed':
      return { tone: 'error', text: words.failed((state.failureReason && friendlyJobError(state.failureReason)) || '') }
    default:
      if (known?.status === 'READY') return { tone: 'muted', text: words.ready }
      if (known?.status === 'GENERATING') return { tone: 'info', text: words.making }
      if (known?.status === 'STALE') return { tone: 'muted', text: words.outdated }
      if (known && !known.narratable) return { tone: 'muted', text: words.none }
      return { tone: 'muted', text: '' }
  }
}

export default function NarrationControls({ player, state, stepId, unavailable, syncWarning, words }: NarrationControlsProps) {
  const status = describe(state, stepId, unavailable, words)
  const audioControlsDisabled = unavailable || !state.narrationEnabled

  return (
    <div className="narration-controls">
      {!audioControlsDisabled && (
        <NarrationSeekBar player={player} seekable={state.phase === 'playing' || state.phase === 'paused'} label={words.position} />
      )}
      <div className="narration-controls-row">
        <button
          type="button"
          className="narration-control-btn"
          onClick={() => player.replay()}
          disabled={audioControlsDisabled || !stepId}
          title={words.replayHint}
        >
          🔁 {words.replay}
        </button>
        <button
          type="button"
          className="narration-control-btn"
          onClick={() => player.setMuted(!state.muted)}
          disabled={audioControlsDisabled}
          aria-pressed={state.muted}
          title={state.muted ? words.unmute : words.mute}
        >
          {state.muted ? `🔇 ${words.muted}` : `🔊 ${words.sound}`}
        </button>
        <label className="narration-speed">
          <span>{words.speed}</span>
          <select
            value={state.playbackRate}
            onChange={(event) => player.setPlaybackRate(Number(event.target.value))}
            disabled={audioControlsDisabled}
          >
            {PLAYBACK_RATES.map((rate) => (
              <option key={rate} value={rate}>{`${Number.isInteger(rate) ? rate.toFixed(1) : rate}×`}</option>
            ))}
          </select>
        </label>
        <label className="narration-toggle" title={words.narrationHint}>
          <input
            type="checkbox"
            checked={state.narrationEnabled}
            onChange={(event) => player.setNarrationEnabled(event.target.checked)}
            disabled={unavailable}
          />
          <span>{words.narration}</span>
        </label>
      </div>

      {(status.text || syncWarning) && (
        <div className="narration-status-row" role="status" aria-live="polite">
          {status.text && <span className={`narration-status narration-status-${status.tone}`}>{status.text}</span>}
          {state.phase === 'failed' && (
            <button type="button" className="narration-link-btn" onClick={() => player.retry()}>
              {words.retry}
            </button>
          )}
          {syncWarning && (
            <span className="narration-status narration-status-warn">
              Latest edits aren't saved yet, so narration follows the last saved version
            </span>
          )}
        </div>
      )}
    </div>
  )
}
