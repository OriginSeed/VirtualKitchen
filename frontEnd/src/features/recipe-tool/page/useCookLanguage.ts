import { useEffect, useState } from 'react'
import type { CookLanguageCode, TranslatedCookWords } from '@vk/core/recipe/cooklanguage/cookWords'
import type { CookTranslation } from '@vk/core/types/cookTranslation'
import { CookTranslationApi, NetworkError } from '../../../api'
import { creditsChanged } from '../../../shared/credits/creditSignal'
import { errorMessage } from '../../../shared/errors'

const STORAGE_KEY = 'cookMode.language.v1'
const CHECK_EVERY_MS = 3000

const loadWords = async (language: CookLanguageCode): Promise<TranslatedCookWords> =>
  (language === 'te' ? (await import('@vk/core/recipe/cooklanguage/te')).teluguCookWords
    : (await import('@vk/core/recipe/cooklanguage/hi')).hindiCookWords)

/** The language last chosen on this device. */
export const savedCookLanguage = (): CookLanguageCode => {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY)
    return saved === 'te' || saved === 'hi' ? saved : 'en'
  } catch {
    return 'en' // Site data is blocked.
  }
}

const saveCookLanguage = (language: CookLanguageCode) => {
  try {
    window.localStorage.setItem(STORAGE_KEY, language)
  } catch {
    // Only remembered for this opening.
  }
}

/** What is known about one language: its translation and words, or why they could not be read. */
type Loaded = { language: CookLanguageCode; translation?: CookTranslation; words?: TranslatedCookWords; error?: string }

export type CookLanguageChoice = {
  language: CookLanguageCode
  choose: (language: CookLanguageCode) => void
  /** Undefined while loading, and for English. */
  translation?: CookTranslation
  words?: TranslatedCookWords
  /** It is being made, by this or another tab. */
  making: boolean
  error?: string
  /** Makes or updates the translation (the owner's button). */
  make: () => void
  retry: () => void
}

/** Cook mode's language for one recipe. Choosing one only reads what is there; only `make` spends credits. */
export function useCookLanguage(recipeId: number): CookLanguageChoice {
  const [language, setLanguage] = useState(savedCookLanguage)
  const [loaded, setLoaded] = useState<Loaded | null>(null)
  const [requested, setRequested] = useState<CookLanguageCode | null>(null)
  const [attempt, setAttempt] = useState(0)
  const current = loaded?.language === language ? loaded : null
  const running = current?.translation?.running ?? false
  const voiceComing = current?.translation?.voice.status === 'MAKING'

  useEffect(() => {
    if (language === 'en') return
    let active = true
    Promise.all([CookTranslationApi.get(recipeId, language), loadWords(language)])
      .then(([translation, words]) => { if (active) setLoaded({ language, translation, words }) })
      .catch((error: unknown) => { if (active) setLoaded({ language, error: errorMessage(error, 'This language couldn’t be loaded') }) })
    return () => { active = false }
  }, [recipeId, language, attempt])

  // Made by another tab, or by a request this page lost touch with, or its voice is on its way: look again until it is there.
  useEffect(() => {
    if (!(running || voiceComing) || requested === language) return
    const timer = window.setTimeout(() => setAttempt((count) => count + 1), CHECK_EVERY_MS)
    return () => window.clearTimeout(timer)
  }, [running, voiceComing, requested, language, loaded])

  const make = () => {
    if (requested) return
    setRequested(language)
    CookTranslationApi.make(recipeId, language)
      .then((translation) => {
        creditsChanged()
        setLoaded((before) => (before?.language === language ? { ...before, translation, error: undefined } : before))
      })
      .catch((error: unknown) => {
        // Without an answer the server may still be working on it: reading it again tells.
        if (error instanceof NetworkError) setAttempt((count) => count + 1)
        else setLoaded((before) => (before?.language === language ? { ...before, error: errorMessage(error, 'The translation didn’t work') } : before))
      })
      .finally(() => setRequested(null))
  }

  return {
    language,
    choose: (next) => {
      saveCookLanguage(next)
      setLanguage(next)
    },
    translation: current?.translation,
    words: current?.words,
    making: running || requested === language,
    error: current?.error,
    make,
    retry: () => {
      setLoaded(null)
      setAttempt((count) => count + 1)
    },
  }
}
