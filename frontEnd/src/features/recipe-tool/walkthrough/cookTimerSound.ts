/** One audio output for the page: browsers, iPhones above all, only play from one that a tap started. */
let context: AudioContext | null = null

/** Call from the tap that starts a timer, so it may ring later without one. */
export const allowTimerSound = () => {
  try {
    const AudioContextClass = window.AudioContext
      ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!AudioContextClass) return
    context ??= new AudioContextClass()
    void context.resume().catch(() => undefined)
  } catch {
    // No audio: the on-screen notice and vibration still tell the cook.
  }
}

/** A short beep in two tones (no sound file to load). Silently skipped where audio isn't allowed. */
export const playTimerSound = () => {
  allowTimerSound()
  if (!context) return
  const { currentTime, destination } = context
  for (const [index, frequency] of [880, 660, 880].entries()) {
    const oscillator = context.createOscillator()
    const gain = context.createGain()
    oscillator.frequency.value = frequency
    oscillator.connect(gain)
    gain.connect(destination)
    const start = currentTime + index * 0.3
    gain.gain.setValueAtTime(0.25, start)
    gain.gain.exponentialRampToValueAtTime(0.001, start + 0.25)
    oscillator.start(start)
    oscillator.stop(start + 0.26)
  }
}
