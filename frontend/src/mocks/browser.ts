import { setupWorker } from 'msw/browser'
import { handlers } from './handlers'
import { unbuiltHandlers } from './unbuilt'

/** Full mock API (`VITE_USE_MOCKS=true`). */
export const startFullMocks = () => setupWorker(...handlers).start({ onUnhandledFrame: 'bypass' })

/** Real backend + MSW only for endpoints the backend lacks (`VITE_MOCK_UNBUILT=true`); all else passes through. */
export const startUnbuiltMocks = () =>
  setupWorker(...unbuiltHandlers({ trustAnyBearer: true })).start({ onUnhandledFrame: 'bypass', quiet: true })
