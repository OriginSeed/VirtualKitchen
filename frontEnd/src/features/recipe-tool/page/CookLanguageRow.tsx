import { COOK_LANGUAGES } from '@vk/core/recipe/cooklanguage/cookWords'
import type { CookTranslation } from '@vk/core/types/cookTranslation'
import type { AddToMyRecipes } from './useAddToMyRecipes'
import type { CookLanguageChoice } from './useCookLanguage'

type CookLanguageRowProps = {
  choice: CookLanguageChoice
  /** The latest edits are saved; the server translates the saved recipe. */
  saved: boolean
  /** Readers of someone else's public recipe. */
  addToMyRecipes?: AddToMyRecipes | null
  /** Called before the reader's copy opens. */
  onLeave: () => void
}

/** English, Telugu or Hindi for Cook mode, and what to do when the recipe isn't in that language yet. */
export default function CookLanguageRow({ choice, saved, addToMyRecipes, onLeave }: CookLanguageRowProps) {
  return (
    <div className="cook-language">
      <div className="cook-prep-scale cook-language-options" role="group" aria-label="Cook mode language">
        {COOK_LANGUAGES.map(({ code, ownName }) => (
          <button
            key={code}
            type="button"
            lang={code}
            className={`cook-prep-scale-btn${choice.language === code ? ' is-active' : ''}`}
            aria-pressed={choice.language === code}
            onClick={() => choice.choose(code)}
          >
            {ownName}
          </button>
        ))}
      </div>
      <div aria-live="polite">
        <CookLanguageState choice={choice} saved={saved} addToMyRecipes={addToMyRecipes} onLeave={onLeave} />
      </div>
    </div>
  )
}

const costOf = (credits: number) => (credits > 0 ? ` · ${credits} ${credits === 1 ? 'credit' : 'credits'}` : '')

/** The words are there; their voice may still be on its way, or need another try. Cooking can start either way. */
function CookVoiceState({ choice, translation, name }: { choice: CookLanguageChoice; translation: CookTranslation; name?: string }) {
  const { voice, canCreate, credits } = translation
  if (voice.status === 'MAKING') {
    return <p className="cook-prep-note" role="status">The {name} voice is being made. You can start now; each step speaks once its voice is ready.</p>
  }
  if (voice.missing === 0 || !canCreate) return null
  return (
    <div className="cook-language-notice">
      <p>{choice.error ?? `${voice.missing} ${voice.missing === 1 ? 'step has' : 'steps have'} no ${name} voice yet.`}</p>
      <button type="button" className="vk-btn" disabled={choice.making} onClick={choice.make}>
        {choice.making ? 'Starting…' : `Add the voice${costOf(credits)}`}
      </button>
    </div>
  )
}

function CookLanguageState({ choice, saved, addToMyRecipes, onLeave }: CookLanguageRowProps) {
  const { language, translation, making, error } = choice
  const name = COOK_LANGUAGES.find(({ code }) => code === language)?.englishName
  if (language === 'en') return null
  if (!saved) return <p className="cook-prep-note">Your latest changes aren’t saved yet, so Cook mode opens in English for now.</p>
  if (making && translation?.status !== 'READY') return <p className="cook-prep-note" role="status">Translating to {name}… This can take a minute. You can also cook in English now.</p>
  if (!translation) {
    return error ? (
      <div className="cook-language-notice">
        <p>{error}</p>
        <button type="button" className="vk-btn" onClick={choice.retry}>Try again</button>
      </div>
    ) : <p className="cook-prep-note" role="status">Looking for the {name} version…</p>
  }
  if (translation.status === 'READY') return <CookVoiceState choice={choice} translation={translation} name={name} />

  const outdated = translation.status === 'OUTDATED'
  if (translation.canCreate) {
    const { changed, credits, voice } = translation
    return (
      <div className="cook-language-notice">
        {error && <p>{error}</p>}
        <p>
          {!outdated ? `This recipe isn’t in ${name} yet.`
            : changed > 0 ? `This recipe has changed. ${changed} ${changed === 1 ? 'step needs' : 'steps need'} an update in ${name}.`
              : `This recipe has changed. Some names need an update in ${name}.`}
          {voice.missing > 0 && ' The voice is included.'}
        </p>
        <button type="button" className="vk-btn vk-btn-primary" onClick={choice.make}>
          {outdated ? 'Update' : 'Show in'} {name}{costOf(credits)}
        </button>
      </div>
    )
  }

  const hasCopy = addToMyRecipes?.existingCopyId != null
  return (
    <div className="cook-language-notice">
      <p>
        {outdated ? `This recipe has changed since its ${name} version was made.` : `This recipe isn’t in ${name} yet.`}
        {addToMyRecipes && (hasCopy ? ` You can make it in ${name} in your own copy.` : ` Add it to your recipes to make it in ${name}.`)}
      </p>
      {addToMyRecipes && (
        <button
          type="button"
          className="vk-btn vk-btn-primary"
          disabled={addToMyRecipes.adding || addToMyRecipes.existingCopyId === undefined}
          onClick={() => {
            if (hasCopy) {
              onLeave()
              addToMyRecipes.openCopy()
            } else void addToMyRecipes.add().then(onLeave)
          }}
        >
          {hasCopy ? 'Open your copy' : addToMyRecipes.adding ? 'Adding…' : 'Add to my recipes'}
        </button>
      )}
    </div>
  )
}
