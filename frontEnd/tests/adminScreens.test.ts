import { describe, it } from 'node:test'
import assert from 'node:assert/strict'
import type { PictureState } from '../src/features/admin/catalog/adminCatalogApi.ts'
import { failureText, NO_PICTURE_JOBS, withPictures } from '../src/features/admin/catalog/pictureJobs.ts'
import { MAX_CREDIT_CHANGE, parseCreditAmount } from '../src/features/admin/users/creditAmount.ts'

const picture = (resourceId: number, status: PictureState['status'], more: Partial<PictureState> = {}): PictureState => ({
  resourceId, status, outcome: null, imageUrl: null, failureReason: null, ...more,
})

describe('catalog pictures', () => {
  it('follows a picture from asked to ready', () => {
    const asked = withPictures(NO_PICTURE_JOBS, [picture(1, 'QUEUED'), picture(2, 'QUEUED')])
    assert.deepEqual(asked.making, [1, 2])
    const later = withPictures(asked, [picture(1, 'GENERATING'), picture(2, 'READY', { imageUrl: 'https://images.test/2.png' })])
    assert.deepEqual(later.making, [1])
    assert.equal(later.failed.size, 0)
  })

  it('keeps the oldest first, so they are looked at first', () => {
    const jobs = withPictures(withPictures(NO_PICTURE_JOBS, [picture(3, 'QUEUED'), picture(1, 'QUEUED')]), [picture(3, 'GENERATING'), picture(7, 'QUEUED')])
    assert.deepEqual(jobs.making, [3, 1, 7])
  })

  it('says why one failed, until it is tried again', () => {
    const failed = withPictures(NO_PICTURE_JOBS, [picture(1, 'FAILED', { failureReason: 'InsufficientCreditsException: Not enough credits' })])
    assert.deepEqual(failed.making, [])
    assert.equal(failed.failed.get(1), 'The picture couldn’t be made. Not enough credits')
    assert.equal(withPictures(failed, [picture(1, 'QUEUED')]).failed.size, 0)
  })

  it('has a text without a reason too', () => {
    assert.equal(failureText(null), 'The picture couldn’t be made.')
    assert.equal(failureText('TimeoutException'), 'The picture couldn’t be made.')
  })
})

describe('parseCreditAmount', () => {
  it('takes whole numbers up to the limit', () => {
    assert.equal(parseCreditAmount(' 50 '), 50)
    assert.equal(parseCreditAmount(String(MAX_CREDIT_CHANGE)), MAX_CREDIT_CHANGE)
  })

  it('refuses everything else', () => {
    for (const text of ['', '0', '-5', '2.5', '1e3', 'ten', String(MAX_CREDIT_CHANGE + 1)]) assert.equal(parseCreditAmount(text), null, text)
  })
})
