// SPDX-License-Identifier: MPL-2.0

//! The rules that only the remote path has (`protocol/schemas/remote-pairing.md`):
//! the commitment text, the file, the transcript label, the permitted requests
//! and the end of an exchange.

use pact_codec::{Reader, Writer};
use pact_crypto::secret::SecretBytes;
use pact_trust::{Domain, Reading, RelationshipPolicy};
use pact_types::{ErrorCategory, PairingId, RelationshipId};

use super::{Commitment, Exchange, Package, Party, Path, Role, offer::optional};
use crate::response::Payload;

const PREFIX: &str = "pactpair1:";
const WORD_LEN: usize = 175;
const MAX_MESSAGE_LEN: usize = 4096;
/// Base32 of RFC 4648. It has only letters and digits, because a messenger can
/// remove other characters.
const ALPHABET: &[u8; 32] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
const SYMBOL_BITS: usize = 5;
const FORMAT_VERSION: u64 = 1;
const EXCHANGE_MILLIS: u64 = 86_400_000;
const REMOTE_TRANSCRIPT: &str = "Pact/RemotePairing/1";
/// The request types that a remote pairing can permit. It must permit the
/// first one, the contact check.
const REMOTE_INTENTS: [u64; 5] = [1, 2, 7, 8, 9];

/// The label of the transcript of `path`. The remote path has no label of
/// another domain.
pub(super) const fn label(path: Path, domain: Domain) -> &'static str {
    match path {
        Path::InPerson => domain.transcript(),
        Path::Remote => REMOTE_TRANSCRIPT,
    }
}

impl Exchange {
    /// Joins the two parties of a remote pairing. The transcript has its own
    /// label.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::new`], and
    /// - [`ErrorCategory::InvalidEvidence`] if the policy does not permit the
    ///   contact check, or permits a type that a remote contact cannot have.
    /// - [`ErrorCategory::UnsupportedCapability`] for parties of the trial.
    pub fn remote(
        role: Role,
        own: Party,
        peer: Party,
        relationship: RelationshipId,
        policy: RelationshipPolicy,
    ) -> Result<Self, ErrorCategory> {
        if own.domain() != Domain::PRODUCTION {
            return Err(ErrorCategory::UnsupportedCapability);
        }
        let permitted = policy.intents().contains(&REMOTE_INTENTS[0])
            && policy.intents().iter().all(|t| REMOTE_INTENTS.contains(t));
        if !permitted {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Self::on(Path::Remote, role, own, peer, relationship, policy)
    }

    /// [`Self::respond`] for a remote pairing.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::respond`] and [`Self::remote`]. A confirmation
    /// of a pairing in person is [`ErrorCategory::MalformedInput`].
    pub fn respond_remote(
        own: Party,
        peer: Party,
        confirmation: &Payload<'_>,
    ) -> Result<(Self, SecretBytes), ErrorCategory> {
        Self::respond_on(Path::Remote, own, peer, confirmation)
    }
}

impl Commitment {
    /// The text of this commitment for the verified chat.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn text(&self) -> Result<String, ErrorCategory> {
        let bytes = self.encode_on(Path::Remote)?;
        Ok(format!("{PREFIX}{}", base32(&bytes)))
    }

    /// Reads the text of the peer from a complete message. `own` is the role of
    /// this device. The bytes prove nothing alone: the user must first confirm
    /// that the message came from the verified chat.
    ///
    /// # Errors
    ///
    /// - [`ErrorCategory::MalformedInput`] if the message is above 4 KiB, does
    ///   not have exactly one word with the prefix, or the word violates the
    ///   registry.
    /// - [`ErrorCategory::InvalidEvidence`] for a text with the code of this
    ///   device: the text is reflected, or both people started an exchange.
    pub fn from_text(own: Role, message: &str) -> Result<Self, ErrorCategory> {
        if message.len() > MAX_MESSAGE_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut words = message
            .split_whitespace()
            .filter(|word| word.starts_with(PREFIX));
        let (Some(word), None) = (words.next(), words.next()) else {
            return Err(ErrorCategory::MalformedInput);
        };
        let bytes = word
            .strip_prefix(PREFIX)
            .filter(|_| word.len() == WORD_LEN)
            .and_then(from_base32)
            .ok_or(ErrorCategory::MalformedInput)?;
        let commitment = Self::decode_on(Path::Remote, &bytes)?;
        if commitment.role != own.peer() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(commitment)
    }

    /// Refuses a commitment of another pairing, and a second commitment that
    /// differs from the `accepted` one. A second one can show an attack, so the
    /// application then tells the user to stop. The initiator made `pairing`. A
    /// responder takes it from the first text that it accepts, so it has nothing
    /// to compare before that.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] for such a commitment.
    pub fn refuse_other(
        &self,
        pairing: PairingId,
        accepted: Option<&Self>,
    ) -> Result<(), ErrorCategory> {
        if self.pairing != pairing || accepted.is_some_and(|first| first != self) {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }

    /// Refuses a commitment of a pairing that this device `used` before, also in
    /// an exchange that ended. The caller does not check the accepted commitment
    /// of an open exchange again.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InvalidEvidence`] for such a commitment.
    pub fn refuse_used(&self, used: &[PairingId]) -> Result<(), ErrorCategory> {
        if used.contains(&self.pairing) {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(())
    }
}

/// Unpadded base32.
fn base32(bytes: &[u8]) -> String {
    let bits: Vec<bool> = bytes
        .iter()
        .flat_map(|byte| (0..8).rev().map(move |i| (byte >> i) & 1 == 1))
        .collect();
    bits.chunks(SYMBOL_BITS)
        .map(|symbol| {
            let zeros = core::iter::repeat(false);
            let value = symbol
                .iter()
                .copied()
                .chain(zeros)
                .take(SYMBOL_BITS)
                .fold(0_u8, push_bit);
            char::from(
                ALPHABET
                    .get(usize::from(value))
                    .copied()
                    .unwrap_or_default(),
            )
        })
        .collect()
}

/// Reads unpadded base32. An unused bit that is not zero is a rejection.
fn from_base32(text: &str) -> Option<Vec<u8>> {
    let mut bits = Vec::new();
    for symbol in text.bytes() {
        let value = ALPHABET.iter().position(|known| *known == symbol)?;
        bits.extend((0..SYMBOL_BITS).rev().map(|i| (value >> i) & 1 == 1));
    }
    let (bytes, unused) = bits.as_chunks::<8>();
    let exact = unused.iter().all(|bit| !bit);
    exact.then(|| {
        bytes
            .iter()
            .map(|eight| eight.iter().copied().fold(0, push_bit))
            .collect()
    })
}

fn push_bit(value: u8, bit: bool) -> u8 {
    (value << 1) | u8::from(bit)
}

/// One file of the remote path. It is not signed, and its kind proves nothing.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum File {
    /// The offer and its items: kind 1 of the initiator, kind 2 of the
    /// responder.
    Offer(Role, Package),
    /// Kind 3: the capsules of the types 13 and 14 of the initiator.
    Confirmation([Vec<u8>; 2]),
    /// Kind 4: the capsules of the types 13, 14 and 12 of the responder.
    Answer([Vec<u8>; 3]),
    /// Kind 5: the capsule of type 12 of the initiator.
    Acknowledgment([Vec<u8>; 1]),
}

impl File {
    /// The largest size of a file in bytes.
    pub const MAX_LEN: usize = 32 * 1024;

    /// Encodes the file.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the file is above
    /// [`Self::MAX_LEN`].
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        fn present(capsules: &[Vec<u8>]) -> Vec<Option<&[u8]>> {
            capsules.iter().map(|c| Some(c.as_slice())).collect()
        }
        let (kind, items) = match self {
            Self::Offer(role, package) => (
                role.value(),
                vec![
                    Some(package.offer.as_slice()),
                    Some(&package.bundle),
                    package.biometric.as_deref(),
                    Some(&package.state),
                    Some(&package.policy),
                ],
            ),
            Self::Confirmation(capsules) => (3, present(capsules)),
            Self::Answer(capsules) => (4, present(capsules)),
            Self::Acknowledgment(capsules) => (5, present(capsules)),
        };
        let mut w = Writer::default();
        w.array(3)?;
        w.uint(FORMAT_VERSION)?;
        w.uint(kind)?;
        w.array(count(items.len())?)?;
        for item in items {
            match item {
                Some(bytes) => w.bytes(bytes)?,
                None => w.null()?,
            }
        }
        let file = w.finish();
        if file.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(file)
    }

    /// The role of the device that sends a file of this kind.
    #[must_use]
    pub const fn sender(&self) -> Role {
        match self {
            Self::Offer(role, _) => *role,
            Self::Confirmation(_) | Self::Acknowledgment(_) => Role::Initiator,
            Self::Answer(_) => Role::Responder,
        }
    }

    /// Reads a file of the peer. `own` is the role of this device. The kind
    /// proves nothing, so this finds only a mistake, for example the own file
    /// from the shared chat.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::decode`], and [`ErrorCategory::InvalidEvidence`]
    /// for a kind that this device sends.
    pub fn from_peer(own: Role, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let file = Self::decode(bytes)?;
        if file.sender() != own.peer() {
            return Err(ErrorCategory::InvalidEvidence);
        }
        Ok(file)
    }

    /// Decodes a file of any kind. The decoders of the items check the limits of
    /// the items.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(3)?;
        r.require(FORMAT_VERSION)?;
        let file = match r.uint()? {
            kind @ (1 | 2) => Self::Offer(Role::from_value(kind)?, package(&mut r)?),
            3 => Self::Confirmation(capsules(&mut r)?),
            4 => Self::Answer(capsules(&mut r)?),
            5 => Self::Acknowledgment(capsules(&mut r)?),
            _ => return Err(ErrorCategory::MalformedInput),
        };
        r.finish()?;
        Ok(file)
    }
}

fn count(items: usize) -> Result<u64, ErrorCategory> {
    u64::try_from(items).map_err(|_| ErrorCategory::InternalFailure)
}

fn item(r: &mut Reader<'_>) -> Result<Vec<u8>, ErrorCategory> {
    Ok(r.bytes(File::MAX_LEN)?.to_vec())
}

fn package(r: &mut Reader<'_>) -> Result<Package, ErrorCategory> {
    r.array(5)?;
    Ok(Package {
        offer: item(r)?,
        bundle: item(r)?,
        biometric: optional(r, item)?,
        state: item(r)?,
        policy: item(r)?,
    })
}

fn capsules<const N: usize>(r: &mut Reader<'_>) -> Result<[Vec<u8>; N], ErrorCategory> {
    r.array(count(N)?)?;
    let mut capsules = [const { Vec::new() }; N];
    for capsule in &mut capsules {
        *capsule = item(r)?;
    }
    Ok(capsules)
}

/// Whether an exchange that is not complete has ended. `created` is the reading
/// at the start: the creation of the offer for the initiator, and the acceptance
/// of the text for the responder. A file that waits for its text uses the reading
/// at its storage. `last_utc` is the last stored UTC reading in milliseconds. The
/// device checks this at each step.
#[must_use]
pub fn exchange_ended(created: Reading, last_utc: u64, now: Reading) -> bool {
    let age = now.utc.saturating_sub(created.utc);
    let elapsed = now.elapsed.checked_sub(created.elapsed);
    now.utc < last_utc.max(created.utc)
        || age >= EXCHANGE_MILLIS
        || (now.boot == created.boot && elapsed.is_none_or(|age| age >= EXCHANGE_MILLIS))
}
