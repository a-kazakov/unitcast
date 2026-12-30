package net.akazakov.unitcast.parser.core

/**
 * A rule for one context-dependent word.
 *
 * The parser core knows this interface and nothing about its implementations. Each implementation
 * lives in its own package of the rules module and is registered in one list there.
 */
public interface ContextRule {
    /** Stable identifier of the rule, unique among registered rules. */
    public val id: String
}
