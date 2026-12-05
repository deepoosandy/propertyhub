import { ApiError, NetworkError } from '@/shared/api/http'
import type { Problem } from '@/shared/api/types'
import { errorMessage, fieldErrors } from './errors'

const validation = (errors: Problem['errors']) =>
  new ApiError(400, { type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED', errors })

it('turns VALIDATION_FAILED errors[] into one readable sentence per field', () => {
  const e = validation([
    { field: 'title', code: 'SIZE', message: 'size must be between 10 and 150' },
    { field: 'title', code: 'NOT_BLANK', message: 'must not be blank' },
    { field: 'area.value', code: 'REQUIRED' },
    { field: 'floorNumber', code: 'TYPE_MISMATCH' },
    { field: 'page', code: 'MAX_RESULT_WINDOW', message: 'page * size must be at most 10000' },
    { field: 'q', code: 'WEIRD', message: 'q must have at least 3 non-blank characters' },
  ])
  expect(errorMessage(e)).toBe(
    'Title is too short or too long. Area is required. Floor number has an invalid value. ' +
      "That's too far down the list. Narrow your filters to see more. Search text: q must have at least 3 non-blank characters",
  )
  expect(fieldErrors(e, { title: 'Listing title' }).title).toBe('Listing title is too short or too long.')
})

it('prefers feature codes, then falls back by status', () => {
  expect(errorMessage(validation([]))).toBe('Some details are invalid. Please check and try again.')
  expect(errorMessage(validation([{ field: 'q' }]), { VALIDATION_FAILED: 'Custom' })).toBe('Custom')
  expect(errorMessage(new ApiError(404))).toBe('This page or listing no longer exists.')
  expect(errorMessage(new NetworkError('x'))).toMatch(/offline/)
})
