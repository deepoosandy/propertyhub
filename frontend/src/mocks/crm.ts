// Mock broker CRM (/crm/*, REQ-003). In-memory per broker phone, seeded on first access.
// Mirrors the backend rules: VERIFIED BROKER gate (403 codes), any stage move, LOST needs a
// configured reason, one live lead per phone (409 LEAD_DUPLICATE + leadId), archive, follow-ups,
// site visits (NEW/CONTACTED → SITE_VISIT_SCHEDULED), dashboard counts. Contract-shaped only.
import { delay, http, HttpResponse } from 'msw'
import type { components } from '@/shared/api/generated/schema'
import { currentUser } from './auth'
import { cities, properties, toSummary } from './data'
import { effectivePlan } from './plans'

type S = components['schemas']
type Lead = S['Lead']
type LeadStage = S['LeadStage']
type Activity = S['LeadActivity']
type FollowUp = S['FollowUp']
type SiteVisit = S['SiteVisit']

const API = '/api/v1'
const STAGES: LeadStage[] = ['NEW', 'CONTACTED', 'SITE_VISIT_SCHEDULED', 'NEGOTIATION', 'WON', 'LOST']
export const MOCK_LOST_REASONS = [
  'BUDGET_MISMATCH',
  'BOUGHT_ELSEWHERE',
  'NOT_INTERESTED',
  'NOT_REACHABLE',
  'LOCATION_MISMATCH',
  'OTHER',
]
const HOUR = 3_600_000
const DAY = 24 * HOUR

const problem = (status: number, code: string, title: string, extra: Record<string, unknown> = {}) =>
  HttpResponse.json({ type: 'about:blank', title, status, code, ...extra }, { status })

interface Store {
  leads: Lead[]
  activities: Record<string, Activity[]> // leadId → newest first
  followUps: FollowUp[]
  visits: SiteVisit[]
}

let stores = new Map<string, Store>()
let seq = 0
const id = (prefix: string) => `01JMOCK${prefix}${String(++seq).padStart(26 - 7 - prefix.length, '0')}`

export function resetMockCrm() {
  stores = new Map()
  seq = 0
}

const iso = (ms: number) => new Date(ms).toISOString()

function seed(): Store {
  const now = Date.now()
  const lucknow = cities[0]
  const balrampur = cities[1]
  const active = properties.filter((p) => p.status === 'ACTIVE').slice(0, 3).map(toSummary)
  const store: Store = { leads: [], activities: {}, followUps: [], visits: [] }
  const add = (l: Partial<Lead> & { contactName: string; contactPhone: string }, ageDays: number) => {
    const lead: Lead = {
      id: id('LEAD'),
      source: 'ENQUIRY',
      stage: 'NEW',
      city: lucknow,
      interestedProperties: [],
      createdAt: iso(now - ageDays * DAY),
      lastActivityAt: iso(now - ageDays * DAY),
      archived: false,
      version: 0,
      ...l,
    }
    store.leads.push(lead)
    store.activities[lead.id] = [
      { id: id('ACT'), type: 'NOTE', body: 'Is the price negotiable?', createdAt: lead.createdAt, enquiryId: id('ENQ') },
    ]
    return lead
  }
  const rahul = add(
    { contactName: 'Rahul Srivastava', contactPhone: '+919876543210', interestedProperties: active.slice(0, 1),
      requirement: { transactionType: 'SALE', propertyTypes: ['APARTMENT'], bedrooms: [3], budgetMax: 9_500_000, localities: ['Gomti Nagar'] } },
    2,
  )
  const priya = add({ contactName: 'Priya Mishra', contactPhone: '+919811122233', stage: 'CONTACTED', interestedProperties: active.slice(1, 2) }, 5)
  add({ contactName: 'Amit Verma', contactPhone: '+919822233344', source: 'MANUAL', stage: 'NEGOTIATION', city: balrampur }, 12)
  add({ contactName: 'Sana Khan', contactPhone: '+919833344455', source: 'REFERRAL' }, 1)
  add({ contactName: 'Vikas Gupta', contactPhone: '+919844455566', stage: 'LOST', lostReason: 'BUDGET_MISMATCH' }, 20)
  add({ contactName: 'Neha Singh', contactPhone: '+919855566677', stage: 'WON', source: 'WALK_IN' }, 30)
  const followUp = (lead: Lead, dueAt: number, note: string) => {
    const f: FollowUp = { id: id('FU'), leadId: lead.id, leadName: lead.contactName, dueAt: iso(dueAt), note, status: 'PENDING', createdAt: iso(now - DAY) }
    store.followUps.push(f)
  }
  followUp(rahul, now - 3 * HOUR, 'Call after office hours')
  followUp(priya, now + 2 * HOUR, 'Share brochure')
  const visit: SiteVisit = {
    id: id('SV'), leadId: priya.id, leadName: priya.contactName, leadPhone: priya.contactPhone, property: active[1],
    scheduledAt: iso(now + 4 * HOUR), status: 'SCHEDULED', note: 'Bring keys', createdAt: iso(now - DAY),
  }
  store.visits.push(visit)
  store.leads.forEach((l) => syncNext(store, l))
  return store
}

function syncNext(store: Store, lead: Lead) {
  const due = store.followUps
    .filter((f) => f.leadId === lead.id && f.status === 'PENDING')
    .map((f) => f.dueAt)
    .sort()[0]
  if (due) lead.nextFollowUpAt = due
  else delete lead.nextFollowUpAt
}

const openLeads = (store: Store) => store.leads.filter((l) => !l.archived && l.stage !== 'WON' && l.stage !== 'LOST').length

/** Open CRM leads of a verified broker (not WON/LOST, not archived); seeds their CRM like the gate does. */
export function mockOpenLeadCount(phone: string): number {
  if (!stores.has(phone)) stores.set(phone, seed())
  return openLeads(stores.get(phone)!)
}

/** The gate: a VERIFIED broker gets their store; otherwise a 401/403 Problem response. */
function gate(request: Request): Store | Response {
  const user = currentUser(request)
  if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
  if (!user.roles?.includes('BROKER')) return problem(403, 'CRM_ACCESS_DENIED', 'The CRM is not available to this account')
  const status = user.brokerProfile?.verificationStatus ?? 'UNVERIFIED'
  if (status !== 'VERIFIED')
    return problem(403, 'CRM_BROKER_NOT_VERIFIED', 'The CRM is available to verified brokers', { verificationStatus: status })
  const key = user.phone!
  if (!stores.has(key)) stores.set(key, seed())
  return stores.get(key)!
}

const log = (store: Store, lead: Lead, a: Omit<Activity, 'id' | 'createdAt'>) => {
  const entry: Activity = { id: id('ACT'), createdAt: new Date().toISOString(), ...a }
  store.activities[lead.id] = [entry, ...(store.activities[lead.id] ?? [])]
  lead.lastActivityAt = entry.createdAt
  return entry
}

const page = <T,>(items: T[], url: URL) => {
  const p = Number(url.searchParams.get('page') ?? 0)
  const size = Math.min(Number(url.searchParams.get('size') ?? 20), 50)
  return { page: p, size, totalItems: items.length, totalPages: Math.ceil(items.length / size), items: items.slice(p * size, p * size + size) }
}

const endOfToday = () => {
  const d = new Date()
  d.setHours(24, 0, 0, 0)
  return d.getTime()
}

// Backend rule (CrmPropertyRule): ACTIVE, own, enquired or already interested listings; anything
// else, unknown ids included, is the same 400 PROPERTY_NOT_ALLOWED. The mock has no posters, so
// "own" is not modelled.
const notAllowed = () =>
  problem(400, 'PROPERTY_NOT_ALLOWED', 'Pick an active listing, one of your own listings or one the lead enquired about')
const allowedListing = (publicId: string, lead?: Lead) => {
  const p = properties.find((x) => x.id === publicId)
  if (!p) return undefined
  return p.status === 'ACTIVE' || !!lead?.interestedProperties?.some((x) => x.id === publicId) ? p : undefined
}
const blank = (s?: string) => s !== undefined && s.trim() === ''
const DETAIL_CAP = 50

const normalize = (phone: string) => {
  const digits = phone.replace(/\D/g, '').replace(/^91(?=\d{10}$)/, '')
  return /^[6-9]\d{9}$/.test(digits) ? `+91${digits}` : null
}

const findLead = (store: Store, leadId: string) => store.leads.find((l) => l.id === leadId)

export const crmHandlers = [
  http.get(`${API}/crm/leads`, async ({ request }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const url = new URL(request.url)
    const sp = url.searchParams
    const now = Date.now()
    const eod = endOfToday()
    const q = sp.get('q')?.trim().toLowerCase()
    const digits = q?.replace(/\D/g, '').replace(/^91(?=\d{10}$)/, '')
    const archived = sp.get('archived') === 'true'
    let items = store.leads.filter((l) => l.archived === archived)
    if (sp.get('stage')) items = items.filter((l) => l.stage === sp.get('stage'))
    if (sp.get('source')) items = items.filter((l) => l.source === sp.get('source'))
    if (sp.get('city')) items = items.filter((l) => l.city?.slug === sp.get('city'))
    if (q) items = items.filter((l) => l.contactName?.toLowerCase().includes(q) || (!!digits && digits.length >= 3 && l.contactPhone.includes(digits)))
    const due = sp.get('followUpDue')
    const t = (l: Lead) => (l.nextFollowUpAt ? Date.parse(l.nextFollowUpAt) : null)
    if (due === 'OVERDUE') items = items.filter((l) => t(l) !== null && t(l)! < now)
    if (due === 'TODAY') items = items.filter((l) => t(l) !== null && t(l)! >= now && t(l)! < eod)
    if (due === 'UPCOMING') items = items.filter((l) => t(l) !== null && t(l)! >= eod)
    const sort = sp.get('sort') ?? 'NEXT_FOLLOW_UP'
    items = [...items].sort((a, b) =>
      sort === 'CREATED'
        ? b.createdAt.localeCompare(a.createdAt)
        : sort === 'LAST_ACTIVITY'
          ? (b.lastActivityAt ?? '').localeCompare(a.lastActivityAt ?? '')
          : (t(a) ?? Infinity) - (t(b) ?? Infinity),
    )
    return HttpResponse.json(page(items, url))
  }),

  http.post(`${API}/crm/leads`, async ({ request }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const body = (await request.json()) as S['LeadInput']
    if (blank(body.contactName) || (body.source as string | undefined) === 'ENQUIRY')
      return problem(400, 'VALIDATION_FAILED', 'Request validation failed')
    if (body.interestedPropertyIds?.some((pid) => !allowedListing(pid))) return notAllowed()
    const phone = normalize(body.contactPhone ?? '')
    if (!phone) return problem(400, 'INVALID_PHONE', 'Phone number is not valid')
    const city = cities.find((c) => c.slug === body.city)
    if (!city) return problem(400, 'CITY_NOT_FOUND', 'Unknown city')
    const existing = store.leads.find((l) => !l.archived && l.contactPhone === phone)
    if (existing) return problem(409, 'LEAD_DUPLICATE', 'You already have a lead for this number', { leadId: existing.id })
    const limit = effectivePlan(currentUser(request)!).plan.maxOpenLeads
    if (limit !== undefined && openLeads(store) >= limit) return problem(409, 'LEAD_LIMIT_REACHED', 'Open lead limit reached', { limit })
    const now = new Date().toISOString()
    const lead: Lead = {
      id: id('LEAD'),
      contactName: body.contactName.trim(),
      contactPhone: phone,
      contactEmail: body.contactEmail,
      source: body.source ?? 'MANUAL',
      stage: 'NEW',
      city,
      requirement: body.requirement,
      notes: body.notes,
      interestedProperties: properties.filter((p) => body.interestedPropertyIds?.includes(p.id!)).map(toSummary),
      createdAt: now,
      lastActivityAt: now,
      archived: false,
      version: 0,
    }
    store.leads.unshift(lead)
    store.activities[lead.id] = []
    return HttpResponse.json(lead, { status: 201 })
  }),

  http.get(`${API}/crm/leads/:id`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    const activities = store.activities[lead.id] ?? []
    const detail: S['LeadDetail'] = {
      ...lead,
      enquiries: activities
        .filter((a) => a.enquiryId)
        .map((a) => ({ id: a.enquiryId, property: lead.interestedProperties?.[0], buyerName: lead.contactName,
          buyerPhone: lead.contactPhone, message: a.body, channel: 'FORM', createdAt: a.createdAt, leadId: lead.id })),
      activities: activities.slice(0, 20),
      followUps: store.followUps.filter((f) => f.leadId === lead.id).sort((a, b) => b.dueAt.localeCompare(a.dueAt)).slice(0, DETAIL_CAP),
      siteVisits: store.visits.filter((v) => v.leadId === lead.id).sort((a, b) => b.scheduledAt.localeCompare(a.scheduledAt)).slice(0, DETAIL_CAP),
    }
    return HttpResponse.json(detail)
  }),

  http.patch(`${API}/crm/leads/:id`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    if (lead.archived) return problem(409, 'LEAD_ARCHIVED', 'This lead is archived')
    const body = (await request.json()) as S['LeadUpdate']
    if (blank(body.contactName)) return problem(400, 'VALIDATION_FAILED', 'Request validation failed')
    if (body.interestedPropertyIds?.some((pid) => !allowedListing(pid, lead))) return notAllowed()
    if (body.version !== lead.version) return problem(409, 'VERSION_CONFLICT', 'The lead was changed by someone else')
    if (body.stage !== 'LOST' && (body.lostReason || body.lostNote))
      return problem(400, 'INVALID_UPDATE', 'lostReason and lostNote go with stage LOST')
    if (body.stage === 'LOST' && !body.lostReason) return problem(400, 'LOST_REASON_REQUIRED', 'Choose why the lead was lost')
    if (body.stage === 'LOST' && !MOCK_LOST_REASONS.includes(body.lostReason!))
      return problem(400, 'INVALID_LOST_REASON', 'Unknown lost reason')
    if (body.contactPhone) {
      const phone = normalize(body.contactPhone)
      if (!phone) return problem(400, 'INVALID_PHONE', 'Phone number is not valid')
      const other = store.leads.find((l) => l !== lead && !l.archived && l.contactPhone === phone)
      if (other) return problem(409, 'LEAD_DUPLICATE', 'You already have a lead for this number', { leadId: other.id })
      lead.contactPhone = phone
    }
    if (body.city) {
      const city = cities.find((c) => c.slug === body.city)
      if (!city) return problem(400, 'CITY_NOT_FOUND', 'Unknown city')
      lead.city = city
    }
    if (body.contactName) lead.contactName = body.contactName.trim()
    if (body.contactEmail !== undefined) lead.contactEmail = body.contactEmail || undefined
    if (body.requirement) lead.requirement = body.requirement
    if (body.notes !== undefined) lead.notes = body.notes || undefined
    if (body.interestedPropertyIds)
      lead.interestedProperties = properties.filter((p) => body.interestedPropertyIds!.includes(p.id!)).map(toSummary)
    if (body.stage && (body.stage !== lead.stage || body.stage === 'LOST')) {
      log(store, lead, { type: 'STAGE_CHANGE', fromStage: lead.stage, toStage: body.stage, lostReason: body.lostReason, body: body.lostNote })
      lead.stage = body.stage
      lead.lostReason = body.stage === 'LOST' ? body.lostReason : undefined
      lead.lostNote = body.stage === 'LOST' ? body.lostNote : undefined
    }
    lead.version += 1
    return HttpResponse.json(lead)
  }),

  http.post(`${API}/crm/leads/:id/archive`, async ({ request, params }) => {
    await delay(100)
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    if (!lead.archived) {
      lead.archived = true
      store.followUps.filter((f) => f.leadId === lead.id && f.status === 'PENDING').forEach((f) => (f.status = 'CANCELLED'))
      store.visits.filter((v) => v.leadId === lead.id && v.status === 'SCHEDULED').forEach((v) => (v.status = 'CANCELLED'))
      delete lead.nextFollowUpAt
    }
    return new HttpResponse(null, { status: 204 })
  }),

  http.post(`${API}/crm/leads/:id/unarchive`, async ({ request, params }) => {
    await delay(100)
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    const other = store.leads.find((l) => l !== lead && !l.archived && l.contactPhone === lead.contactPhone)
    if (lead.archived && other) return problem(409, 'LEAD_DUPLICATE', 'You already have a lead for this number', { leadId: other.id })
    lead.archived = false
    return new HttpResponse(null, { status: 204 })
  }),

  http.get(`${API}/crm/leads/:id/activities`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    return HttpResponse.json(page(store.activities[lead.id] ?? [], new URL(request.url)))
  }),

  http.post(`${API}/crm/leads/:id/activities`, async ({ request, params }) => {
    await delay(100)
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    if (lead.archived) return problem(409, 'LEAD_ARCHIVED', 'This lead is archived')
    const body = (await request.json()) as S['LeadActivityInput']
    if (body.type === 'NOTE' && !body.body?.trim()) return problem(400, 'ACTIVITY_BODY_REQUIRED', 'A note needs text')
    return HttpResponse.json(log(store, lead, { type: body.type, body: body.body?.trim() || undefined }), { status: 201 })
  }),

  http.post(`${API}/crm/leads/:id/follow-ups`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    if (lead.archived) return problem(409, 'LEAD_ARCHIVED', 'This lead is archived')
    const body = (await request.json()) as S['FollowUpInput']
    if (Date.parse(body.dueAt) <= Date.now()) return problem(400, 'TIME_IN_PAST', 'Pick a time in the future')
    const f: FollowUp = { id: id('FU'), leadId: lead.id, leadName: lead.contactName, dueAt: body.dueAt, note: body.note,
      status: 'PENDING', createdAt: new Date().toISOString() }
    store.followUps.push(f)
    log(store, lead, { type: 'FOLLOW_UP', body: body.note, followUpId: f.id })
    syncNext(store, lead)
    return HttpResponse.json(f, { status: 201 })
  }),

  http.patch(`${API}/crm/follow-ups/:id`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const f = store.followUps.find((x) => x.id === params.id)
    if (!f) return problem(404, 'FOLLOW_UP_NOT_FOUND', 'Follow-up not found')
    const body = (await request.json()) as S['FollowUpUpdate']
    if (body.status && body.dueAt) return problem(400, 'INVALID_UPDATE', 'Send either status or dueAt, not both')
    if (!body.status && !body.dueAt && body.note === undefined) return problem(400, 'INVALID_UPDATE', 'Nothing to update')
    if (f.status !== 'PENDING') return problem(409, 'FOLLOW_UP_CLOSED', 'This follow-up is already closed')
    if (body.dueAt && Date.parse(body.dueAt) <= Date.now()) return problem(400, 'TIME_IN_PAST', 'Pick a time in the future')
    const now = new Date().toISOString()
    if (body.status === 'DONE') Object.assign(f, { status: 'DONE', outcomeNote: body.note, completedAt: now })
    else if (body.status === 'CANCELLED') Object.assign(f, { status: 'CANCELLED', completedAt: now })
    else if (body.dueAt) Object.assign(f, { dueAt: body.dueAt, note: body.note ?? f.note })
    else f.note = body.note
    const lead = findLead(store, f.leadId)!
    log(store, lead, { type: 'FOLLOW_UP', body: body.note, followUpId: f.id })
    syncNext(store, lead)
    return HttpResponse.json(f)
  }),

  http.post(`${API}/crm/leads/:id/site-visits`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const lead = findLead(store, params.id as string)
    if (!lead) return problem(404, 'LEAD_NOT_FOUND', 'Lead not found')
    if (lead.archived) return problem(409, 'LEAD_ARCHIVED', 'This lead is archived')
    const body = (await request.json()) as S['SiteVisitInput']
    if (Date.parse(body.scheduledAt) <= Date.now()) return problem(400, 'TIME_IN_PAST', 'Pick a time in the future')
    const listing = body.propertyId ? allowedListing(body.propertyId, lead) : undefined
    if (body.propertyId && !listing) return notAllowed()
    const v: SiteVisit = { id: id('SV'), leadId: lead.id, leadName: lead.contactName, leadPhone: lead.contactPhone,
      property: listing ? toSummary(listing) : undefined, scheduledAt: body.scheduledAt, status: 'SCHEDULED',
      note: body.note, createdAt: new Date().toISOString() }
    store.visits.push(v)
    log(store, lead, { type: 'VISIT', body: body.note, siteVisitId: v.id })
    if (lead.stage === 'NEW' || lead.stage === 'CONTACTED') {
      log(store, lead, { type: 'STAGE_CHANGE', fromStage: lead.stage, toStage: 'SITE_VISIT_SCHEDULED', siteVisitId: v.id })
      lead.stage = 'SITE_VISIT_SCHEDULED'
      lead.version += 1
    }
    return HttpResponse.json(v, { status: 201 })
  }),

  http.get(`${API}/crm/site-visits`, async ({ request }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const sp = new URL(request.url).searchParams
    const from = Date.parse(sp.get('from') ?? '')
    const to = Date.parse(sp.get('to') ?? '')
    if (Number.isNaN(from) || Number.isNaN(to) || to <= from || to - from > 62 * DAY)
      return problem(400, 'INVALID_RANGE', 'to must be after from and at most 62 days later')
    const items = store.visits
      .filter((v) => Date.parse(v.scheduledAt) >= from && Date.parse(v.scheduledAt) < to)
      .sort((a, b) => a.scheduledAt.localeCompare(b.scheduledAt))
    return HttpResponse.json(items)
  }),

  http.patch(`${API}/crm/site-visits/:id`, async ({ request, params }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const v = store.visits.find((x) => x.id === params.id)
    if (!v) return problem(404, 'SITE_VISIT_NOT_FOUND', 'Site visit not found')
    const body = (await request.json()) as S['SiteVisitUpdate']
    if (body.status && body.scheduledAt) return problem(400, 'INVALID_UPDATE', 'Send either status or scheduledAt, not both')
    if (!body.status && !body.scheduledAt) return problem(400, 'INVALID_UPDATE', 'Nothing to update')
    if (body.feedbackRating && body.status !== 'COMPLETED') return problem(400, 'INVALID_UPDATE', 'feedbackRating goes with status COMPLETED')
    if (v.status !== 'SCHEDULED') return problem(409, 'SITE_VISIT_CLOSED', 'This site visit is already closed')
    if (body.scheduledAt && Date.parse(body.scheduledAt) <= Date.now()) return problem(400, 'TIME_IN_PAST', 'Pick a time in the future')
    if (body.status) Object.assign(v, { status: body.status, outcomeNote: body.outcomeNote, feedbackRating: body.feedbackRating })
    else v.scheduledAt = body.scheduledAt!
    log(store, findLead(store, v.leadId)!, { type: 'VISIT', body: body.outcomeNote, siteVisitId: v.id })
    return HttpResponse.json(v)
  }),

  http.get(`${API}/crm/dashboard`, async ({ request }) => {
    await delay()
    const store = gate(request)
    if (store instanceof Response) return store
    const now = Date.now()
    const eod = endOfToday()
    const sod = eod - DAY
    const monday = new Date(sod)
    monday.setDate(monday.getDate() - ((monday.getDay() + 6) % 7))
    const live = store.leads.filter((l) => !l.archived)
    const next = (l: Lead) => (l.nextFollowUpAt ? Date.parse(l.nextFollowUpAt) : null)
    const visits = store.visits.filter((v) => v.status !== 'CANCELLED').map((v) => Date.parse(v.scheduledAt))
    const stageCounts = Object.fromEntries(STAGES.map((s) => [s, live.filter((l) => l.stage === s).length])) as S['CrmDashboard']['stageCounts']
    const dashboard: S['CrmDashboard'] = {
      newLeads: live.filter((l) => Date.parse(l.createdAt) >= now - 7 * DAY).length,
      followUpsDueToday: live.filter((l) => next(l) !== null && next(l)! >= now && next(l)! < eod).length,
      overdueFollowUps: live.filter((l) => next(l) !== null && next(l)! < now).length,
      visitsToday: visits.filter((t) => t >= sod && t < eod).length,
      visitsThisWeek: visits.filter((t) => t >= monday.getTime() && t < monday.getTime() + 7 * DAY).length,
      activeListings: properties.filter((p) => p.status === 'ACTIVE').length > 0 ? 3 : 0,
      stageCounts,
    }
    return HttpResponse.json(dashboard)
  }),
]

/**
 * Mock of the backend upsert "enquiry → the poster's lead" (REQ-003): joins the poster's live lead for
 * the buyer phone or creates a NEW ENQUIRY lead. `log: false` only looks up / creates without a timeline entry.
 */
export function mockLeadForEnquiry(
  posterPhone: string,
  buyer: { name?: string; phone: string; message?: string; enquiryId?: string },
  property?: S['PropertySummary'],
  log = true,
): string {
  if (!stores.has(posterPhone)) stores.set(posterPhone, seed())
  const store = stores.get(posterPhone)!
  let lead = store.leads.find((l) => !l.archived && l.contactPhone === buyer.phone)
  const now = new Date().toISOString()
  if (!lead) {
    lead = {
      id: id('LEAD'), contactName: buyer.name, contactPhone: buyer.phone, source: 'ENQUIRY', stage: 'NEW',
      city: property?.city, interestedProperties: property ? [property] : [], createdAt: now, lastActivityAt: now, archived: false, version: 0,
    }
    store.leads.unshift(lead)
    store.activities[lead.id] = []
  } else if (property && !lead.interestedProperties?.some((p) => p.id === property.id)) {
    lead.interestedProperties = [...(lead.interestedProperties ?? []), property]
  }
  if (log) {
    const entry: Activity = { id: id('ACT'), type: 'NOTE', body: buyer.message, createdAt: now, enquiryId: buyer.enquiryId }
    store.activities[lead.id] = [entry, ...(store.activities[lead.id] ?? [])]
    lead.lastActivityAt = now
  }
  return lead.id
}
