import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import { browserOf, buildFeedbackContext, deviceOf, osOf, screenshotProblem } from '../src/shared/feedback/feedbackInfo.ts'

const CHROME_WINDOWS = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36'
const EDGE = `${CHROME_WINDOWS} Edg/131.0`
const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1'
const ANDROID = 'Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36'

describe('feedback context', () => {
  it('names browser and OS families only', () => {
    assert.equal(browserOf(CHROME_WINDOWS), 'Chrome')
    assert.equal(browserOf(EDGE), 'Edge')
    assert.equal(browserOf(IPHONE), 'Safari')
    assert.equal(osOf(CHROME_WINDOWS), 'Windows')
    assert.equal(osOf(IPHONE), 'iOS')
    assert.equal(osOf(ANDROID), 'Android')
  })

  it('classifies devices', () => {
    assert.equal(deviceOf(390, IPHONE), 'phone')
    assert.equal(deviceOf(412, ANDROID), 'phone')
    assert.equal(deviceOf(1440, CHROME_WINDOWS), 'desktop')
    assert.equal(deviceOf(800, CHROME_WINDOWS), 'tablet')
  })

  it('drops the query and hash from the page and keeps the error short', () => {
    const context = buildFeedbackContext({
      path: '/kitchen/recipes/12/tool/editor?token=secret#step-3',
      userAgent: CHROME_WINDOWS,
      viewportWidth: 1440.4,
      viewportHeight: 900,
      theme: 'dark',
      recipeId: 12,
      error: `Boom\n${'x'.repeat(400)}`,
    })

    assert.equal(context.page, '/kitchen/recipes/12/tool/editor')
    assert.equal(context.viewport, '1440×900')
    assert.equal(context.recipeId, '12')
    assert.equal(context.theme, 'dark')
    assert.equal(context.error.length, 300)
    assert.ok(context.error.startsWith('Boom x'))
    assert.ok(!Object.values(context).some(value => value.includes('Mozilla')), 'never the raw user agent')
  })

  it('leaves out what it does not know', () => {
    const context = buildFeedbackContext({ path: '', userAgent: '', viewportWidth: 1200, viewportHeight: 800 })
    assert.deepEqual(Object.keys(context), ['page', 'browser', 'os', 'device', 'viewport'])
    assert.equal(context.page, '/')
  })

  it('checks screenshots like the backend does', () => {
    assert.equal(screenshotProblem({ type: 'image/png', size: 1000 }), null)
    assert.match(screenshotProblem({ type: 'image/gif', size: 1000 }) ?? '', /PNG, JPEG or WebP/)
    assert.match(screenshotProblem({ type: 'image/jpeg', size: 3 * 1024 * 1024 }) ?? '', /2 MB/)
  })
})
