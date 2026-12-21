// SPDX-License-Identifier: MPL-2.0

use pact_types::ErrorCategory;

use super::CriticalText;

#[test]
fn keeps_the_exact_text() {
    for text in [
        "Nino",
        "Нино Беридзе",
        "Rent for December",
        "a  b",
        "ქ",
        "\u{0645}\u{06CC}\u{200C}\u{062E}\u{0648}\u{0627}\u{0647}\u{0645}",
        "\u{0915}\u{094D}\u{200D}\u{0937}",
    ] {
        let checked = CriticalText::new(text.to_owned()).unwrap();
        assert_eq!(checked.as_str(), text);
    }
}

#[test]
fn accepts_the_length_limit() {
    let text = "a".repeat(CriticalText::MAX_LEN);
    assert!(CriticalText::new(text).is_ok());
}

#[test]
fn rejects_malformed_text() {
    let long = "a".repeat(CriticalText::MAX_LEN + 1);
    let long_multibyte = format!("{}é", "a".repeat(CriticalText::MAX_LEN - 1));
    let cases = [
        String::new(),
        " ".to_owned(),
        "\u{00A0}\u{2003}".to_owned(),
        long,
        long_multibyte,
        "a\nb".to_owned(),
        "a\tb".to_owned(),
        "a\u{0}b".to_owned(),
        "a\u{7F}b".to_owned(),
        "a\u{85}b".to_owned(),
        "a\u{061C}b".to_owned(),
        "a\u{200E}b".to_owned(),
        "a\u{200F}b".to_owned(),
        "a\u{2028}b".to_owned(),
        "a\u{2029}b".to_owned(),
        "a\u{202A}b".to_owned(),
        "a\u{202E}b".to_owned(),
        "a\u{2066}b".to_owned(),
        "a\u{2069}b".to_owned(),
        "\u{200C}".to_owned(),
        "\u{200D} \u{200C}".to_owned(),
        "a\u{00AD}b".to_owned(),
        "a\u{034F}b".to_owned(),
        "a\u{115F}b".to_owned(),
        "a\u{180E}b".to_owned(),
        "a\u{200B}b".to_owned(),
        "a\u{2060}b".to_owned(),
        "a\u{206F}b".to_owned(),
        "a\u{3164}b".to_owned(),
        "a\u{FE00}b".to_owned(),
        "a\u{FE0F}b".to_owned(),
        "a\u{FEFF}b".to_owned(),
        "a\u{FFA0}b".to_owned(),
        "a\u{FFF9}b".to_owned(),
        "a\u{1BCA0}b".to_owned(),
        "a\u{E0001}b".to_owned(),
        "a\u{E0041}b".to_owned(),
        "a\u{E0100}b".to_owned(),
        "a\u{E0FFF}b".to_owned(),
    ];
    for text in cases {
        assert_eq!(CriticalText::new(text), Err(ErrorCategory::MalformedInput));
    }
}

/// Each of these is an assigned character that is not white space and shows as empty space.
#[test]
fn rejects_the_blank_characters() {
    for text in [
        "\u{2800}",
        "\u{2800}\u{2800}",
        "a\u{2800}b",
        "\u{16FE4}",
        "a\u{16FE4}b",
        "\u{1D159}",
        "a\u{1D159}b",
    ] {
        assert_eq!(
            CriticalText::new(text.to_owned()),
            Err(ErrorCategory::MalformedInput),
            "{text:?}"
        );
    }
}

#[test]
fn rejects_code_points_without_a_character() {
    let cases = [
        "a\u{E000}b".to_owned(),
        "a\u{F8FF}b".to_owned(),
        "\u{E000}\u{E001}".to_owned(),
        "a\u{F0000}b".to_owned(),
        "a\u{10FFFD}b".to_owned(),
        "a\u{FDD0}b".to_owned(),
        "a\u{FDEF}b".to_owned(),
        "a\u{FFFE}b".to_owned(),
        "a\u{FFFF}b".to_owned(),
        "a\u{1FFFE}b".to_owned(),
        "a\u{10FFFF}b".to_owned(),
        "a\u{0378}b".to_owned(),
        "a\u{0530}b".to_owned(),
        "a\u{D7FF}b".to_owned(),
        "a\u{E01F0}b".to_owned(),
        "a\u{EFFFF}b".to_owned(),
    ];
    for text in cases {
        assert_eq!(CriticalText::new(text), Err(ErrorCategory::MalformedInput));
    }
}

#[test]
fn debug_output_has_no_text() {
    let text = CriticalText::new("secret purpose".to_owned()).unwrap();
    assert_eq!(format!("{text:?}"), "CriticalText(..)");
}

#[test]
fn tables_are_sorted_and_keep_the_joiners() {
    let tables: [&[(char, char)]; 2] = [&super::invisible::RANGES, &super::unassigned::RANGES];
    for ranges in tables {
        for &(first, last) in ranges {
            assert!(first <= last);
        }
        for pair in ranges.windows(2) {
            assert!(pair[0].1 < pair[1].0);
        }
        for joiner in ['\u{200C}', '\u{200D}'] {
            assert!(
                !ranges
                    .iter()
                    .any(|&(first, last)| (first..=last).contains(&joiner))
            );
        }
    }
}

#[test]
fn accepts_the_neighbors_of_the_table() {
    for c in [
        '\u{00AC}',
        '\u{00AE}',
        '\u{2010}',
        '\u{2070}',
        '\u{FE10}',
        '\u{1D17B}',
        '\u{0377}',
        '\u{037A}',
        '\u{D7FB}',
        '\u{F900}',
        '\u{FDCF}',
        '\u{FDF0}',
        '\u{FFFD}',
        '\u{088F}',
    ] {
        assert!(CriticalText::new(format!("a{c}b")).is_ok(), "{c:?}");
    }
}
