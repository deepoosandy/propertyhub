// Buying plans and add-ons (docs/design/screens/checkout.md): API calls, cache refresh and error copy.
import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { Checkout, CheckoutConfirmation, CheckoutRequest, FeatureResult, PaymentResult, PaymentSimulation, PropertySummaryPage } from '@/shared/api/types'
import { subscriptionKeys } from './api'

export const purchaseApi = {
  checkout: (body: CheckoutRequest) => http<Checkout>('/subscriptions/checkout', { method: 'POST', body }),
  confirm: (paymentId: string, body: CheckoutConfirmation) =>
    http<PaymentResult>(`/subscriptions/checkout/${encodeURIComponent(paymentId)}/confirm`, { method: 'POST', body }),
  /** Read-only status of one of my payments (detects a payment settled by the webhook). */
  payment: (paymentId: string, signal?: AbortSignal) => http<PaymentResult>(`/subscriptions/payments/${encodeURIComponent(paymentId)}`, { signal }),
  simulate: (paymentId: string, outcome: PaymentSimulation['outcome']) =>
    http<PaymentResult>(`/dev/payments/${encodeURIComponent(paymentId)}/simulate`, { method: 'POST', body: { outcome } satisfies PaymentSimulation }),
  feature: (propertyId: string) => http<FeatureResult>(`/me/properties/${encodeURIComponent(propertyId)}/feature`, { method: 'POST' }),
}

/** Everything a purchase can change: plan and usage, plans, search results (featured first), my listings, listing details. */
export function refreshAfterPurchase(qc: QueryClient) {
  return Promise.all([
    qc.invalidateQueries({ queryKey: subscriptionKeys.mine() }),
    qc.invalidateQueries({ queryKey: ['plans'] }),
    qc.invalidateQueries({ queryKey: ['search'] }),
    qc.invalidateQueries({ queryKey: ['me', 'properties'] }),
    qc.invalidateQueries({ queryKey: ['property'] }),
  ])
}

/** My ACTIVE listings for the featured boost picker. */
export function useMyActiveListings(enabled: boolean) {
  return useQuery({
    queryKey: ['me', 'properties', 'ACTIVE', 'feature-picker'],
    queryFn: ({ signal }) => http<PropertySummaryPage>('/me/properties', { query: { status: 'ACTIVE', size: 50 }, signal }),
    enabled,
  })
}

/** Broker monthly featured allowance (POST /me/properties/{id}/feature). */
export function useFeatureWithAllowance() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (propertyId: string) => purchaseApi.feature(propertyId),
    onSuccess: () => refreshAfterPurchase(qc),
  })
}

/** Problem code → copy (checkout.md). FEATURED_LIMIT_REACHED has its own message with a link. */
export const PURCHASE_ERRORS: Record<string, string> = {
  PLAN_NOT_AVAILABLE: "This plan isn't available for your account.",
  PLAN_NOT_PURCHASABLE: 'This plan is free; there is nothing to buy.',
  PLAN_NOT_FOUND: 'This plan is no longer on offer.',
  LISTING_NOT_FOUND: 'This listing no longer exists.',
  LISTING_NOT_ACTIVE: 'Only a live listing can be featured.',
  ALREADY_FEATURED: 'This listing is already featured.',
  PAYMENT_GATEWAY_UNAVAILABLE: 'Payments are not available right now. Nothing was charged; please try again in a few minutes.',
  PAYMENT_SIGNATURE_INVALID: "We couldn't verify this payment. If money was taken it will be refunded; please contact support.",
  PAYMENT_NOT_FOUND: "We couldn't find this payment. Please start again.",
  RATE_LIMITED: 'Too many attempts. Please wait a minute and try again.',
}

export const SCRIPT_ERROR = "Couldn't open the payment window. Check your connection and try again."
