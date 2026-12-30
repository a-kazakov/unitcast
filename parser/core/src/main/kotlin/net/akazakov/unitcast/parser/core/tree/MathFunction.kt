package net.akazakov.unitcast.parser.core.tree

/** The functions of the grammar. Their names are in the language pack. */
public enum class MathFunction(
    /** What the arguments may be and what follows for the result. */
    public val signature: Signature,
) {
    SquareRoot(Signature.Root(2)),
    CubeRoot(Signature.Root(3)),
    Absolute(Signature.SameDimension(1)),

    /** The part of a complex number without the imaginary unit. */
    Re(Signature.SameDimension(1)),

    /** The coefficient of the imaginary unit. */
    Im(Signature.SameDimension(1)),
    Conjugate(Signature.SameDimension(1)),

    /** The angle of a complex number in the plane. */
    Argument(Signature.ToAngle),
    Sign(Signature.Plain(1)),
    Truncate(Signature.SameDimension(1, countsUnits = true)),
    Floor(Signature.SameDimension(1, countsUnits = true)),
    Ceiling(Signature.SameDimension(1, countsUnits = true)),
    Round(Signature.SameDimension(1, countsUnits = true)),
    Average(Signature.SameDimension(null)),
    Median(Signature.SameDimension(null)),
    Sum(Signature.SameDimension(null)),
    Minimum(Signature.SameDimension(null)),
    Maximum(Signature.SameDimension(null)),
    StandardDeviation(Signature.SameDimension(null)),
    Variance(Signature.Square),

    /** The root of the sum of the squares. */
    Hypotenuse(Signature.SameDimension(null)),

    /** What is left after a division by the second argument; it has the sign of that argument. */
    Modulo(Signature.SameDimension(2)),
    Power(Signature.Power),
    AnyRoot(Signature.AnyRoot),
    Factorial(Signature.Plain(1)),
    NaturalLogarithm(Signature.Plain(1)),

    /** The logarithm of the first argument to the base of the second one. */
    Logarithm(Signature.Plain(2)),
    Exponential(Signature.Plain(1)),
    Sine(Signature.Angle),
    Cosine(Signature.Angle),
    Tangent(Signature.Angle),
    Cotangent(Signature.Angle),
    Secant(Signature.Angle),
    Cosecant(Signature.Angle),
    ArcSine(Signature.ToAngle),
    ArcCosine(Signature.ToAngle),
    ArcTangent(Signature.ToAngle),
    ArcCotangent(Signature.ToAngle),
    ArcSecant(Signature.ToAngle),
    ArcCosecant(Signature.ToAngle),
    HyperbolicSine(Signature.Plain(1)),
    HyperbolicCosine(Signature.Plain(1)),
    HyperbolicTangent(Signature.Plain(1)),
    HyperbolicCotangent(Signature.Plain(1)),
    InverseHyperbolicSine(Signature.Plain(1)),
    InverseHyperbolicCosine(Signature.Plain(1)),
    InverseHyperbolicTangent(Signature.Plain(1)),
    InverseHyperbolicCotangent(Signature.Plain(1)),
    GreatestCommonDivisor(Signature.Plain(null)),
    LeastCommonMultiple(Signature.Plain(null)),

    /** The number of ways to choose some elements when their order does not matter. */
    Combinations(Signature.Plain(2)),

    /** The number of ways to choose some elements when their order matters. */
    Permutations(Signature.Plain(2)),
}

/** The types of the arguments and of the result of a function. */
public sealed interface Signature {
    /** The number of arguments, or `null` if one or more are allowed. */
    public val arity: Int?

    /** Numbers in, a number out. */
    public data class Plain(override val arity: Int?) : Signature

    /** An angle in, a number out. A plain number becomes a quantity of the unit that the catalog names. */
    public data object Angle : Signature {
        override val arity: Int = 1
    }

    /** A number in, an angle out. */
    public data object ToAngle : Signature {
        override val arity: Int = 1
    }

    /** The root of this [degree] of any value. */
    public data class Root(val degree: Int) : Signature {
        override val arity: Int = 1
    }

    /** The root of any value, whose degree is the second argument. */
    public data object AnyRoot : Signature {
        override val arity: Int = 2
    }

    /** Any value to the power of a number. */
    public data object Power : Signature {
        override val arity: Int = 2
    }

    /** Values of one dimension in, a value of the square of that dimension out. */
    public data object Square : Signature {
        override val arity: Int? = null
    }

    /** Values of one dimension in, a value of that dimension out. */
    public data class SameDimension(
        override val arity: Int?,
        /** Whether the function works with the number before the unit, so that the unit changes the result. */
        val countsUnits: Boolean = false,
    ) : Signature
}
