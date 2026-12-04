import { useMutation } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { Enquiry, EnquiryInput, OtpRequestResult } from '@/shared/api/types'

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
