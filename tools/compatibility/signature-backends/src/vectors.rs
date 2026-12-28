// SPDX-License-Identifier: MPL-2.0

//! The converted Wycheproof vectors. `vectors/convert.sh` gives the format.

/// One test group: a public key and its cases.
pub struct Group<C> {
    pub key: Vec<u8>,
    pub cases: Vec<C>,
}

pub struct MlDsaCase {
    pub id: u32,
    pub valid: bool,
    pub ctx: Vec<u8>,
    pub msg: Vec<u8>,
    pub sig: Vec<u8>,
}

pub struct P256Case {
    pub id: u32,
    pub valid: bool,
    pub msg: Vec<u8>,
    pub sig: Vec<u8>,
}

const MLDSA87: &str = include_str!("../vectors/mldsa87.txt");
const P256: &str = include_str!("../vectors/p256.txt");

/// The start of a vector line that a device check prints.
const DEVICE_LINE: &str = "PACT-CHECK vector ";

/// A line of a device check for the person who reads the result.
pub fn is_device_note(line: &str) -> bool {
    line.contains("PACT-CHECK ") && !line.contains(DEVICE_LINE)
}

pub fn mldsa87() -> Vec<Group<MlDsaCase>> {
    parse_mldsa87(MLDSA87)
}

/// The ML-DSA-87 vectors in the log of a phone. The other lines are ignored.
pub fn device(log: &str) -> Vec<Group<MlDsaCase>> {
    let lines: Vec<&str> = log
        .lines()
        .filter_map(|line| Some(line.split_once(DEVICE_LINE)?.1.trim_end()))
        .collect();
    parse_mldsa87(&lines.join("\n"))
}

fn parse_mldsa87(text: &str) -> Vec<Group<MlDsaCase>> {
    parse(text, |f| MlDsaCase {
        id: id(f[0]),
        valid: valid(f[1]),
        ctx: hex(f[2]),
        msg: hex(f[3]),
        sig: hex(f[4]),
    })
}

pub fn p256() -> Vec<Group<P256Case>> {
    parse(P256, |f| P256Case {
        id: id(f[0]),
        valid: valid(f[1]),
        msg: hex(f[2]),
        sig: hex(f[3]),
    })
}

fn parse<C>(text: &str, case: impl Fn(&[&str]) -> C) -> Vec<Group<C>> {
    let mut groups: Vec<Group<C>> = Vec::new();
    for line in text.lines() {
        let fields: Vec<&str> = line.split(' ').collect();
        if fields[0] == "key" {
            groups.push(Group {
                key: hex(fields[1]),
                cases: Vec::new(),
            });
        } else {
            groups
                .last_mut()
                .expect("a test line before the first key line")
                .cases
                .push(case(&fields));
        }
    }
    groups
}

fn id(field: &str) -> u32 {
    field.parse().expect("a decimal test ID")
}

fn valid(field: &str) -> bool {
    match field {
        "valid" => true,
        "invalid" => false,
        other => panic!("unknown result {other}"),
    }
}

/// Decodes lowercase or uppercase hex; "-" is the empty string.
pub fn hex(field: &str) -> Vec<u8> {
    if field == "-" {
        return Vec::new();
    }
    assert!(field.len().is_multiple_of(2), "odd hex length");
    (0..field.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&field[i..i + 2], 16).expect("a hex digit"))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::device;

    #[test]
    fn a_device_log_gives_only_its_vector_lines() {
        let groups = device(
            "noise\nPACT-CHECK boot: 7, 90 s\nPACT-CHECK vector key 0aff\r\n\
             stream=PACT-CHECK vector 1 valid - 4d 01\nPACT-CHECK vector 3 valid 43 4d 02\n",
        );
        assert_eq!(groups.len(), 1);
        assert_eq!(groups[0].key, [0x0a, 0xff]);
        let cases: Vec<_> = groups[0]
            .cases
            .iter()
            .map(|c| (c.id, &c.ctx[..], &c.sig[..]))
            .collect();
        assert_eq!(cases, [(1, &[][..], &[1][..]), (3, &[0x43][..], &[2][..])]);
        assert!(device("PACT-CHECK boot: 7, 90 s\n").is_empty());
    }
}
