package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.Span
import java.math.BigDecimal

/** A piece of the query. */
public sealed interface Token {
    public val span: Span

    /** The characters of the token. Signs and letters with several encodings are written the same way. */
    public val text: String

    /** Whether the token is separated from the previous one. */
    public val spaceBefore: Boolean

    public class Number(
        override val span: Span,
        override val text: String,
        override val spaceBefore: Boolean,
        public val value: BigDecimal,
        /** The number with `.` as the decimal separator and without grouping. */
        public val digits: String,
        /** Whether there are only decimal digits and group separators. */
        public val isPlainInteger: Boolean,
    ) : Token

    /** Letters. Digits after them are a separate token. */
    public class Word(override val span: Span, override val text: String, override val spaceBefore: Boolean) : Token

    /** One sign. */
    public class Symbol(override val span: Span, override val text: String, override val spaceBefore: Boolean) : Token

    /** An exponent in raised digits. */
    public class Superscript(
        override val span: Span,
        override val text: String,
        override val spaceBefore: Boolean,
        public val exponent: Int,
    ) : Token

    /** A number in subscript digits or after an underscore. */
    public class Subscript(
        override val span: Span,
        override val text: String,
        override val spaceBefore: Boolean,
        public val value: BigDecimal,
    ) : Token

    /** One character for a fraction. */
    public class VulgarFraction(
        override val span: Span,
        override val text: String,
        override val spaceBefore: Boolean,
        public val numerator: Int,
        public val denominator: Int,
    ) : Token

    /** Follows the last token. */
    public class End(override val span: Span) : Token {
        override val text: String get() = ""
        override val spaceBefore: Boolean get() = true
    }
}
