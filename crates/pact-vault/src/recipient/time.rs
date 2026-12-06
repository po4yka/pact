// SPDX-License-Identifier: MPL-2.0

/// A local monotonic clock reading that includes sleep.
#[derive(Clone, Copy, PartialEq, Eq)]
pub struct BootTime {
    /// Identifier unique to this boot. Missing or uncertain evidence is not usable.
    pub boot: [u8; 32],
    /// Milliseconds since the boot origin.
    pub millis: u64,
}

pub(super) struct Window {
    pub start: BootTime,
    pub latest: u64,
}

impl Window {
    const LIMIT: u64 = 86_400_000;

    pub(super) fn start(now: BootTime) -> Option<Self> {
        (now.boot != [0; 32]).then_some(Self {
            start: now,
            latest: now.millis,
        })
    }

    pub(super) fn permits(&self, now: BootTime) -> bool {
        now.boot == self.start.boot
            && now.boot != [0; 32]
            && self.start.millis <= self.latest
            && self.latest <= now.millis
            && now
                .millis
                .checked_sub(self.start.millis)
                .is_some_and(|n| n < Self::LIMIT)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn exclusive_boundary_and_boot_continuity() {
        let start = BootTime {
            boot: [1; 32],
            millis: 1234,
        };
        let mut window = Window::start(start).unwrap();
        window.latest += 10;
        let before = BootTime {
            millis: start.millis + Window::LIMIT - 1,
            ..start
        };
        assert!(window.permits(before));
        for now in [
            start,
            BootTime {
                millis: before.millis + 1,
                ..start
            },
            BootTime {
                millis: u64::MAX,
                ..start
            },
            BootTime {
                boot: [2; 32],
                ..before
            },
            BootTime {
                boot: [0; 32],
                ..before
            },
        ] {
            assert!(!window.permits(now));
        }
    }
}
