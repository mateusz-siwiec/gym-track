import { useState } from 'react'
import type { FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { forgotPassword } from '../api/client'
import { AuthFeatures, AuthIntro } from '../components/AuthIntro'
import Topbar from '../components/Topbar'
import '../styles/page.css'
import { translateError } from '../utils/errors'
import type { ErrorInfo } from '../utils/errors'

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [error, setError] = useState<ErrorInfo | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [sent, setSent] = useState(false)
  const { t } = useTranslation()

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await forgotPassword(email)
      setSent(true)
    } catch (err) {
      setError({ err, key: 'auth.forgotPassword.failed' })
    } finally {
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
            <h1>{t('auth.forgotPassword.title')}</h1>
            {sent ? (
              <p className="success-text" role="status">
                {t('auth.forgotPassword.sent')}
              </p>
            ) : (
              <>
                <p className="page-subtext">{t('auth.forgotPassword.intro')}</p>
                <form onSubmit={handleSubmit}>
                  <div className="field">
                    <label htmlFor="forgot-password-email">{t('auth.email')}</label>
                    <input
                      id="forgot-password-email"
                      type="email"
                      autoComplete="email"
                      value={email}
                      onChange={(event) => setEmail(event.target.value)}
                      required
                    />
                  </div>
                  {error && <p className="error-text">{translateError(error.err, error.key)}</p>}
                  <button type="submit" disabled={submitting} className="btn-primary">
                    {submitting ? t('auth.forgotPassword.submitting') : t('auth.forgotPassword.submit')}
                  </button>
                </form>
              </>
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
