import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { hindiCookWords } from '../../packages/core/src/recipe/cooklanguage/hi.ts'
import { teluguCookWords } from '../../packages/core/src/recipe/cooklanguage/te.ts'
import { stepAmountTexts, translatedAmount, translatedName } from '../../packages/core/src/recipe/cooklanguage/translatedAmounts.ts'
import { withoutClosingFiller } from '../../packages/core/src/recipe/walkthrough/narration/spokenText.ts'
import { startTimer } from '../../packages/core/src/recipe/walkthrough/cookTimers.ts'

type Entry = { id: string }
const catalogs = JSON.parse(readFileSync(new URL('../src/shared/catalog/stepCatalogs.data.json', import.meta.url), 'utf8')) as
  Record<'units' | 'preparationStyles' | 'flameLevels' | 'durationUnits', Entry[]>
const texts = { 'name:onion': { name: 'ఉల్లిపాయ' }, 'name:knob': { name: 'చిన్న ముక్క' } }
const idsOf = (entries: Entry[]) => entries.map(({ id }) => id).filter((id) => id !== 'custom').sort()

describe('cook mode words', () => {
  for (const [name, words] of [['Telugu', teluguCookWords], ['Hindi', hindiCookWords]] as const) {
    it(`${name} knows every unit, cut, heat level and time of the catalog`, () => {
      assert.deepEqual(Object.keys(words.units).sort(), idsOf(catalogs.units))
      assert.deepEqual(Object.keys(words.cuts).sort(), idsOf(catalogs.preparationStyles))
      assert.deepEqual(Object.keys(words.heat).sort(), idsOf(catalogs.flameLevels))
      assert.deepEqual(Object.keys(words.time).sort(), idsOf(catalogs.durationUnits))
    })
  }
})

describe('a translated voice', () => {
  it('says every word: the rules for English fillers cut nothing', () => {
    for (const script of ['ఉల్లిపాయలను వేయించండి. మీ ఉల్లిపాయలు సిద్ధం.', 'प्याज़ भूनें। आपका प्याज़ तैयार है।', 'प्याज़ भूनें. आपका प्याज़ तैयार है.']) {
      assert.deepEqual(withoutClosingFiller(script), { text: script, share: 1 })
    }
  })
})

describe('translated amounts', () => {
  it('keeps the recipe’s own numbers', () => {
    assert.equal(translatedAmount(teluguCookWords, texts, 1.5, 'cup'), '1½ కప్పు')
    assert.equal(translatedAmount(teluguCookWords, texts, 1.5, 'kg'), '1.5 కిలో')
    assert.equal(translatedAmount(teluguCookWords, texts, 2, 'piece'), '2')
    assert.equal(translatedAmount(teluguCookWords, texts, 2, 'custom', 'Knob'), '2 చిన్న ముక్క')
    assert.equal(translatedAmount(hindiCookWords, texts, null, 'to-taste'), 'स्वादानुसार')
    assert.equal(translatedAmount(hindiCookWords, texts, null, 'g'), '')
  })

  it('shows a name without a translation as it is', () => {
    assert.equal(translatedName(texts, ' Onion '), 'ఉల్లిపాయ')
    assert.equal(translatedName(texts, 'Sumac'), 'Sumac')
  })

  it('lists what a step takes, then its heat and time', () => {
    assert.deepEqual(stepAmountTexts(teluguCookWords, texts, {
      products: [{ name: 'నానబెట్టిన బియ్యం', stepNumber: 2 }],
      ingredients: [{ name: 'Onion', quantity: 2, unit: 'piece', styleId: 'finely-chopped' }],
      heatId: 'medium',
      customHeat: '',
      temperature: '',
      duration: { value: '8', unit: 'minutes' },
      interval: { value: '', unit: '' },
    }), ['నానబెట్టిన బియ్యం (స్టెప్ 2)', 'ఉల్లిపాయ 2 (సన్నగా తరిగినవి)', 'మధ్యస్థ మంట', '8 నిమి.'])
  })
})

describe('a timer started in another language', () => {
  it('keeps the words it rings with, and an English one is stored as before', () => {
    const timer = { stepId: '1:a', label: 'స్టెప్ 1', durationMs: 1000 }
    assert.equal(startTimer({}, { ...timer, doneText: 'స్టెప్ 1: టైమ్ అయిపోయింది' }, 0)['1:a'].doneText, 'స్టెప్ 1: టైమ్ అయిపోయింది')
    assert.equal('doneText' in startTimer({}, timer, 0)['1:a'], false)
  })
})
