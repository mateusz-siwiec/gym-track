import { useEffect, useRef, useState } from 'react'
import type { TouchEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { getPreviousWorkout } from '../api/client'
import type { PreviousWorkout } from '../api/client'
import FailureBadge from './FailureBadge'
import { formatSet } from '../utils/format'

interface PreviousWorkoutHintProps {
  exerciseId: string
  planId: string
  /** 1-based number of the set about to be logged for this exercise in the current workout. */
  setNumber: number
}

/** Shortest horizontal finger travel, in px, that counts as a swipe. */
const SWIPE_MIN_PX = 40

/** Drawn rather than typed: the ‹ › characters do not sit in the middle of their line box. */
function Chevron({ points }: { points: string }) {
  return (
    <svg
      width="20"
      height="20"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2.5"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <polyline points={points} />
    </svg>
  )
}

interface FetchResult {
  key: string
  previous: PreviousWorkout | null
}

export default function PreviousWorkoutHint({ exerciseId, planId, setNumber }: PreviousWorkoutHintProps) {
  const { t, i18n } = useTranslation()
  const [result, setResult] = useState<FetchResult | null>(null)
  const [position, setPosition] = useState({ key: '', index: 0 })
  const touchStart = useRef<{ x: number; y: number } | null>(null)
  const [currentYear] = useState(() => new Date().getFullYear())
  const key = `${exerciseId}:${planId}`

  // State is only set from async callbacks; a cancelled flag drops stale responses.
  // The hint is advisory, so errors are treated the same as "no previous workout".
  useEffect(() => {
    let cancelled = false
    const requestKey = `${exerciseId}:${planId}`
    getPreviousWorkout(exerciseId, planId)
      .then((previous) => {
        if (!cancelled) setResult({ key: requestKey, previous })
      })
      .catch(() => {
        if (!cancelled) setResult({ key: requestKey, previous: null })
      })
    return () => {
      cancelled = true
    }
  }, [exerciseId, planId])

  const previous = result !== null && result.key === key ? result.previous : null

  // Newest first; the view goes back to the latest workout whenever the exercise changes.
  const sessions = previous && previous.sets.length > 0 ? [previous, ...previous.earlier] : []
  const index = position.key === key ? Math.min(position.index, sessions.length - 1) : 0
  const shown = sessions[index]

  const goTo = (next: number) => {
    if (next >= 0 && next < sessions.length) setPosition({ key, index: next })
  }

  // Dragging to the right pulls the older workout into view, like turning back a page.
  const handleTouchEnd = (event: TouchEvent) => {
    const start = touchStart.current
    touchStart.current = null
    if (!start) return
    const dx = event.changedTouches[0].clientX - start.x
    const dy = event.changedTouches[0].clientY - start.y
    if (Math.abs(dx) < SWIPE_MIN_PX || Math.abs(dx) < Math.abs(dy)) return
    goTo(dx > 0 ? index + 1 : index - 1)
  }

  const formatDate = (iso: string) => {
    const date = new Date(iso)
    return new Intl.DateTimeFormat(i18n.language === 'pl' ? 'pl-PL' : 'en-GB', {
      weekday: 'short',
      day: 'numeric',
      month: 'short',
      year: date.getFullYear() === currentYear ? undefined : 'numeric',
    }).format(date)
  }

  // The live region stays mounted so screen readers announce the hint when it appears.
  return (
    <div aria-live="polite">
      {shown && (
        <section
          className="workout-section card previous-workout-hint"
          onTouchStart={(event) => {
            touchStart.current = { x: event.touches[0].clientX, y: event.touches[0].clientY }
          }}
          onTouchEnd={handleTouchEnd}
        >
          <div className="previous-workout-hint-header">
            {sessions.length > 1 && (
              <button
                type="button"
                className="btn-secondary"
                aria-label={t('workout.olderWorkout')}
                disabled={index === sessions.length - 1}
                onClick={() => goTo(index + 1)}
              >
                <Chevron points="15 5 8 12 15 19" />
              </button>
            )}
            <p>
              <time className="previous-workout-hint-date" dateTime={shown.endedAt}>
                {formatDate(shown.endedAt)}
              </time>
              <span className="previous-workout-hint-position">
                {t(index === 0 ? 'workout.latestWorkout' : 'workout.earlierWorkout')}
                {sessions.length > 1 &&
                  ` · ${t('workout.workoutPosition', { n: index + 1, total: sessions.length })}`}
              </span>
            </p>
            {sessions.length > 1 && (
              <button
                type="button"
                className="btn-secondary"
                aria-label={t('workout.newerWorkout')}
                disabled={index === 0}
                onClick={() => goTo(index - 1)}
              >
                <Chevron points="9 5 16 12 9 19" />
              </button>
            )}
          </div>
          <ol>
            {shown.sets.map((set, setIndex) => (
              <li
                key={setIndex}
                className={index === 0 && setIndex + 1 === setNumber ? 'previous-workout-hint-current' : undefined}
              >
                <span>{t('workout.setNumber', { n: setIndex + 1 })}</span>
                <span className="previous-workout-hint-value">
                  {set.toFailure && <FailureBadge />}
                  {formatSet(set)}
                </span>
              </li>
            ))}
          </ol>
        </section>
      )}
    </div>
  )
}
