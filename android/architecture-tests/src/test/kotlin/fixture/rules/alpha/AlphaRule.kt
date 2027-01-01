package fixture.rules.alpha

import fixture.rules.beta.BetaRule

/** Knows another rule on purpose. */
internal class AlphaRule {
    fun knowsNeighbour(): BetaRule = BetaRule()
}
