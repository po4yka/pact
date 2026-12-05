// SPDX-License-Identifier: MPL-2.0

use std::{collections::BTreeSet, fmt, marker::PhantomData};

use serde::{
    Deserialize, Deserializer,
    de::{Error, MapAccess, Visitor, value::MapAccessDeserializer},
};

use super::{Check, INVALID, hex, invalid};

const MAX_BYTES: usize = 2 * 1024 * 1024;
const MAX_ENTRIES: usize = 16_384;

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct List {
    #[serde(deserialize_with = "read_entries")]
    entries: BTreeSet<String>,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Entry {
    status: String,
    #[serde(default, rename = "reason")]
    _reason: String,
    #[serde(default, rename = "expires")]
    _expires: String,
    #[serde(default, rename = "comment")]
    _comment: String,
}

/// Serde also accepts positional arrays for structs. Google requires JSON objects.
struct Object<T>(T);

impl<'de, T: Deserialize<'de>> Deserialize<'de> for Object<T> {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        struct Fields<T>(PhantomData<T>);

        impl<'de, T: Deserialize<'de>> Visitor<'de> for Fields<T> {
            type Value = Object<T>;

            fn expecting(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
                f.write_str("a JSON object")
            }

            fn visit_map<A: MapAccess<'de>>(self, map: A) -> Result<Self::Value, A::Error> {
                T::deserialize(MapAccessDeserializer::new(map)).map(Object)
            }
        }

        d.deserialize_map(Fields(PhantomData))
    }
}

fn read_entries<'de, D: Deserializer<'de>>(d: D) -> Result<BTreeSet<String>, D::Error> {
    struct Entries;

    impl<'de> Visitor<'de> for Entries {
        type Value = BTreeSet<String>;

        fn expecting(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
            f.write_str("certificate statuses by serial number")
        }

        fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
            let mut blocked = BTreeSet::new();
            while let Some(number) = map.next_key::<String>()? {
                if blocked.len() >= MAX_ENTRIES
                    || number.is_empty()
                    || number.len() > 40
                    || number.starts_with('0')
                    || !number
                        .bytes()
                        .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
                    || !blocked.insert(number)
                {
                    return Err(A::Error::custom("invalid serial list"));
                }
                let Object(entry) = map.next_value::<Object<Entry>>()?;
                if !matches!(entry.status.as_str(), "REVOKED" | "SUSPENDED") {
                    return Err(A::Error::custom("unknown status"));
                }
            }
            Ok(blocked)
        }
    }

    d.deserialize_map(Entries)
}

pub(super) fn check(status: &[u8], certs: &[&[u8]]) -> Check<()> {
    if status.len() > MAX_BYTES {
        return Err(INVALID);
    }
    let json = std::str::from_utf8(status).map_err(invalid)?;
    let Object(List { entries }) = serde_json::from_str(json).map_err(invalid)?;
    if entries.is_empty() {
        return Err(INVALID);
    }
    for cert in certs {
        if entries.contains(&serial(cert)?) {
            return Err(INVALID);
        }
    }
    Ok(())
}

pub(super) fn check_age(fetched_at: u64, max_age: u64, now: u64) -> Check<u64> {
    if now.checked_sub(fetched_at).ok_or(INVALID)? >= 86_400.min(max_age) {
        return Err(INVALID);
    }
    fetched_at.checked_add(max_age.min(86_400)).ok_or(INVALID)
}

fn serial(bytes: &[u8]) -> Check<String> {
    let number = match bytes {
        [0, rest @ ..] if rest.first().is_some_and(|b| *b >= 128) => rest,
        [1..=127, ..] => bytes,
        _ => return Err(INVALID),
    };
    if number.len() > 20 {
        return Err(INVALID);
    }
    Ok(hex(number)?.trim_start_matches('0').to_owned())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_incomplete_ambiguous_or_unrecognized_status_lists() {
        for status in [
            "",
            "{}",
            r#"{"entries":{}}"#,
            r#"{"entries":{"a":{"status":"REVOKED"}},"entries":{"b":{"status":"SUSPENDED"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED"},"a":{"status":"SUSPENDED"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED","status":"SUSPENDED"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED"},"\u0061":{"status":"SUSPENDED"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED","reason":"a","reason":"b"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED","other":"ignored"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED","expires":null}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED"}},"other":true}"#,
            r#"[{"a":{"status":"REVOKED"}}]"#,
            r#"{"entries":{"a":["REVOKED"]}}"#,
            r#"{"entries":{"a":{}}}"#,
            r#"{"entries":{"a":{"status":"UNKNOWN"}}}"#,
            r#"{"entries":{"0a":{"status":"REVOKED"}}}"#,
            r#"{"entries":{"A":{"status":"REVOKED"}}}"#,
            r#"{"entries":{"a":{"status":"REVOKED"}}}{}"#,
        ] {
            assert!(check(status.as_bytes(), &[&[1]]).is_err());
        }
    }

    #[test]
    fn metadata_cannot_remove_a_serial_from_the_list() {
        let status = br#"{"entries":{"fe":{"status":"SUSPENDED","reason":"KEY_COMPROMISE","expires":"2020-01-01","comment":"test"}}}"#;
        assert_eq!(check(status, &[&[1]]), Ok(()));
        assert_eq!(check(status, &[&[1], &[0, 0xfe]]), Err(INVALID));
    }

    #[test]
    fn rejects_invalid_utf8_and_oversized_status() {
        let mut status = br#"{"entries":{"a":{"status":"REVOKED"}}}"#.to_vec();
        status.push(0xff);
        assert_eq!(check(&status, &[&[1]]), Err(INVALID));
        status.pop();
        status.resize(MAX_BYTES + 1, b' ');
        assert_eq!(check(&status, &[&[1]]), Err(INVALID));
    }

    #[test]
    fn rejects_old_and_future_status() {
        assert_eq!(check_age(100, u64::MAX, 86_499), Ok(86_500));
        assert_eq!(check_age(100, u64::MAX, 86_500), Err(INVALID));
        assert_eq!(check_age(100, u64::MAX, 99), Err(INVALID));
        assert_eq!(check_age(100, 0, 100), Err(INVALID));
        assert_eq!(check_age(100, 60, 159), Ok(160));
        assert_eq!(check_age(100, 60, 160), Err(INVALID));
    }

    #[test]
    fn serials_use_minimal_lowercase_hex_without_sign_padding() {
        assert_eq!(serial(&[0, 0xfe]).unwrap(), "fe");
        assert_eq!(serial(&[3]).unwrap(), "3");
        for malformed in [b"".as_slice(), &[0], &[0, 1], &[0xff], &[1; 21]] {
            assert!(serial(malformed).is_err());
        }
    }
}
