import { createContext, useContext } from 'react'
import type { AuthTokens, UserProfile } from '@/shared/api/types'

export type AuthStatus = 'loading' | 'anonymous' | 'authenticated'

export interface AuthState {
  status: AuthStatus
  user: UserProfile | null
  signIn: (tokens: AuthTokens) => void
  signOut: () => Promise<void>
  setUser: (user: UserProfile) => void
}

export const AuthContext = createContext<AuthState | null>(null)

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside <AuthProvider>')
  return ctx
}
