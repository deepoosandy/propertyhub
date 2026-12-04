import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import type { AuthTokens, UserProfile } from '@/shared/api/types'
import { tokenStore } from '@/shared/api/token'
import { authApi } from './api'
import { AuthContext, type AuthState, type AuthStatus } from './AuthContext'

/**
 * Session lives in memory. On load we try a silent refresh (HttpOnly cookie) to restore it.
 * Refreshes are single-flight (tokenStore.refresh), which also protects refresh-token
 * rotation from false "reuse" detection under React StrictMode double effects.
 */
/** The mounted provider's session setter. A refresh that resolves after a remount still lands here. */
let applySession: ((tokens: AuthTokens | null) => void) | null = null

tokenStore.setRefresher(async () => {
  try {
    const tokens = await authApi.refresh()
    applySession?.(tokens)
    return tokens.accessToken ?? null
  } catch {
    applySession?.(null)
    return null
  }
})

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const [status, setStatus] = useState<AuthStatus>('loading')
  const [user, setUser] = useState<UserProfile | null>(null)

  const apply = useCallback((tokens: AuthTokens | null) => {
    tokenStore.set(tokens?.accessToken ?? null)
    setUser(tokens?.user ?? null)
    setStatus(tokens?.accessToken ? 'authenticated' : 'anonymous')
  }, [])

  useEffect(() => {
    applySession = apply
    void tokenStore.refresh()
    return () => {
      if (applySession === apply) applySession = null
    }
  }, [apply])

  const value = useMemo<AuthState>(
    () => ({
      status,
      user,
      signIn: (tokens) => {
        apply(tokens)
        // Results like isShortlisted / contact access depend on who is asking.
        void queryClient.invalidateQueries()
      },
      signOut: async () => {
        try {
          await authApi.logout()
        } finally {
          apply(null)
          queryClient.clear()
        }
      },
      setUser,
    }),
    [status, user, apply, queryClient],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
