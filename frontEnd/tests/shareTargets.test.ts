import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { recipeShareText, shareTargets } from '../src/shared/components/share/shareTargets.ts'

const content = {
  url: 'https://share.example/s/r/abc_DEF-123',
  title: 'Dal & Rice',
  text: 'Try this recipe: Dal & Rice 🍳',
}

describe('share targets', () => {
  it('encodes the link and text for every network', () => {
    const targets = shareTargets(content)
    const byChannel = Object.fromEntries(targets.map(target => [target.channel, target.href]))

    assert.equal(byChannel.whatsapp, `https://wa.me/?text=${encodeURIComponent(`${content.text} ${content.url}`)}`)
    assert.equal(byChannel.facebook, `https://www.facebook.com/sharer/sharer.php?u=${encodeURIComponent(content.url)}`)
    assert.ok(byChannel.x.includes(`url=${encodeURIComponent(content.url)}`))
    assert.ok(byChannel.reddit.includes('title=Dal%20%26%20Rice'))
    assert.ok(byChannel.email.startsWith('mailto:?subject=Dal%20%26%20Rice&body='))
    for (const href of Object.values(byChannel)) {
      assert.ok(!href.includes(' '), `unencoded space in ${href}`)
      assert.ok(!href.includes('& '), `unencoded ampersand in ${href}`)
    }
  })

  it('offers Pinterest only with a picture', () => {
    assert.ok(!shareTargets(content).some(target => target.channel === 'pinterest'))
    const withImage = shareTargets({ ...content, imageUrl: 'https://img.example/dal.png' })
    const pin = withImage.find(target => target.channel === 'pinterest')
    assert.ok(pin)
    assert.ok(pin.href.includes(`media=${encodeURIComponent('https://img.example/dal.png')}`))
  })

  it('keeps email last', () => {
    const targets = shareTargets({ ...content, imageUrl: 'x' })
    assert.equal(targets.at(-1)?.channel, 'email')
  })

  it('writes the share line from the recipe name', () => {
    assert.equal(recipeShareText('  Paneer Tikka '), 'Try this recipe: Paneer Tikka 🍳')
    assert.equal(recipeShareText(''), 'Try this recipe 🍳')
  })
})
