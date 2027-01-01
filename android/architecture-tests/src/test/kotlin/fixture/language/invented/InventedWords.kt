package fixture.language.invented

import net.akazakov.unitcast.parser.core.Vocabulary

/** Stands for the vocabulary of a language pack. */
internal class InventedWords : Vocabulary {
    override val names: Set<String> = setOf("blip", "blips", "kiloblip", "long blop", "blip-second")
    override val symbols: Set<String> = emptySet()
}
