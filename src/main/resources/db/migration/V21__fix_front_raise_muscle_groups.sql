-- V20 filed six front raises under REAR_DELTS (with TRAPS as secondary) because its name matching treated the
-- "t raise" in "front raise" as a T raise. They train the front delts and have no secondary group.
update exercises
set primary_muscle_group = 'FRONT_DELTS'
where owner_id is null
  and slug in ('banded-front-raise', 'incline-barbell-front-raise', 'alternating-cable-front-raise',
               'alternating-dumbbell-front-raise', 'dumbbell-front-raise', 'one-dumbbell-front-raise');

delete from exercise_secondary_muscle_groups
where exercise_id in (
    select id from exercises
    where owner_id is null
      and slug in ('banded-front-raise', 'incline-barbell-front-raise', 'alternating-cable-front-raise',
                   'alternating-dumbbell-front-raise', 'dumbbell-front-raise', 'one-dumbbell-front-raise'));
