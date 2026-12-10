import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { apiOrigin, originOf, renderPagesHeaders } from './pagesHeaders.ts'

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
})
