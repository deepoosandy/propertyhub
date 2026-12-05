import { useInfiniteQuery, useMutation } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { Enquiry, EnquiryInput, EnquiryPage, OtpRequestResult } from '@/shared/api/types'

export function useRequestEnquiryOtp() {
  return useMutation({
    mutationFn: (phone10: string) =>
      http<OtpRequestResult>('/auth/otp/request', {
        method: 'POST',
        body: { phone: `+91${phone10}`, purpose: 'ENQUIRY' },
      }),
  })
}

export function useCreateEnquiry(publicId: string) {
  return useMutation({
    mutationFn: (input: EnquiryInput) =>
      http<Enquiry>(`/properties/${encodeURIComponent(publicId)}/enquiries`, { method: 'POST', body: input }),
  })
}

/** Owner inbox (`received`) or the buyer's "Enquiries sent", newest first (API order), 20 per page. */
export function useEnquiryInbox(box: 'received' | 'sent') {
  return useInfiniteQuery({
    queryKey: ['me', 'enquiries', box],
    queryFn: ({ signal, pageParam }) => http<EnquiryPage>(`/me/enquiries/${box}`, { query: { page: pageParam, size: 20 }, signal }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
  })
}
