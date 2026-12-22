import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Exercise } from '../api/client'
import { exerciseName, groupPickerExercises, matchesExerciseSearch, matchesMuscleFilter } from '../utils/exercises'
import { muscleGroupLabel } from '../utils/muscleGroups'
import MuscleFilter from './MuscleFilter'

interface ExercisePickerProps {
  exercises: Exercise[]
  selectedId: string
  onChange: (exerciseId: string) => void
  /** Hides the search and muscle filter behind a button, to keep the set fields high on the screen. */
  collapsibleFilters?: boolean
}

function ExerciseOption({ exercise }: { exercise: Exercise }) {
  return (
    <option value={exercise.id}>
      {exerciseName(exercise)} — {muscleGroupLabel(exercise.primaryMuscleGroup)}
    </option>
  )
}

function ExerciseGroup({ label, items }: { label: string; items: Exercise[] }) {
  if (items.length === 0) return null
  return (
    <optgroup label={label}>
      {items.map((exercise) => (
        <ExerciseOption key={exercise.id} exercise={exercise} />
      ))}
    </optgroup>
  )
}

export default function ExercisePicker({ exercises, selectedId, onChange, collapsibleFilters }: ExercisePickerProps) {
  const { t } = useTranslation()
  const [query, setQuery] = useState('')
  const [muscle, setMuscle] = useState('')
  const [filtersOpen, setFiltersOpen] = useState(false)
  const showFilters = !collapsibleFilters || filtersOpen

  function toggleFilters() {
    // A hidden filter must not keep narrowing the list.
    if (filtersOpen) {
      setQuery('')
      setMuscle('')
    }
    setFiltersOpen(!filtersOpen)
  }

  const matchedIds = new Set(
    exercises
      .filter((exercise) => matchesExerciseSearch(exercise, query) && matchesMuscleFilter(exercise, muscle))
      .map((exercise) => exercise.id),
  )
  const matchCount = matchedIds.size
  // The selected exercise stays listed even when it does not match, so the controlled select keeps its value.
  const listed = exercises.filter((exercise) => exercise.id === selectedId || matchedIds.has(exercise.id))
  const { flat, favorites, recent, others } = groupPickerExercises(exercises, listed, matchedIds)
  const filtering = query.trim() !== '' || muscle !== ''

  return (
    <div className="exercise-picker">
      {collapsibleFilters && (
        <button
          type="button"
          className="btn-secondary exercise-picker-toggle"
          aria-expanded={filtersOpen}
          onClick={toggleFilters}
        >
          {t(filtersOpen ? 'exercises.picker.hideFilters' : 'exercises.picker.showFilters')}
        </button>
      )}
      {showFilters && (
      <div className="exercise-picker-filters">
        <div className="field">
          <label htmlFor="exercise-search">{t('exercises.picker.filterLabel')}</label>
          <input
            id="exercise-search"
            type="search"
            autoComplete="off"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
          />
        </div>
        <MuscleFilter id="exercise-muscle" value={muscle} onChange={setMuscle} />
      </div>
      )}
      <div className="field">
        <label htmlFor="exercise-select">{t('exercises.picker.label')}</label>
        <select
          id="exercise-select"
          className="workout-select"
          value={selectedId}
          onChange={(event) => onChange(event.target.value)}
        >
          <option value="" disabled>
            {t('exercises.picker.choose')}
          </option>
          {flat ? (
            others.map((exercise) => <ExerciseOption key={exercise.id} exercise={exercise} />)
          ) : (
            <>
              <ExerciseGroup label={t('exercises.picker.favorites')} items={favorites} />
              <ExerciseGroup label={t('exercises.picker.recent')} items={recent} />
              <ExerciseGroup label={t('exercises.picker.others')} items={others} />
            </>
          )}
        </select>
        <p className="page-subtext exercise-picker-hint" aria-live="polite">
          {filtering && matchCount === 0 ? t('exercises.picker.noMatches') : ''}
        </p>
      </div>
    </div>
  )
}
