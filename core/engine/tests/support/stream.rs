// Reproduce the two seeded streams used to test mixed words and formulas.
pub struct Stream(u64);
impl Stream {
    pub fn new() -> Self {
        Self(20_261_230 ^ 0x5deece66d)
    }
    pub fn next(&mut self, n: usize) -> usize {
        loop {
            self.0 = self.0.wrapping_mul(0x5deece66d).wrapping_add(11) & ((1 << 48) - 1);
            let b = (self.0 >> 17) as usize;
            if n.is_power_of_two() {
                return (b * n) >> 31;
            }
            if b - b % n + n - 1 < 1 << 31 {
                return b % n;
            }
        }
    }
    pub fn pick<T: Copy>(&mut self, items: &[T]) -> T {
        items[self.next(items.len())]
    }
}
