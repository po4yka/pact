// SPDX-License-Identifier: MPL-2.0

//! The layout number at the start of a journal.

use super::{Reader, Rejected, Result};

/// Added to the layout version since the signatures use only trial labels.
const TRIAL_LABELS: u64 = 8;
/// Added to the layout version since the pairing in person of ADR-049. This
/// journal has one more field, the unfinished pairing.
const PAIRING_IN_PERSON: u64 = 16;
/// Added to the layout version since the transcript has the biometric bundles
/// of ADR-054.
pub(super) const BIOMETRIC_BUNDLE: u64 = 24;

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

/// The layout number of one journal.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) struct Layout {
    pub(super) version: u64,
    /// The journal is from the pairing in person of ADR-049 or later. Layout 8,
    /// the used relationships, exists only after it.
    pub(super) in_person: bool,
    /// The transcripts of the contacts are not transcripts of this build.
    pub(super) outdated: bool,
}

pub(super) fn read_layout(r: &mut Reader<'_>) -> Result<Layout> {
    let found = r.array_in(7..=17)?;
    let number = r.uint()?;
    let version = [BIOMETRIC_BUNDLE, PAIRING_IN_PERSON, TRIAL_LABELS, 0]
        .into_iter()
        .find_map(|offset| number.checked_sub(offset).filter(|v| *v > 0))
        .ok_or(Rejected)?;
    let layout = Layout {
        version,
        in_person: number > PAIRING_IN_PERSON,
        outdated: number <= BIOMETRIC_BUNDLE,
    };
    if !layout.in_person && version >= 8 {
        return Err(Rejected);
    }
    if found != fields(version)?.saturating_add(u64::from(layout.in_person)) {
        return Err(Rejected);
    }
    Ok(layout)
}

#[cfg(test)]
mod tests {
    use super::{Reader, read_layout};

    #[test]
    fn layout_8_exists_only_after_the_pairing_in_person() {
        let layout = |bytes: &[u8]| {
            let layout = read_layout(&mut Reader::new(bytes)).ok()?;
            Some((layout.version, layout.in_person, layout.outdated))
        };
        assert_eq!(layout(&[0x91, 0x18, 32]), Some((8, true, false)));
        assert_eq!(layout(&[0x90, 0x18, 31]), Some((7, true, false)));
        assert_eq!(layout(&[0x91, 0x18, 24]), Some((8, true, true)));
        assert_eq!(layout(&[0x90, 23]), Some((7, true, true)));
        assert_eq!(layout(&[0x8f, 15]), Some((7, false, true)));
        assert_eq!(layout(&[0x90, 16]), None);
        assert_eq!(layout(&[0x90, 8]), None);
    }
}
