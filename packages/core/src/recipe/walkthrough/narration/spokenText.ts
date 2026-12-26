/**
 * What a narration doesn't need to say. Steps often end by announcing what the cook can see ("Your chopped onions are
 * ready."), which only holds up the next step. Pure, so it is unit-tested.
 */

/** "Your chopped onions are ready", "it is ready to stir into the soup", "you now have even cubes, ready to soak". */
const ANNOUNCES_READY = /^(?:and |so )?(?:now )?(?:your|the|this|these|it|it['’]s|they|they['’]re|everything|you(?: should)?(?: now)? have)\b[^.!?;:]*\bready\b[^.!?;:]*$/i
/** Says what to wait for ("ready when it has thickened"), so the cook needs to hear it. */
const NAMES_A_SIGN = /\b(?:when|once|until|if|unless|as soon as|after|before)\b/i
/** The dish itself is done: how a recipe ends, not a wait on the way there. */
const DISH_IS_DONE = /\bready to (?:serve|eat|enjoy)\b/i

const isFiller = (sentence: string) =>
  ANNOUNCES_READY.test(sentence) && !NAMES_A_SIGN.test(sentence) && !DISH_IS_DONE.test(sentence)

/**
 * A script without its closing filler, and how much of it (0 to 1, by length) is left: 1 when there is none. A script
 * that says nothing else stays as it is.
 */
export function withoutClosingFiller(script: string): { text: string; share: number } {
  const whole = script.replace(/\s+/g, ' ').trim()
  let text = whole
  for (;;) {
    // The last sentence, or what follows a semicolon.
    const start = Math.max(...['. ', '! ', '? ', '; '].map((end) => text.lastIndexOf(end)))
    if (start < 0 || !isFiller(text.slice(start + 2).replace(/[.!?]+$/, ''))) break
    text = text.slice(0, start + 1)
  }
  return { text: text.replace(/;$/, '.'), share: whole ? text.length / whole.length : 1 }
}
