package net.akazakov.unitcast.parser.core

/**
 * What a data module calls the things it defines.
 *
 * The parser reads only the spellings that a vocabulary gives it. The architecture tests take the same
 * vocabularies as the list of words that must not appear in the parser modules.
 *
 * An implementation is an `object` or has a constructor without parameters. It derives the spellings from
 * the data of its module, with every form and every prefixed form, and the prefixes themselves.
 */
public interface Vocabulary {
    /** Spellings that are read in any mix of upper and lower case. */
    public val names: Set<String>

    /** Spellings whose case has a meaning. */
    public val symbols: Set<String>
}
