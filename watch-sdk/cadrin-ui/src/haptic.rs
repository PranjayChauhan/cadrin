//! Compile-time verified non-blocking haptic motor patterns for CMF Watch Pro 2.
use cadrin_app::Api;

pub const CAP_MS: u32 = 2000;
pub const HZ: u16 = 31;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub struct Pattern(&'static [(u16, u16)]);

impl Pattern {
    pub const fn new(steps: &'static [(u16, u16)]) -> Self {
        assert!(!steps.is_empty() && steps[steps.len() - 1].0 == 0, "pattern must end off");
        let mut i = 0;
        let mut active_ms = 0u32;
        while i < steps.len() {
            assert!(steps[i].0 <= 1000, "duty must be <= 1000 permille");
            active_ms = if steps[i].0 > 0 { active_ms + steps[i].1 as u32 } else { 0 };
            assert!(active_ms < 1500, "continuous run must stay under 1500 ms");
            i += 1;
        }
        Self(steps)
    }

    pub const fn steps(self) -> &'static [(u16, u16)] {
        self.0
    }

    pub fn ms(self) -> u32 {
        self.0.iter().map(|s| s.1 as u32).sum()
    }
}

pub const TICK: Pattern = Pattern::new(&[(250, 20), (0, 0)]);
pub const DOUBLE: Pattern = Pattern::new(&[(400, 25), (0, 90), (400, 25), (0, 0)]);
pub const ALERT: Pattern = Pattern::new(&[(1000, 110), (0, 90), (1000, 110), (0, 90), (1000, 110), (0, 0)]);
pub const DONE: Pattern = Pattern::new(&[(650, 220), (0, 0)]);

#[derive(Default)]
pub struct Player {
    steps: &'static [(u16, u16)],
    idx: usize,
    next_ms: u32,
    running: bool,
}

impl Player {
    pub fn start(&mut self, p: Pattern, now: u32) {
        self.steps = p.0;
        self.idx = 0;
        self.next_ms = now;
    }

    pub fn busy(&self) -> bool {
        self.idx < self.steps.len()
    }

    pub fn wait(&self, now: u32) -> Option<u32> {
        self.busy().then(|| (self.next_ms.wrapping_sub(now) as i32).max(0) as u32)
    }

    pub fn poll(&mut self, now: u32) -> Option<u16> {
        if !self.busy() || (now.wrapping_sub(self.next_ms) as i32) < 0 {
            return None;
        }
        let (duty, dur) = self.steps[self.idx];
        self.idx += 1;
        self.next_ms = now.wrapping_add(dur as u32);
        self.running = duty > 0;
        Some(duty)
    }

    pub fn stop(&mut self) -> Option<u16> {
        self.idx = self.steps.len();
        core::mem::take(&mut self.running).then_some(0)
    }
}

pub struct Motor {
    api: &'static Api,
    pub player: Player,
}

impl Motor {
    pub fn new(api: &'static Api) -> Self {
        Self {
            api,
            player: Player::default(),
        }
    }

    pub fn play(&mut self, p: Pattern) {
        self.player.start(p, self.api.now());
        self.update();
    }

    pub fn update(&mut self) {
        if let Some(duty) = self.player.poll(self.api.now()) {
            self.drive(duty);
        }
    }

    pub fn wait(&self) -> Option<u32> {
        self.player.wait(self.api.now())
    }

    pub fn off(&mut self) {
        self.player.stop();
        self.drive(0);
    }

    fn drive(&self, duty: u16) {
        if self.api.vibrate(duty, HZ) != 0 {
            self.api.vibrate(0, HZ);
        }
    }
}

impl Drop for Motor {
    fn drop(&mut self) {
        self.off();
    }
}

#[cfg(test)]
mod tests {
    extern crate std;
    use super::*;

    #[test]
    fn built_in_patterns_finish_off_and_safe() {
        for p in [TICK, DOUBLE, ALERT, DONE] {
            assert_eq!(p.steps().last().unwrap().0, 0);
            assert!(p.ms() < CAP_MS);
            let mut pl = Player::default();
            pl.start(p, 100);
            let mut t = 100u32;
            let mut last = 999u16;
            while pl.busy() {
                if let Some(d) = pl.poll(t) {
                    last = d;
                }
                t += pl.wait(t).unwrap_or(1).max(1);
            }
            assert_eq!(last, 0);
        }
    }
}
