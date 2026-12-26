import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { actionVerbOf, deriveStepTitle, joinSubjects, UNTITLED_STEP } from '../src/features/recipe-tool/model/stepTitle.ts'

describe('deriveStepTitle', () => {
  it('names what the instruction annotates, in its order', () => {
    assert.equal(deriveStepTitle({ actionName: 'Chop', description: 'Cut the @[Onion](ingredient:107) into small pieces.' }), 'Chop onion')
    assert.equal(deriveStepTitle({
      actionName: 'Mix / Combine',
      description: 'Combine the @[Sauce](prepared:2:s) with the @[spice blend](ingredient:custom:spice blend).',
    }), 'Mix sauce and spice blend')
  })

  it('names what is cooked, not what goes with it, when the instruction says it in plain words', () => {
    const title = (actionName: string, description: string) => deriveStepTitle({ actionName, description })
    assert.equal(title('Cook', 'Cook the rinsed rice with the @[Water](ingredient:1) for 15 minutes.'), 'Cook rinsed rice')
    assert.equal(title('Season', 'In a large bowl, season the curry with @[Salt](ingredient:2).'), 'Season curry')
    assert.equal(title('Serve', 'Serve the curry over @[Rice](ingredient:3).'), 'Serve curry')
    // The linked name itself is worked on, or the words only say where or belong to another action.
    assert.equal(title('Stir', 'Stir in the @[Green Peas](ingredient:4).'), 'Stir green peas')
    assert.equal(title('Boil', 'Fill a large pot with @[Water](ingredient:1).'), 'Boil water')
    assert.equal(title('Season', 'Taste the curry and adjust the @[Salt](ingredient:2).'), 'Season with salt')
  })

  it('does not name the liquid something cooks in', () => {
    const title = (actionName: string, description: string) => deriveStepTitle({ actionName, description })
    assert.equal(title('Boil', 'Boil @[Egg](ingredient:5) in the @[Water](ingredient:1).'), 'Boil egg')
    assert.equal(title('Cook', 'Drain the rice and cook with @[Water](ingredient:1).'), 'Cook')
    assert.equal(title('Simmer', 'Pour in the @[Vegetable Stock](ingredient:6) and simmer.'), 'Simmer')
    assert.equal(title('Add', 'Add @[Salt](ingredient:2) and @[Water](ingredient:1).'), 'Add salt and water')
  })

  it('names what is seasoned or garnished, else what it is done with', () => {
    const title = (actionName: string, description: string) => deriveStepTitle({ actionName, description })
    assert.equal(title('Season', 'Sprinkle @[Salt](ingredient:2) over the @[Peeled Eggs](step:a).'), 'Season peeled eggs')
    assert.equal(title('Season', 'Taste and adjust the @[Salt](ingredient:2) and @[Black Pepper](ingredient:7).'), 'Season with salt and black pepper')
    assert.equal(title('Garnish', 'Finish with the @[Chopped Herbs](prepared:2:c).'), 'Garnish with chopped herbs')
    assert.equal(deriveStepTitle({ actionName: 'Season', description: '', ingredients: ['salt'] }), 'Season with salt')
  })

  it('uses live names when they resolve', () => {
    const title = deriveStepTitle({
      actionName: 'Heat',
      description: 'Add the @[chicken](prepared:2:c) and cook for 5 minutes.',
      resolveLabel: () => 'Marinated Chicken',
    })
    assert.equal(title, 'Heat marinated chicken')
  })

  it('falls back to what the step works on when the instruction names nothing', () => {
    assert.equal(deriveStepTitle({ actionName: 'Fry', description: 'Fry until golden.', subjects: ['onion', 'Onion', 'garlic'] }), 'Fry onion and garlic')
    assert.equal(deriveStepTitle({ actionName: 'Simmer', description: 'Simmer gently.' }), 'Simmer')
    assert.equal(deriveStepTitle({ actionName: 'Control heat', description: 'Turn off the heat and rest.' }), 'Turn off the heat')
    assert.equal(deriveStepTitle({ actionName: 'fold over', description: 'Fold it.' }), 'Fold over')
  })

  it('shortens a long list', () => {
    const add = (...subjects: string[]) => deriveStepTitle({ actionName: 'Add', description: '', subjects })
    assert.equal(add('cumin', 'turmeric', 'chili'), 'Add cumin, turmeric and chili')
    assert.equal(add('cumin', 'turmeric', 'coriander', 'chili'), 'Add cumin, turmeric and 2 more')
    assert.equal(add('Kashmiri chili powder', 'turmeric powder', 'coriander powder'), 'Add Kashmiri chili powder, turmeric powder and 1 more')
  })

  it('without an action, uses the first clause of the instruction', () => {
    assert.equal(deriveStepTitle({ actionName: '', description: 'Rest the @[dough](ingredient:custom:dough), covered, for 10 minutes.' }), 'Rest the dough')
    assert.equal(deriveStepTitle({ actionName: '', description: '' }), UNTITLED_STEP)
  })

  it('helpers', () => {
    assert.equal(actionVerbOf('Mix / Combine'), 'Mix')
    assert.equal(actionVerbOf('Temper (Tadka)'), 'Temper')
    assert.equal(joinSubjects([]), '')
    assert.equal(joinSubjects(['a']), 'a')
  })
})
