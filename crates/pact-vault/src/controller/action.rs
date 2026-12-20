// SPDX-License-Identifier: MPL-2.0

use pact_crypto::vault::SystemEntropy;
use pact_types::{
    CancellationGeneration, DeviceEpoch, OperationId, OperationToken, PolicyVersion,
    SessionGeneration,
};

use super::{PayloadHash, Result, Snapshot, VaultStatus, digest};

impl super::Session {
    pub(super) fn deactivate(&mut self) {
        self.active = None;
        #[cfg(feature = "test-exchange")]
        if let Some(command) = &mut self.command {
            command.invalidate();
        }
    }
}

#[derive(Clone, Copy)]
pub(super) enum Action<'a> {
    Create,
    Rotate,
    VerifySeed,
    Label(&'a str),
}

impl Action<'_> {
    pub(super) fn payload_hash(self) -> Result<PayloadHash> {
        let mut encoded = pact_codec::Writer::default();
        let (name, argument) = match self {
            Self::Create => ("create", ""),
            Self::Rotate => ("rotate", ""),
            Self::VerifySeed => ("verify-seed", ""),
            Self::Label(label) => ("set-label", label),
        };
        encoded.array(2)?;
        encoded.text(name)?;
        encoded.text(argument)?;
        Ok(PayloadHash::from_bytes(digest(&zeroize::Zeroizing::new(
            encoded.finish(),
        ))))
    }
}

pub(super) fn token(epoch: u64, hash: PayloadHash) -> Result<OperationToken> {
    let operation_id = OperationId::from_bytes(SystemEntropy::public_bytes()?);
    Ok(OperationToken {
        operation_id,
        session_generation: SessionGeneration::new(epoch),
        device_epoch: DeviceEpoch::new(0),
        policy_version: PolicyVersion::new(1),
        immutable_payload_hash: hash,
        cancellation_generation: CancellationGeneration::new(epoch),
    })
}

pub(super) fn status(snapshot: &Snapshot) -> Result<VaultStatus> {
    let index = snapshot.index()?;
    let journal = snapshot.journal()?;
    Ok(VaultStatus {
        journal_capacity: journal
            .as_ref()
            .map(crate::journal::Journal::capacity)
            .transpose()?,
        journal: journal.map(|journal| journal.view(&index)),
        recipient_generation: index.current.generation,
        retiring_generation: index.retiring(),
        key_generation: snapshot.boot.generation,
        label: snapshot.label()?.to_owned(),
    })
}
