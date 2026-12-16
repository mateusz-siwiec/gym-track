import { useState } from 'react'
import type { FormEvent } from 'react'
import { Trans, useTranslation } from 'react-i18next'
import { Link, useLocation, useNavigate } from 'react-router'
import { ApiError } from '../api/client'
import { useAuth } from '../auth/AuthContext'
import { AuthFeatures, AuthIntro } from '../components/AuthIntro'
import Topbar from '../components/Topbar'
import '../styles/page.css'
import { translateError } from '../utils/errors'
import type { ErrorInfo } from '../utils/errors'

export default function VerifyEmailPage() {
  // In the fragment, so the token never reaches server logs or a Referer header.
  const { hash } = useLocation()
  const token = new URLSearchParams(hash.slice(1)).get('token')
  // Keyed by token: opening another link in the same tab must not inherit the previous link's state.
  return <VerifyEmail key={token} token={token} />
}

function VerifyEmail({ token }: { token: string | null }) {
  const [password, setPassword] = useState('')
  const [error, setError] = useState<ErrorInfo | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [invalidLink, setInvalidLink] = useState(!token)
  const { verifyEmail } = useAuth()
  const navigate = useNavigate()
  const { t } = useTranslation()

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!token) return
    setError(null)
    setSubmitting(true)
    try {
      await verifyEmail(token, password)
      navigate('/', { replace: true })
    } catch (err) {
      // The attempt that exhausts the link still answers INVALID_CREDENTIALS; only the next one lands here.
      if (err instanceof ApiError && err.code === 'INVALID_OR_EXPIRED_TOKEN') {
        setInvalidLink(true)
      } else {
        setError({ err, key: 'auth.verifyEmail.failed' })
      }
      setSubmitting(false)
    }
  }

  // Only a password is asked for here, so the generic "invalid email or password" text would mislead.
  function errorText({ err, key }: ErrorInfo) {
    return err instanceof ApiError && err.code === 'INVALID_CREDENTIALS'
      ? t('auth.verifyEmail.wrongPassword')
      : translateError(err, key)
  }

  return (
    <>
      <Topbar />
      <div className="page-shell">
        <div className="auth-stack">
          <AuthIntro />
          <main className="page-card">
            <h1>{t('auth.verifyEmail.title')}</h1>
            {invalidLink ? (
              <>
                <p className="error-text" role="alert">
                  {t('auth.verifyEmail.invalidLink')}
                </p>
                <p className="page-subtext">{t('auth.verifyEmail.newLinkHint')}</p>
                <p className="page-switch">
                  <Link to="/login">{t('auth.backToLogin')}</Link>
                </p>
              </>
            ) : (
              <>
                <p className="page-subtext">{t('auth.verifyEmail.intro')}</p>
                <form onSubmit={handleSubmit}>
                  <div className="field">
                    <label htmlFor="verify-email-password">{t('auth.password')}</label>
                    <input
                      id="verify-email-password"
                      type="password"
                      autoComplete="current-password"
                      value={password}
                      onChange={(event) => setPassword(event.target.value)}
                      required
                    />
                  </div>
                  {error && <p className="error-text">{errorText(error)}</p>}
                  <button type="submit" disabled={submitting} className="btn-primary">
                    {submitting ? t('auth.verifyEmail.submitting') : t('auth.verifyEmail.submit')}
                  </button>
                </form>
              </>
            )}
            <p className="page-switch">
              <Trans
                i18nKey="auth.verifyEmail.unknownPassword"
                components={{ authLink: <Link to="/forgot-password" /> }}
              />
            </p>
          </main>
          <AuthFeatures />
        </div>
      </div>
    </>
  )
}
