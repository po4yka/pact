// SPDX-License-Identifier: MPL-2.0

//! Display and acceptance cases for the Rust and native clients.
//! The files use unescaped UTF-8 fields separated by a vertical bar.
//! Preserve empty fields and all spaces, including U+202F and U+00A0.
//! These examples do not set protocol parameters or admit a profile.

#![forbid(unsafe_code)]

/// Major units, currency, payee, account, purpose, outcome and both formatted values.
pub const PAYMENTS: &str = include_str!("../vectors/payments.txt");

/// Elapsed milliseconds, trust policy result and English text for a five-minute request.
pub const DEADLINES: &str = include_str!("../vectors/deadlines.txt");

/// Reads fixed-width rows. Rejects a missing corpus or any row with the wrong field count.
///
/// # Errors
///
/// Returns the line number of a malformed row, or zero for an empty corpus.
pub fn rows<const N: usize>(text: &str) -> Result<Vec<[&str; N]>, usize> {
    let mut result = Vec::new();
    for (index, line) in text.lines().enumerate() {
        if !line.starts_with('#') {
            let fields: Vec<_> = line.split('|').collect();
            result.push(fields.try_into().map_err(|_| index.saturating_add(1))?);
        }
    }
    if result.is_empty() {
        return Err(0);
    }
    Ok(result)
}

/// Transient and committed states, with safe navigation after an interruption.
pub const LIFECYCLE: &str = include_str!("../vectors/lifecycle.txt");
