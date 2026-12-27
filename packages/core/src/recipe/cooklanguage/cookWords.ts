/**
 * Every fixed word Cook mode shows, in one language. The recipe's own words come from its translation (see
 * types/cookTranslation.ts). English is the default, so screens that are never translated need to know nothing of this.
 */
export type CookWords = {
  heading: string
  previewHeading: string
  close: string
  previous: string
  next: string
  play: string
  pause: string
  playAgain: string
  loadingPictures: string
  imageLoading: string
  imageUnavailable: string
  imageMissing: string
  noSteps: string
  untitledStep: string
  step: (number: number | string) => string
  stepOf: (number: number | string, total: number) => string
  timer: {
    start: (time: string) => string
    resume: string
    reset: string
    dismiss: string
    others: string
    done: string
    timeUp: string
    timeUpFor: (step: string) => string
  }
  voice: {
    position: string
    replay: string
    replayHint: string
    sound: string
    muted: string
    mute: string
    unmute: string
    speed: string
    narration: string
    narrationHint: string
    off: string
    loading: string
    making: string
    playing: string
    playingMuted: string
    paused: string
    ended: string
    blocked: string
    none: string
    /** @param reason why, in English; '' when unknown */
    failed: (reason: string) => string
    ready: string
    outdated: string
    retry: string
  }
  gather: {
    title: string
    start: string
    startAnyway: string
    preview: string
    scale: string
    scaledNote: string
    ready: (ready: number, total: number) => string
    servings: (count: string, isOne: boolean) => string
  }
}

export const englishCookWords: CookWords = {
  heading: 'Cook mode',
  previewHeading: 'Recipe preview (not finished yet)',
  close: 'Close',
  previous: 'Previous',
  next: 'Next',
  play: 'Play',
  pause: 'Pause',
  playAgain: 'Play again',
  loadingPictures: 'Loading the pictures…',
  imageLoading: 'Image loading…',
  imageUnavailable: 'Image unavailable',
  imageMissing: 'Image not generated yet',
  noSteps: 'No recipe steps yet. Add steps to preview them here.',
  untitledStep: 'Untitled step',
  step: (number) => `Step ${number}`,
  stepOf: (number, total) => `Step ${number} of ${total}`,
  timer: {
    start: (time) => `Start ${time} timer`,
    resume: 'Resume',
    reset: 'Reset',
    dismiss: 'Dismiss',
    others: 'Other timers',
    done: 'done',
    timeUp: "Time's up",
    timeUpFor: (step) => `${step}: time's up`,
  },
  voice: {
    position: 'Narration position',
    replay: 'Replay',
    replayHint: "Replay this step's narration",
    sound: 'Sound',
    muted: 'Muted',
    mute: 'Mute narration',
    unmute: 'Unmute narration',
    speed: 'Speed',
    narration: 'Narration',
    narrationHint: 'Read each step aloud',
    off: 'Narration off',
    loading: 'Loading narration…',
    making: 'Generating narration…',
    playing: 'Narrating',
    playingMuted: 'Narrating (muted)',
    paused: 'Narration paused',
    ended: 'Narration finished',
    blocked: 'Your browser blocked audio. Press Play to start narration',
    none: 'No narration for this step',
    failed: (reason) => `Narration unavailable${reason ? `: ${reason}` : ''}`,
    ready: 'Narration ready',
    outdated: 'Step changed since its narration was made',
    retry: 'Retry',
  },
  gather: {
    title: 'Gather your ingredients',
    start: 'Start cooking',
    startAnyway: 'Start cooking anyway',
    preview: 'Start preview',
    scale: 'Scale the recipe',
    scaledNote: 'The steps use these amounts too. The voice may still say the original ones, and cooking times can differ.',
    ready: (ready, total) => `${ready} of ${total} ready`,
    servings: (count, isOne) => `${count} ${isOne ? 'serving' : 'servings'}`,
  },
}

/** What a translated Cook mode says besides {@link CookWords}: around the recipe's own words, and in its amounts. */
export type TranslatedCookWords = CookWords & {
  check: string
  howToCheck: string
  lookFor: string
  goBack: (target: string) => string
  skipAhead: (target: string) => string
  carryOn: (target: string) => string
  checkTarget: (question: string) => string
  prepare: (name: string) => string
  preparation: (number: number) => string
  /** The main part of a recipe that has preparations. */
  together: string
  every: (time: string) => string
  /** By unit id; '' for a plain count. */
  units: Readonly<Record<string, string>>
  /** By preparation style id ("finely-chopped"). */
  cuts: Readonly<Record<string, string>>
  /** By flame level id, as said on its own ("medium heat"). */
  heat: Readonly<Record<string, string>>
  /** By duration unit id. */
  time: Readonly<Record<string, string>>
}

export type CookLanguageCode = 'en' | 'te' | 'hi'
export type TranslatedCookLanguage = Exclude<CookLanguageCode, 'en'>

export const COOK_LANGUAGES: readonly { code: CookLanguageCode; ownName: string; englishName: string }[] = [
  { code: 'en', ownName: 'English', englishName: 'English' },
  { code: 'te', ownName: 'తెలుగు', englishName: 'Telugu' },
  { code: 'hi', ownName: 'हिन्दी', englishName: 'Hindi' },
]
