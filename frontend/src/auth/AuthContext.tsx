import { createContext, useContext, useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import {
  clearStoredToken,
  getMe,
  getStoredToken,
  invalidateExercises,
  login as apiLogin,
  register as apiRegister,
  setStoredToken,
} from '../api/client'
import type { CurrentUser } from '../api/client'

interface AuthContextValue {
  user: CurrentUser | null
  loading: boolean
  login: (email: string, password: string) => Promise<void>
  register: (email: string, password: string) => Promise<void>
  logout: () => void
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<CurrentUser | null>(null)
  const [loading, setLoading] = useState(true)

  // Hydrate the session from a stored token on mount, so a page refresh
  // doesn't log the user out. `loading` must stay true until this resolves
  // (success, 401, or network error) — RequireAuth depends on that ordering.
  useEffect(() => {
    const token = getStoredToken()
    if (!token) {
      setLoading(false)
      return
    }

    getMe(token)
      .then((me) => setUser(me))
      .catch(() => {
        clearStoredToken()
        setUser(null)
      })
      .finally(() => setLoading(false))
  }, [])

  // Dismiss the static splash from index.html once the session check has resolved; kept for at least 600ms since page
  // start so it doesn't just flash on fast loads.
  useEffect(() => {
    if (loading) return
    const splash = document.getElementById('splash')
    if (!splash) return
    let remove = 0
    const hide = window.setTimeout(() => {
      splash.classList.add('splash-hide')
      remove = window.setTimeout(() => splash.remove(), 350)
    }, Math.max(0, 600 - performance.now()))
    return () => {
      window.clearTimeout(hide)
      window.clearTimeout(remove)
    }
  }, [loading])

  async function login(email: string, password: string) {
    const result = await apiLogin(email, password)
    invalidateExercises()
    setStoredToken(result.token)
    setUser({ id: result.id, email: result.email })
  }

  async function register(email: string, password: string) {
    const result = await apiRegister(email, password)
    invalidateExercises()
    setStoredToken(result.token)
    setUser({ id: result.id, email: result.email })
  }

  function logout() {
    clearStoredToken()
    invalidateExercises()
    setUser(null)
  }

  return (
    <AuthContext.Provider value={{ user, loading, login, register, logout }}>
      {children}
    </AuthContext.Provider>
  )
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider')
  }
  return context
}
