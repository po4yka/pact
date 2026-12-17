// SPDX-License-Identifier: MPL-2.0

//! The text of a UR (BCR-2020-005) and the CBOR of a part.
//!
//! A single-part UR is `ur:<type>/<bytewords>`, and the bytewords carry the
//! message. A part of a multipart UR is `ur:<type>/<n>-<m>/<bytewords>`, and
//! the bytewords carry the CBOR array `[n, m, message length, checksum,
//! data]`. The decoder accepts only the shortest CBOR form of each value.

use super::{bytewords, fountain::Part};

/// The major type of an unsigned integer.
const UNSIGNED: u8 = 0;
/// The major type of a byte string.
const BYTES: u8 = 2;
/// The major type of an array.
const ARRAY: u8 = 4;

/// Writes the CBOR head of `major` and `value` in the shortest form.
fn head(out: &mut Vec<u8>, major: u8, value: u64) {
    let major = major.wrapping_shl(5);
    if let Ok(small) = u8::try_from(value) {
        if small < 24 {
            out.push(major | small);
        } else {
            out.extend([major | 0x18, small]);
        }
    } else if let Ok(value) = u16::try_from(value) {
        out.push(major | 0x19);
        out.extend(value.to_be_bytes());
    } else if let Ok(value) = u32::try_from(value) {
        out.push(major | 0x1a);
        out.extend(value.to_be_bytes());
    } else {
        out.push(major | 0x1b);
        out.extend(value.to_be_bytes());
    }
}

/// The CBOR byte string of `data`.
pub(super) fn byte_string(data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len().saturating_add(9));
    head(
        &mut out,
        BYTES,
        u64::try_from(data.len()).unwrap_or(u64::MAX),
    );
    out.extend_from_slice(data);
    out
}

/// The CBOR of a part.
pub(super) fn part_cbor(part: &Part) -> Vec<u8> {
    let mut out = Vec::with_capacity(part.data.len().saturating_add(32));
    head(&mut out, ARRAY, 5);
    for value in [part.seq_num, part.seq_len, part.message_len, part.checksum] {
        head(&mut out, UNSIGNED, u64::from(value));
    }
    head(
        &mut out,
        BYTES,
        u64::try_from(part.data.len()).unwrap_or(u64::MAX),
    );
    out.extend_from_slice(&part.data);
    out
}

/// A reader of CBOR in the shortest form.
struct Reader<'a> {
    rest: &'a [u8],
}

impl<'a> Reader<'a> {
    /// The next `count` bytes.
    fn take(&mut self, count: usize) -> Option<&'a [u8]> {
        let (taken, rest) = self.rest.split_at_checked(count)?;
        self.rest = rest;
        Some(taken)
    }

    /// The value of a head of `major`. `None` for another major type, an
    /// indefinite length, or a value that is not in the shortest form.
    fn head(&mut self, major: u8) -> Option<u64> {
        let &[initial] = self.take(1)? else {
            return None;
        };
        if initial.wrapping_shr(5) != major {
            return None;
        }
        let info = initial & 0x1f;
        let (value, minimum) = match info {
            0..=23 => return Some(u64::from(info)),
            24 => (u64::from(self.byte()?), 24),
            25 => (u64::from(u16::from_be_bytes(self.array()?)), 0x100),
            26 => (u64::from(u32::from_be_bytes(self.array()?)), 0x1_0000),
            27 => (u64::from_be_bytes(self.array()?), 0x1_0000_0000),
            _ => return None,
        };
        (value >= minimum).then_some(value)
    }

    /// The next byte.
    fn byte(&mut self) -> Option<u8> {
        self.array().map(|[byte]: [u8; 1]| byte)
    }

    /// The next `N` bytes.
    fn array<const N: usize>(&mut self) -> Option<[u8; N]> {
        self.take(N)?.try_into().ok()
    }

    /// An unsigned integer of at most 32 bits.
    fn u32(&mut self) -> Option<u32> {
        u32::try_from(self.head(UNSIGNED)?).ok()
    }

    /// A byte string.
    fn bytes(&mut self) -> Option<&'a [u8]> {
        let len = usize::try_from(self.head(BYTES)?).ok()?;
        self.take(len)
    }
}

/// The content of the CBOR byte string `cbor`. `None` when other bytes
/// follow it.
pub(super) fn read_byte_string(cbor: &[u8]) -> Option<&[u8]> {
    let mut reader = Reader { rest: cbor };
    let data = reader.bytes()?;
    reader.rest.is_empty().then_some(data)
}

/// The part in the CBOR `cbor`.
pub(super) fn read_part(cbor: &[u8]) -> Option<Part> {
    let mut reader = Reader { rest: cbor };
    if reader.head(ARRAY)? != 5 {
        return None;
    }
    let part = Part {
        seq_num: reader.u32()?,
        seq_len: reader.u32()?,
        message_len: reader.u32()?,
        checksum: reader.u32()?,
        data: reader.bytes()?.to_vec(),
    };
    reader.rest.is_empty().then_some(part)
}

/// The text of a single-part UR of the CBOR message `cbor`, in upper case.
pub(super) fn single(ur_type: &str, cbor: &[u8]) -> String {
    format!("ur:{ur_type}/{}", bytewords::encode(cbor)).to_ascii_uppercase()
}

/// The text of a part of a multipart UR, in upper case.
pub(super) fn multipart(ur_type: &str, part: &Part) -> String {
    let body = bytewords::encode(&part_cbor(part));
    format!("ur:{ur_type}/{}-{}/{body}", part.seq_num, part.seq_len).to_ascii_uppercase()
}

/// A decoded UR text.
#[derive(Debug, PartialEq, Eq)]
pub(super) enum Text {
    /// A single-part UR: the CBOR message.
    Single(Vec<u8>),
    /// A part of a multipart UR.
    Part(Part),
}

/// A decimal number without a sign and without a leading zero.
fn number(text: &str) -> Option<u32> {
    let valid = !text.is_empty()
        && text.bytes().all(|byte| byte.is_ascii_digit())
        && (text == "0" || !text.starts_with('0'));
    if valid { text.parse().ok() } else { None }
}

/// The UR in `text` of the type `ur_type`. Upper and lower case are the
/// same. `None` for another type or a text that is not valid.
pub(super) fn read(ur_type: &str, text: &str) -> Option<Text> {
    if !text.is_ascii() {
        return None;
    }
    let text = text.to_ascii_lowercase();
    let rest = text.strip_prefix("ur:")?;
    let mut fields = rest.split('/');
    if fields.next()? != ur_type {
        return None;
    }
    let first = fields.next()?;
    let Some(body) = fields.next() else {
        return Some(Text::Single(bytewords::decode(first)?));
    };
    if fields.next().is_some() {
        return None;
    }
    let (seq_num, seq_len) = first.split_once('-')?;
    let part = read_part(&bytewords::decode(body)?)?;
    let matches = number(seq_num)? == part.seq_num && number(seq_len)? == part.seq_len;
    matches.then_some(Text::Part(part))
}
