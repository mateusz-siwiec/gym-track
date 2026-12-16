import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { resendVerification } from '../api/client'
import '../styles/page.css'
import { translateError } from '../utils/errors'
import type { ErrorInfo } from '../utils/errors'

const COOLDOWN_SECONDS = 60

/** Asks for a new confirmation link for `email`, then stays disabled for a minute (the backend sends at most one). */
export default function ResendVerificationButton({ email }: { email: string }) {
  const { t } = useTranslation()
  const [sending, setSending] = useState(false)
  const [sent, setSent] = useState(false)
  const [error, setError] = useState<ErrorInfo | null>(null)
  const [lockedUntil, setLockedUntil] = useState<number | null>(null)
  const [remaining, setRemaining] = useState(0)

  useEffect(() => {
    if (lockedUntil === null) return
    const interval = window.setInterval(() => {
      const left = Math.ceil((lockedUntil - Date.now()) / 1000)
      if (left <= 0) {
        setLockedUntil(null)
      } else {
        setRemaining(left)
      }
    }, 500)
    return () => window.clearInterval(interval)
  }, [lockedUntil])

  async function handleClick() {
    setError(null)
    setSent(false)
    setSending(true)
    setRemaining(COOLDOWN_SECONDS)
    setLockedUntil(Date.now() + COOLDOWN_SECONDS * 1000)
    try {
      await resendVerification(email)
      setSent(true)
    } catch (err) {
      setError({ err, key: 'auth.resend.failed' })
      setLockedUntil(null)
    } finally {
      setSending(false)
    }
  }

  return (
    <>
      {sent && (
        <p className="success-text" role="status">
          {t('auth.resend.sent')}
        </p>
      )}
      {error && <p className="error-text">{translateError(error.err, error.key)}</p>}
      <button type="button" className="btn-secondary" disabled={sending || lockedUntil !== null} onClick={handleClick}>
        {sending
          ? t('auth.resend.sending')
          : lockedUntil !== null
            ? t('auth.resend.wait', { seconds: remaining })
            : t('auth.resend.button')}
      </button>
    </>
  )
}
