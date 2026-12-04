// SPDX-License-Identifier: MPL-2.0

//! Amounts, currencies, and the formatting rules of an amount
//! (`docs/CRYPTOGRAPHY.md` §5.2, `docs/DESIGN.md` §6.1).

use core::fmt;

use pact_types::ErrorCategory;

mod iso4217;

/// The version of the formatting rules that an intent carries.
///
/// Version 1 is a candidate. Stage A freezes its identifier
/// (`docs/DESIGN.md` §6.1, §10.1).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum FormattingRules {
    /// The rules of `docs/DESIGN.md` §6.1 with the ISO 4217 table of
    /// 2026-09-17.
    V1,
}

/// A currency of the pinned ISO 4217 table that has a minor unit.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct Currency {
    code: &'static str,
    minor_unit: u8,
}

impl Currency {
    /// Finds the currency of an alphabetic ISO 4217 code in the table of the
    /// rules.
    ///
    /// The code is compared exactly: `gel` is not `GEL`.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::UnsupportedCapability`] for a code whose minor
    /// unit is not applicable, for example `XAU`, and
    /// [`ErrorCategory::MalformedInput`] for a code that the table does not
    /// have.
    pub fn from_code(code: &str, rules: FormattingRules) -> Result<Self, ErrorCategory> {
        let FormattingRules::V1 = rules;
        let table = &iso4217::CURRENCIES;
        let index = table
            .binary_search_by(|(entry, _)| (*entry).cmp(code))
            .map_err(|_| ErrorCategory::MalformedInput)?;
        match table.get(index) {
            Some(&(code, Some(minor_unit))) => Ok(Self { code, minor_unit }),
            Some((_, None)) => Err(ErrorCategory::UnsupportedCapability),
            None => Err(ErrorCategory::InternalFailure),
        }
    }

    /// Returns the alphabetic ISO 4217 code.
    #[must_use]
    pub const fn code(self) -> &'static str {
        self.code
    }

    /// Returns the number of digits after the decimal sign.
    #[must_use]
    pub const fn minor_unit(self) -> u8 {
        self.minor_unit
    }
}

/// An amount in minor units of a currency (`docs/CRYPTOGRAPHY.md` §5.2).
///
/// The `Debug` output does not contain the amount, so that a log does not get
/// the terms of a request (`docs/ARCHITECTURE.md` §15.6).
#[derive(Clone, Copy, PartialEq, Eq, Hash)]
pub struct Amount {
    minor: u64,
    currency: Currency,
}

impl Amount {
    /// Wraps an amount of minor units, for example `50000` for 500.00 GEL.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] for an amount of zero: a
    /// payment request has a positive amount.
    pub const fn new(minor: u64, currency: Currency) -> Result<Self, ErrorCategory> {
        if minor == 0 {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self { minor, currency })
    }

    /// Returns the amount in minor units.
    #[must_use]
    pub const fn minor(self) -> u64 {
        self.minor
    }

    /// Returns the currency.
    #[must_use]
    pub const fn currency(self) -> Currency {
        self.currency
    }

    /// Returns the text of the amount by the rules, for example
    /// `25\u{202F}000.00\u{00A0}GEL` (`docs/DESIGN.md` §6.1).
    ///
    /// The digits are ASCII, the decimal sign is a full stop, a narrow
    /// no-break space separates groups of three digits when the integer part
    /// has five or more digits, and a no-break space and the code follow the
    /// number.
    #[must_use]
    pub fn format(self, rules: FormattingRules) -> String {
        let FormattingRules::V1 = rules;
        let unit = usize::from(self.currency.minor_unit);
        let mut digits = self.minor.to_string();
        while digits.len() <= unit {
            digits.insert(0, '0');
        }
        // The digits are ASCII and outnumber the minor unit, so the split is
        // in range.
        let split = digits.len().saturating_sub(unit);
        let (integer, fraction) = digits.split_at_checked(split).unwrap_or((&digits, ""));
        let group = integer.len() >= 5;
        let mut reversed = String::new();
        for (index, digit) in integer.chars().rev().enumerate() {
            if group && index > 0 && index.is_multiple_of(3) {
                reversed.push('\u{202F}');
            }
            reversed.push(digit);
        }
        let mut text: String = reversed.chars().rev().collect();
        if !fraction.is_empty() {
            text.push('.');
            text.push_str(fraction);
        }
        text.push('\u{00A0}');
        text.push_str(self.currency.code);
        text
    }
}

impl fmt::Debug for Amount {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("Amount(..)")
    }
}

#[cfg(test)]
mod tests;
