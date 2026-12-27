/** A recipe's Cook mode texts in one language, or what is needed to get them. */
export type CookTranslation = {
  language: string
  /** MISSING: never made. OUTDATED: made, but the recipe's texts changed since. */
  status: 'MISSING' | 'OUTDATED' | 'READY'
  /** Steps and checks without a translation of their current texts. */
  changed: number
  /** It is being made right now. */
  running: boolean
  /** Only the recipe's owner may make it. */
  canCreate: boolean
  /** What making everything that is missing costs, the voice included. */
  credits: number
  /** Only when READY. */
  texts: CookTexts
  voice: CookVoice
}

/** The steps' voice in the language. */
export type CookVoice = {
  /** NONE: not offered (the recipe has no English voice either). MAKING: steps play as they get ready. */
  status: 'NONE' | 'MISSING' | 'FAILED' | 'MAKING' | 'READY'
  /** Steps nobody has spoken yet. */
  missing: number
}

/**
 * Translated fields by text id: `<processId>:<nodeId>` for a step (title, spoken, details, result) or a check (question,
 * yes, no, notes); `process:<processId>` and `name:<English name in lower case>` for a name.
 */
export type CookTexts = Readonly<Record<string, Readonly<Record<string, string>>>>
