package net.akazakov.unitcast.parser.core.tree

/** The functions of the grammar. Their names are in the language pack. */
public enum class MathFunction(
    /** What the arguments may be and what that means for the result. */
    public val signature: Signature,
) {
    SquareRoot(Signature.Root(2)),
    CubeRoot(Signature.Root(3)),
    Absolute(Signature.SameDimension(1)),
    Floor(Signature.SameDimension(1)),
    Ceiling(Signature.SameDimension(1)),
    Round(Signature.SameDimension(1)),
    Average(Signature.SameDimension(null)),
    Median(Signature.SameDimension(null)),
    Sum(Signature.SameDimension(null)),
    Minimum(Signature.SameDimension(null)),
    Maximum(Signature.SameDimension(null)),
    StandardDeviation(Signature.SameDimension(null)),
    NaturalLogarithm(Signature.Plain(1)),
    DecimalLogarithm(Signature.Plain(1)),
    BinaryLogarithm(Signature.Plain(1)),
    Exponential(Signature.Plain(1)),
    Sine(Signature.Angle),
    Cosine(Signature.Angle),
    Tangent(Signature.Angle),
    ArcSine(Signature.ToAngle),
    ArcCosine(Signature.ToAngle),
    ArcTangent(Signature.ToAngle),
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

    /** A number in, an angle out. The result is a number of the unit that the catalog names. */
    public data object ToAngle : Signature {
        override val arity: Int = 1
    }

    /** The root of this [degree] of any value. */
    public data class Root(val degree: Int) : Signature {
        override val arity: Int = 1
    }

    /** Values of one dimension in, a value of that dimension out. */
    public data class SameDimension(override val arity: Int?) : Signature
}
