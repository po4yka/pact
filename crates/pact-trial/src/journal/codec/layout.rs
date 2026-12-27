// SPDX-License-Identifier: MPL-2.0

//! The layout number at the start of a journal.

use super::{Reader, Rejected, Result};

/// Added to the layout version since the signatures use only trial labels.
const TRIAL_LABELS: u64 = 8;
/// Added to the layout version since the pairing in person of ADR-049. This
/// journal has one more field, the unfinished pairing.
pub(super) const PAIRING_IN_PERSON: u64 = 16;

/// The fields of a layout without the unfinished pairing.
pub(super) fn fields(version: u64) -> Result<u64> {
    Ok(match version {
        1 => 7,
        2 => 9,
        3 => 11,
        4 => 12,
        5 => 13,
        6 => 14,
        7 => 15,
        8 => 16,
        _ => return Err(Rejected),
    })
}

/// Returns the layout version, and true for a journal from before the
/// pairing in person of ADR-049. Layout 8, the used relationships, exists
/// only after it.
pub(super) fn read_layout(r: &mut Reader<'_>) -> Result<(u64, bool)> {
    let found = r.array_in(7..=17)?;
    let number = r.uint()?;
    let version = [PAIRING_IN_PERSON, TRIAL_LABELS, 0]
        .into_iter()
        .find_map(|offset| number.checked_sub(offset).filter(|v| *v > 0))
        .ok_or(Rejected)?;
    let outdated = number <= PAIRING_IN_PERSON;
    if outdated && version >= 8 {
        return Err(Rejected);
    }
    if found != fields(version)?.saturating_add(u64::from(!outdated)) {
        return Err(Rejected);
    }
    Ok((version, outdated))
}

#[cfg(test)]
mod tests {
    use super::{Reader, read_layout};

    #[test]
    fn layout_8_exists_only_after_the_pairing_in_person() {
        let layout = |bytes: &[u8]| read_layout(&mut Reader::new(bytes)).ok();
        assert_eq!(layout(&[0x91, 0x18, 24]), Some((8, false)));
        assert_eq!(layout(&[0x90, 23]), Some((7, false)));
        assert_eq!(layout(&[0x8f, 15]), Some((7, true)));
        assert_eq!(layout(&[0x90, 16]), None);
        assert_eq!(layout(&[0x90, 8]), None);
    }
}
