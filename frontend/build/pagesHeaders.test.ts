import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { apiOrigin, mediaOriginFor, originOf, renderPagesHeaders } from './pagesHeaders.ts'

describe('Pages _headers', () => {
  it('takes the origin of an absolute API base URL', () => {
    expect(apiOrigin('https://api.example.in/api/v1')).toBe('https://api.example.in')
    expect(apiOrigin('/api/v1')).toBe('')
    expect(apiOrigin(undefined)).toBe('')
    expect(originOf('https://media.example.in/')).toBe('https://media.example.in')
  })

  it('puts the API origin into the CSP', () => {
    const csp = "connect-src 'self' __API_ORIGIN__ https://api.razorpay.com; img-src 'self' __API_ORIGIN__"
    expect(renderPagesHeaders(csp, 'https://api.example.in/api/v1')).toBe(
      "connect-src 'self' https://api.example.in https://api.razorpay.com; img-src 'self' https://api.example.in",
    )
    expect(renderPagesHeaders(csp, '/api/v1')).toBe("connect-src 'self' https://api.razorpay.com; img-src 'self'")
  })

  it('puts the media origin into img-src', () => {
    const csp = "img-src 'self' __API_ORIGIN__ __MEDIA_ORIGIN__ https://*.razorpay.com"
    expect(renderPagesHeaders(csp, 'https://api.example.in/api/v1', 'https://media.example.in/')).toBe(
      "img-src 'self' https://api.example.in https://media.example.in https://*.razorpay.com",
    )
    expect(renderPagesHeaders(csp, 'https://api.example.in/api/v1', undefined)).toBe(
      "img-src 'self' https://api.example.in https://*.razorpay.com",
    )
  })

  it('leaves no placeholder in the real _headers file', () => {
    const template = readFileSync('public/_headers', 'utf8') // vitest runs from frontend/
    expect(template).toContain('__MEDIA_ORIGIN__')
    const rendered = renderPagesHeaders(template, 'https://api.example.in/api/v1', 'https://media.example.in')
    expect(rendered).not.toMatch(/__[A-Z_]+__/)
    expect(rendered).toMatch(/img-src [^;]*https:\/\/media\.example\.in/)
  })

  it('accepts photos on the API host (no-card default) without a duplicate CSP entry', () => {
    const origin = mediaOriginFor('production', 'https://api.example.in/api/v1', 'https://api.example.in')
    expect(origin).toBe('https://api.example.in')
    expect(renderPagesHeaders("img-src 'self' __API_ORIGIN__ __MEDIA_ORIGIN__ data:", 'https://api.example.in/api/v1', origin)).toBe(
      "img-src 'self' https://api.example.in data:",
    )
  })

  describe('VITE_MEDIA_ORIGIN guard', () => {
    const api = 'https://api.example.in/api/v1'

    it('is required for a production build with an absolute API URL', () => {
      expect(() => mediaOriginFor('production', api, undefined)).toThrow(/must be set/)
      expect(() => mediaOriginFor('production', api, '   ')).toThrow(/must be set/)
    })

    it('is optional for local and relative-API builds', () => {
      expect(mediaOriginFor('production', '/api/v1', undefined)).toBe('')
      expect(mediaOriginFor('production', undefined, '')).toBe('')
      expect(mediaOriginFor('development', api, undefined)).toBe('')
    })

    it('trims and accepts a bare https origin', () => {
      expect(mediaOriginFor('production', api, ' https://media.example.in ')).toBe('https://media.example.in')
      expect(mediaOriginFor('production', api, 'https://media.example.in/')).toBe('https://media.example.in')
      expect(mediaOriginFor('production', api, 'https://media.example.in:8443')).toBe('https://media.example.in:8443')
    })

    it.each([
      'http://media.example.in',
      'https://*.example.in',
      'https://media.example.in/photos',
      'https://media.example.in; script-src *',
      'https://media.example.in https://evil.example',
      'media.example.in',
      'https://user@media.example.in',
      'https://media.example.in?x=1',
    ])('rejects %s', (value) => {
      expect(() => mediaOriginFor('production', api, value)).toThrow(/bare https origin/)
    })
  })
})
