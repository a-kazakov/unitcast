//! A rule binds language roles to productions. Its binary decisions receive
//! only grammatical facts, with the identities of the two operands erased.

#[derive(Clone, Debug)]
pub struct Rule {
    pub id: &'static str,
    pub(crate) roles: Vec<(&'static str, Production)>,
}
impl Rule {
    pub fn new(id: &'static str, roles: &[&'static str]) -> Self {
        Self {
            id,
            roles: roles
                .iter()
                .map(|name| (*name, Production::Empty))
                .collect(),
        }
    }
    pub fn bind(mut self, role: &'static str, production: Production) -> Self {
        self.roles.push((role, production));
        self
    }
    pub fn conversion(self, role: &'static str) -> Self {
        self.bind(role, Production::Target)
    }
}

#[derive(Clone, Copy, Debug)]
pub enum Production {
    Empty,
    CalendarPeriod,
    PeriodJoin,
    CountQuestion,
    CountUnit,
    AskRate,
    RateJoin,
    ChangePercent,
    ChangeStart,
    ChangeMiddle,
    AskShare,
    ShareJoin,
    WholeFirst,
    AmountEach,
    MakesTotal,
    Calendar,
    PairedRange,
    Target,
    AdjacentTarget,
    TargetList,
    TargetForm,
    SourceEnd,
    TargetEnd,
    JoinUnits,
    UnitFirst,
    UnitQuestion,
    ImpliedOne,
    Infix(u8, u8, fn(&Facts) -> Action),
    /// A relation at product precedence can alternatively bind whole sums.
    WholeSums,
    /// A relation can require the full product on the right before
    /// considering a shorter reading of the same phrase.
    WholeProduct(fn(&Facts) -> bool),
    SuffixRelation(u8, fn(&Facts) -> Action),
    Adjacent(u8, fn(&Facts) -> Action),
    MixedNumeral,
    WrittenNumeral,
    DecimalMark,
    ShortDigits,
    PartSuffix,
    Percentage,
    LeadingPercentage,
    DecreasePrefix,
    DecreaseSuffix,
    OptionalDecrease,
    ScalePart,
    ReverseScale,
    Sides,
    Lasting,
    DecreaseMark,
    IncreaseMark,
    RemainingTenths,
    RadixPrefix,
    RadixLiteral,
    RationalFormat,
    RomanFormat,
    RomanLiteral,
    Epoch,
    CurrentMoment,
    RelativeDay,
    WeekOffset(i8),
    WeekdayShift(i8),
    WeekdayQuestion,
    WeekdayToday,
    ZoneDifference,
    ZoneOpening,
    ZoneConnector,
    Ordinal,
    DateJoin,
    YearMark,
    ClockHour(i8),
    HalfClock,
    ClockPrefix,
    ClockSuffix,
    ClockMinute,
    Meridiem(bool),
    Night,
    TimeSeparator,
    ZeroOffset,
    ZoneFirst,
    ZoneLast,
    RelativePrefix(bool),
    RelativeSuffix(bool),
    RangeStart,
    RangeMiddle,
    RangeStartSuffix,
    RangeEndSuffix,
    RangeEnd,
    LeadingRate,
    Ignore,
}
#[derive(Clone, Copy, Debug, Default)]
pub struct Facts {
    pub left_quantity: bool,
    pub right_price: bool,
    pub right_duration: bool,
    pub right_counted: bool,
    pub right_quantity: bool,
    pub left_plain: bool,
    pub right_plain: bool,
    pub left_percent: bool,
    pub right_percent: bool,
    pub left_part: bool,
    pub split_total: bool,
    pub right_part: bool,
    pub left_moment: bool,
    pub right_moment: bool,
    pub left_day: bool,
    pub right_clock: bool,
    pub left_rate: bool,
    pub right_rate: bool,
    pub left_written: bool,
    pub right_written: bool,
    pub cancels: bool,
    pub reverse_cancels: bool,
    pub counts_right: bool,
    pub counts_left: bool,
    pub written_cancels: bool,
    pub numerator: bool,
    pub denominator: bool,
    pub exact_above: bool,
    pub exact_below: bool,
    pub reverse_numerator: bool,
    pub reverse_exact_above: bool,
    pub same: bool,
    pub side: bool,
    pub descending: bool,
    pub part_available: bool,
}
impl Facts {
    /// A rate counts its numerator and accumulates over its denominator.
    pub fn spread(&self) -> Action {
        if self.left_moment || self.right_moment {
            Action::Reject
        } else if self.counts_right && self.reverse_exact_above && !self.exact_below {
            Action::ReverseDivide
        } else if self.cancels || self.reverse_cancels {
            Action::Multiply
        } else if self.counts_right {
            Action::ReverseDivide
        } else {
            Action::Divide
        }
    }
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Action {
    Share,
    ReverseShare,
    Skip,
    Reject,
    Add,
    Subtract,
    ReverseAdd,
    ReverseSubtract,
    Multiply,
    Divide,
    ReverseDivide,
    Decrease,
    Increase,
    ReverseDecrease,
    ReverseIncrease,
    UnitPrice,
    Join,
    Smaller,
    FractionalPart,
    EqualSides,
    Range,
    CombineMoment,
    Choose,
    Modulo,
}
pub const CONVERSION: u8 = 1;
pub const SUM: u8 = 2;
pub const PRODUCT: u8 = 3;
pub const PHRASE: u8 = 4;
pub const UNARY: u8 = 5;
pub const NEIGHBOUR: u8 = 6;
pub const JOIN: u8 = 7;
pub const POWER: u8 = 8;
