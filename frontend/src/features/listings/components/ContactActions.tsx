import { useLocation, useNavigate } from 'react-router'
import { loginPath, useAuth } from '@/features/auth'
import { ApiError } from '@/shared/api/http'
import { errorMessage } from '@/shared/lib/errors'
import { Button, cx } from '@/shared/ui'
import { useRevealContact } from '../api'
import { APP_NAME } from '@/shared/config/brand'

interface Props {
  publicId: string
  title: string
  disabled: boolean
  onEnquire: () => void
  layout: 'bar' | 'stack'
}

/** Call · WhatsApp · Enquire. Phone is revealed via the API (login required per contract). */
export function ContactActions({ publicId, title, disabled, onEnquire, layout }: Props) {
  const reveal = useRevealContact(publicId)
  const { status } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()

  async function open(kind: 'call' | 'whatsapp') {
    // Contract: contact reveal is for logged-in users only.
    if (status !== 'authenticated') {
      navigate(loginPath(location.pathname))
      return
    }
    try {
      const contact = await reveal.mutateAsync()
      const digits = (contact.phone ?? '').replace(/\D/g, '').slice(-10)
      if (!digits) return
      if (kind === 'call') {
        window.location.href = `tel:+91${digits}`
      } else {
        const text = encodeURIComponent(`Hi, I'm interested in ${title} on ${APP_NAME}`)
        window.open(`https://wa.me/91${digits}?text=${text}`, '_blank', 'noopener')
      }
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) navigate(loginPath(location.pathname))
    }
  }

  return (
    <div className="flex flex-col gap-2">
      <div className={cx('grid gap-2', layout === 'bar' ? 'grid-cols-3' : 'grid-cols-1')}>
        <Button variant="secondary" disabled={disabled} loading={reveal.isPending} onClick={() => void open('call')}>
          📞 Call
        </Button>
        <Button variant="whatsapp" disabled={disabled || reveal.isPending} onClick={() => void open('whatsapp')}>
          WhatsApp
        </Button>
        <Button disabled={disabled} onClick={onEnquire}>
          Enquire
        </Button>
      </div>
      {reveal.error && !(reveal.error instanceof ApiError && reveal.error.status === 401) && (
        <p role="alert" className="text-meta text-danger-600">
          {errorMessage(reveal.error)}
        </p>
      )}
    </div>
  )
}
