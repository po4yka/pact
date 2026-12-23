// SPDX-License-Identifier: MPL-2.0

//! Admission of one secondary device. Both devices first pair in person.
//! Each endpoint needs a separate pin. No route, private key, approval
//! or management privilege is inherited from the other device.

mod event;
pub(crate) mod proof;

use crate::{
    TrialError::{Rejected, Stale, Unavailable},
    TrialExchange, TrialManagement,
    error::Result,
    identity::Card,
    journal::Journal,
    pairing::{Pairing, fingerprint},
};
use pact_types::DeviceId;
pub(crate) use proof::Authorization;

const MAX_PROOF: usize = 12_288;
pub(crate) const MAX_NOTICE: usize = 32_768;

/// A signed device association verified against local keys. The event
/// contains public identifiers and a public device card.
#[derive(Clone, uniffi::Record)]
pub struct TrialDeviceLink {
    /// The name from the primary's pinned card.
    pub primary_name: String,
    /// The fingerprint of the managing device.
    pub primary_id: String,
    /// The name from the secondary's pinned card.
    pub secondary_name: String,
    /// The fingerprint of the new device.
    pub secondary_id: String,
    /// Original bytes during inspection or for a linked endpoint. Empty for other readers.
    pub event: Vec<u8>,
}

pub(crate) struct Link {
    pub(crate) log: crate::trust::Log,
    pub(crate) primary: DeviceId,
    pub(crate) secondary: DeviceId,
    pub(crate) event: Vec<u8>,
}

impl Link {
    pub(crate) fn has(&self, id: DeviceId) -> bool {
        self.primary == id || self.secondary == id
    }

    pub(crate) fn active(&self, journal: &Journal) -> bool {
        !journal
            .pins
            .iter()
            .any(|pin| pin.revoked && self.has(pin.device))
    }

    pub(crate) fn display(&self, journal: &Journal) -> Result<TrialDeviceLink> {
        Ok(TrialDeviceLink {
            primary_name: journal.device(&self.primary)?.name.as_str().to_owned(),
            primary_id: fingerprint(self.primary.as_bytes()),
            secondary_name: journal.device(&self.secondary)?.name.as_str().to_owned(),
            secondary_id: fingerprint(self.secondary.as_bytes()),
            event: if self.has(journal.local_card()?.device) {
                self.event.clone()
            } else {
                Vec::new()
            },
        })
    }
}

pub(crate) struct Setup {
    pub(crate) primary: Card,
    pub(crate) secondary: Card,
    head: [u8; 64],
}

impl Setup {
    fn paired(journal: &Journal, id: &[u8], primary_local: bool) -> Result<Self> {
        let pin = journal.active(id)?;
        let local = journal.local_card()?;
        let peer = Pairing::admission_peer(journal.local_card()?, pin)?;
        journal.check_unlinked(local.device, peer.device)?;
        let (primary, secondary) = if primary_local {
            (local, peer)
        } else {
            (peer, local)
        };
        Ok(Self {
            primary,
            secondary,
            head: pin.head,
        })
    }

    fn check_head(&self, journal: &Journal) -> Result<()> {
        let local = journal.local_card()?.device;
        let peer = if self.primary.device == local {
            self.secondary.device
        } else if self.secondary.device == local {
            self.primary.device
        } else {
            return Ok(());
        };
        if !journal
            .pins
            .iter()
            .any(|p| p.device == peer && p.head == self.head)
        {
            return Err(Rejected);
        }
        Ok(())
    }
}

impl Journal {
    pub(crate) fn local_card(&self) -> Result<Card> {
        Card::read(&self.profile.as_ref().ok_or(Stale)?.card)
    }

    pub(crate) fn device(&self, id: &DeviceId) -> Result<Card> {
        if let Some(pin) = self.pins.iter().find(|p| p.device == *id) {
            return Pairing::admission_peer(self.local_card()?, pin);
        }
        let local = self.local_card()?;
        if local.device != *id {
            return Err(Rejected);
        }
        Ok(local)
    }

    /// A single preceding device can endorse only one transition. Revocation
    /// hides a link, but must not let either endpoint reuse that transition.
    pub(crate) fn check_unlinked(&self, primary: DeviceId, secondary: DeviceId) -> Result<()> {
        if self
            .links
            .iter()
            .any(|l| l.has(primary) || l.has(secondary))
        {
            return Err(Stale);
        }
        Ok(())
    }

    pub(crate) fn save_link(&mut self, event: Vec<u8>, reopening: bool) -> Result<()> {
        let setup = Setup::verify(self, &event)?;
        let link = Link {
            log: crate::trust::Log::default(),
            primary: setup.primary.device,
            secondary: setup.secondary.device,
            event,
        };
        if !reopening {
            if !link.active(self) {
                return Err(Stale);
            }
            if self.links.iter().any(|l| l.event == link.event) {
                return Ok(());
            }
        }
        self.check_unlinked(link.primary, link.secondary)?;
        self.links.push(link);
        Ok(())
    }
}

#[uniffi::export]
impl TrialExchange {
    /// On the new device, prove possession of both signing pairs to the
    /// selected primary, bound to the already confirmed setup transcript.
    ///
    /// # Errors
    ///
    /// Rejects unpaired, revoked or already linked devices and failed signatures.
    pub fn device_proof(
        &self,
        relationship_id: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<Vec<u8>> {
        self.run(move |s| {
            let mut auth = Authorization::new(self, signer.as_ref(), &s.journal.original)?;
            let setup = Setup::paired(&s.journal, &relationship_id, false)?;
            setup.prove(&mut auth)
        })
    }

    /// On the primary, verify the new device's proof and authorize a single
    /// admission. The caller confirms the selected fingerprint before signing.
    ///
    /// # Errors
    ///
    /// Rejects a mismatched proof, a conflicting link or unsuccessful storage.
    pub fn admit_device(
        &self,
        relationship_id: Vec<u8>,
        proof: Vec<u8>,
        signer: Box<dyn TrialManagement>,
    ) -> Result<Vec<u8>> {
        self.run(move |s| {
            let mut auth = Authorization::new(self, signer.as_ref(), &s.journal.original)?;
            let setup = Setup::paired(&s.journal, &relationship_id, true)?;
            let event = setup.endorse(&mut auth, &proof)?;
            s.journal.save_link(event.clone(), false)?;
            Ok(event)
        })
    }

    /// Verify both pins and the proof before the user accepts the association.
    /// The same checks run again at commit. No route comes from the file.
    ///
    /// # Errors
    /// Rejects an invalid association, an inactive pin or a conflicting link.
    pub fn inspect_device(&self, event: Vec<u8>) -> Result<TrialDeviceLink> {
        self.run(move |s| {
            let journal = &s.journal;
            let setup = Setup::verify(journal, &event)?;
            let link = Link {
                log: crate::trust::Log::default(),
                primary: setup.primary.device,
                secondary: setup.secondary.device,
                event,
            };
            if !link.active(journal) {
                return Err(Stale);
            }
            if !journal.links.iter().any(|l| l.event == link.event) {
                journal.check_unlinked(link.primary, link.secondary)?;
            }
            let mut preview = link.display(journal)?;
            preview.event = link.event;
            Ok(preview)
        })
    }

    /// Record a public admission between two locally verified devices.
    /// A repeat of the same event does not create a second record.
    ///
    /// # Errors
    ///
    /// Fails on missing pins, invalid endorsements, revoked devices or conflicts.
    pub fn accept_device(&self, event: Vec<u8>) -> Result<()> {
        self.run(move |s| {
            self.store.as_ref().ok_or(Unavailable)?;
            s.journal.save_link(event, false)
        })
    }

    /// List verified associations with two active endpoints.
    ///
    /// # Errors
    ///
    /// Fails when the store is stale, locked or invalid.
    pub fn device_links(&self) -> Result<Vec<TrialDeviceLink>> {
        self.run(|s| {
            s.journal
                .links
                .iter()
                .filter(|l| l.active(&s.journal) && !l.log.terminal())
                .map(|l| l.display(&s.journal))
                .collect()
        })
    }
}
