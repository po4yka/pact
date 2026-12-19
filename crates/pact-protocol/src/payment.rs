// SPDX-License-Identifier: MPL-2.0

//! Payment details (`docs/CRYPTOGRAPHY.md` §5.2).

use core::fmt;

use crate::{Amount, CriticalText, Currency, FormattingRules, PaymentClaim};
use pact_types::ErrorCategory;

/// The payment details of a payee. Each type has its own variant, so the
/// types are not mixed (`docs/CRYPTOGRAPHY.md` §5.2).
///
/// The first model has bank accounts only. A wallet address, a phone
/// identifier, and the other types come with their own variants.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub enum PaymentDetails {
    /// A bank account number or an IBAN.
    BankAccount(BankAccount),
}

/// A bank account number or an IBAN.
///
/// Candidate schema rule: the value has 1 to [`BankAccount::MAX_LEN`] ASCII
/// letters and digits, the length of the longest IBAN. The type keeps the
/// exact value and does not change the case of a letter, because a
/// normalization MUST NOT change the meaning (`docs/CRYPTOGRAPHY.md` §5.2).
///
/// The `Debug` output does not contain the value.
#[derive(Clone, PartialEq, Eq, Hash)]
pub struct BankAccount(String);

impl BankAccount {
    /// The maximum number of characters.
    pub const MAX_LEN: usize = 34;

    /// Checks the value and wraps it without a change.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] for an empty value, a value
    /// over the limit, or a value with a character that is not an ASCII
    /// letter or digit.
    pub fn new(value: String) -> Result<Self, ErrorCategory> {
        if value.is_empty()
            || value.len() > Self::MAX_LEN
            || !value.bytes().all(|byte| byte.is_ascii_alphanumeric())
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

    /// Returns the value in groups of four characters, separated by a space
    /// (`docs/DESIGN.md` §2.2). The grouping is presentation only: it is not
    /// part of the signed bytes.
    #[must_use]
    pub fn grouped(&self) -> String {
        let mut text = String::new();
        for (index, character) in self.0.chars().enumerate() {
            if index > 0 && index.is_multiple_of(4) {
                text.push(' ');
            }
            text.push(character);
        }
        text
    }
}

impl fmt::Debug for BankAccount {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("BankAccount(..)")
    }
}

/// A u64 has at most 20 decimal digits. One extra byte is the decimal sign.
fn minor_units(raw: &str, currency: Currency) -> Result<u64, ErrorCategory> {
    if raw.len() > 21 {
        return Err(ErrorCategory::MalformedInput);
    }
    let scale = usize::from(currency.minor_unit());
    let (whole, fraction) = match raw.split_once(['.', ',']) {
        Some((_, "")) => return Err(ErrorCategory::MalformedInput),
        Some(parts) => parts,
        None => (raw, ""),
    };
    if whole.is_empty() || (whole.len() > 1 && whole.starts_with('0')) || fraction.len() > scale {
        return Err(ErrorCategory::MalformedInput);
    }
    whole
        .bytes()
        .chain(fraction.bytes().chain(std::iter::repeat(b'0')).take(scale))
        .try_fold(0_u64, |value, digit| {
            if !digit.is_ascii_digit() {
                return Err(ErrorCategory::MalformedInput);
            }
            value
                .checked_mul(10)
                .and_then(|n| n.checked_add(u64::from(digit.saturating_sub(b'0'))))
                .ok_or(ErrorCategory::MalformedInput)
        })
}

impl PaymentClaim {
    /// Reads a decimal amount in major units and the exact terms of a transfer.
    /// A comma or full stop separates the fractional part. The value must
    /// fit the currency scale without rounding.
    ///
    /// # Errors
    ///
    /// Rejects invalid text, currency, amount, or bank account.
    pub fn from_draft(
        amount: &str,
        currency: &str,
        beneficiary: &str,
        account: &str,
        purpose: &str,
    ) -> Result<Self, ErrorCategory> {
        if currency.len() != 3
            || account.len() > BankAccount::MAX_LEN
            || beneficiary.len() > CriticalText::MAX_LEN
            || purpose.len() > CriticalText::MAX_LEN
        {
            return Err(ErrorCategory::MalformedInput);
        }
        let rules = FormattingRules::V1;
        let currency = Currency::from_code(currency, rules)?;
        Ok(Self {
            amount: Amount::new(minor_units(amount, currency)?, currency)?,
            rules,
            payee_name: CriticalText::new(beneficiary.to_owned())?,
            payment_details: PaymentDetails::BankAccount(BankAccount::new(account.to_owned())?),
            purpose: CriticalText::new(purpose.to_owned())?,
        })
    }
}

#[cfg(test)]
mod tests;
