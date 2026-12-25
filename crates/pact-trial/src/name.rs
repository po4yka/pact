// SPDX-License-Identifier: MPL-2.0

//! The device name of a card (candidate of ADR-038). The user of the peer
//! sees it beside the fingerprint of the device.

use crate::error::{Result, TrialError::Rejected};
use pact_protocol::CriticalText;

/// The maximum length of a device name in UTF-8 bytes.
pub(crate) const MAX_DEVICE_NAME: usize = 64;

/// Returns the normal form of a device name, or `None` when no valid name
/// remains. The rule: each run of white space, white-space control
/// characters included, becomes one U+0020. The text has no white space at
/// the start or the end. A text longer than [`MAX_DEVICE_NAME`] bytes is cut
/// after the last full character that fits, not after a full grapheme, so
/// the cut drops each character after it. A joiner (U+200C, U+200D) at the
/// end goes too, because a cut can leave one. The result must then be a valid
/// [`CriticalText`]: each other control, invisible, or unassigned character
/// in the result rejects the name. [`CriticalText`] also rejects the blank
/// characters, such as U+2800 BRAILLE PATTERN BLANK and U+16FE4 KHITAN SMALL
/// SCRIPT FILLER. Thus a name that shows as empty space is rejected,
/// as a name of white space is.
pub(crate) fn normalize(raw: &str) -> Option<String> {
    let mut text = raw.split_whitespace().collect::<Vec<_>>().join(" ");
    text.truncate(text.floor_char_boundary(MAX_DEVICE_NAME));
    text.truncate(
        text.trim_end_matches(|c: char| c.is_whitespace() || matches!(c, '\u{200c}' | '\u{200d}'))
            .len(),
    );
    CriticalText::new(text).ok().map(|t| t.as_str().to_owned())
}

/// Checks a device name that a card carries. The name must be in the
/// normal form of [`normalize`], so two devices show the same bytes.
pub(crate) fn check(text: &str) -> Result<CriticalText> {
    if normalize(text).as_deref() != Some(text) {
        return Err(Rejected);
    }
    CriticalText::new(text.to_owned()).map_err(|_| Rejected)
}

/// Candidate of ADR-038, for debug and trial builds only. Returns the normal
/// form of a device name that `TrialExchange::start_pairing` accepts, or nothing
/// when no valid name remains. The platform calls it to select a name from the
/// system and uses a fallback name when it gives nothing.
#[uniffi::export]
#[must_use]
#[expect(
    clippy::needless_pass_by_value,
    reason = "UniFFI passes an owned value"
)]
pub fn trial_device_name(raw: String) -> Option<String> {
    normalize(&raw)
}
