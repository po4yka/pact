// SPDX-License-Identifier: MPL-2.0

//! Text of a critical field (`docs/CRYPTOGRAPHY.md` §5.2).

use core::fmt;

use pact_types::ErrorCategory;

/// The text of a critical field, for example a name or a payment purpose.
///
/// The text has a character that is not white space, has at most [`CriticalText::MAX_LEN`] bytes, and has
/// no control character and no bidi formatting character
/// (`docs/CRYPTOGRAPHY.md` §5.2, §5.3). The type keeps the exact text: it
/// does not normalize or correct it, because the receiving side MUST NOT show
/// a different text than the signed one. The normalization rule of the
/// sending side is not selected yet.
///
/// The `Debug` output does not contain the text, so that a log does not get
/// the terms of a request (`docs/ARCHITECTURE.md` §15.6).
#[derive(Clone, PartialEq, Eq, Hash)]
pub struct CriticalText(String);

impl CriticalText {
    /// The maximum length of the text in UTF-8 bytes: the limit of a usual
    /// text field (`docs/CRYPTOGRAPHY.md` §5.3).
    pub const MAX_LEN: usize = 4096;

    /// Checks the text and wraps it without a change.
    ///
    /// # Errors
    ///
    /// Returns [`ErrorCategory::MalformedInput`] for an empty text, a text of
    /// white space only, a text over the limit, or a text with a prohibited character.
    pub fn new(text: String) -> Result<Self, ErrorCategory> {
        if text.len() > Self::MAX_LEN
            || text.chars().all(char::is_whitespace)
            || text.chars().any(is_prohibited)
        {
            return Err(ErrorCategory::MalformedInput);
        }
        Ok(Self(text))
    }

    /// Returns the exact text.
    #[must_use]
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl fmt::Debug for CriticalText {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("CriticalText(..)")
    }
}

/// Returns true for a control character (Unicode category Cc), a line or
/// paragraph separator, and each bidi formatting character: the marks, the
/// embeddings, the overrides, and the isolates.
const fn is_prohibited(c: char) -> bool {
    c.is_control()
        || matches!(
            c,
            '\u{061C}'
                | '\u{200E}'
                | '\u{200F}'
                | '\u{2028}'
                | '\u{2029}'
                | '\u{202A}'..='\u{202E}'
                | '\u{2066}'..='\u{2069}'
        )
}

#[cfg(test)]
mod tests;
