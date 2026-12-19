// SPDX-License-Identifier: MPL-2.0

//! The journal reserves space for clock updates within the two nested records.

use super::{Rejected, Result, Writer, size};
use crate::{introduction::Introductions, rotation::State};

pub(super) fn write_introductions(w: &mut Writer, state: &Introductions) -> Result<usize> {
    let bytes = state.encode()?;
    w.bytes(&bytes)?;
    let Some((start, last)) = state.pending_clock() else {
        return Ok(0);
    };
    clock_growth(
        bytes.len(),
        &[(start.utc, last.utc), (start.elapsed, last.elapsed)],
    )
}

pub(super) fn write_rotation(w: &mut Writer, state: &State) -> Result<usize> {
    let bytes = state.encode()?;
    w.bytes(&bytes)?;
    let Some(clock) = state.retired_clock() else {
        return Ok(0);
    };
    clock_growth(bytes.len(), &[clock])
}

/// Charge only the increase since the initial reading to the clock reserve.
/// A CBOR byte string length has the same header width as an unsigned integer.
fn clock_growth(len: usize, clocks: &[(u64, u64)]) -> Result<usize> {
    let mut initial = Writer::default();
    let mut current = Writer::default();
    for &(start, last) in clocks {
        initial.uint(start)?;
        current.uint(last)?;
    }
    let growth = current.byte_count().saturating_sub(initial.byte_count());
    initial.uint(size(len.checked_sub(growth).ok_or(Rejected)?)?)?;
    current.uint(size(len)?)?;
    Ok(current.byte_count().saturating_sub(initial.byte_count()))
}

#[cfg(test)]
#[test]
fn clock_growth_includes_a_wider_byte_string_header() {
    let clocks = [(3_000, 65_536)];
    assert_eq!(clock_growth(65_535, &clocks).unwrap(), 2);
    assert_eq!(clock_growth(65_536, &clocks).unwrap(), 4);
    assert_eq!(clock_growth(65_538, &clocks).unwrap(), 2);
}
