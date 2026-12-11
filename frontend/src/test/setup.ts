import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { afterAll, afterEach, beforeAll } from 'vitest'
import { resetMockAdmin } from '@/mocks/admin'
import { resetMockAuth } from '@/mocks/auth'
import { resetMockListings } from '@/mocks/listings'
import { resetMockModeration } from '@/mocks/moderation'
import { resetMockCrm } from '@/mocks/crm'
import { resetMockEnquiries } from '@/mocks/enquiries'
import { resetMockNotifications } from '@/mocks/notifications'
import { resetMockPlans } from '@/mocks/plans'
import { resetMockShortlist } from '@/mocks/shortlist'
import { resetMockSubscription } from '@/mocks/subscription'
import { server } from '@/mocks/node'

// Lazy routes compile on first import in tests; allow for that.
configure({ asyncUtilTimeout: 3000 })

// jsdom lacks <dialog> methods.
HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
  this.open = true
}
HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
  this.open = false
}

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
afterEach(() => {
  cleanup()
  server.resetHandlers()
  localStorage.clear()
  resetMockAuth()
  resetMockAdmin()
  resetMockListings()
  resetMockModeration()
  resetMockShortlist()
  resetMockNotifications()
  resetMockCrm()
  resetMockEnquiries()
  resetMockPlans()
  resetMockSubscription()
  sessionStorage.clear()
})
afterAll(() => server.close())
