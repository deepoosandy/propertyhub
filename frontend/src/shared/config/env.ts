/**
 * API modes (see frontend/CLAUDE.md):
 * - `VITE_USE_MOCKS=true`: every endpoint is served by MSW (`src/mocks/handlers.ts`); no backend needed.
 * - otherwise with `VITE_MOCK_UNBUILT=true`: real backend via the Vite proxy; MSW serves only the
 *   endpoints the backend has not built yet (`src/mocks/unbuilt.ts`) and passes everything else through.
 * - both false: real backend only.
 * Mocks exist only in `vite dev`/tests (`import.meta.env.DEV`): a production build never enables them,
 * whatever the env vars say, and the MSW code is dropped from the bundle (see main.tsx, vite.config.ts).
 */
export const env = {
  apiBaseUrl: import.meta.env.VITE_API_BASE_URL ?? '/api/v1',
  useMocks: import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS === 'true',
  mockUnbuilt:
    import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS !== 'true' && import.meta.env.VITE_MOCK_UNBUILT === 'true',
} as const
