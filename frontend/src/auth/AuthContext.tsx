import { createContext, useContext, useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import {
  clearStoredToken,
  invalidateExercises,
  login as apiLogin,
  onSessionExpired,
  register as apiRegister,
  restoreSession,
  setStoredToken,
  verifyEmail as apiVerifyEmail,
} from '../api/client'
import type { AuthResponse, CurrentUser } from '../api/client'

interface AuthContextValue {
  user: CurrentUser | null
  loading: boolean
  login: (email: string, password: string) => Promise<void>
  /** Logs the user in unless the backend asks for the address to be confirmed first. */
  register: (email: string, password: string) => Promise<{ verificationRequired: boolean; email: string }>
  verifyEmail: (token: string, password: string) => Promise<void>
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
    void restoreSession()
      .then((me) => {
        if (me) setUser(me)
      })
      .finally(() => setLoading(false))
  }, [])

  // The token itself is already cleared by authFetch; dropping the user makes RequireAuth redirect to /login.
  useEffect(() => onSessionExpired(() => setUser(null)), [])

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

  function startSession(result: AuthResponse) {
    invalidateExercises()
    setStoredToken(result.token)
    setUser({ id: result.id, email: result.email })
  }

  async function login(email: string, password: string) {
    startSession(await apiLogin(email, password))
  }

  async function register(email: string, password: string) {
    const result = await apiRegister(email, password)
    invalidateExercises()
    if ('token' in result) {
      startSession(result)
      return { verificationRequired: false, email: result.email }
    }
    return { verificationRequired: true, email: result.email }
  }

  async function verifyEmail(token: string, password: string) {
    startSession(await apiVerifyEmail(token, password))
  }

  function logout() {
    clearStoredToken()
    setUser(null)
  }

  return (
    <AuthContext.Provider value={{ user, loading, login, register, verifyEmail, logout }}>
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
