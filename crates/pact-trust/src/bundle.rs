// SPDX-License-Identifier: MPL-2.0

//! The key bundle of a device (`protocol/schemas/key-bundle.md`).

use pact_codec::{Reader, Writer};
use pact_crypto::{
    signature::{CompositeVerifyingKey, MlDsa87PublicKey, P256PublicKey},
    vault::digest,
};
use pact_types::{DeviceEpoch, DeviceId, ErrorCategory, KeyBundleHash, KeyPurpose, PolicyVersion};

use crate::Domain;

const FORMAT_VERSION: u64 = 1;
const CORE_FIELDS: u64 = 9;
const SIGNATURE_PROFILE: u64 = 1;
const ENCRYPTION_PROFILE: u64 = 2;
const BIOMETRIC_USAGE: u64 = 4;
/// `Pact-Sign-1` and `Pact-Seal-2`, the only profiles of version 1.
pub(crate) const PROFILES: [u64; 2] = [1, 2];

/// The public keys of one composite signing bundle and their version.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SigningKeys {
    classic: [u8; P256PublicKey::LEN],
    quantum: Vec<u8>,
    version: u64,
}

impl SigningKeys {
    /// Checks and keeps the encoded keys (`docs/CRYPTOGRAPHY.md` §7.2).
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] for a wrong length, a P-256 key that
    /// is not on the curve, or the version 0.
    pub fn new(classic: &[u8], quantum: &[u8], version: u64) -> Result<Self, ErrorCategory> {
        let keys = Self {
            classic: classic
                .try_into()
                .map_err(|_| ErrorCategory::MalformedInput)?,
            quantum: quantum.to_vec(),
            version,
        };
        keys.verifying_key()?;
        if version == 0 {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(keys)
    }

    /// The uncompressed P-256 key.
    #[must_use]
    pub const fn classic(&self) -> &[u8; P256PublicKey::LEN] {
        &self.classic
    }

    /// The ML-DSA-87 key.
    #[must_use]
    pub fn quantum(&self) -> &[u8] {
        &self.quantum
    }

    /// Returns the two keys for the check of a composite signature.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if a key does not import.
    pub fn verifying_key(&self) -> Result<CompositeVerifyingKey, ErrorCategory> {
        Ok(CompositeVerifyingKey::new(
            P256PublicKey::from_bytes(&self.classic)?,
            MlDsa87PublicKey::from_bytes(&self.quantum)?,
        ))
    }

    /// Whether one of the two keys is equal to a key of `other`.
    #[must_use]
    pub fn shares(&self, other: &Self) -> bool {
        self.classic == other.classic || self.quantum == other.quantum
    }

    /// The largest size of an encoded biometric bundle in bytes.
    pub const MAX_BIOMETRIC_LEN: usize = 2688;

    /// Encodes these keys as a biometric bundle, which a pairing carries next
    /// to the core of the device.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::InternalFailure`] if the encoder fails.
    pub fn encode_biometric(&self) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        self.write(&mut w, BIOMETRIC_USAGE)?;
        Ok(w.finish())
    }

    /// Decodes a biometric bundle. The bytes are not authenticated.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode_biometric(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_BIOMETRIC_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        let keys = Self::read(&mut r, BIOMETRIC_USAGE)?;
        r.finish()?;
        if keys.encode_biometric()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(keys)
    }

    fn write(&self, w: &mut Writer, usage: u64) -> Result<(), ErrorCategory> {
        w.array(5)?;
        w.uint(SIGNATURE_PROFILE)?;
        w.bytes(&self.classic)?;
        w.bytes(&self.quantum)?;
        w.uint(usage)?;
        w.uint(self.version)
    }

    fn read(r: &mut Reader<'_>, usage: u64) -> Result<Self, ErrorCategory> {
        r.array(5)?;
        r.require(SIGNATURE_PROFILE)?;
        let classic = r.bytes(P256PublicKey::LEN)?;
        let quantum = r.bytes(MlDsa87PublicKey::LEN)?;
        r.require(usage)?;
        Self::new(classic, quantum, r.uint()?)
    }
}

/// `DeviceKeyBundleCore`: the public keys and the versions of one device.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct DeviceKeyBundle {
    /// The identifier of the device.
    pub device: DeviceId,
    /// The epoch of the device, at least 1.
    pub epoch: DeviceEpoch,
    /// The management keys, purpose 1.
    pub management: SigningKeys,
    /// The approval keys, purpose 2.
    pub approval: SigningKeys,
    /// The version of the encryption key, at least 1.
    pub encryption_version: u64,
    /// The X-Wing public key of `Pact-Seal-2`.
    pub encryption: Vec<u8>,
    /// The uncompressed P-256 key of Protected Confirmation, if the device has one.
    pub confirmation: Option<[u8; P256PublicKey::LEN]>,
    /// The authorization policy version, at least 1.
    pub policy: PolicyVersion,
}

impl DeviceKeyBundle {
    /// The length of the X-Wing public key.
    pub const ENCRYPTION_KEY_LEN: usize = 1216;
    /// The largest size of an encoded core in bytes.
    pub const MAX_LEN: usize = 7168;

    fn check(&self) -> Result<(), ErrorCategory> {
        let confirmation_repeats = self
            .confirmation
            .is_some_and(|key| key == self.management.classic || key == self.approval.classic);
        if self.epoch.get() == 0
            || self.encryption_version == 0
            || self.policy.get() == 0
            || self.encryption.len() != Self::ENCRYPTION_KEY_LEN
            || self.management.shares(&self.approval)
            || confirmation_repeats
        {
            return Err(ErrorCategory::MalformedInput);
        }
        if let Some(key) = &self.confirmation {
            P256PublicKey::from_bytes(key)?;
        }
        Ok(())
    }

    fn write(&self, w: &mut Writer) -> Result<(), ErrorCategory> {
        self.check()?;
        w.array(CORE_FIELDS)?;
        w.uint(FORMAT_VERSION)?;
        w.bytes(self.device.as_bytes())?;
        w.uint(self.epoch.get())?;
        self.write_keys(w)?;
        w.array(2)?;
        for profile in PROFILES {
            w.uint(profile)?;
        }
        w.uint(self.policy.get())
    }

    /// Writes fields 3 to 6 of the core: the public keys.
    fn write_keys(&self, w: &mut Writer) -> Result<(), ErrorCategory> {
        self.management.write(w, 1)?;
        self.approval.write(w, 2)?;
        w.array(3)?;
        w.uint(ENCRYPTION_PROFILE)?;
        w.uint(self.encryption_version)?;
        w.bytes(&self.encryption)?;
        match &self.confirmation {
            Some(key) => w.bytes(key),
            None => w.null(),
        }
    }

    /// Returns the device ID that the public keys give in `domain`
    /// (`key-bundle.md`, device ID), or `None` if the device ID of the domain
    /// does not come from the keys.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if a field violates the registry, or
    /// if one key occurs twice.
    pub fn derived_device(&self, domain: Domain) -> Result<Option<DeviceId>, ErrorCategory> {
        let Some(label) = domain.device_id else {
            return Ok(None);
        };
        self.check()?;
        let mut w = Writer::default();
        w.array(5)?;
        w.text(label)?;
        self.write_keys(&mut w)?;
        let hash = digest(&w.finish());
        let device = hash.first_chunk().ok_or(ErrorCategory::InternalFailure)?;
        Ok(Some(DeviceId::from_bytes(*device)))
    }

    /// Encodes the core.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if a field violates the registry, or
    /// if one key occurs twice.
    pub fn encode(&self) -> Result<Vec<u8>, ErrorCategory> {
        let mut w = Writer::default();
        self.write(&mut w)?;
        Ok(w.finish())
    }

    /// Decodes a core. The bytes are not authenticated. The device ID is not
    /// checked here, because its rule depends on the domain: [`Self::hash`]
    /// checks it.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the bytes violate the registry.
    pub fn decode(bytes: &[u8]) -> Result<Self, ErrorCategory> {
        if bytes.len() > Self::MAX_LEN {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut r = Reader::new(bytes);
        r.array(CORE_FIELDS)?;
        r.require(FORMAT_VERSION)?;
        let device = DeviceId::from_bytes(r.fixed()?);
        let epoch = DeviceEpoch::new(r.uint()?);
        let management = SigningKeys::read(&mut r, 1)?;
        let approval = SigningKeys::read(&mut r, 2)?;
        r.array(3)?;
        r.require(ENCRYPTION_PROFILE)?;
        let encryption_version = r.uint()?;
        let encryption = r.bytes(Self::ENCRYPTION_KEY_LEN)?.to_vec();
        let mut absent = r.clone();
        let confirmation = if absent.null().is_ok() {
            r = absent;
            None
        } else {
            Some(r.fixed()?)
        };
        r.array(2)?;
        for profile in PROFILES {
            r.require(profile)?;
        }
        let policy = PolicyVersion::new(r.uint()?);
        r.finish()?;
        let bundle = Self {
            device,
            epoch,
            management,
            approval,
            encryption_version,
            encryption,
            confirmation,
            policy,
        };
        if bundle.encode()? != bytes {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(bundle)
    }

    /// Returns `device_bundle_hash`.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if the device ID is not the one that
    /// the keys give in `domain`, and the errors of [`Self::encode`].
    pub fn hash(&self, domain: Domain) -> Result<KeyBundleHash, ErrorCategory> {
        if self
            .derived_device(domain)?
            .is_some_and(|device| device != self.device)
        {
            return Err(ErrorCategory::MalformedInput);
        }
        let mut w = Writer::default();
        w.array(2)?;
        w.text(domain.device_bundle)?;
        self.write(&mut w)?;
        Ok(KeyBundleHash::from_bytes(digest(&w.finish())))
    }

    /// Returns `signing_bundle_hash` of the management or the approval keys.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::UnsupportedCapability`] for a purpose without signing
    /// keys in the core, and the errors of [`Self::hash`].
    pub fn signing_hash(
        &self,
        domain: Domain,
        purpose: KeyPurpose,
    ) -> Result<KeyBundleHash, ErrorCategory> {
        let (keys, usage) = match purpose {
            KeyPurpose::DeviceManagementSigning => (&self.management, 1),
            KeyPurpose::ApprovalSigning => (&self.approval, 2),
            KeyPurpose::BiometricApprovalSigning | KeyPurpose::RecipientEncryption => {
                return Err(ErrorCategory::UnsupportedCapability);
            }
        };
        self.hash_of(domain, keys, usage)
    }

    /// Returns `signing_bundle_hash` of the biometric keys of this device. They
    /// are not in the core, because they belong to one relationship.
    ///
    /// # Errors
    ///
    /// [`ErrorCategory::MalformedInput`] if one of the keys also has another
    /// purpose on this device, and the errors of [`Self::hash`].
    pub fn biometric_hash(
        &self,
        domain: Domain,
        keys: &SigningKeys,
    ) -> Result<KeyBundleHash, ErrorCategory> {
        if self.contains(keys) {
            return Err(ErrorCategory::MalformedInput);
        }
        self.hash_of(domain, keys, BIOMETRIC_USAGE)
    }

    fn hash_of(
        &self,
        domain: Domain,
        keys: &SigningKeys,
        usage: u64,
    ) -> Result<KeyBundleHash, ErrorCategory> {
        let mut w = Writer::default();
        w.array(4)?;
        w.text(domain.signing_bundle)?;
        w.bytes(self.hash(domain)?.as_bytes())?;
        w.uint(usage)?;
        keys.write(&mut w, usage)?;
        Ok(KeyBundleHash::from_bytes(digest(&w.finish())))
    }

    /// Whether one of `keys` occurs in this bundle, for any purpose.
    #[must_use]
    pub fn contains(&self, keys: &SigningKeys) -> bool {
        self.management.shares(keys)
            || self.approval.shares(keys)
            || self.confirmation == Some(keys.classic)
    }

    /// Whether one public key occurs in both bundles, for any purpose.
    #[must_use]
    pub fn shares_key(&self, other: &Self) -> bool {
        let signing = [&self.management, &self.approval]
            .iter()
            .any(|a| a.shares(&other.management) || a.shares(&other.approval));
        let classic = |bundle: &Self| {
            [
                Some(bundle.management.classic),
                Some(bundle.approval.classic),
                bundle.confirmation,
            ]
        };
        let confirmation = classic(self)
            .iter()
            .flatten()
            .any(|key| classic(other).iter().flatten().any(|k| k == key));
        signing || confirmation || self.encryption == other.encryption
    }
}

#[cfg(test)]
mod tests;
