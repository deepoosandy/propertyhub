import { useAuth } from '@/features/auth'
import { formatPhone, phoneDigits } from '@/shared/lib/format'
import { Button, cx, PhoneIcon } from '@/shared/ui'
import { useContactLog } from '../api'
import { APP_NAME } from '@/shared/config/brand'

interface Props {
  leadId: string
  name: string
  phone: string
  /** Called after the dialer / WhatsApp opens (e.g. to offer "How did it go?"). */
  onContact?: (kind: 'CALL' | 'WHATSAPP') => void
  compact?: boolean
  className?: string
}

/** Call / WhatsApp for a lead: logs the activity (fire-and-forget), then opens tel: / wa.me. */
export function ContactButtons({ leadId, name, phone, onContact, compact, className }: Props) {
  const log = useContactLog()
  const { user } = useAuth()
  const digits = phoneDigits(phone)
  const label = name || formatPhone(phone)

  function open(kind: 'CALL' | 'WHATSAPP') {
    log(leadId, kind)
    if (kind === 'CALL') {
      window.location.href = `tel:+91${digits}`
    } else {
      const me = user?.fullName?.trim()
      const text = `Hi ${name || ''}, this is ${me || 'your broker'} from ${APP_NAME} regarding your property enquiry.`
      window.open(`https://wa.me/91${digits}?text=${encodeURIComponent(text.replace(/\s+,/, ','))}`, '_blank', 'noopener')
    }
    onContact?.(kind)
  }

  return (
    <div className={cx('flex gap-2', className)}>
      <Button variant="secondary" className={cx(compact ? 'px-3' : 'flex-1')} aria-label={`Call ${label}`} onClick={() => open('CALL')}>
        <PhoneIcon className="size-4" /> {!compact && 'Call'}
      </Button>
      <Button variant="whatsapp" className={cx(compact ? 'px-3' : 'flex-1')} aria-label={`WhatsApp ${label}`} onClick={() => open('WHATSAPP')}>
        {compact ? 'WA' : 'WhatsApp'}
      </Button>
    </div>
  )
}
