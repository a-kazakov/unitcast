//! Measure a named month or year in a duration unit. The question may
//! precede the calendar period or be part of the target spelling.
//! A conversion following the period specifies the displayed unit.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("period", &[])
        .bind("", CalendarPeriod)
        .bind("how-many", CountQuestion)
        .bind("how-many-unit", CountUnit)
        .bind("of", PeriodJoin)
        .bind("in", PeriodJoin)
}
