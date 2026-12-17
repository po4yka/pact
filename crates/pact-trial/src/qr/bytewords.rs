// SPDX-License-Identifier: MPL-2.0

//! The minimal Bytewords encoding (BCR-2020-012) and the CRC-32 checksum.
//!
//! The minimal style writes each byte as the first and the last letter of
//! its word, and adds the CRC-32 of the bytes as four more bytes.

/// The 256 words of Bytewords in their order. Each word has four letters.
const WORDS: &str = concat!(
    "ableacidalsoapexaquaarchatomauntawayaxisbackbaldbarnbeltbetabias",
    "bluebodybragbrewbulbbuzzcalmcashcatschefcityclawcodecolacookcost",
    "cruxcurlcuspcyandarkdatadaysdelidicedietdoordowndrawdropdrumdull",
    "dutyeacheasyechoedgeepicevenexamexiteyesfactfairfernfigsfilmfish",
    "fizzflapflewfluxfoxyfreefrogfuelfundgalagamegeargemsgiftgirlglow",
    "goodgraygrimgurugushgyrohalfhanghardhawkheathelphighhillholyhope",
    "hornhutsicedideaidleinchinkyintoirisironitemjadejazzjoinjoltjowl",
    "judojugsjumpjunkjurykeepkenokeptkeyskickkilnkingkitekiwiknoblamb",
    "lavalazyleaflegsliarlimplionlistlogoloudloveluaulucklungmainmany",
    "mathmazememomenumeowmildmintmissmonknailnavyneednewsnextnoonnote",
    "numbobeyoboeomitonyxopenovalowlspaidpartpeckplaypluspoempoolpose",
    "puffpumapurrquadquizraceramprealredorichroadrockroofrubyruinruns",
    "rustsafesagascarsetssilkskewslotsoapsolosongstubsurfswantacotask",
    "taxitenttiedtimetinytoiltombtoystriptunatwinuglyundouniturgeuser",
    "vastveryvetovialvibeviewvisavoidvowswallwandwarmwaspwavewaxywebs",
    "whatwhenwhizwolfworkyankyawnyellyogayurtzapszerozestzinczonezoom",
);

/// The two letters of the minimal form of `byte`.
fn letters(byte: u8) -> [u8; 2] {
    let start = usize::from(byte).saturating_mul(4);
    let word = WORDS.as_bytes().get(start..start.saturating_add(4));
    match word {
        Some(&[first, _, _, last]) => [first, last],
        _ => *b"??",
    }
}

/// The value for a pair of letters that is not a word.
const NO_WORD: u16 = 256;

/// The byte of each pair of lower-case letters, at the index
/// `26 * first + last`, or [`NO_WORD`].
#[expect(
    clippy::indexing_slicing,
    clippy::as_conversions,
    clippy::cast_possible_truncation,
    reason = "The compiler evaluates the table, so a wrong index or value stops the build"
)]
const PAIRS: [u16; 676] = {
    let words = WORDS.as_bytes();
    let mut table = [NO_WORD; 676];
    let mut byte = 0;
    while byte < 256 {
        let first = (words[byte * 4] - b'a') as usize;
        let last = (words[byte * 4 + 3] - b'a') as usize;
        assert!(
            table[first * 26 + last] == NO_WORD,
            "two words have the same letters"
        );
        table[first * 26 + last] = byte as u16;
        byte += 1;
    }
    table
};

/// The byte whose minimal form is `first` and `last`.
fn byte_of(first: u8, last: u8) -> Option<u8> {
    let first = usize::from(first.checked_sub(b'a').filter(|&letter| letter < 26)?);
    let last = usize::from(last.checked_sub(b'a').filter(|&letter| letter < 26)?);
    let index = first.checked_mul(26)?.checked_add(last)?;
    PAIRS.get(index).and_then(|&byte| u8::try_from(byte).ok())
}

/// The CRC-32 (ISO-HDLC, the checksum of zlib) of `data`.
pub(super) fn crc32(data: &[u8]) -> u32 {
    let mut crc = u32::MAX;
    for &byte in data {
        crc ^= u32::from(byte);
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = crc.wrapping_shr(1) ^ (0xEDB8_8320 & mask);
        }
    }
    !crc
}

/// The minimal Bytewords form of `data` with its checksum, in lower case.
pub(super) fn encode(data: &[u8]) -> String {
    let checksum = crc32(data).to_be_bytes();
    let mut text = String::with_capacity(data.len().saturating_add(4).saturating_mul(2));
    for &byte in data.iter().chain(checksum.iter()) {
        let [first, last] = letters(byte);
        text.push(char::from(first));
        text.push(char::from(last));
    }
    text
}

/// The bytes of a minimal Bytewords text in lower case. `None` when a pair
/// of letters is not a word or when the checksum is wrong.
pub(super) fn decode(text: &str) -> Option<Vec<u8>> {
    let (pairs, remainder) = text.as_bytes().as_chunks::<2>();
    if !remainder.is_empty() {
        return None;
    }
    let mut bytes = pairs
        .iter()
        .map(|&[first, last]| byte_of(first, last))
        .collect::<Option<Vec<u8>>>()?;
    let body_len = bytes.len().checked_sub(4)?;
    let checksum = bytes.split_off(body_len);
    (checksum == crc32(&bytes).to_be_bytes()).then_some(bytes)
}
