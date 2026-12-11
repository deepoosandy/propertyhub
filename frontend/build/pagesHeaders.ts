/**
 * Cloudflare Pages `_headers` (docs/deploy.md): `public/_headers` names the API origin as
 * `__API_ORIGIN__` and the photo origin as `__MEDIA_ORIGIN__`; the build replaces them with the
 * origin of `VITE_API_BASE_URL` (e.g. https://api.example.in) and of `VITE_MEDIA_ORIGIN` (the R2
 * bucket's custom domain, e.g. https://media.example.in). A relative or missing value adds no origin.
 */
export const API_ORIGIN_PLACEHOLDER = '__API_ORIGIN__'
export const MEDIA_ORIGIN_PLACEHOLDER = '__MEDIA_ORIGIN__'

/** Origin of an absolute http(s) URL; '' for relative or missing values. */
export function originOf(url: string | undefined): string {
  if (!url || !/^https?:\/\//i.test(url)) return ''
  return new URL(url).origin
}

export const apiOrigin = originOf

/** Bare https origin: scheme + host[:port]; one trailing slash is tolerated and dropped. */
const BARE_HTTPS_ORIGIN = /^https:\/\/[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*(?::\d{1,5})?\/?$/i

/**
 * The photo origin for the CSP. A production Pages build (mode production with an absolute
 * VITE_API_BASE_URL) fails without VITE_MEDIA_ORIGIN; any value set must be a bare https origin
 * (no wildcard, path, space or ';', which could widen or break the CSP).
 */
export function mediaOriginFor(mode: string, apiBaseUrl: string | undefined, raw: string | undefined): string {
  const value = (raw ?? '').trim()
  if (!value) {
    if (mode === 'production' && originOf(apiBaseUrl?.trim())) {
      throw new Error('VITE_MEDIA_ORIGIN must be set for a production build (e.g. https://media.example.in)')
    }
    return ''
  }
  if (!BARE_HTTPS_ORIGIN.test(value)) {
    throw new Error(`VITE_MEDIA_ORIGIN must be a bare https origin like https://media.example.in, got: ${value}`)
  }
  return new URL(value).origin
}

function fill(template: string, placeholder: string, origin: string): string {
  return template.replaceAll(` ${placeholder}`, origin ? ` ${origin}` : '').replaceAll(placeholder, origin)
}

export function renderPagesHeaders(
  template: string,
  apiBaseUrl: string | undefined,
  mediaOrigin?: string | undefined,
): string {
  const api = originOf(apiBaseUrl)
  const media = originOf(mediaOrigin)
  // Photos on the API host (default: api.<domain>/media) need no second entry.
  return fill(fill(template, API_ORIGIN_PLACEHOLDER, api), MEDIA_ORIGIN_PLACEHOLDER, media === api ? '' : media)
}
