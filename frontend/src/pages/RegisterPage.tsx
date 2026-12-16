import { useState } from 'react'
import type { FormEvent } from 'react'
import { Trans, useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router'
import { useAuth } from '../auth/AuthContext'
import { AuthFeatures, AuthIntro } from '../components/AuthIntro'
import ResendVerificationButton from '../components/ResendVerificationButton'
import Topbar from '../components/Topbar'
import '../styles/page.css'
import { translateError } from '../utils/errors'
import type { ErrorInfo } from '../utils/errors'

export default function RegisterPage() {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<ErrorInfo | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [pendingEmail, setPendingEmail] = useState<string | null>(null)
  const { register } = useAuth()
  const navigate = useNavigate()
  const { t } = useTranslation()

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      const result = await register(email, password)
      if (result.verificationRequired) {
        setPassword('')
        setPendingEmail(result.email)
      } else {
        navigate('/')
      }
    } catch (err) {
      setError({ err, key: 'auth.registrationFailed' })
    } finally {
      setSubmitting(false)
    }
  }

  if (pendingEmail) {
    return (
      <>
        <Topbar />
        <div className="page-shell">
          <div className="auth-stack">
            <AuthIntro />
            <main className="page-card">
              <h1>{t('auth.checkInbox.title')}</h1>
              <p className="page-subtext">
                <Trans
                  i18nKey="auth.checkInbox.body"
                  values={{ email: pendingEmail }}
                  components={{ address: <strong /> }}
                  shouldUnescape
                />
              </p>
              <ResendVerificationButton email={pendingEmail} />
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

  return (
    <>
      <Topbar />
      <div className="page-shell">
        <div className="auth-stack">
        <AuthIntro />
        <main className="page-card">
          <h1>{t('auth.registerTitle')}</h1>
          <form onSubmit={handleSubmit}>
            <div className="field">
              <label htmlFor="register-email">{t('auth.email')}</label>
              <input
                id="register-email"
                type="email"
                autoComplete="email"
                value={email}
                onChange={(event) => setEmail(event.target.value)}
                required
              />
            </div>
            <div className="field">
              <label htmlFor="register-password">{t('auth.password')}</label>
              <input
                id="register-password"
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
              {submitting ? t('auth.registering') : t('auth.register')}
            </button>
          </form>
          <p className="page-switch">
            <Trans i18nKey="auth.haveAccount" components={{ authLink: <Link to="/login" /> }} />
          </p>
        </main>
        <AuthFeatures />
        </div>
      </div>
    </>
  )
}
