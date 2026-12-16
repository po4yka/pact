// SPDX-License-Identifier: MPL-2.0

use super::*;

#[test]
fn one_admission_key_open_per_command_including_signature_checks() {
    fn take(v: AdmissionView, who: &Device) -> Vec<u8> {
        if v.has_packet { packet(who) } else { vec![] }
    }
    fn step(who: &Device, a: Action, data: &[u8]) -> Vec<u8> {
        take(apply(who, a, data), who)
    }
    fn start(who: &Device, role: Role) -> Vec<u8> {
        take(who.session.admission_start(role).unwrap(), who)
    }
    fn link(b: &Device, p: &Device, bc: &[u8], pc: &[u8]) -> (Vec<u8>, Vec<u8>) {
        step(b, Action::ReadCard, pc);
        step(p, Action::ReadCard, bc);
        let bo = step(b, Action::ConfirmPeer, &[]);
        let po = step(p, Action::ConfirmPeer, &[]);
        step(b, Action::ReadSetup, &po);
        step(p, Action::ReadSetup, &bo);
        (
            step(b, Action::ConfirmLink, &[]),
            step(p, Action::ConfirmLink, &[]),
        )
    }
    let b = device(1);
    let d = device(2);
    let c = device(3);
    let bc = start(&b, Role::Broker);
    let cc = start(&c, Role::Contact);
    let (bc2, _) = link(&b, &c, &bc, &cc);
    let dc = start(&d, Role::Device);
    let (_, proof) = link(&b, &d, &bc2, &dc);
    step(&b, Action::Receive, &proof);
    let notice = step(&b, Action::Admit, &[]);
    step(&c, Action::Receive, &notice);
    let consent = step(&c, Action::Consent, &[]);
    let pins = step(&b, Action::Receive, &consent);
    let offer = step(&d, Action::Receive, &pins);
    let intro = step(&b, Action::Receive, &offer);
    let reply = step(&c, Action::Receive, &intro);
    step(&d, Action::Receive, &reply);
    let a = step(&d, Action::Challenge, &[]);
    let z = step(&c, Action::Challenge, &[]);
    let ad = step(&d, Action::Receive, &z);
    let ac = step(&c, Action::Receive, &a);
    step(&c, Action::Receive, &ad);
    let active = apply(&d, Action::Receive, &ac);
    let decision_checks = active.decision_vault_checks.unwrap();
    take(active, &d);
    let count = |w: &Device| w.slots.presence.load(Ordering::SeqCst);
    let before = count(&d);
    let ask = step(&d, Action::Verify, &[]);
    let send = count(&d) - before;
    step(&c, Action::Receive, &ask);
    let before = count(&c);
    let answer = step(&c, Action::Verify, &[]);
    let respond = count(&c) - before;
    let done = receive(&d, &answer);
    assert_eq!(
        done.step,
        "Carol confirmed the test contact check. Both signatures verified."
    );
    let steps = d.authorizations.lock().unwrap();
    let four = [1, 2, 3, 4].map(|i| crate::Authorization::new(i, 4));
    assert_eq!(steps.windows(4).filter(|s| *s == four).count(), 2);
    let totals = [count(&b), count(&d), count(&c)];
    assert_eq!(
        (send, respond),
        (u64::from(decision_checks), u64::from(decision_checks)),
        "{totals:?}"
    );
    assert_eq!(totals, [43, 46, 47]);
}

#[test]
fn admission_access_ends_on_error_and_does_not_cross_calls_or_threads() {
    use pact_types::ErrorCategory;
    let d = device(1);
    d.session.admission_start(Role::Broker).unwrap();
    let vault = &d.session.vault;
    let count = || d.slots.presence.load(Ordering::SeqCst);
    let before = count();
    let run = vault.with_admission_command(|| {
        vault.read_admission()?;
        assert_eq!(d.session.admission_packet(), Err(ExchangeError::Stale));
        std::thread::scope(|s| {
            s.spawn(|| assert_eq!(d.session.admission_packet(), Err(ExchangeError::Stale)))
                .join()
                .unwrap();
        });
        vault.read_admission()?;
        assert_eq!(count(), before + 1);
        Err::<(), _>(ErrorCategory::Cancelled)
    });
    assert_eq!(run, Err(ErrorCategory::Cancelled));
    packet(&d);
    assert_eq!(count(), before + 3);
    let locked = vault.with_admission_command(|| {
        vault.read_admission()?;
        d.session.lock();
        vault.read_admission().map(|_| ())
    });
    assert_eq!(locked, Err(ErrorCategory::Locked));
    assert_eq!(count(), before + 4);
}

#[test]
fn a_rotated_dek_invalidates_admission_access_until_a_fresh_unlock() {
    use pact_types::ErrorCategory;
    let d = device(1);
    d.session.admission_start(Role::Broker).unwrap();
    let vault = &d.session.vault;
    let result = vault.with_admission_command(|| {
        vault.read_admission()?;
        vault.rotate()?;
        vault.read_admission().map(|_| ())
    });
    assert_eq!(result, Err(ErrorCategory::StaleState));
    assert!(d.session.admission_packet().is_err());
    assert!(d.session.admission_resume().unwrap().has_packet);
}
