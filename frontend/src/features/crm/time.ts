// Date helpers for CRM sheets and the visits week (Asia/Kolkata, UTC+05:30, no DST).
const IST_OFFSET_MS = 330 * 60_000
const DAY = 86_400_000

/** Wall-clock parts of `d` in Asia/Kolkata, as a Date whose UTC fields hold them. */
const istWall = (d: Date) => new Date(d.getTime() + IST_OFFSET_MS)
/** Converts IST wall-clock (y, m, d, h, min) to the real instant. */
const fromIstWall = (y: number, m: number, d: number, h = 0, min = 0) => new Date(Date.UTC(y, m, d, h, min) - IST_OFFSET_MS)

/** Start (Monday 00:00 IST) of the week containing `d`, shifted by `offsetWeeks`. */
export function weekStart(d: Date = new Date(), offsetWeeks = 0): Date {
  const w = istWall(d)
  const back = (w.getUTCDay() + 6) % 7
  return fromIstWall(w.getUTCFullYear(), w.getUTCMonth(), w.getUTCDate() - back + offsetWeeks * 7)
}
export const addDays = (d: Date, days: number) => new Date(d.getTime() + days * DAY)

/** 00:00 IST of the day containing `d`. */
export function dayStart(d: Date = new Date()): Date {
  const w = istWall(d)
  return fromIstWall(w.getUTCFullYear(), w.getUTCMonth(), w.getUTCDate())
}

/** Value for <input type="datetime-local"> (IST wall-clock). */
export function toLocalInput(iso: string | Date): string {
  const w = istWall(typeof iso === 'string' ? new Date(iso) : iso)
  return w.toISOString().slice(0, 16)
}
/** <input type="datetime-local"> value (IST wall-clock) → ISO instant; undefined when empty/invalid. */
export function fromLocalInput(value: string): string | undefined {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(value)
  if (!m) return undefined
  return fromIstWall(+m[1]!, +m[2]! - 1, +m[3]!, +m[4]!, +m[5]!).toISOString()
}

export interface QuickPick {
  label: string
  at: Date
}
/** Follow-up quick picks (screens/crm.md): Later today 6 PM · Tomorrow 10 AM · In 3 days · Next week. */
export function quickPicks(now: Date = new Date()): QuickPick[] {
  const w = istWall(now)
  const at = (days: number, h: number) => fromIstWall(w.getUTCFullYear(), w.getUTCMonth(), w.getUTCDate() + days, h)
  const picks: QuickPick[] = []
  if (at(0, 18).getTime() > now.getTime() + 15 * 60_000) picks.push({ label: 'Later today 6 PM', at: at(0, 18) })
  picks.push({ label: 'Tomorrow 10 AM', at: at(1, 10) }, { label: 'In 3 days', at: at(3, 10) }, { label: 'Next week', at: at(7, 10) })
  return picks
}
