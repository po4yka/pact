// SPDX-License-Identifier: MPL-2.0

use pact_protocol::comparison::{ComparisonCode as CoreComparisonCode, ComparisonStep};

use super::ComparisonCode;

#[test]
fn keeps_the_position_and_each_group_in_order() {
    let digest = [0xab; 64];
    for (step, position) in [
        (ComparisonStep::Offer, 1),
        (ComparisonStep::Introduction, 2),
    ] {
        let made = CoreComparisonCode::new(step, &digest);
        let code = ComparisonCode::from(&made);
        assert_eq!(code.position, position);
        assert_eq!(code.total, 2);
        assert_eq!(code.groups, made.groups());
        assert_eq!(code.groups.len(), 16);
        assert!(code.groups.iter().all(|group| group == "abababab"));
    }
}
