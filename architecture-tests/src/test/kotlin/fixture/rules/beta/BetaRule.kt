package fixture.rules.beta

import fixture.rules.Registry

/** Knows the registry on purpose. */
internal class BetaRule {
    fun knowsRegistry(): Registry = Registry()
}
