// SPDX-License-Identifier: MPL-2.0

use super::*;
use pact_protocol::binding::LocalTime;
use pact_types::{MonotonicTime, UtcTime};
use std::time::Duration;

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) struct Window {
    expires: u64,
    latest_utc: u64,
    elapsed_limit: u64,
}

impl Window {
    pub(super) fn expires_seconds(self) -> u64 {
        self.expires / 1000
    }

    pub(super) fn start(expires: UtcTime, now: LocalTime) -> Result<Self> {
        let mut window = Self {
            expires: expires
                .since_unix_epoch()
                .as_millis()
                .try_into()
                .map_err(|_| Stale)?,
            latest_utc: 0,
            elapsed_limit: u64::MAX,
        };
        window.check(now)?;
        Ok(window)
    }

    fn check(&mut self, now: LocalTime) -> Result<()> {
        let utc = u64::try_from(now.utc.since_unix_epoch().as_millis()).map_err(|_| Stale)?;
        let elapsed = u64::try_from(now.elapsed.since_origin().as_millis()).map_err(|_| Stale)?;
        if utc < self.latest_utc || utc >= self.expires || elapsed >= self.elapsed_limit {
            self.elapsed_limit = 0;
            return Err(Stale);
        }
        self.latest_utc = utc;
        self.elapsed_limit = self
            .elapsed_limit
            .min(elapsed.saturating_add(self.expires - utc));
        Ok(())
    }

    fn observe(&mut self, time: &mut LocalTime, snapshot: &Snapshot) -> Result<()> {
        self.check(*time)?;
        time.elapsed = MonotonicTime::from_origin(Duration::from_millis(snapshot.boot.millis));
        self.check(*time)
    }

    pub(super) fn write(window: Option<Self>, w: &mut Writer) -> Result<()> {
        if let Some(window) = window {
            w.array(3)?;
            w.uint(window.expires)?;
            w.uint(window.latest_utc)?;
            w.uint(window.elapsed_limit)?;
        } else {
            w.array(0)?;
        }
        Ok(())
    }

    pub(super) fn read(r: &mut Reader<'_>, version: u64, request: &[u8]) -> Result<Option<Self>> {
        if request.is_empty() {
            if version == 2 {
                r.array(0)?;
            }
            return Ok(None);
        }
        if version != 2 {
            return Err(Stale);
        }
        r.array(3)?;
        Ok(Some(Self {
            expires: r.uint()?,
            latest_utc: r.uint()?,
            elapsed_limit: r.uint()?,
        }))
    }
}

impl Flight<'_> {
    fn commit(&mut self, s: &State, pins: &[Pin]) -> Result<()> {
        let e = self.exchange;
        let hash = e.write_admission(s, Some(self.hash), pins)?;
        let mut flight = e.admission_flight.lock().map_err(|_| Rejected)?;
        let (expected, serial) = flight.as_mut().ok_or(Stale)?;
        if *expected != self.hash || *serial != e.admission_serial.load(Ordering::Acquire) {
            return Err(Stale);
        }
        *expected = hash;
        self.hash = hash;
        Ok(())
    }

    pub(super) fn store(&mut self, s: &mut State, pins: &[Pin]) -> Result<AdmissionView> {
        self.revalidate(s)?;
        self.commit(s, pins)?;
        self.revalidate(s)?;
        s.view(self.exchange.language)
    }

    pub(super) fn check_deadline(&mut self, s: &mut State) -> Result<()> {
        if s.deadline.is_some() {
            self.now(s)?;
        }
        Ok(())
    }

    pub(super) fn revalidate(&mut self, s: &mut State) -> Result<()> {
        if s.deadline.is_none() {
            self.exchange.check_admission_flight()?;
        }
        self.check_deadline(s)
    }

    fn sample(&self) -> Result<(LocalTime, Snapshot)> {
        let (clock, snapshot) = self.exchange.observed_callback(|n| n.clock())?;
        let snapshot = snapshot.ok_or(Stale)?;
        let now = LocalTime {
            utc: UtcTime::from_unix_epoch(Duration::from_millis(clock.utc_millis)),
            elapsed: MonotonicTime::from_origin(Duration::from_millis(snapshot.before)),
            boot: Some(snapshot.boot.boot),
        };
        Ok((now, snapshot))
    }

    pub(super) fn now(&mut self, s: &mut State) -> Result<LocalTime> {
        let (mut now, snapshot) = self.sample()?;
        let Some(window) = &mut s.deadline else {
            return Ok(now);
        };
        let previous = *window;
        let result = window.observe(&mut now, &snapshot);
        if *window != previous {
            let mut saved = State::read(&snapshot.bytes)?;
            if saved.deadline.is_some() {
                saved.deadline = Some(*window);
                self.commit(&saved, &[])?;
                result?;
                let (mut last, current) = self.sample()?;
                let checked = window.observe(&mut last, &current);
                if saved.deadline != Some(*window) {
                    saved.deadline = Some(*window);
                    self.commit(&saved, &[])?;
                    checked?;
                    let end = self.exchange.check_admission_flight()?.ok_or(Stale)?;
                    last.elapsed =
                        MonotonicTime::from_origin(Duration::from_millis(end.boot.millis));
                    if let Err(error) = window.check(last) {
                        saved.deadline = Some(*window);
                        self.commit(&saved, &[])?;
                        return Err(error);
                    }
                }
                checked?;
                return Ok(last);
            }
        }
        result?;
        Ok(now)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn legacy_state_can_resume_only_before_a_direct_request() {
        let mut state = State::new(Role::Contact, 1, vec![1]);
        for pending in [false, true] {
            if pending {
                state.step = Step::Review;
                state.request = vec![1];
            }
            let mut bytes = state.encode().unwrap();
            assert_eq!(bytes.pop(), Some(0x80));
            assert_eq!(bytes[..2], [0x96, 2]);
            bytes[..2].copy_from_slice(&[0x95, 1]);
            let restored = State::read(&bytes);
            if pending {
                assert_eq!(restored.err(), Some(Stale));
            } else {
                assert!(restored.unwrap().deadline.is_none());
            }
        }
    }
}
