// SPDX-License-Identifier: MPL-2.0

use super::{Directory, TestResult, answer, begin, id, pair, vault};
use crate::journal::{Entry, Pending, Phase, Timing};
use crate::{BootTime, Vault};
use pact_types::ErrorCategory;

fn set_time(core: &mut Vault, wall: u64, boot: u8, millis: u64) {
    core.clock = Box::new(move || {
        Ok(Some(BootTime {
            boot: [boot; 32],
            millis,
        }))
    });
    core.unix_time = Box::new(move || Ok(wall));
}

fn request() -> Result<Pending, ErrorCategory> {
    let Entry::Begin(pending) = begin(true) else {
        return Err(ErrorCategory::InvalidEvidence);
    };
    Ok(pending)
}

fn start(dir: &Directory, timing: Timing) -> Result<Vault, ErrorCategory> {
    let mut core = vault(&dir.0, "")?;
    set_time(&mut core, 2, 1, 1000);
    core.create()?;
    core.record(pair(), 1)?;
    if timing == Timing::Interactive {
        core.record(begin(true), 2)?;
    } else {
        core.begin_timed(request()?, timing, 2)?;
    }
    Ok(core)
}

#[test]
fn elapsed_time_survives_restart_and_duplicate_request() -> TestResult {
    let dir = Directory::new()?;
    start(&dir, Timing::Interactive)?.lock()?;
    let mut core = vault(&dir.0, "")?;
    set_time(&mut core, 2, 1, 198_999);
    core.unlock_at(2)?;
    let review = core.begin_timed(request()?, Timing::Interactive, 2)?;
    assert_eq!(
        review.operations().next().ok_or("missing review")?.phase,
        Phase::AwaitingReview
    );
    set_time(&mut core, 2, 1, 199_000);
    let closed = core.recover_journal(2)?;
    assert_eq!(
        closed.operations().next().ok_or("missing expiry")?.phase,
        Phase::Expired
    );
    core.lock()?;
    let mut core = vault(&dir.0, "")?;
    set_time(&mut core, 1, 1, 1);
    core.unlock_at(1)?;
    assert_eq!(
        core.record(answer(true), 1).err(),
        Some(ErrorCategory::StaleState)
    );
    Ok(())
}

#[test]
fn only_deferred_replies_survive_a_reboot() -> TestResult {
    for timing in [Timing::Interactive, Timing::Deferred] {
        let dir = Directory::new()?;
        let core = start(&dir, timing)?;
        core.record(answer(true), 3)?;
        core.lock()?;
        let mut core = vault(&dir.0, "")?;
        set_time(&mut core, 4, 2, 10);
        core.unlock_at(4)?;
        let loaded = core.read_journal()?.ok_or("missing journal")?;
        assert_eq!(loaded.outgoing(id(), 4).is_ok(), timing == Timing::Deferred);
        core.clean_journal()?;
        core.lock()?;
        let mut core = vault(&dir.0, "")?;
        set_time(&mut core, 4, 2, 10);
        let rows = core.unlock_at(4)?.journal.ok_or("missing journal")?;
        let op = rows
            .first()
            .and_then(|c| c.operations.first())
            .ok_or("missing reply")?;
        assert_eq!(op.phase, Phase::Approved);
        assert_eq!(op.bodies_removed, timing == Timing::Interactive);
    }
    Ok(())
}

#[test]
fn a_regressing_or_unavailable_clock_closes_a_pending_request() -> TestResult {
    for sample in [
        Some((1, 1, 2000)),
        Some((2, 1, 999)),
        Some((1, 2, 999)),
        None,
    ] {
        let dir = Directory::new()?;
        start(&dir, Timing::Deferred)?.lock()?;
        let mut core = vault(&dir.0, "")?;
        if let Some((wall, boot, millis)) = sample {
            set_time(&mut core, wall, boot, millis);
        }
        core.unlock_at(0)?;
        let loaded = core.read_journal()?.ok_or("missing journal")?;
        assert_eq!(
            loaded.operations().next().ok_or("missing operation")?.phase,
            Phase::Expired
        );
    }
    Ok(())
}

#[test]
fn a_new_request_needs_valid_boot_evidence_and_a_bounded_lifetime() -> TestResult {
    let dir = Directory::new()?;
    let mut core = vault(&dir.0, "")?;
    core.create()?;
    core.record(pair(), 1)?;
    assert_eq!(
        core.begin_timed(request()?, Timing::Interactive, 2).err(),
        Some(ErrorCategory::StaleState)
    );
    set_time(&mut core, 2, 1, 1000);
    core.unlock_at(2)?;
    let mut long = request()?;
    long.deadline = 303;
    assert_eq!(
        core.begin_timed(long, Timing::Interactive, 2).err(),
        Some(ErrorCategory::StaleState)
    );
    Ok(())
}

#[test]
fn a_compacted_request_cannot_match_an_empty_retry() -> TestResult {
    let dir = Directory::new()?;
    let core = start(&dir, Timing::Interactive)?;
    core.record(Entry::Finish(id(), crate::journal::Outcome::Cancelled), 2)?;
    core.clean_journal()?;
    let version = super::version(&dir)?;
    let mut empty = request()?;
    empty.request.clear();
    assert_eq!(
        core.record(Entry::Begin(empty), 2).err(),
        Some(ErrorCategory::InvalidEvidence)
    );
    core.unlock()?;
    assert_eq!(
        core.record(begin(true), 2).err(),
        Some(ErrorCategory::StaleState)
    );
    assert_eq!(super::version(&dir)?, version);
    Ok(())
}

#[test]
fn a_caller_time_cannot_hide_a_wall_clock_rollback_during_authorization() -> TestResult {
    let dir = Directory::new()?;
    let mut core = start(&dir, Timing::Deferred)?;
    set_time(&mut core, 1, 1, 1001);
    assert_eq!(
        core.record(answer(true), 2).err(),
        Some(ErrorCategory::StaleState)
    );
    core.lock()?;
    let mut reopened = vault(&dir.0, "")?;
    set_time(&mut reopened, 3, 1, 1002);
    let rows = reopened.unlock()?.journal.ok_or("missing journal")?;
    let op = rows
        .first()
        .and_then(|c| c.operations.first())
        .ok_or("missing decision")?;
    assert_eq!(op.phase, Phase::Expired);
    Ok(())
}
