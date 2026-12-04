import type { Role, UserProfile } from '@/shared/api/types'

export const hasRole = (user: UserProfile | null, role: Role) => !!user?.roles?.includes(role)
