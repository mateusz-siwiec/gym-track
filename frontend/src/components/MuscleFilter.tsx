import { useTranslation } from 'react-i18next'
import { muscleAreaValue } from '../utils/exercises'
import { MUSCLE_PARENTS, muscleGroupLabel, muscleParentLabel } from '../utils/muscleGroups'

interface MuscleFilterProps {
  id: string
  /** Empty for all muscles, a muscle group key, or an area value (see `muscleAreaValue`). */
  value: string
  onChange: (value: string) => void
}

/** Native select grouping the muscles by body area, each area led by an "all of this area" entry. */
export default function MuscleFilter({ id, value, onChange }: MuscleFilterProps) {
  const { t } = useTranslation()
  return (
    <div className="field">
      <label htmlFor={id}>{t('muscleSelect.label')}</label>
      <select id={id} className="workout-select" value={value} onChange={(event) => onChange(event.target.value)}>
        <option value="">{t('muscleSelect.all')}</option>
        {MUSCLE_PARENTS.map((parent) => (
          <optgroup key={parent.key} label={muscleParentLabel(parent.key)}>
            <option value={muscleAreaValue(parent.key)}>
              {t('muscleSelect.allOfArea', { area: muscleParentLabel(parent.key) })}
            </option>
            {parent.groups.map((group) => (
              <option key={group} value={group}>
                {muscleGroupLabel(group)}
              </option>
            ))}
          </optgroup>
        ))}
      </select>
    </div>
  )
}
