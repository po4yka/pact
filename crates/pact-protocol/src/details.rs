// SPDX-License-Identifier: MPL-2.0

//! The values of a `details_confirmation` (`protocol/schemas/approval-request.md`).

use core::fmt;

use pact_types::ErrorCategory;

use crate::payment::BankAccount;

/// A value that the requester asks the addressee to confirm as their own. An
/// approval changes no contact and saves no value.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub enum ContactDetail {
    /// A phone number in international form.
    PhoneNumber(PhoneNumber),
    /// A bank account number or an IBAN.
    BankAccount(BankAccount),
}

/// A phone number: `+` and 1 to 15 ASCII digits, and the first digit is not 0.
///
/// The `Debug` output does not contain the value.
#[derive(Clone, PartialEq, Eq, Hash)]
pub struct PhoneNumber(String);

impl PhoneNumber {
    /// The maximum number of characters: the sign and 15 digits.
    pub const MAX_LEN: usize = 16;

    /// Checks the value and wraps it without a change.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] for a value outside the rule
    /// of the type.
    pub fn new(value: String) -> Result<Self, ErrorCategory> {
        let digits = value
            .strip_prefix('+')
            .ok_or(ErrorCategory::MalformedInput)?;
        if digits.is_empty()
            || value.len() > Self::MAX_LEN
            || digits.starts_with('0')
            || !digits.bytes().all(|byte| byte.is_ascii_digit())
        {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self(value))
    }

    /// Returns the exact value, which the response signs.
    #[must_use]
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl fmt::Debug for PhoneNumber {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("PhoneNumber(..)")
    }
}
