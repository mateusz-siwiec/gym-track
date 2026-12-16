import { useState } from 'react'
import type { FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation, useNavigate } from 'react-router'
import { ApiError, resetPassword } from '../api/client'
import { useAuth } from '../auth/AuthContext'
import { AuthFeatures, AuthIntro } from '../components/AuthIntro'
import Topbar from '../components/Topbar'
import '../styles/page.css'
import { translateError } from '../utils/errors'
import type { ErrorInfo } from '../utils/errors'

export default function ResetPasswordPage() {
  // In the fragment, so the token never reaches server logs or a Referer header.
  const { hash } = useLocation()
  const token = new URLSearchParams(hash.slice(1)).get('token')
  // Keyed by token: opening another link in the same tab must not inherit the previous link's state.
  return <ResetPassword key={token} token={token} />
}

function ResetPassword({ token }: { token: string | null }) {
  const [password, setPassword] = useState('')
  const [error, setError] = useState<ErrorInfo | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [invalidLink, setInvalidLink] = useState(!token)
  const { logout } = useAuth()
  const navigate = useNavigate()
  const { t } = useTranslation()

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!token) return
    setError(null)
    setSubmitting(true)
    try {
      await resetPassword(token, password)
      // The reset invalidated every earlier session, including one stored in this browser.
      logout()
      navigate('/login', { replace: true, state: { passwordReset: true } })
    } catch (err) {
      if (err instanceof ApiError && err.code === 'INVALID_OR_EXPIRED_TOKEN') {
        setInvalidLink(true)
      } else {
        setError({ err, key: 'auth.resetPassword.failed' })
      }
      setSubmitting(false)
    }
  }

  return (
    <>
      <Topbar />
      <div className="page-shell">
        <div className="auth-stack">
          <AuthIntro />
          <main className="page-card">
            <h1>{t('auth.resetPassword.title')}</h1>
            {invalidLink ? (
              <>
                <p className="error-text" role="alert">
                  {t('auth.resetPassword.invalidLink')}
                </p>
                <p className="page-switch">
                  <Link to="/forgot-password">{t('auth.resetPassword.requestNew')}</Link>
                </p>
              </>
            ) : (
              <form onSubmit={handleSubmit}>
                <div className="field">
                  <label htmlFor="reset-password-password">{t('auth.resetPassword.password')}</label>
                  <input
                    id="reset-password-password"
                    type="password"
                    autoComplete="new-password"
                    minLength={8}
                    value={password}
                    onChange={(event) => setPassword(event.target.value)}
                    required
                  />
                </div>
                {error && <p className="error-text">{translateError(error.err, error.key)}</p>}
                <button type="submit" disabled={submitting} className="btn-primary">
                  {submitting ? t('auth.resetPassword.submitting') : t('auth.resetPassword.submit')}
                </button>
              </form>
            )}
            <p className="page-switch">
              <Link to="/login">{t('auth.backToLogin')}</Link>
            </p>
          </main>
          <AuthFeatures />
        </div>
      </div>
    </>
  )
}
