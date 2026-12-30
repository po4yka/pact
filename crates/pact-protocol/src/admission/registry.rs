// SPDX-License-Identifier: MPL-2.0

//! The two QR codes, the transcript and the items of step 4.

use pact_codec::{Reader, Writer};
use pact_crypto::vault::digest;
use pact_trust::{ApprovalPermission, Domain};
use pact_types::{ErrorCategory, KeyBundleHash, MemberReference, RoutingReference, TrustStateHash};

use crate::CriticalText;

const FORMAT_VERSION: u64 = 1;
/// The roles 1 and 2 belong to the pairing.
const ROLE_NEW: u64 = 3;
const ROLE_ADMITTING: u64 = 4;
const TRANSCRIPT_FIELDS: u64 = 8;

/// The content of the QR code of the new device (step 1).
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Request {
    /// The bundle hash of the new device.
    pub bundle: KeyBundleHash,
    /// The route to the new device. It ends with the admission.
    pub route: RoutingReference,
    /// The name of the new device, at most [`Transcript::MAX_NAME_LEN`] bytes.
    pub name: CriticalText,
}

impl Request {
    /// The largest size of an encoded request in bytes.
    pub const MAX_LEN: usize = 192;

    /// Encodes the QR code.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the name is too long.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let name = bounded(&self.name)?;
        let mut w = Writer::default();
        w.array(5)?;
        w.uint(FORMAT_VERSION)?;
        w.uint(ROLE_NEW)?;
        w.bytes(self.bundle.as_bytes())?;
        w.bytes(self.route.as_bytes())?;
        w.text(name)?;
        Ok(w.finish())
    }

    /// Decodes the QR code. The bytes prove nothing alone: the user must scan the other phone directly.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let mut r = code(bytes, Self::MAX_LEN, 5, ROLE_NEW)?;
        let request = Self {
            bundle: KeyBundleHash::from_bytes(r.fixed()?),
            route: RoutingReference::from_bytes(r.fixed()?),
            name: read_name(&mut r)?,
        };
        r.finish()?;
        if request.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(request)
    }
}

/// The content of the QR code of the admitting device (step 3).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Grant {
    /// The `admission_id`.
    pub id: [u8; 32],
    /// The `admission_hash`.
    pub hash: [u8; 64],
    /// The route to the admitting device. It ends with the admission.
    pub route: RoutingReference,
}

impl Grant {
    /// The largest size of an encoded grant in bytes.
    pub const MAX_LEN: usize = 160;

    /// Encodes the QR code.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        w.array(5)?;
        w.uint(FORMAT_VERSION)?;
        w.uint(ROLE_ADMITTING)?;
        w.bytes(&self.id)?;
        w.bytes(&self.hash)?;
        w.bytes(self.route.as_bytes())?;
        Ok(w.finish())
    }

    /// Decodes the QR code. The bytes prove nothing alone: the user must scan the other phone directly.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        let mut r = code(bytes, Self::MAX_LEN, 5, ROLE_ADMITTING)?;
        let grant = Self {
            id: r.fixed()?,
            hash: r.fixed()?,
            route: RoutingReference::from_bytes(r.fixed()?),
        };
        r.finish()?;
        if grant.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(grant)
    }
}

/// The admission transcript.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Transcript {
    /// Fresh from the CSPRNG of the admitting device.
    pub id: [u8; 32],
    /// The person. The new device takes this value.
    pub member: MemberReference,
    /// The bundle hash of the admitting device.
    pub admitting: KeyBundleHash,
    /// The bundle hash of the new device.
    pub new: KeyBundleHash,
    /// The hash of the current identity state.
    pub preceding: TrustStateHash,
    /// Whether the new device gets the management permission.
    pub management: bool,
    /// The approval permission of the new device.
    pub approval: ApprovalPermission,
    /// The name of the new device.
    pub name: CriticalText,
}

impl Transcript {
    /// The largest size of a device name in bytes.
    pub const MAX_NAME_LEN: usize = 64;
    /// The largest size of an encoded transcript in bytes.
    pub const MAX_LEN: usize = 512;

    /// Encodes the transcript with its label.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for a long name, two equal bundles or the permissions `[0, 0]`.
    pub fn encode(&self, domain: Domain) -> Result<Vec<u8>, ErrorCategory> {
        let name = bounded(&self.name)?;
        if self.admitting == self.new
            || (!self.management && self.approval == ApprovalPermission::None)
        {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut w = Writer::default();
        w.array(TRANSCRIPT_FIELDS)?;
        w.text(domain.admission())?;
        w.bytes(&self.id)?;
        w.bytes(self.member.as_bytes())?;
        w.bytes(self.admitting.as_bytes())?;
        w.bytes(self.new.as_bytes())?;
        w.bytes(self.preceding.as_bytes())?;
        w.array(2)?;
        w.uint(u64::from(self.management))?;
        w.uint(self.approval.value())?;
        w.text(name)?;
        Ok(w.finish())
    }

    /// Decodes a transcript. The bytes are not authenticated.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(domain: Domain, bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(TRANSCRIPT_FIELDS)?;
        if r.text(domain.admission().len())? != domain.admission() {
            return Err(ErrorCategory::MalformedInput);
        }
        let id = r.fixed()?;
        let member = MemberReference::from_bytes(r.fixed()?);
        let admitting = KeyBundleHash::from_bytes(r.fixed()?);
        let new = KeyBundleHash::from_bytes(r.fixed()?);
        let preceding = TrustStateHash::from_bytes(r.fixed()?);
        r.array(2)?;
        let management = match r.uint()? {
            0 => false,
            1 => true,
            _ => return Err(ErrorCategory::MalformedInput),
        };
        let transcript = Self {
            id,
            member,
            admitting,
            new,
            preceding,
            management,
            approval: ApprovalPermission::from_value(r.uint()?)?,
            name: read_name(&mut r)?,
        };
        r.finish()?;
        // The encoder also has the rules that relate the fields.
        if transcript.encode(domain)? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(transcript)
    }

    /// The `admission_hash`.
    ///
    /// # Errors
    ///
    /// The errors of [`Self::encode`].
    pub fn hash(&self, domain: Domain) -> Result<[u8; 64], ErrorCategory> {
        Ok(digest(&self.encode(domain)?))
    }
}

/// The exact bytes of the items of step 4. The registry gives them no common encoding.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Package {
    /// The admission transcript.
    pub transcript: Vec<u8>,
    /// The bundle core of each device of the state that does not have `[0, 0]`.
    pub bundles: Vec<Vec<u8>>,
    /// The current identity state.
    pub state: Vec<u8>,
    /// The identity policy.
    pub policy: Vec<u8>,
}

fn bounded(name: &CriticalText) -> Result<&str, ErrorCategory> {
    if name.as_str().len() > Transcript::MAX_NAME_LEN {
        return Err(ErrorCategory::MalformedInput);
    }
    Ok(name.as_str())
}

fn read_name(r: &mut Reader<'_>) -> Result<CriticalText, ErrorCategory> {
    CriticalText::new(r.text(Transcript::MAX_NAME_LEN)?.to_owned())
}

/// Opens a QR code `[1, role, …]`.
fn code(bytes: &[u8], limit: usize, fields: u64, role: u64) -> Result<Reader<'_>, ErrorCategory> {
    if bytes.len() > limit {
        return Err(ErrorCategory::MalformedInput);
    }
    let mut r = Reader::new(bytes);
    r.array(fields)?;
    r.require(FORMAT_VERSION)?;
    r.require(role)?;
    Ok(r)
}
