// Moderation reason codes from the contract (ModerationDecision.reasonCode, provisional list).
// No endpoint lists them yet, so labels live here; unknown codes fall back to a readable form.
export const REJECTION_REASONS = [
  ['INCOMPLETE_DETAILS', 'Incomplete details'],
  ['POOR_PHOTOS', 'Poor or missing photos'],
  ['DUPLICATE_LISTING', 'Duplicate listing'],
  ['MISLEADING_PRICE', 'Misleading price'],
  ['WRONG_LOCATION', 'Wrong location'],
  ['PROHIBITED_CONTENT', 'Prohibited content'],
  ['OTHER', 'Other'],
] as const

export type RejectionReason = (typeof REJECTION_REASONS)[number][0]

export function reasonLabel(code: string | undefined): string {
  if (!code) return 'No reason given'
  const known = REJECTION_REASONS.find(([c]) => c === code)
  return known ? known[1] : code.charAt(0) + code.slice(1).toLowerCase().replaceAll('_', ' ')
}
