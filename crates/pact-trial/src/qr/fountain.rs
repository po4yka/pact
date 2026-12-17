// SPDX-License-Identifier: MPL-2.0

//! The fountain code of Multipart UR (BCR-2024-001).
//!
//! The encoder cuts a message into fragments of equal length. The first
//! parts carry the fragments in their order. Each later part carries the XOR
//! of a pseudo-random set of fragments, and the set comes from the sequence
//! number and the checksum of the message. Thus the decoder can recover the
//! message from parts in any order, and it needs no specific part.

use super::bytewords::crc32;
use sha2::{Digest, Sha256};
use std::collections::{BTreeSet, VecDeque};

/// 2^32 as a floating-point number.
const TWO_POW_32: f64 = 4_294_967_296.0;
/// 2^64 as a floating-point number.
const TWO_POW_64: f64 = 18_446_744_073_709_551_616.0;
/// The minimum nominal fragment length of the reference encoder.
const MIN_FRAGMENT_LEN: usize = 10;

/// The pseudo-random generator xoshiro256** with the seed of the reference
/// implementation: the SHA-256 digest of the seed bytes, as four big-endian
/// words.
pub(super) struct Xoshiro256 {
    state: [u64; 4],
}

impl Xoshiro256 {
    /// A generator for the seed bytes.
    pub(super) fn new(seed: &[u8]) -> Self {
        let digest = Sha256::digest(seed);
        let mut state = [0_u64; 4];
        let (words, _) = digest.as_chunks::<8>();
        for (word, bytes) in state.iter_mut().zip(words) {
            *word = u64::from_be_bytes(*bytes);
        }
        Self { state }
    }

    /// The next 64 bits.
    pub(super) fn next_u64(&mut self) -> u64 {
        let [mut s0, mut s1, mut s2, mut s3] = self.state;
        let result = s1.wrapping_mul(5).rotate_left(7).wrapping_mul(9);
        let t = s1.wrapping_shl(17);
        s2 ^= s0;
        s3 ^= s1;
        s1 ^= s2;
        s0 ^= s3;
        s2 ^= t;
        s3 = s3.rotate_left(45);
        self.state = [s0, s1, s2, s3];
        result
    }

    /// The next number in [0, 1]: the next 64 bits divided by 2^64. The
    /// conversion rounds once to the nearest value, as the reference does.
    pub(super) fn next_double(&mut self) -> f64 {
        let value = self.next_u64();
        let high = u32::try_from(value.wrapping_shr(32)).unwrap_or(u32::MAX);
        let low = u32::try_from(value & u64::from(u32::MAX)).unwrap_or(u32::MAX);
        (f64::from(high) * TWO_POW_32 + f64::from(low)) / TWO_POW_64
    }

    /// The next integer in [0, `count`), as `next_int(0, count - 1)` of the
    /// reference. The value is less than `count` also in the rare case
    /// where `next_double` gives 1.
    pub(super) fn next_below(&mut self, count: usize) -> usize {
        let span = u32::try_from(count).map_or(TWO_POW_32, f64::from);
        let value = truncate(self.next_double() * span);
        value.min(count.saturating_sub(1))
    }
}

/// The integer part of a finite, non-negative `value` below 2^32.
#[expect(
    clippy::as_conversions,
    clippy::cast_possible_truncation,
    clippy::cast_sign_loss,
    reason = "The callers give a value in [0, 2^32]; the reference truncates in the same way"
)]
fn truncate(value: f64) -> usize {
    value as usize
}

/// The alias sampler of the reference (Vose) for the degree of a part.
pub(super) struct Sampler {
    probs: Vec<f64>,
    aliases: Vec<usize>,
}

impl Sampler {
    /// The sampler of the degrees 1 to `count`, with the weight 1/d for the
    /// degree d.
    pub(super) fn degrees(count: usize) -> Self {
        let weights: Vec<f64> = (1..=count)
            .map(|degree| 1.0 / u32::try_from(degree).map_or(TWO_POW_32, f64::from))
            .collect();
        Self::new(&weights)
    }

    /// The sampler for `weights`, which are positive.
    pub(super) fn new(weights: &[f64]) -> Self {
        let count = weights.len();
        let scale = u32::try_from(count).map_or(TWO_POW_32, f64::from);
        let sum = weights.iter().fold(0.0, |sum, weight| sum + weight);
        let mut scaled: Vec<f64> = weights.iter().map(|weight| weight * scale / sum).collect();
        let (mut small, mut large): (Vec<usize>, Vec<usize>) = (0..count)
            .rev()
            .partition(|&index| scaled.get(index).is_some_and(|&p| p < 1.0));
        let mut probs = vec![0.0; count];
        let mut aliases = vec![0; count];
        while let (Some(&less), Some(&more)) = (small.last(), large.last()) {
            small.pop();
            large.pop();
            let less_prob = scaled.get(less).copied().unwrap_or(0.0);
            if let Some(slot) = probs.get_mut(less) {
                *slot = less_prob;
            }
            if let Some(slot) = aliases.get_mut(less) {
                *slot = more;
            }
            if let Some(more_prob) = scaled.get_mut(more) {
                *more_prob += less_prob - 1.0;
                if *more_prob < 1.0 {
                    small.push(more);
                } else {
                    large.push(more);
                }
            }
        }
        for index in large.into_iter().chain(small) {
            if let Some(slot) = probs.get_mut(index) {
                *slot = 1.0;
            }
        }
        Self { probs, aliases }
    }

    /// The next index.
    pub(super) fn next(&self, rng: &mut Xoshiro256) -> usize {
        let first = rng.next_double();
        let second = rng.next_double();
        let count = u32::try_from(self.probs.len()).map_or(TWO_POW_32, f64::from);
        let index = truncate(count * first);
        match (self.probs.get(index), self.aliases.get(index)) {
            (Some(&prob), _) if second < prob => index,
            (_, Some(&alias)) => alias,
            _ => 0,
        }
    }
}

/// The first `take` values of the reference shuffle of `items`. The
/// shuffle takes one value after the other, so the first values do not
/// depend on the later steps.
pub(super) fn shuffled(mut items: Vec<usize>, take: usize, rng: &mut Xoshiro256) -> Vec<usize> {
    let mut result = Vec::with_capacity(take.min(items.len()));
    while result.len() < take && !items.is_empty() {
        let index = rng.next_below(items.len());
        result.push(items.remove(index));
    }
    result
}

/// The indexes of the fragments of the part `seq_num`. The parts 1 to
/// `seq_len` carry one fragment each.
pub(super) fn choose_fragments(
    seq_num: u32,
    seq_len: usize,
    checksum: u32,
    sampler: &Sampler,
) -> BTreeSet<usize> {
    let simple = usize::try_from(seq_num).ok().and_then(|n| n.checked_sub(1));
    if let Some(index) = simple.filter(|&index| index < seq_len) {
        return BTreeSet::from([index]);
    }
    let mut seed = [0_u8; 8];
    seed[..4].copy_from_slice(&seq_num.to_be_bytes());
    seed[4..].copy_from_slice(&checksum.to_be_bytes());
    let mut rng = Xoshiro256::new(&seed);
    let degree = sampler.next(&mut rng).saturating_add(1);
    shuffled((0..seq_len).collect(), degree, &mut rng)
        .into_iter()
        .collect()
}

/// The fragment length of the reference: the length for the smallest
/// number of fragments whose length is at most `max_fragment_len`. The
/// reference gives at most `message_len / min_fragment_len` fragments, so
/// the length can be larger than `max_fragment_len`.
pub(super) fn nominal_fragment_len(
    message_len: usize,
    min_fragment_len: usize,
    max_fragment_len: usize,
) -> usize {
    let max_count = message_len
        .checked_div(min_fragment_len)
        .unwrap_or(0)
        .max(1);
    let mut fragment_len = message_len;
    for count in 1..=max_count {
        fragment_len = message_len.div_ceil(count);
        if fragment_len <= max_fragment_len {
            break;
        }
    }
    fragment_len
}

/// One part of the fountain code.
#[derive(Clone, Debug, PartialEq, Eq)]
pub(super) struct Part {
    /// The sequence number. The first part has the number 1.
    pub(super) seq_num: u32,
    /// The number of fragments.
    pub(super) seq_len: u32,
    /// The length of the message.
    pub(super) message_len: u32,
    /// The CRC-32 of the message.
    pub(super) checksum: u32,
    /// The XOR of the fragments of the part.
    pub(super) data: Vec<u8>,
}

/// XORs `other` into `target`. Both have the fragment length.
fn xor_into(target: &mut [u8], other: &[u8]) {
    for (byte, other) in target.iter_mut().zip(other) {
        *byte ^= other;
    }
}

/// The encoder of one message. It gives parts without end.
pub(super) struct Encoder {
    fragments: Vec<Vec<u8>>,
    message_len: u32,
    checksum: u32,
    seq_num: u32,
    sampler: Sampler,
}

impl Encoder {
    /// The encoder of `message` with fragments of at most
    /// `max_fragment_len` bytes. `None` for an empty message or a message
    /// longer than `u32::MAX`.
    pub(super) fn new(message: &[u8], max_fragment_len: usize) -> Option<Self> {
        let message_len = u32::try_from(message.len()).ok().filter(|&len| len > 0)?;
        let fragment_len = nominal_fragment_len(message.len(), MIN_FRAGMENT_LEN, max_fragment_len);
        let fragments: Vec<Vec<u8>> = message
            .chunks(fragment_len)
            .map(|chunk| {
                let mut fragment = chunk.to_vec();
                fragment.resize(fragment_len, 0);
                fragment
            })
            .collect();
        Some(Self {
            sampler: Sampler::degrees(fragments.len()),
            fragments,
            message_len,
            checksum: crc32(message),
            seq_num: 0,
        })
    }

    /// The number of fragments.
    pub(super) fn seq_len(&self) -> u32 {
        u32::try_from(self.fragments.len()).unwrap_or(u32::MAX)
    }

    /// The length of each fragment.
    pub(super) fn fragment_len(&self) -> usize {
        self.fragments.first().map_or(0, Vec::len)
    }

    /// The next part. After the part `u32::MAX`, the numbers start again
    /// at 1.
    pub(super) fn next_part(&mut self) -> Part {
        self.seq_num = self.seq_num.checked_add(1).unwrap_or(1);
        let indexes = choose_fragments(
            self.seq_num,
            self.fragments.len(),
            self.checksum,
            &self.sampler,
        );
        let mut data = vec![0; self.fragment_len()];
        for fragment in indexes
            .iter()
            .filter_map(|&index| self.fragments.get(index))
        {
            xor_into(&mut data, fragment);
        }
        Part {
            seq_num: self.seq_num,
            seq_len: self.seq_len(),
            message_len: self.message_len,
            checksum: self.checksum,
            data,
        }
    }
}

/// Why the decoder refused a part.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Refusal {
    /// The part is not valid, or it is larger than the limits.
    Invalid,
    /// The part belongs to a different message.
    Mixed,
    /// All fragments are there, but the checksum or the padding is wrong.
    /// The decoder started again.
    Corrupt,
}

/// The limits of the decoder.
#[derive(Clone, Copy, Debug)]
#[expect(clippy::struct_field_names, reason = "Each field is a maximum")]
pub(super) struct Limits {
    /// The maximum length of a message.
    pub(super) max_message_len: usize,
    /// The maximum number of fragments.
    pub(super) max_fragments: usize,
    /// The maximum length of a fragment.
    pub(super) max_fragment_len: usize,
}

/// The header that each part of one message has.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Header {
    seq_len: usize,
    message_len: usize,
    checksum: u32,
    fragment_len: usize,
}

/// A part with more than one fragment that the decoder cannot use yet.
struct Mixed {
    indexes: BTreeSet<usize>,
    data: Vec<u8>,
}

/// The decoder of one message. It keeps at most `seq_len` mixed parts, so it
/// keeps at most about two times the message.
pub(super) struct Decoder {
    limits: Limits,
    header: Option<Header>,
    sampler: Option<Sampler>,
    fragments: Vec<Option<Vec<u8>>>,
    recovered: usize,
    mixed: VecDeque<Mixed>,
    message: Option<Vec<u8>>,
}

impl Decoder {
    /// An empty decoder.
    pub(super) fn new(limits: Limits) -> Self {
        Self {
            limits,
            header: None,
            sampler: None,
            fragments: Vec::new(),
            recovered: 0,
            mixed: VecDeque::new(),
            message: None,
        }
    }

    /// The number of fragments that the decoder has, and the number of
    /// fragments of the message. Both are 0 before the first part.
    pub(super) fn progress(&self) -> (usize, usize) {
        (self.recovered, self.fragments.len())
    }

    /// The message, when the decoder has all fragments.
    pub(super) fn message(&self) -> Option<&[u8]> {
        self.message.as_deref()
    }

    /// The number of mixed parts that the decoder keeps.
    #[cfg(test)]
    pub(super) fn mixed_len(&self) -> usize {
        self.mixed.len()
    }

    /// Adds one part. A part that the decoder refuses changes nothing,
    /// except `Corrupt`, which starts the decoder again.
    pub(super) fn receive(&mut self, part: &Part) -> Result<(), Refusal> {
        let header = self.check(part)?;
        if self.message.is_some() {
            return Ok(());
        }
        if self.header.is_none() {
            self.header = Some(header);
            self.sampler = Some(Sampler::degrees(header.seq_len));
            self.fragments = vec![None; header.seq_len];
        }
        let Some(sampler) = &self.sampler else {
            return Err(Refusal::Invalid);
        };
        let indexes = choose_fragments(part.seq_num, header.seq_len, header.checksum, sampler);
        self.add(Mixed {
            indexes,
            data: part.data.clone(),
        });
        if self.recovered == header.seq_len {
            return self.finish(header);
        }
        Ok(())
    }

    /// The header of `part` after the checks of the limits and of the
    /// header of the first part.
    fn check(&self, part: &Part) -> Result<Header, Refusal> {
        let header = Header {
            seq_len: usize::try_from(part.seq_len).map_err(|_| Refusal::Invalid)?,
            message_len: usize::try_from(part.message_len).map_err(|_| Refusal::Invalid)?,
            checksum: part.checksum,
            fragment_len: part.data.len(),
        };
        let limits = &self.limits;
        let valid = part.seq_num >= 1
            && (1..=limits.max_fragments).contains(&header.seq_len)
            && (1..=limits.max_message_len).contains(&header.message_len)
            && (1..=limits.max_fragment_len).contains(&header.fragment_len)
            && header.message_len.div_ceil(header.fragment_len) == header.seq_len;
        if !valid {
            return Err(Refusal::Invalid);
        }
        match self.header {
            Some(first) if first != header => Err(Refusal::Mixed),
            _ => Ok(header),
        }
    }

    /// Removes the recovered fragments from `part`, then keeps it or
    /// recovers its fragment.
    fn add(&mut self, mut part: Mixed) {
        let known: Vec<usize> = part
            .indexes
            .iter()
            .copied()
            .filter(|&index| self.fragments.get(index).is_some_and(Option::is_some))
            .collect();
        for index in known {
            if let Some(Some(fragment)) = self.fragments.get(index) {
                xor_into(&mut part.data, fragment);
            }
            part.indexes.remove(&index);
        }
        for kept in &self.mixed {
            if kept.indexes.len() < part.indexes.len() && kept.indexes.is_subset(&part.indexes) {
                xor_into(&mut part.data, &kept.data);
                part.indexes.retain(|index| !kept.indexes.contains(index));
            }
        }
        match part.indexes.len() {
            0 => {}
            1 => self.recover(part),
            _ if self.mixed.iter().any(|kept| kept.indexes == part.indexes) => {}
            _ => {
                if self.mixed.len() >= self.fragments.len() {
                    self.mixed.pop_front();
                }
                self.mixed.push_back(part);
            }
        }
    }

    /// Stores the fragment of `part`, which has one index, and removes it
    /// from the kept mixed parts. A kept part that then has one index gives
    /// its fragment too.
    fn recover(&mut self, part: Mixed) {
        let mut queue = vec![part];
        while let Some(single) = queue.pop() {
            let Some(&index) = single.indexes.first() else {
                continue;
            };
            match self.fragments.get_mut(index) {
                Some(slot @ None) => *slot = Some(single.data.clone()),
                _ => continue,
            }
            self.recovered = self.recovered.saturating_add(1);
            let mut kept = VecDeque::with_capacity(self.mixed.len());
            for mut mixed in self.mixed.drain(..) {
                if mixed.indexes.remove(&index) {
                    xor_into(&mut mixed.data, &single.data);
                }
                match mixed.indexes.len() {
                    0 => {}
                    1 => queue.push(mixed),
                    _ => kept.push_back(mixed),
                }
            }
            self.mixed = kept;
        }
    }

    /// Joins the fragments and checks the padding and the checksum. A wrong
    /// message starts the decoder again.
    fn finish(&mut self, header: Header) -> Result<(), Refusal> {
        let mut message: Vec<u8> = self.fragments.iter().flatten().flatten().copied().collect();
        let padding_is_zero = message
            .get(header.message_len..)
            .is_some_and(|padding| padding.iter().all(|&byte| byte == 0));
        message.truncate(header.message_len);
        if padding_is_zero
            && message.len() == header.message_len
            && crc32(&message) == header.checksum
        {
            self.message = Some(message);
            Ok(())
        } else {
            *self = Self::new(self.limits);
            Err(Refusal::Corrupt)
        }
    }
}
