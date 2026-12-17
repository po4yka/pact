// SPDX-License-Identifier: MPL-2.0

//! Tests of the animated QR transport. The vectors come from the reference
//! implementation of Blockchain Commons (`bc-ur`, `test/test.cpp`).

use super::{
    LIMITS, MAX_FRAGMENTS, MAX_MESSAGE, MAX_PART_TEXT, MAX_PARTS, TrialQrDecoder, TrialQrEncoder,
    TrialQrKind, TrialQrProgress, bytewords,
    fountain::{
        Decoder, Encoder, Part, Refusal, Sampler, Xoshiro256, choose_fragments,
        nominal_fragment_len, shuffled,
    },
    ur,
};
use crate::TrialError;

/// The message of the reference tests: `len` bytes of the generator with
/// the seed "Wolf".
fn make_message(len: usize) -> Vec<u8> {
    let mut rng = Xoshiro256::new(b"Wolf");
    (0..len)
        .map(|_| u8::try_from(rng.next_below(256)).unwrap())
        .collect()
}

fn hex(data: &[u8]) -> String {
    use std::fmt::Write;
    data.iter().fold(String::new(), |mut text, byte| {
        write!(text, "{byte:02x}").unwrap();
        text
    })
}

#[test]
fn crc32_matches_the_reference() {
    assert_eq!(bytewords::crc32(b"Hello, world!"), 0xebe6_c6e6);
    assert_eq!(bytewords::crc32(b"Wolf"), 0x598c_84dc);
}

#[test]
fn bytewords_match_the_reference() {
    assert_eq!(
        bytewords::encode(&[0, 1, 2, 128, 255]),
        "aeadaolazmjendeoti"
    );
    assert_eq!(
        bytewords::decode("aeadaolazmjendeoti"),
        Some(vec![0, 1, 2, 128, 255])
    );
    assert_eq!(bytewords::decode("aeadaolazojendeowf"), None);
    assert_eq!(bytewords::decode("aeadaolazmjendeot"), None);
    assert_eq!(bytewords::decode("wolf"), None);
    assert_eq!(bytewords::decode(""), None);
    let all: Vec<u8> = (0..=u8::MAX).collect();
    assert_eq!(bytewords::decode(&bytewords::encode(&all)), Some(all));
}

#[test]
fn generator_matches_the_reference() {
    let expected_mod: [u64; 20] = [
        42, 81, 85, 8, 82, 84, 76, 73, 70, 88, 2, 74, 40, 48, 77, 54, 88, 7, 5, 88,
    ];
    let mut rng = Xoshiro256::new(b"Wolf");
    let got: Vec<u64> = (0..20).map(|_| rng.next_u64() % 100).collect();
    assert_eq!(got, expected_mod);

    let expected_int: [usize; 20] = [
        6, 5, 8, 4, 10, 5, 7, 10, 4, 9, 10, 9, 7, 7, 1, 1, 2, 9, 9, 2,
    ];
    let mut rng = Xoshiro256::new(b"Wolf");
    let got: Vec<usize> = (0..20).map(|_| rng.next_below(10) + 1).collect();
    assert_eq!(got, expected_int);
}

#[test]
fn sampler_matches_the_reference() {
    let expected: [usize; 40] = [
        3, 3, 3, 3, 3, 3, 3, 0, 2, 3, 3, 3, 3, 1, 2, 2, 1, 3, 3, 2, 3, 3, 1, 1, 2, 1, 1, 3, 1, 3,
        1, 2, 0, 2, 1, 0, 3, 3, 3, 1,
    ];
    let sampler = Sampler::new(&[1.0, 2.0, 4.0, 8.0]);
    let mut rng = Xoshiro256::new(b"Wolf");
    let got: Vec<usize> = (0..40).map(|_| sampler.next(&mut rng)).collect();
    assert_eq!(got, expected);
}

#[test]
fn shuffle_matches_the_reference() {
    let expected: [[usize; 10]; 3] = [
        [6, 4, 9, 3, 10, 5, 7, 8, 1, 2],
        [10, 8, 6, 5, 1, 2, 3, 9, 7, 4],
        [6, 4, 5, 8, 9, 3, 2, 1, 7, 10],
    ];
    let mut rng = Xoshiro256::new(b"Wolf");
    for row in expected {
        assert_eq!(shuffled((1..=10).collect(), 10, &mut rng), row);
    }
}

#[test]
fn fragment_length_matches_the_reference() {
    assert_eq!(nominal_fragment_len(12_345, 1_005, 1_955), 1_764);
    assert_eq!(nominal_fragment_len(12_345, 1_005, 30_000), 12_345);
    assert_eq!(nominal_fragment_len(1_024, 10, 100), 94);
    assert_eq!(nominal_fragment_len(5, 10, 100), 5);
}

#[test]
fn degrees_match_the_reference() {
    let expected: [usize; 20] = [
        11, 3, 6, 5, 2, 1, 2, 11, 1, 3, 9, 10, 10, 4, 2, 1, 1, 2, 1, 1,
    ];
    let sampler = Sampler::degrees(11);
    let got: Vec<usize> = (1..=20)
        .map(|nonce| {
            let mut rng = Xoshiro256::new(format!("Wolf-{nonce}").as_bytes());
            sampler.next(&mut rng) + 1
        })
        .collect();
    assert_eq!(got, expected);
}

#[test]
fn fragment_choice_matches_the_reference() {
    let message = make_message(1_024);
    let checksum = bytewords::crc32(&message);
    let expected: [&[usize]; 30] = [
        &[0],
        &[1],
        &[2],
        &[3],
        &[4],
        &[5],
        &[6],
        &[7],
        &[8],
        &[9],
        &[10],
        &[9],
        &[2, 5, 6, 8, 9, 10],
        &[8],
        &[1, 5],
        &[1],
        &[0, 2, 4, 5, 8, 10],
        &[5],
        &[2],
        &[2],
        &[0, 1, 3, 4, 5, 7, 9, 10],
        &[0, 1, 2, 3, 5, 6, 8, 9, 10],
        &[0, 2, 4, 5, 7, 8, 9, 10],
        &[3, 5],
        &[4],
        &[0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10],
        &[0, 1, 3, 4, 5, 6, 7, 9, 10],
        &[6],
        &[5, 6],
        &[7],
    ];
    let sampler = Sampler::degrees(11);
    for (seq_num, indexes) in (1..).zip(expected) {
        let got: Vec<usize> = choose_fragments(seq_num, 11, checksum, &sampler)
            .into_iter()
            .collect();
        assert_eq!(got, indexes, "part {seq_num}");
    }
}

#[test]
fn fountain_cbor_matches_the_reference() {
    let expected = [
        "8501091901001a0167aa07581d916ec65cf77cadf55cd7f9cda1a1030026ddd42e905b77adc36e4f2d3c",
        "8502091901001a0167aa07581dcba44f7f04f2de44f42d84c374a0e149136f25b01852545961d55f7f7a",
        "8509091901001a0167aa07581d951e65305b56a3706e3e86eb01c803bbf915d80edcd64d4d0000000000",
        "850a091901001a0167aa07581d330f0f33a05eead4f331df229871bee733b50de71afd2e5a79f196de09",
        "850b091901001a0167aa07581d3b205ce5e52d8c24a52cffa34c564fa1af3fdffcd349dc4258ee4ee828",
        "8514091901001a0167aa07581de055c2433562184fa71b4be94f262e200f01c6f74c284b0dc6fae6673f",
    ];
    let mut encoder = Encoder::new(&make_message(256), 30).unwrap();
    let parts: Vec<String> = (0..20)
        .map(|_| hex(&ur::part_cbor(&encoder.next_part())))
        .collect();
    for (index, want) in [0, 1, 8, 9, 10, 19].into_iter().zip(expected) {
        assert_eq!(parts[index], want, "part {}", index + 1);
    }
    let part = Encoder::new(&make_message(256), 30).unwrap().next_part();
    assert_eq!(ur::read_part(&ur::part_cbor(&part)), Some(part));
}

#[test]
fn ur_text_matches_the_reference() {
    let cbor = ur::byte_string(&make_message(50));
    assert_eq!(
        ur::single("bytes", &cbor).to_ascii_lowercase(),
        "ur:bytes/hdeymejtswhhylkepmykhhtsytsnoyoyaxaedsuttydmmhhpktpmsrjtgwdpfnsboxgwlbaawzuefywkdplrsrjynbvygabwjldapfcsdwkbrkch"
    );
    let expected = [
        "ur:bytes/1-9/lpadascfadaxcywenbpljkhdcahkadaemejtswhhylkepmykhhtsytsnoyoyaxaedsuttydmmhhpktpmsrjtdkgslpgh",
        "ur:bytes/2-9/lpaoascfadaxcywenbpljkhdcagwdpfnsboxgwlbaawzuefywkdplrsrjynbvygabwjldapfcsgmghhkhstlrdcxaefz",
        "ur:bytes/9-9/lpasascfadaxcywenbpljkhdcajskecpmdckihdyhphfotjojtfmlnwmadspaxrkytbztpbauotbgtgtaeaevtgavtny",
        "ur:bytes/10-9/lpbkascfadaxcywenbpljkhdcahkadaemejtswhhylkepmykhhtsytsnoyoyaxaedsuttydmmhhpktpmsrjtwdkiplzs",
        "ur:bytes/11-9/lpbdascfadaxcywenbpljkhdcahelbknlkuejnbadmssfhfrdpsbiegecpasvssovlgeykssjykklronvsjkvetiiapk",
        "ur:bytes/20-9/lpbbascfadaxcywenbpljkhdcayapmrleeleaxpasfrtrdkncffwjyjzgyetdmlewtkpktgllepfrltataztksmhkbot",
    ];
    let cbor = ur::byte_string(&make_message(256));
    let mut encoder = Encoder::new(&cbor, 30).unwrap();
    let parts: Vec<String> = (0..20)
        .map(|_| ur::multipart("bytes", &encoder.next_part()).to_ascii_lowercase())
        .collect();
    for (index, want) in [0, 1, 8, 9, 10, 19].into_iter().zip(expected) {
        assert_eq!(parts[index], want);
        assert!(matches!(ur::read("bytes", want), Some(ur::Text::Part(_))));
        assert!(matches!(
            ur::read("bytes", &want.to_ascii_uppercase()),
            Some(ur::Text::Part(_))
        ));
    }
}

#[test]
fn decoder_keeps_at_most_one_mixed_part_per_fragment() {
    let message = ur::byte_string(&make_message(5_000));
    let mut encoder = Encoder::new(&message, 50).unwrap();
    let seq_len = usize::try_from(encoder.seq_len()).unwrap();
    let mut decoder = Decoder::new(LIMITS);
    let mut mixed_only = 0;
    for _ in 0..20 * seq_len {
        let part = encoder.next_part();
        let indexes = choose_fragments(
            part.seq_num,
            seq_len,
            part.checksum,
            &Sampler::degrees(seq_len),
        );
        if indexes.len() > 1 {
            decoder.receive(&part).unwrap();
            mixed_only += 1;
            assert!(decoder.mixed_len() <= seq_len);
        }
    }
    assert!(mixed_only > seq_len);
    let part = encoder.next_part();
    assert_eq!(
        decoder.receive(&Part {
            checksum: part.checksum ^ 1,
            ..part
        }),
        Err(Refusal::Mixed)
    );
}
/// The deterministic random source of the property tests.
struct Cases(Xoshiro256);

impl Cases {
    fn new(seed: &str) -> Self {
        Self(Xoshiro256::new(seed.as_bytes()))
    }

    fn below(&mut self, count: usize) -> usize {
        self.0.next_below(count)
    }

    fn bytes(&mut self, len: usize) -> Vec<u8> {
        (0..len)
            .map(|_| u8::try_from(self.below(256)).unwrap())
            .collect()
    }
}

/// Feeds `parts` to a decoder of `kind`, each part `repeat` times. Gives the
/// message and the number of parts that the decoder read.
fn feed(
    kind: TrialQrKind,
    parts: impl IntoIterator<Item = String>,
    repeat: usize,
) -> Option<(Vec<u8>, usize)> {
    let decoder = TrialQrDecoder::new(kind);
    for (count, part) in (1..).zip(parts) {
        assert!(part.len() <= MAX_PART_TEXT, "{}", part.len());
        for _ in 0..repeat {
            if decoder.receive(part.clone()).unwrap().complete {
                return Some((decoder.message().unwrap().unwrap(), count));
            }
        }
    }
    None
}

#[test]
fn round_trip_with_loss_reordering_and_repeats() {
    let mut cases = Cases::new("round trip");
    for case in 0..120 {
        let len = if case == 0 {
            MAX_MESSAGE
        } else {
            1 + cases.below(9_000)
        };
        let message = cases.bytes(len);
        let encoder = TrialQrEncoder::new(TrialQrKind::Offer, message.clone()).unwrap();
        let count = usize::try_from(encoder.total()).unwrap();
        let loss = cases.below(61);
        let window = 1 + cases.below(3 * count + 1);
        let repeat = 1 + cases.below(3);
        let mut produced: Vec<String> = Vec::new();
        let mut order: Vec<String> = Vec::new();
        while order.len() < 8 * count + 100 {
            let part = encoder.next_part().unwrap();
            if cases.below(100) >= loss {
                produced.push(part);
            }
            if produced.len() >= window {
                while !produced.is_empty() {
                    let index = cases.below(produced.len());
                    order.push(produced.swap_remove(index));
                }
            }
        }
        let (got, _) = feed(TrialQrKind::Offer, order, repeat).expect("the decoder completes");
        assert_eq!(got, message, "case {case}, length {len}, loss {loss} %");
    }
}

#[test]
fn a_lossless_receiver_needs_the_fragment_count() {
    let message = make_message(6_600);
    let encoder = TrialQrEncoder::new(TrialQrKind::Offer, message.clone()).unwrap();
    let count = usize::try_from(encoder.total()).unwrap();
    assert_eq!(count, 17);
    let (got, used) = feed(
        TrialQrKind::Offer,
        (0..count).map(|_| encoder.next_part().unwrap()),
        1,
    )
    .unwrap();
    assert_eq!((got, used), (message, count));
    let part = encoder.next_part().unwrap();
    assert!(part.starts_with("UR:PACT-OFFER/18-17/"));
    assert!(part.len() < 1_000, "{}", part.len());
    assert!(
        part.bytes().all(|byte| byte.is_ascii_uppercase()
            || byte.is_ascii_digit()
            || b":/-".contains(&byte))
    );
}

#[test]
fn a_small_message_is_a_single_part() {
    let encoder = TrialQrEncoder::new(TrialQrKind::Reply, b"hello".to_vec()).unwrap();
    let part = encoder.next_part().unwrap();
    assert_eq!(encoder.total(), 1);
    assert_eq!(encoder.next_part().unwrap(), part);
    assert!(part.starts_with("UR:PACT-REPLY/") && part.matches('/').count() == 1);
    let decoder = TrialQrDecoder::new(TrialQrKind::Reply);
    assert!(decoder.receive(part).unwrap().complete);
    assert_eq!(decoder.message().unwrap(), Some(b"hello".to_vec()));
}

#[test]
fn a_part_of_another_transfer_is_stale_and_the_decoder_keeps_its_parts() {
    let first = TrialQrEncoder::new(TrialQrKind::Offer, make_message(2_000)).unwrap();
    let second = TrialQrEncoder::new(TrialQrKind::Offer, make_message(2_001)).unwrap();
    let third = TrialQrEncoder::new(
        TrialQrKind::Offer,
        make_message(2_000).into_iter().rev().collect(),
    )
    .unwrap();
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    assert_eq!(
        decoder.receive(first.next_part().unwrap()),
        Ok(TrialQrProgress {
            read: 1,
            total: 6,
            complete: false
        })
    );
    assert_eq!(
        decoder.receive(second.next_part().unwrap()),
        Err(TrialError::Stale)
    );
    assert_eq!(
        decoder.receive(third.next_part().unwrap()),
        Err(TrialError::Stale)
    );
    while !decoder
        .receive(first.next_part().unwrap())
        .unwrap()
        .complete
    {}
    assert_eq!(decoder.message().unwrap(), Some(make_message(2_000)));
    assert!(
        decoder
            .receive(third.next_part().unwrap())
            .unwrap()
            .complete
    );
    assert_eq!(decoder.message().unwrap(), Some(make_message(2_000)));
}

#[test]
fn reset_lets_the_decoder_read_a_new_transfer() {
    let first = TrialQrEncoder::new(TrialQrKind::Capsule, make_message(2_000)).unwrap();
    let second = TrialQrEncoder::new(TrialQrKind::Capsule, make_message(900)).unwrap();
    let decoder = TrialQrDecoder::new(TrialQrKind::Capsule);
    decoder.receive(first.next_part().unwrap()).unwrap();
    assert_eq!(
        decoder.receive(second.next_part().unwrap()),
        Err(TrialError::Stale)
    );
    decoder.reset().unwrap();
    while !decoder
        .receive(second.next_part().unwrap())
        .unwrap()
        .complete
    {}
    assert_eq!(decoder.message().unwrap(), Some(make_message(900)));
}

#[test]
fn the_decoder_rejects_another_kind_and_bad_text() {
    let encoder = TrialQrEncoder::new(TrialQrKind::Introduction, make_message(900)).unwrap();
    let part = encoder.next_part().unwrap();
    let offer = TrialQrDecoder::new(TrialQrKind::Offer);
    assert_eq!(offer.receive(part.clone()), Err(TrialError::Rejected));
    let decoder = TrialQrDecoder::new(TrialQrKind::Introduction);
    let mut broken = part.clone().into_bytes();
    let last = broken.len() - 6;
    broken[last] = if broken[last] == b'A' { b'B' } else { b'A' };
    for text in [
        String::from_utf8(broken).unwrap(),
        part.replacen("/1-", "/01-", 1),
        part.replacen("/1-", "/2-", 1),
        format!("{part}/AE"),
        String::from("UR:PACT-INTRODUCTION"),
        String::from("https://example.com"),
        String::from("ur:pact-introduction/é"),
        "A".repeat(MAX_PART_TEXT + 1),
    ] {
        assert_eq!(decoder.receive(text), Err(TrialError::Rejected));
    }
    assert_eq!(decoder.message().unwrap(), None);
    assert_eq!(decoder.receive(part.to_ascii_lowercase()).unwrap().read, 1);
}

#[test]
fn the_encoder_rejects_no_bytes_and_too_many_bytes() {
    let new = |len: usize| TrialQrEncoder::new(TrialQrKind::Capsule, vec![7; len]).map(|_| ());
    assert_eq!(new(0), Err(TrialError::Rejected));
    assert_eq!(new(MAX_MESSAGE + 1), Err(TrialError::Rejected));
    let longest = TrialQrEncoder::new(TrialQrKind::Introduction, vec![0xff; MAX_MESSAGE]).unwrap();
    assert_eq!(usize::try_from(longest.total()).unwrap(), MAX_FRAGMENTS);
    for _ in 0..3 {
        let part = longest.next_part().unwrap();
        assert!(part.len() <= MAX_PART_TEXT, "{}", part.len());
    }
}

/// The text of a part with any header.
fn forged(part: &Part) -> String {
    ur::multipart("pact-offer", part)
}

#[test]
fn the_decoder_rejects_a_header_out_of_the_limits_before_it_keeps_it() {
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    let max_message = u32::try_from(LIMITS.max_message_len).unwrap();
    let max_fragments = u32::try_from(MAX_FRAGMENTS).unwrap();
    let fragment = vec![0; 100];
    for (seq_num, seq_len, message_len, data) in [
        (0, 1, 100, fragment.clone()),
        (1, 0, 100, fragment.clone()),
        (1, 1, 0, fragment.clone()),
        (1, 2, 100, fragment.clone()),
        (1, 1, 100, Vec::new()),
        (1, max_fragments + 1, (max_fragments + 1) * 10, vec![0; 10]),
        (4_000_000_001, 4_000_000_000, 4_000_000_000, vec![0; 1]),
        (1, 165, max_message + 1, vec![0; 400]),
        (1, 1, 401, vec![0; 401]),
    ] {
        let part = Part {
            seq_num,
            seq_len,
            message_len,
            checksum: 1,
            data,
        };
        assert_eq!(
            decoder.receive(forged(&part)),
            Err(TrialError::Rejected),
            "{seq_num} {seq_len} {message_len}"
        );
    }
    assert_eq!(decoder.receive(String::new()), Err(TrialError::Rejected));
    let offer = TrialQrEncoder::new(TrialQrKind::Offer, make_message(2_000)).unwrap();
    assert_eq!(decoder.receive(offer.next_part().unwrap()).unwrap().read, 1);
}

#[test]
fn the_decoder_starts_again_after_a_wrong_checksum() {
    let message = ur::byte_string(&make_message(1_100));
    let mut encoder = Encoder::new(&message, 400).unwrap();
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    let parts: Vec<Part> = (0..3).map(|_| encoder.next_part()).collect();
    assert_eq!(encoder.seq_len(), 3);
    for part in &parts {
        let wrong = Part {
            checksum: part.checksum ^ 1,
            ..part.clone()
        };
        let result = decoder.receive(forged(&wrong));
        if part.seq_num < 3 {
            assert_eq!(decoder.progress().unwrap().read, part.seq_num);
            assert!(matches!(
                result,
                Ok(TrialQrProgress {
                    complete: false,
                    ..
                })
            ));
        } else {
            assert_eq!(result, Err(TrialError::Rejected));
        }
    }
    assert_eq!(decoder.message().unwrap(), None);
    assert_eq!(
        decoder.progress().unwrap(),
        TrialQrProgress {
            read: 0,
            total: 0,
            complete: false
        }
    );
    let mut fresh = Encoder::new(&message, 400).unwrap();
    let parts: Vec<String> = (0..3).map(|_| forged(&fresh.next_part())).collect();
    assert_eq!(
        feed(TrialQrKind::Offer, parts, 1).map(|(got, _)| got),
        Some(make_message(1_100))
    );
}

#[test]
fn the_decoder_rejects_a_message_that_is_not_a_byte_string() {
    let mut encoder = Encoder::new(&make_message(1_100), 400).unwrap();
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    assert_eq!(encoder.seq_len(), 3);
    let results: Vec<_> = (0..3)
        .map(|_| decoder.receive(forged(&encoder.next_part())))
        .collect();
    assert_eq!(results.last(), Some(&Err(TrialError::Rejected)));
    assert_eq!(decoder.message().unwrap(), None);
}

#[test]
fn repeated_parts_do_not_use_up_the_part_limit() {
    let encoder = TrialQrEncoder::new(TrialQrKind::Offer, make_message(6_600)).unwrap();
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    let first = encoder.next_part().unwrap();
    for _ in 0..2 * MAX_PARTS {
        assert_eq!(decoder.receive(first.clone()).unwrap().read, 1);
    }
    while !decoder
        .receive(encoder.next_part().unwrap())
        .unwrap()
        .complete
    {}
    assert!(decoder.message().unwrap().is_some());
}

#[test]
fn the_decoder_is_stale_after_the_part_limit() {
    let message = ur::byte_string(&make_message(MAX_MESSAGE));
    let mut encoder = Encoder::new(&message, 400).unwrap();
    let first = encoder.next_part();
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    decoder.receive(forged(&first)).unwrap();
    let variants = (1..=u16::MAX).map(|value| {
        let mut data = first.data.clone();
        data[..2].copy_from_slice(&value.to_be_bytes());
        forged(&Part {
            data,
            ..first.clone()
        })
    });
    let mut accepted = 1;
    for text in variants {
        match decoder.receive(text) {
            Ok(progress) => {
                assert_eq!(progress.read, 1);
                accepted += 1;
            }
            Err(error) => {
                assert_eq!((error, accepted), (TrialError::Stale, MAX_PARTS));
                return;
            }
        }
    }
    panic!("the decoder accepted more than {MAX_PARTS} parts");
}

/// The vector file of the platform scanners: the parts of an offer of
/// 1,100 bytes, upper case, as the screen shows them. The Android test of
/// the QR image reads each part back from the image with `ZXing`.
const PLATFORM_VECTORS: &str = "vectors/trial_qr_offer_parts.json";

/// The pure parts, then two mixed parts.
const PLATFORM_PARTS: usize = 5;

/// The parts of the vector file, and the text of the file.
fn platform_vectors() -> (Vec<String>, String) {
    let encoder = TrialQrEncoder::new(TrialQrKind::Offer, make_message(1_100)).unwrap();
    assert_eq!(encoder.total(), 3);
    let parts: Vec<String> = (0..PLATFORM_PARTS)
        .map(|_| encoder.next_part().unwrap())
        .collect();
    let lines: Vec<String> = parts.iter().map(|part| format!("    \"{part}\"")).collect();
    let text = format!(
        "{{\n  \"kind\": \"offer\",\n  \"message_len\": 1100,\n  \"parts\": [\n{}\n  ]\n}}\n",
        lines.join(",\n")
    );
    (parts, text)
}

fn platform_vectors_path() -> std::path::PathBuf {
    std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join(PLATFORM_VECTORS)
}

#[test]
#[ignore = "writes the vector file: cargo test -p pact-trial -- --ignored write_platform_vectors"]
fn write_platform_vectors() {
    std::fs::write(platform_vectors_path(), platform_vectors().1).unwrap();
}

/// The decoder reads the mixed parts first, so it must use them to finish.
#[test]
fn the_platform_vectors_are_the_encoder_output_and_the_decoder_reads_them() {
    let (parts, expected) = platform_vectors();
    assert_eq!(
        std::fs::read_to_string(platform_vectors_path()).unwrap(),
        expected,
        "run the ignored test write_platform_vectors to write the vectors again"
    );
    let decoder = TrialQrDecoder::new(TrialQrKind::Offer);
    let mut progress = None;
    for part in parts.into_iter().rev() {
        progress = Some(decoder.receive(part).unwrap());
    }
    assert!(progress.unwrap().complete);
    assert_eq!(decoder.message().unwrap(), Some(make_message(1_100)));
}
