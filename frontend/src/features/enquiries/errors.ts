import { ApiError } from '@/shared/api/http'
import { errorMessage } from '@/shared/lib/errors'

// Codes from docs/api-contract.yaml (POST /properties/{publicId}/enquiries); others use the global copy.
export const ENQUIRY_ERRORS: Record<string, string> = {
  OTP_INVALID: 'That code is incorrect. Check the SMS and try again.',
  OTP_EXPIRED: 'This code has expired. Tap "Resend code" to get a new one.',
  OTP_ATTEMPTS_EXCEEDED: 'Too many wrong codes. Request a new code.',
  OTP_REQUIRED: 'Please verify your mobile number with a one-time code.',
  INVALID_PHONE: 'Enter a valid 10-digit mobile number.',
  PHONE_REQUIRED: 'Your account has no verified mobile number. Log in with your mobile number to send enquiries.',
  PHONE_NOT_VERIFIED: 'Your account has no verified mobile number. Log in with your mobile number to send enquiries.',
  OWN_LISTING_ENQUIRY: "This is your own listing, so you can't enquire about it.",
  LISTING_NOT_FOUND: 'This listing is no longer available.',
  RATE_LIMITED: 'Too many enquiries from this number right now. Please try again later.',
}

/** ENQUIRY_TOO_SOON: same phone + listing within 24 h; `Retry-After` gives the seconds left. */
export function enquiryError(error: unknown): string {
  if (error instanceof ApiError && error.code === 'ENQUIRY_TOO_SOON') {
    const hours = error.retryAfter ? Math.ceil(error.retryAfter / 3600) : undefined
    const when = hours === undefined ? 'later' : hours <= 1 ? 'in about an hour' : `in about ${hours} hours`
    return `You already enquired about this property today. You can send another ${when}.`
  }
  return errorMessage(error, ENQUIRY_ERRORS)
}
