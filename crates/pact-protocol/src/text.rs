// SPDX-License-Identifier: MPL-2.0

//! Text of a critical field (`docs/CRYPTOGRAPHY.md` §5.2).

use core::fmt;

use pact_types::ErrorCategory;

mod invisible;
mod unassigned;

/// The text of a critical field, for example a name or a payment purpose.
///
/// The text has a visible character, has at most [`CriticalText::MAX_LEN`]
/// bytes, and has no control character, no line or paragraph separator, no
/// invisible character, and no code point without an assigned character
/// (`docs/CRYPTOGRAPHY.md` §5.2, §5.3). The invisible characters are the
/// format characters, which include the bidi formatting characters, and the
/// default ignorable characters, such as U+200B ZERO WIDTH SPACE, U+FEFF,
/// U+3164 HANGUL FILLER, the variation selectors, and the tag characters. Two
/// texts that look the same can differ only in such characters. The code
/// points without an assigned character are the unassigned code points, which
/// include the noncharacters, and the private use code points of Unicode
/// 17.0. Their appearance depends on the fonts of the device, so two devices
/// can show a different text for the same bytes. U+200C ZERO WIDTH NON-JOINER
/// and U+200D ZERO WIDTH JOINER are permitted, because the correct spelling
/// of some scripts needs them. The type keeps the exact text: it does not
/// normalize or correct it, because the receiving side MUST NOT show a
/// different text than the signed one. The normalization rule of the sending
/// side is not selected yet.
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
    /// white space and joiners only, a text over the limit, or a text with a
    /// prohibited character or code point.
    pub fn new(text: String) -> Result<Self, ErrorCategory> {
        if text.len() > Self::MAX_LEN
            || text.chars().all(|c| c.is_whitespace() || is_joiner(c))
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

/// The assigned characters that fonts draw as empty space although no Unicode
/// property puts them in the invisible table: U+2800 BRAILLE PATTERN BLANK
/// (So), U+16FE4 KHITAN SMALL SCRIPT FILLER (Mn), and U+1D159 MUSICAL SYMBOL
/// NULL NOTEHEAD (So). A new member needs a review of its glyph, so the list
/// is written by hand.
const BLANK: [char; 3] = ['\u{2800}', '\u{16FE4}', '\u{1D159}'];

/// Returns true for a control character (Unicode category Cc), a line or
/// paragraph separator, each character of [`BLANK`], each character of the
/// table of invisible characters, and each code point of the table of code
/// points without an assigned character.
fn is_prohibited(c: char) -> bool {
    c.is_control()
        || matches!(c, '\u{2028}' | '\u{2029}')
        || BLANK.contains(&c)
        || in_table(&invisible::RANGES, c)
        || in_table(&unassigned::RANGES, c)
}

/// Returns true when a range of the sorted table contains the character.
fn in_table(table: &[(char, char)], c: char) -> bool {
    table
        .binary_search_by(|&(first, last)| {
            if last < c {
                core::cmp::Ordering::Less
            } else if first > c {
                core::cmp::Ordering::Greater
            } else {
                core::cmp::Ordering::Equal
            }
        })
        .is_ok()
}

/// Returns true for U+200C ZERO WIDTH NON-JOINER and U+200D ZERO WIDTH
/// JOINER: permitted, but not visible.
const fn is_joiner(c: char) -> bool {
    matches!(c, '\u{200C}' | '\u{200D}')
}

#[cfg(test)]
mod tests;
