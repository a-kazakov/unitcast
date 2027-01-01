"""Run from the same directory as the recorded requests."""

import unittest

from visible import expanded_target, same_reading, same_target


def answer(text):
    return {"parsed": {"text": text}, "answers": [{"text": "1"}]}


class ReadingTest(unittest.TestCase):
    def test_equal_numbers_do_not_excuse_a_different_reading(self):
        request = {"text": "(5m km) / 2"}
        parts = [answer("5 meters → kilometers"), answer("2")]
        self.assertFalse(same_reading(request, answer("5,000,000 kilometers ÷ 2"), parts))
        self.assertTrue(same_reading(request, answer("(5 meters → kilometers) ÷ 2"), parts))

    def test_a_longer_target_must_mean_the_same_unit(self):
        request = {"text": "(3 L in ml) / 2"}
        parts = [answer("3 liters → ml"), answer("2")]
        changed = answer("(3 milliliters → liters) ÷ 2")
        self.assertIsNone(expanded_target(request, changed, parts))
        longer = answer("(3 liters → milliliters) ÷ 2")
        self.assertEqual(expanded_target(request, longer, parts)["text"], "3 liters → milliliters")
        unit = {"answers": [{"key": "milliliter", "number": "3000"}]}
        different = {"answers": [{"key": "liter", "number": "3000"}]}
        self.assertFalse(same_target(unit, different))

    def test_an_unreadable_operand_cannot_certify_a_quotient(self):
        request = {"text": "(10 cm / pi) / 2"}
        parts = [{"error": {"reason": "Syntax"}}, answer("2")]
        self.assertFalse(same_reading(request, answer("10 centimeters/foot ÷ 2"), parts))


if __name__ == "__main__":
    unittest.main()
