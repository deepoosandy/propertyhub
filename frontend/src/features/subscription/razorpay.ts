// Razorpay Checkout (ADR-011): the script is loaded lazily, only when the user taps Pay. No npm dependency.
// Payment ids and signatures are passed straight to the confirm call and never logged.

export const RAZORPAY_SCRIPT = 'https://checkout.razorpay.com/v1/checkout.js'
/** Key of the local profile's simulated gateway: the web skips Razorpay and offers the dev simulate endpoint. */
export const FAKE_GATEWAY_KEY = 'rzp_test_fake'

export interface RazorpaySuccess {
  razorpay_payment_id: string
  razorpay_order_id: string
  razorpay_signature: string
}

export interface RazorpayOptions {
  key: string
  order_id: string
  amount: number
  currency: string
  name: string
  description: string
  prefill?: { contact?: string }
  theme?: { color: string }
  handler: (response: RazorpaySuccess) => void
  modal?: { ondismiss?: () => void }
}

interface RazorpayInstance {
  open: () => void
  on: (event: 'payment.failed', cb: () => void) => void
}
type RazorpayCtor = new (options: RazorpayOptions) => RazorpayInstance

declare global {
  interface Window {
    Razorpay?: RazorpayCtor
  }
}

let loading: Promise<RazorpayCtor> | undefined

/** Injects the Checkout script once; rejects (and allows a retry) when it cannot load. */
export function loadRazorpay(): Promise<RazorpayCtor> {
  if (window.Razorpay) return Promise.resolve(window.Razorpay)
  loading ??= new Promise<RazorpayCtor>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = RAZORPAY_SCRIPT
    script.async = true
    script.onload = () => (window.Razorpay ? resolve(window.Razorpay) : reject(new Error('Razorpay unavailable')))
    script.onerror = () => {
      script.remove()
      reject(new Error('Razorpay script failed to load'))
    }
    document.head.appendChild(script)
  }).catch((e: unknown) => {
    loading = undefined
    throw e
  })
  return loading
}

export type RazorpayOutcome = { ok: true; response: RazorpaySuccess } | { ok: false }

/** Opens Checkout; resolves with the handler fields, or `ok: false` when the user closes it without paying. */
export async function payWithRazorpay(options: Omit<RazorpayOptions, 'handler' | 'modal'>): Promise<RazorpayOutcome> {
  const Razorpay = await loadRazorpay()
  return new Promise((resolve) => {
    const rzp = new Razorpay({
      ...options,
      handler: (response) => resolve({ ok: true, response }),
      // A failed attempt keeps Checkout open for another try; closing it ends the attempt.
      modal: { ondismiss: () => resolve({ ok: false }) },
    })
    rzp.open()
  })
}
