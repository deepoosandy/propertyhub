// Only the city slug is remembered (no personal data).
const KEY = 'ph.lastCity'

export const lastCity = {
  get: (): string | null => {
    try {
      return localStorage.getItem(KEY)
    } catch {
      return null
    }
  },
  set: (slug: string) => {
    try {
      localStorage.setItem(KEY, slug)
    } catch {
      /* storage unavailable (private mode) — ignore */
    }
  },
}
