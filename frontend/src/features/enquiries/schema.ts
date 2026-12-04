import { z } from 'zod'

export const enquiryFormSchema = z.object({
  name: z.string().trim().min(2, 'Enter your name').max(100, 'Name is too long'),
  phone: z.string().regex(/^[6-9]\d{9}$/, 'Enter a valid 10-digit mobile number'),
  message: z.string().trim().max(1000, 'Message can be at most 1000 characters'),
})

export type EnquiryForm = z.infer<typeof enquiryFormSchema>
