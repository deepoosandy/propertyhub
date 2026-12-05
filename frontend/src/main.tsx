import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { RouterProvider } from 'react-router/dom'
import { Providers } from '@/app/providers'
import { createQueryClient } from '@/app/queryClient'
import { createRouter } from '@/app/router'
import { env } from '@/shared/config/env'
import './index.css'

async function start() {
  // `import.meta.env.DEV` is a build-time constant: in `vite build` this branch and the MSW chunk
  // (mock OTP, mock admin numbers) are removed entirely.
  if (import.meta.env.DEV && (env.useMocks || env.mockUnbuilt)) {
    const mocks = await import('./mocks/browser')
    await (env.useMocks ? mocks.startFullMocks() : mocks.startUnbuiltMocks())
  }
  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <Providers client={createQueryClient()}>
        <RouterProvider router={createRouter()} />
      </Providers>
    </StrictMode>,
  )
}

void start()
