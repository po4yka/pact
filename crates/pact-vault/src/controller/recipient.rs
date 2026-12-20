// SPDX-License-Identifier: MPL-2.0

use super::{
    Bootstrap, ErrorCategory, Operation, Result, STORAGE, SecretBytes, Snapshot, Vault, VaultLease,
    VaultStatus, digest, tx,
};
use crate::{
    BootTime,
    recipient::{Binding, Index},
};
use pact_types::PayloadHash;

#[cfg(feature = "test-exchange")]
mod admission;
#[cfg(feature = "test-exchange")]
mod quorum;
#[cfg(feature = "test-exchange")]
mod stage;

#[derive(Clone, Copy)]
enum Rotation {
    Planned,
    #[cfg(feature = "test-exchange")]
    NewTrial,
}

impl Vault {
    /// Activates a fresh X-Wing key after re-opening the protected successor.
    ///
    /// # Errors
    ///
    /// Rejects a locked session, failed authorization, invalid binding or incomplete write.
    pub fn rotate_recipient(&self) -> Result<VaultStatus> {
        self.perform(
            PayloadHash::from_bytes(digest(b"rotate-recipient")),
            false,
            true,
            |op, lease| {
                let (_, snapshot, dek) = op.authenticated(lease, false)?;
                let updated = op.rotate_recipient(lease, &dek, snapshot, Rotation::Planned)?;
                Ok((updated, ()))
            },
        )
        .map(|(status, ())| status)
    }
}

impl Operation<'_> {
    pub(super) fn clock(&self) -> Result<Option<BootTime>> {
        let Some(now) = self.callback(|| (self.vault.clock)())? else {
            return Ok(None);
        };
        let mut session = self.guard()?;
        if session
            .last_time
            .is_some_and(|last| last.boot == now.boot && now.millis < last.millis)
        {
            return Ok(None);
        }
        session.last_time = Some(now);
        Ok(Some(now))
    }

    fn persist(
        &self,
        lease: &VaultLease,
        dek: &SecretBytes,
        mut snapshot: Snapshot,
        index: &Index,
    ) -> Result<Snapshot> {
        let db = lease.connect(false)?;
        let t = tx(&db)?;
        self.files()?;
        let boot = Bootstrap::read(&t)?;
        if !snapshot.boot.matches(&boot) {
            return Err(ErrorCategory::StaleState);
        }
        Snapshot::read(&t, boot, dek)?;
        snapshot.set_index(index)?;
        snapshot.write(&t, dek)?;
        Snapshot::read(&t, Bootstrap::read(&t)?, dek)?;
        self.commit(t)?;
        self.index_committed.set(true);
        drop(db);
        self.release(lease, &snapshot.boot, dek, None)
            .map_err(|_| ErrorCategory::OutcomeUnknown)
    }

    pub(super) fn maintain(
        &self,
        lease: &VaultLease,
        dek: &SecretBytes,
        mut snapshot: Snapshot,
    ) -> Result<Snapshot> {
        let mut index = snapshot.index()?;
        if index.overlaps() && index.observe(self.clock()?) {
            snapshot = self.persist(lease, dek, snapshot, &index)?;
        }
        if !index.overlaps() {
            self.delete(index.current.opposite()).map_err(|e| {
                if self.index_committed.get() {
                    ErrorCategory::OutcomeUnknown
                } else {
                    e
                }
            })?;
        }
        Ok(snapshot)
    }

    fn rotate_recipient(
        &self,
        lease: &VaultLease,
        dek: &SecretBytes,
        snapshot: Snapshot,
        rotation: Rotation,
    ) -> Result<Snapshot> {
        self.replace_recipient(lease, dek, snapshot, rotation)
            .map_err(|error| {
                if self.index_committed.get() {
                    ErrorCategory::OutcomeUnknown
                } else {
                    error
                }
            })
    }

    fn replace_recipient(
        &self,
        lease: &VaultLease,
        dek: &SecretBytes,
        mut snapshot: Snapshot,
        rotation: Rotation,
    ) -> Result<Snapshot> {
        let mut index = snapshot.index()?;
        let current = index.current;
        if self.guard()?.recipient_generation != current.generation {
            return Err(ErrorCategory::StaleState);
        }
        let generation = current.generation.checked_add(1).ok_or(STORAGE)?;
        current.verify(&self.required(current.slot())?)?;
        let seed = Self::fresh()?;
        let next = Binding::new(generation, &seed)?;
        if index.overlaps() {
            index.close();
            snapshot = self.persist(lease, dek, snapshot, &index)?;
            self.delete(next.slot())?;
        }
        self.protect(next.slot(), &seed)?;
        drop(seed);
        next.verify(&self.required(next.slot())?)?;
        index.activate(next, self.clock()?)?;
        match rotation {
            Rotation::Planned => {}
            #[cfg(feature = "test-exchange")]
            Rotation::NewTrial => index = Index::initial(next),
        }
        let committed = self.persist(lease, dek, snapshot, &index)?;
        if !index.overlaps() {
            self.delete(current.slot())?;
        }
        Ok(committed)
    }
}

use crate::Side;
use pact_codec::Capsule;
use pact_types::Route;
use zeroize::Zeroizing;

impl Vault {
    /// Gets the verified current public key and its generation for a local pairing.
    ///
    /// # Errors
    ///
    /// Rejects failed authorization, an inactive session or an unbound key.
    pub fn recipient_public(&self) -> Result<(u64, Vec<u8>)> {
        self.perform(
            PayloadHash::from_bytes(digest(b"recipient-public")),
            false,
            false,
            |op, lease| {
                let (_, snapshot, _) = op.authenticated(lease, false)?;
                let key = snapshot.index()?.current;
                let public = key.verify(&op.required(key.slot())?)?;
                Ok((snapshot, (key.generation, public)))
            },
        )
        .map(|(_, key)| key)
    }

    /// Saves a route after Rust has authenticated its bundle and confirmed possession.
    /// A peer rotation supersedes all its earlier outbound pins in one commit.
    ///
    /// # Errors
    ///
    /// Rejects conflicts, rollback and an incoming key other than the current key.
    pub fn confirm_route(&self, route: Route, side: Side, public: &[u8]) -> Result<()> {
        if public.len() != 1216 {
            return Err(ErrorCategory::MalformedInput);
        }
        self.perform(
            Index::route_hash(route, side, public)?,
            false,
            true,
            |op, lease| {
                let (_, mut snapshot, dek) = op.authenticated(lease, false)?;
                let mut index = snapshot.index()?;
                if index.register(route, side, public)? {
                    snapshot = op.persist(lease, &dek, snapshot, &index)?;
                }
                Ok((snapshot, ()))
            },
        )
        .map(|_| ())
    }

    /// Opens only the key selected by the header. The Rust provider must authenticate
    /// the packet. Its result still requires the normal signature and policy checks.
    ///
    /// # Errors
    ///
    /// Rejects unknown or expired routes, changed slots, lock and provider errors.
    pub fn receive(
        &self,
        packet: &[u8],
        open: impl FnOnce(&SecretBytes, &Route, &[u8]) -> Result<Zeroizing<Vec<u8>>>,
    ) -> Result<(Route, Zeroizing<Vec<u8>>)> {
        let header = Capsule::read(packet)?.binding;
        self.perform(
            PayloadHash::from_bytes(digest(packet)),
            false,
            false,
            |op, lease| {
                let (_, mut snapshot, dek) = op.authenticated(lease, false)?;
                let mut index = snapshot.index()?;
                let route = index.lookup(header)?;
                let key = index.incoming(&route)?;
                let old = key != index.current;
                if old {
                    op.check_window(lease, &dek, &snapshot, &mut index)?;
                }
                let seed = op.required(key.slot())?;
                if old {
                    op.check_window(lease, &dek, &snapshot, &mut index)?;
                }
                key.verify(&seed)?;
                if old {
                    op.check_window(lease, &dek, &snapshot, &mut index)?;
                }
                let clear = op.callback(|| open(&seed, &route, packet))?;
                drop(seed);
                if old {
                    op.check_window(lease, &dek, &snapshot, &mut index)?;
                    snapshot = op.persist(lease, &dek, snapshot, &index)?;
                    op.check_window(lease, &dek, &snapshot, &mut index)?;
                }
                Ok((snapshot, (route, clear)))
            },
        )
        .map(|(_, result)| result)
    }

    /// Orders the final release of stored bytes with recipient route changes.
    /// The caller supplies the original route and digest from the committed reply.
    /// The closure checks the request deadline and publishes without prompting.
    ///
    /// # Errors
    ///
    /// Rejects modified bytes, a missing or superseded pin, or a failed handoff.
    pub fn handoff_response(
        &self,
        route: &Route,
        packet: &[u8],
        expected: &[u8; 64],
        release: impl FnOnce(&[u8]) -> Result<()>,
    ) -> Result<()> {
        if route.direction != pact_types::Direction::Response
            || Capsule::read(packet)?.binding != route.capsule
            || digest(packet) != *expected
        {
            return Err(ErrorCategory::InvalidEvidence);
        }
        self.perform(
            PayloadHash::from_bytes(*expected),
            false,
            true,
            |op, lease| {
                let (_, snapshot, _) = op.authenticated(lease, false)?;
                snapshot.index()?.outgoing(route)?;
                let _commit = op.guard()?;
                release(packet)?;
                Ok((snapshot, ()))
            },
        )
        .map(|_| ())
    }
}

impl Operation<'_> {
    fn check_window(
        &self,
        lease: &VaultLease,
        dek: &SecretBytes,
        snapshot: &Snapshot,
        index: &mut Index,
    ) -> Result<()> {
        index.observe(self.clock()?);
        if index.overlaps() {
            return Ok(());
        }
        let db = lease.connect(false)?;
        let fresh = self.read(&db, dek)?;
        if fresh.boot.matches(&snapshot.boot) {
            let mut closed = fresh.index()?;
            closed.close();
            self.persist(lease, dek, fresh, &closed)?;
            self.delete(closed.current.opposite())
                .map_err(|_| ErrorCategory::OutcomeUnknown)?;
        }
        Err(ErrorCategory::StaleState)
    }
}
