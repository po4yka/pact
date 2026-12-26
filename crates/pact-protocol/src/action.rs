// SPDX-License-Identifier: MPL-2.0

//! Typed consent for a family action or a device management proposal.

use crate::CriticalText;
use core::fmt;
use pact_codec::{Reader, Writer};
use pact_types::{DeviceId, ErrorCategory, ErrorCategory::MalformedInput, KeyBundleHash};

/// The requester asks for permission to do this specific action.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ActionKind {
    /// Collect the named child.
    CollectChild,
    /// Hand over the keys to the named person.
    HandOverKeys,
}

/// The exact scope of a single action.
#[derive(Clone, PartialEq, Eq, Hash)]
pub struct FamilyAction {
    /// The action of the requester.
    pub kind: ActionKind,
    /// The child to collect or the person who receives the keys.
    pub subject: CriticalText,
    /// The location of the action.
    pub place: CriticalText,
    /// The proposed time in UTC, with minute precision.
    pub at_utc: String,
}

impl fmt::Debug for FamilyAction {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("FamilyAction(..)")
    }
}

fn valid_minute(text: &str) -> bool {
    if text.len() != 16 || !text.is_ascii() {
        return false;
    }
    for (byte, template) in text.bytes().zip(b"0000-00-00 00:00") {
        if !match *template {
            b'0' => byte.is_ascii_digit(),
            other => byte == other,
        } {
            return false;
        }
    }
    let number = |range: core::ops::Range<usize>| {
        text.get(range)
            .and_then(|s| s.parse::<u32>().ok())
            .unwrap_or_default()
    };
    let year = number(0..4);
    let leap = year.is_multiple_of(4) && (!year.is_multiple_of(100) || year.is_multiple_of(400));
    let days = match number(5..7) {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 if leap => 29,
        2 => 28,
        _ => return false,
    };
    year >= 1970
        && (1..=days).contains(&number(8..10))
        && number(11..13) < 24
        && number(14..16) < 60
}

/// The rule of a short label: at most 128 UTF-8 bytes without an initial or
/// final whitespace.
pub(crate) fn valid_label(text: &CriticalText) -> bool {
    let value = text.as_str();
    value.len() <= 128 && value.trim() == value
}

impl FamilyAction {
    /// Checks the scope of the action before a preview or a signature.
    ///
    /// # Errors
    ///
    /// Rejects an invalid UTC minute or a label outside the field rules.
    pub fn validate(&self) -> Result<(), ErrorCategory> {
        if !valid_minute(&self.at_utc) || !valid_label(&self.subject) || !valid_label(&self.place) {
            return Err(MalformedInput);
        }
        Ok(())
    }

    /// Reads the action map in the request or its saved history.
    ///
    /// # Errors
    ///
    /// Rejects an unknown action or a field outside the action schema.
    pub fn read(r: &mut Reader<'_>) -> Result<Self, ErrorCategory> {
        r.map(4)?;
        r.require(1)?;
        let kind = match r.uint()? {
            1 => ActionKind::CollectChild,
            2 => ActionKind::HandOverKeys,
            _ => return Err(MalformedInput),
        };
        r.require(2)?;
        let subject = CriticalText::new(r.text(128)?.to_owned())?;
        r.require(3)?;
        let place = CriticalText::new(r.text(128)?.to_owned())?;
        r.require(4)?;
        let at_utc = r.text(16)?.to_owned();
        let action = Self {
            kind,
            subject,
            place,
            at_utc,
        };
        action.validate()?;
        Ok(action)
    }

    /// Writes the complete action map.
    ///
    /// # Errors
    ///
    /// Rejects an invalid scope or a writer failure.
    pub fn write(&self, w: &mut Writer) -> Result<(), ErrorCategory> {
        self.validate()?;
        w.map(4)?;
        w.uint(1)?;
        w.uint(match self.kind {
            ActionKind::CollectChild => 1,
            ActionKind::HandOverKeys => 2,
        })?;
        w.uint(2)?;
        w.text(self.subject.as_str())?;
        w.uint(3)?;
        w.text(self.place.as_str())?;
        w.uint(4)?;
        w.text(&self.at_utc)
    }
}

/// The exact device and public key bundle of a proposal.
#[derive(Clone, Copy, PartialEq, Eq, Hash)]
pub struct DeviceTarget {
    /// The unique device identifier.
    pub device: DeviceId,
    /// The hash of the complete device key bundle.
    pub bundle: KeyBundleHash,
}

impl fmt::Debug for DeviceTarget {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("DeviceTarget(..)")
    }
}

impl DeviceTarget {
    fn validate(self) -> Result<(), ErrorCategory> {
        if self.device.as_bytes() == &[0; 32] || self.bundle.as_bytes() == &[0; 64] {
            return Err(MalformedInput);
        }
        Ok(())
    }

    /// Reads the target in a device proposal or a saved history row.
    ///
    /// # Errors
    ///
    /// Rejects a field outside the device proposal schema.
    pub fn read(r: &mut Reader<'_>) -> Result<Self, ErrorCategory> {
        r.map(2)?;
        r.require(1)?;
        let device = DeviceId::from_bytes(r.fixed()?);
        r.require(2)?;
        let bundle = KeyBundleHash::from_bytes(r.fixed()?);
        let target = Self { device, bundle };
        target.validate()?;
        Ok(target)
    }

    /// Writes the device proposal map.
    ///
    /// # Errors
    ///
    /// Rejects a zero identifier, a zero hash or a writer failure.
    pub fn write(self, w: &mut Writer) -> Result<(), ErrorCategory> {
        self.validate()?;
        w.map(2)?;
        w.uint(1)?;
        w.bytes(self.device.as_bytes())?;
        w.uint(2)?;
        w.bytes(self.bundle.as_bytes())
    }
}
