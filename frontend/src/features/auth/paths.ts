export function loginPath(next: string) {
  return `/login?next=${encodeURIComponent(next)}`
}
